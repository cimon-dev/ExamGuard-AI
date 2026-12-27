-- Phase 8 (Slice 6): Teacher Exam Control Center, Incidents, Recovery, Notifications, Reports & Job Logs (10 tables)
-- Completes 65/65 tables matching docs/04-database/erd-and-migrations.md and Master Spec v2 §10 (#56-#65).

-- ============================================================================
-- 1. ATTEMPT EXTENSIONS & TEACHER INTERVENTIONS (2 tables)
-- ============================================================================

CREATE TABLE attempt_extensions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    scope VARCHAR(24) NOT NULL,
    added_minutes INT NOT NULL,
    old_deadline_at TIMESTAMPTZ,
    new_deadline_at TIMESTAMPTZ NOT NULL,
    reason VARCHAR(500) NOT NULL,
    actor_id UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_extension_scope CHECK (scope IN ('INDIVIDUAL', 'GROUP', 'SESSION')),
    CONSTRAINT chk_extension_minutes CHECK (added_minutes >= 1 AND added_minutes <= 180)
);
CREATE INDEX idx_attempt_extensions_attempt ON attempt_extensions(attempt_id, created_at DESC);
CREATE INDEX idx_attempt_extensions_session ON attempt_extensions(session_id, created_at DESC);

CREATE TABLE attempt_interventions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    action_type VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    before_state_json JSONB,
    after_state_json JSONB,
    actor_id UUID NOT NULL REFERENCES users(id),
    incident_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_intervention_action CHECK (action_type IN (
        'PAUSE', 'RESUME', 'FORCE_SUBMIT', 'RESET', 'VOID', 'REOPEN',
        'REISSUE_EXAM', 'RESHUFFLE', 'FORCE_REVERIFY', 'LOCK', 'UNLOCK',
        'MESSAGE', 'EXTEND_TIME', 'RESTORE_SNAPSHOT'
    ))
);
CREATE INDEX idx_attempt_interventions_attempt ON attempt_interventions(attempt_id, created_at DESC);
CREATE INDEX idx_attempt_interventions_session ON attempt_interventions(session_id, created_at DESC);

-- ============================================================================
-- 2. INCIDENT WORKFLOW & RECOVERY ACTIONS (5 tables)
-- ============================================================================

CREATE TABLE exam_incidents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    attempt_id UUID REFERENCES exam_attempts(id),
    student_id UUID REFERENCES users(id),
    incident_type VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    summary VARCHAR(240) NOT NULL,
    description TEXT,
    reported_by UUID REFERENCES users(id),
    opened_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMPTZ,
    closed_at TIMESTAMPTZ,
    closed_by UUID REFERENCES users(id),
    resolution_summary VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_incident_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_incident_status CHECK (status IN (
        'OPEN', 'ACKNOWLEDGED', 'IN_PROGRESS',
        'WAITING_STUDENT', 'WAITING_TEACHER', 'WAITING_SYSTEM',
        'RESOLVED', 'CLOSED', 'REOPENED'
    ))
);
CREATE INDEX idx_exam_incidents_session_status ON exam_incidents(session_id, status);
CREATE INDEX idx_exam_incidents_attempt ON exam_incidents(attempt_id, opened_at DESC);

ALTER TABLE attempt_interventions
    ADD CONSTRAINT fk_intervention_incident FOREIGN KEY (incident_id) REFERENCES exam_incidents(id);

CREATE TABLE incident_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id UUID NOT NULL REFERENCES exam_incidents(id),
    event_type VARCHAR(48) NOT NULL,
    note TEXT,
    evidence_asset_id UUID REFERENCES evidence_assets(id),
    actor_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_incident_events_incident ON incident_events(incident_id, created_at ASC);

CREATE TABLE incident_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id UUID NOT NULL REFERENCES exam_incidents(id),
    assignee_id UUID NOT NULL REFERENCES users(id),
    assigned_by UUID NOT NULL REFERENCES users(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    unassigned_at TIMESTAMPTZ
);
CREATE INDEX idx_incident_assignments_incident ON incident_assignments(incident_id, assigned_at DESC);

CREATE TABLE incident_actions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id UUID NOT NULL REFERENCES exam_incidents(id),
    action_code VARCHAR(48) NOT NULL,
    note VARCHAR(500),
    actor_id UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_incident_actions_incident ON incident_actions(incident_id, created_at DESC);

CREATE TABLE recovery_actions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id UUID REFERENCES exam_incidents(id),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    recovery_type VARCHAR(32) NOT NULL,
    outcome VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
    details_json JSONB,
    actor_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_recovery_type CHECK (recovery_type IN (
        'RECONNECT', 'REISSUE_AUTH', 'RESUME', 'EXTEND', 'REVERIFY',
        'RESTORE_SNAPSHOT', 'RESET', 'REISSUE_EXAM', 'VOID', 'FORCE_SUBMIT'
    )),
    CONSTRAINT chk_recovery_outcome CHECK (outcome IN ('SUCCESS', 'FAILED'))
);
CREATE INDEX idx_recovery_actions_attempt ON recovery_actions(attempt_id, created_at DESC);
CREATE INDEX idx_recovery_actions_incident ON recovery_actions(incident_id, created_at DESC);

-- ============================================================================
-- 3. NOTIFICATIONS, REPORT EXPORTS & BACKGROUND JOB LOGS (3 tables)
-- ============================================================================

CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id UUID NOT NULL REFERENCES users(id),
    channel VARCHAR(16) NOT NULL DEFAULT 'IN_APP',
    notification_type VARCHAR(48) NOT NULL,
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    action_url VARCHAR(255),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMPTZ,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    delivery_status VARCHAR(24) NOT NULL DEFAULT 'DELIVERED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_notification_channel CHECK (channel IN ('IN_APP', 'EMAIL'))
);
CREATE INDEX idx_notifications_recipient_unread ON notifications(recipient_id, is_read, created_at DESC);

CREATE TABLE report_exports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    report_type VARCHAR(32) NOT NULL,
    filters_json JSONB,
    format VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    object_key VARCHAR(255),
    requested_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    CONSTRAINT chk_report_type CHECK (report_type IN ('EXAM_RESULTS', 'PROCTORING_SUMMARY', 'RECOVERY_REPORT', 'AUDIT_EXPORT')),
    CONSTRAINT chk_report_format CHECK (format IN ('CSV', 'XLSX', 'PDF')),
    CONSTRAINT chk_report_status CHECK (status IN ('PENDING', 'READY', 'FAILED'))
);

CREATE TABLE background_job_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_name VARCHAR(80) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMPTZ,
    status VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
    processed_count INT NOT NULL DEFAULT 0,
    summary_json JSONB,
    error_code VARCHAR(64),
    CONSTRAINT chk_bg_job_status CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED'))
);
CREATE INDEX idx_bg_job_logs_name ON background_job_logs(job_name, started_at DESC);

