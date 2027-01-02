-- ============================================================================
-- V7 — Attempt integrity: temporary lock, tracked re-verification, re-grading
-- ============================================================================

-- 1. LOCKED is a temporary, reversible lock; REMOVED stays "taken off the roster".
ALTER TABLE exam_session_students DROP CONSTRAINT chk_session_student_status;
ALTER TABLE exam_session_students ADD CONSTRAINT chk_session_student_status
    CHECK (access_status IN ('ALLOWED', 'LOCKED', 'REMOVED', 'RETAKE_GRANTED'));

-- 2. An open mid-exam face re-verification request. NULL means nothing is pending.
ALTER TABLE exam_attempts ADD COLUMN reverify_requested_at TIMESTAMPTZ;
ALTER TABLE exam_attempts ADD COLUMN reverify_reason VARCHAR(500);

--    Staff can close such a request after checking the student in person (no working camera).
ALTER TABLE attempt_interventions DROP CONSTRAINT chk_intervention_action;
ALTER TABLE attempt_interventions ADD CONSTRAINT chk_intervention_action CHECK (action_type IN (
    'PAUSE', 'RESUME', 'FORCE_SUBMIT', 'RESET', 'VOID', 'REOPEN',
    'REISSUE_EXAM', 'RESHUFFLE', 'FORCE_REVERIFY', 'CONFIRM_IDENTITY', 'LOCK', 'UNLOCK',
    'MESSAGE', 'EXTEND_TIME', 'RESTORE_SNAPSHOT'
));

-- 3. Re-grading after a reopened attempt is submitted again.
--    changed_by is NULL when the server auto-submitted the reopened attempt.
ALTER TABLE result_revisions DROP CONSTRAINT chk_adjustment_type;
ALTER TABLE result_revisions ADD CONSTRAINT chk_adjustment_type
    CHECK (adjustment_type IN ('EXCLUDE_QUESTION', 'MULTI_CORRECT', 'AWARD_ALL', 'MANUAL_RECALC', 'RESUBMISSION'));
ALTER TABLE result_revisions ALTER COLUMN changed_by DROP NOT NULL;

-- 4. What the student could do before the lock, so that unlocking gives back a granted retake.
ALTER TABLE exam_session_students ADD COLUMN status_before_lock VARCHAR(24);

--    Until now a lock was stored as REMOVED. The audit log tells the two apart: a lock that was
--    neither undone nor followed by taking the student off the roster is still a lock.
UPDATE exam_session_students st
SET access_status = 'LOCKED', status_before_lock = lock_entry.status_before
FROM (
    SELECT DISTINCT ON (entity_id) entity_id, created_at, before_json->>'accessStatus' AS status_before
    FROM audit_logs
    WHERE entity_type = 'EXAM_SESSION_STUDENT' AND action_code = 'STUDENT_ACCESS_LOCK'
      AND before_json->>'accessStatus' IN ('ALLOWED', 'RETAKE_GRANTED')
    ORDER BY entity_id, created_at DESC
) lock_entry
WHERE lock_entry.entity_id = st.id::text
  AND st.access_status = 'REMOVED'
  AND NOT EXISTS (
      SELECT 1 FROM audit_logs later
      WHERE later.created_at > lock_entry.created_at
        AND ((later.entity_type = 'EXAM_SESSION_STUDENT' AND later.action_code = 'STUDENT_ACCESS_UNLOCK'
                AND later.entity_id = st.id::text)
          OR (later.entity_type = 'EXAM_SESSION' AND later.action_code = 'SESSION_REMOVE_STUDENT'
                AND later.entity_id = st.session_id::text AND later.before_json->>'studentId' = st.student_id::text)));

-- 5. Faulty-question corrections belong to the session, not to the results that happened to
--    exist at that moment: whoever submits later must get them too.
CREATE TABLE session_grading_adjustments (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    source_question_id UUID NOT NULL REFERENCES questions(id),
    adjustment_type VARCHAR(32) NOT NULL,
    accepted_source_option_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    reason VARCHAR(500) NOT NULL,
    created_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_session_adjustment_type CHECK (adjustment_type IN ('EXCLUDE_QUESTION', 'MULTI_CORRECT', 'AWARD_ALL'))
);
CREATE INDEX idx_session_grading_adjustments_session ON session_grading_adjustments(session_id, created_at);

-- Old MULTI_CORRECT revisions never recorded which options were accepted, so they cannot be replayed.
INSERT INTO session_grading_adjustments (id, session_id, source_question_id, adjustment_type, reason, created_by, created_at)
SELECT DISTINCT ON (r.session_id, rev.details_json)
       gen_random_uuid(), r.session_id, q.id, rev.adjustment_type, rev.reason, rev.changed_by, rev.created_at
FROM result_revisions rev
JOIN exam_results r ON r.id = rev.result_id
JOIN questions q ON q.id = (rev.details_json->>'sourceQuestionId')::uuid
WHERE rev.adjustment_type IN ('EXCLUDE_QUESTION', 'AWARD_ALL')
ORDER BY r.session_id, rev.details_json, rev.created_at DESC;
