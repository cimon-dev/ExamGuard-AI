-- ============================================================================
-- V8 — One retake grant pays for one attempt; a session resume leaves out
--      students who were paused on their own
-- ============================================================================

-- 1. Who paused the attempt: the whole session, or a teacher/proctor for this student only.
ALTER TABLE exam_attempts ADD COLUMN paused_with_session BOOLEAN NOT NULL DEFAULT FALSE;

--    A pause of one student left an intervention with the same timestamp as paused_at.
UPDATE exam_attempts a
SET paused_with_session = TRUE
WHERE a.status = 'PAUSED'
  AND NOT EXISTS (
      SELECT 1 FROM attempt_interventions i
      WHERE i.attempt_id = a.id AND i.action_type = 'PAUSE' AND i.created_at >= a.paused_at);

-- 2. Until now a grant was never used up. Close the ones that already led to an attempt.
UPDATE exam_session_students st
SET access_status = CASE WHEN st.access_status = 'RETAKE_GRANTED' THEN 'ALLOWED' ELSE st.access_status END,
    status_before_lock = CASE WHEN st.status_before_lock = 'RETAKE_GRANTED' THEN 'ALLOWED' ELSE st.status_before_lock END
FROM (
    SELECT entity_id, MAX(created_at) AS granted_at
    FROM audit_logs
    WHERE entity_type = 'EXAM_SESSION_STUDENT' AND action_code = 'SESSION_GRANT_RETAKE'
    GROUP BY entity_id
) last_grant
WHERE last_grant.entity_id = st.id::text
  AND (st.access_status = 'RETAKE_GRANTED' OR st.status_before_lock = 'RETAKE_GRANTED')
  AND EXISTS (
      SELECT 1 FROM exam_attempts a
      WHERE a.session_id = st.session_id AND a.student_id = st.student_id AND a.created_at > last_grant.granted_at);
