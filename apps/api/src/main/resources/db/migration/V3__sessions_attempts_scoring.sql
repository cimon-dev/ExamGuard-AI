-- Phase 5 (Slice 3): Exam Sessions (4) + Attempts & Autosave (6) + Scoring & Results (3) = 13 tables
-- 1-to-1 match with docs/04-database/erd-and-migrations.md and Master Spec v2 §10 (#33-#45).

-- ============================================================================
-- 1. EXAM SESSIONS & ACCESS CONTROL (4 tables)
-- ============================================================================

CREATE TABLE exam_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    class_id UUID REFERENCES classes(id),
    exam_version_id UUID NOT NULL REFERENCES exam_versions(id),
    code VARCHAR(48) NOT NULL UNIQUE,
    title VARCHAR(200) NOT NULL,
    checkin_open_at TIMESTAMPTZ NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    duration_minutes INT NOT NULL,
    grace_period_seconds INT NOT NULL DEFAULT 30,
    max_attempts INT NOT NULL DEFAULT 1,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    active_policy_version_no INT NOT NULL DEFAULT 1,
    created_by UUID NOT NULL REFERENCES users(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_session_status CHECK (status IN ('DRAFT', 'SCHEDULED', 'READY', 'LIVE', 'PAUSED', 'CLOSED', 'CANCELLED', 'ARCHIVED')),
    CONSTRAINT chk_session_times CHECK (checkin_open_at <= starts_at AND starts_at < ends_at),
    CONSTRAINT chk_session_duration CHECK (duration_minutes >= 5),
    CONSTRAINT chk_session_grace CHECK (grace_period_seconds >= 0 AND grace_period_seconds <= 600),
    CONSTRAINT chk_session_max_attempts CHECK (max_attempts >= 1 AND max_attempts <= 10)
);
CREATE INDEX idx_exam_sessions_status ON exam_sessions(status);
CREATE INDEX idx_exam_sessions_exam_ver ON exam_sessions(exam_version_id);

CREATE TABLE exam_session_students (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES exam_sessions(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES users(id),
    access_status VARCHAR(24) NOT NULL DEFAULT 'ALLOWED',
    assigned_variant_code VARCHAR(16) NOT NULL DEFAULT 'M01',
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_session_student UNIQUE (session_id, student_id),
    CONSTRAINT chk_session_student_status CHECK (access_status IN ('ALLOWED', 'REMOVED', 'RETAKE_GRANTED'))
);
CREATE INDEX idx_session_students_student ON exam_session_students(student_id);

CREATE TABLE exam_session_proctors (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES exam_sessions(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    role_type VARCHAR(24) NOT NULL DEFAULT 'PROCTOR',
    can_extend_time BOOLEAN NOT NULL DEFAULT FALSE,
    can_pause_resume BOOLEAN NOT NULL DEFAULT FALSE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_session_proctor UNIQUE (session_id, user_id),
    CONSTRAINT chk_session_proctor_role CHECK (role_type IN ('TEACHER', 'PROCTOR'))
);
CREATE INDEX idx_session_proctors_user ON exam_session_proctors(user_id);

CREATE TABLE exam_session_policy_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES exam_sessions(id) ON DELETE CASCADE,
    version_no INT NOT NULL,
    policy_snapshot_json JSONB NOT NULL,
    change_reason VARCHAR(500),
    changed_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_session_policy_ver UNIQUE (session_id, version_no)
);

-- ============================================================================
-- 2. EXAM ATTEMPTS, AUTOSAVE, SNAPSHOTS & DEVICE SESSIONS (6 tables)
-- ============================================================================

CREATE TABLE exam_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    exam_version_id UUID NOT NULL REFERENCES exam_versions(id),
    student_id UUID NOT NULL REFERENCES users(id),
    attempt_no INT NOT NULL DEFAULT 1,
    previous_attempt_id UUID REFERENCES exam_attempts(id),
    status VARCHAR(32) NOT NULL DEFAULT 'NOT_STARTED',
    checked_in_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    deadline_at TIMESTAMPTZ,
    paused_at TIMESTAMPTZ,
    accumulated_pause_seconds INT NOT NULL DEFAULT 0,
    extended_seconds INT NOT NULL DEFAULT 0,
    submitted_at TIMESTAMPTZ,
    submission_type VARCHAR(24),
    last_heartbeat_at TIMESTAMPTZ,
    risk_score NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_attempt_student_no UNIQUE (session_id, student_id, attempt_no),
    CONSTRAINT chk_attempt_status CHECK (status IN (
        'NOT_STARTED', 'AUTHENTICATING', 'READY', 'IN_PROGRESS', 'PAUSED',
        'INTERRUPTED', 'RECONNECTING', 'REQUIRES_REVIEW', 'SUBMITTED',
        'AUTO_SUBMITTED', 'EXPIRED', 'VOIDED', 'RESET'
    )),
    CONSTRAINT chk_attempt_sub_type CHECK (submission_type IS NULL OR submission_type IN ('MANUAL', 'AUTO_TIMEOUT', 'FORCE_SUBMIT'))
);
CREATE INDEX idx_attempts_session_status ON exam_attempts(session_id, status);
CREATE INDEX idx_attempts_student_session ON exam_attempts(student_id, session_id);
CREATE INDEX idx_attempts_deadline ON exam_attempts(status, deadline_at);

CREATE TABLE attempt_questions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    exam_version_question_id UUID NOT NULL REFERENCES exam_version_questions(id),
    display_order INT NOT NULL,
    option_order_json JSONB NOT NULL,
    marked_for_review BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_attempt_question UNIQUE (attempt_id, exam_version_question_id)
);
CREATE INDEX idx_attempt_questions_order ON attempt_questions(attempt_id, display_order);

CREATE TABLE student_answers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    exam_version_question_id UUID NOT NULL REFERENCES exam_version_questions(id),
    selected_option_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    answer_version BIGINT NOT NULL DEFAULT 1,
    last_idempotency_key VARCHAR(128),
    saved_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_student_answer UNIQUE (attempt_id, exam_version_question_id)
);

CREATE TABLE answer_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    exam_version_question_id UUID NOT NULL REFERENCES exam_version_questions(id),
    selected_option_ids_json JSONB NOT NULL,
    answer_version BIGINT NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    client_sequence BIGINT,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_answer_history_attempt ON answer_history(attempt_id, recorded_at DESC);

CREATE TABLE attempt_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    snapshot_type VARCHAR(24) NOT NULL,
    answers_snapshot_json JSONB NOT NULL,
    timer_snapshot_json JSONB NOT NULL,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_snapshot_type CHECK (snapshot_type IN ('CHECKPOINT', 'PRE_RESET', 'SUBMIT', 'AUTO_SUBMIT', 'FORCE_SUBMIT'))
);
CREATE INDEX idx_attempt_snapshots_attempt ON attempt_snapshots(attempt_id, created_at DESC);

CREATE TABLE attempt_device_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    user_id UUID NOT NULL REFERENCES users(id),
    device_fingerprint VARCHAR(160) NOT NULL,
    browser_family VARCHAR(64),
    browser_version VARCHAR(64),
    ip_address VARCHAR(64),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    connected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    disconnected_at TIMESTAMPTZ
);
CREATE INDEX idx_attempt_device_active ON attempt_device_sessions(attempt_id, is_active);

-- ============================================================================
-- 3. SCORING, RESULTS & REVISIONS (3 tables)
-- ============================================================================

CREATE TABLE exam_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL UNIQUE REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    exam_version_id UUID NOT NULL REFERENCES exam_versions(id),
    student_id UUID NOT NULL REFERENCES users(id),
    current_revision_no INT NOT NULL DEFAULT 1,
    raw_score NUMERIC(7,2) NOT NULL DEFAULT 0.00,
    final_score NUMERIC(7,2) NOT NULL DEFAULT 0.00,
    max_score NUMERIC(7,2) NOT NULL DEFAULT 0.00,
    passed BOOLEAN NOT NULL DEFAULT FALSE,
    is_published BOOLEAN NOT NULL DEFAULT FALSE,
    published_at TIMESTAMPTZ,
    scored_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_exam_results_session ON exam_results(session_id);
CREATE INDEX idx_exam_results_student ON exam_results(student_id);

CREATE TABLE exam_result_details (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    result_id UUID NOT NULL REFERENCES exam_results(id),
    exam_version_question_id UUID NOT NULL REFERENCES exam_version_questions(id),
    selected_option_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
    earned_points NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    max_points NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    grading_note VARCHAR(255),
    CONSTRAINT uq_result_detail_q UNIQUE (result_id, exam_version_question_id)
);

CREATE TABLE result_revisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    result_id UUID NOT NULL REFERENCES exam_results(id),
    revision_no INT NOT NULL,
    previous_score NUMERIC(7,2) NOT NULL,
    new_score NUMERIC(7,2) NOT NULL,
    adjustment_type VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    details_json JSONB,
    changed_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_result_revision UNIQUE (result_id, revision_no),
    CONSTRAINT chk_adjustment_type CHECK (adjustment_type IN ('EXCLUDE_QUESTION', 'MULTI_CORRECT', 'AWARD_ALL', 'MANUAL_RECALC'))
);

