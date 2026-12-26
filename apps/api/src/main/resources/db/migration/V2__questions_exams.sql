-- Phase 4 (Slice 2): Question Bank (7) + Exam Builder & Versioning (6) = 13 tables
-- 1-to-1 match with docs/04-database/erd-and-migrations.md and Master Spec v2 §10.

-- ============================================================================
-- 1. QUESTION BANK (7 tables)
-- ============================================================================

CREATE TABLE question_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_id UUID NOT NULL REFERENCES subjects(id),
    parent_id UUID REFERENCES question_categories(id),
    code VARCHAR(48) NOT NULL,
    name VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT uq_qcat_subject_code UNIQUE (subject_id, code),
    CONSTRAINT chk_qcat_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE questions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_id UUID NOT NULL REFERENCES subjects(id),
    category_id UUID REFERENCES question_categories(id),
    question_type VARCHAR(32) NOT NULL,
    difficulty VARCHAR(16) NOT NULL,
    current_version_no INT NOT NULL DEFAULT 1,
    default_points NUMERIC(6,2) NOT NULL DEFAULT 1.00,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    owner_id UUID NOT NULL REFERENCES users(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_question_type CHECK (question_type IN ('SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE')),
    CONSTRAINT chk_question_difficulty CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    CONSTRAINT chk_question_status CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    CONSTRAINT chk_question_points CHECK (default_points > 0)
);
CREATE INDEX idx_questions_subject_diff_status ON questions(subject_id, difficulty, status);
CREATE INDEX idx_questions_category ON questions(category_id);
CREATE INDEX idx_questions_owner ON questions(owner_id);

CREATE TABLE question_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id UUID NOT NULL REFERENCES questions(id),
    version_no INT NOT NULL,
    content_text TEXT NOT NULL,
    explanation_text TEXT,
    points NUMERIC(6,2) NOT NULL DEFAULT 1.00,
    created_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_question_version UNIQUE (question_id, version_no)
);

CREATE TABLE question_options (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id UUID NOT NULL REFERENCES questions(id),
    sort_order INT NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_question_options_q ON question_options(question_id);

CREATE TABLE question_option_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_version_id UUID NOT NULL REFERENCES question_versions(id),
    option_id UUID NOT NULL REFERENCES question_options(id),
    label_text TEXT NOT NULL,
    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INT NOT NULL,
    CONSTRAINT uq_qov UNIQUE (question_version_id, option_id)
);

CREATE TABLE question_tags (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id UUID NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
    tag_name VARCHAR(64) NOT NULL,
    CONSTRAINT uq_question_tag UNIQUE (question_id, tag_name)
);
CREATE INDEX idx_question_tags_name ON question_tags(tag_name);

CREATE TABLE question_attachments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_version_id UUID NOT NULL REFERENCES question_versions(id),
    object_key VARCHAR(255) NOT NULL UNIQUE,
    file_name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(64) NOT NULL,
    size_bytes BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_question_attachments_qv ON question_attachments(question_version_id);

-- ============================================================================
-- 2. EXAM BUILDER, POLICIES & IMMUTABLE VERSIONING (6 tables)
-- ============================================================================

CREATE TABLE exam_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_id UUID NOT NULL REFERENCES subjects(id),
    name VARCHAR(160) NOT NULL,
    blueprint_json JSONB NOT NULL,
    default_duration_minutes INT NOT NULL DEFAULT 60,
    created_by UUID NOT NULL REFERENCES users(id),
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_exam_template_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE exam_policies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(160) NOT NULL UNIQUE,
    allow_back_navigation BOOLEAN NOT NULL DEFAULT TRUE,
    allow_review_before_submit BOOLEAN NOT NULL DEFAULT TRUE,
    require_face_verification BOOLEAN NOT NULL DEFAULT TRUE,
    require_liveness BOOLEAN NOT NULL DEFAULT TRUE,
    enable_continuous_ai BOOLEAN NOT NULL DEFAULT TRUE,
    ai_check_interval_seconds INT NOT NULL DEFAULT 45,
    enable_browser_monitoring BOOLEAN NOT NULL DEFAULT TRUE,
    require_fullscreen BOOLEAN NOT NULL DEFAULT TRUE,
    allow_reconnect_resume BOOLEAN NOT NULL DEFAULT TRUE,
    max_reconnect_grace_seconds INT NOT NULL DEFAULT 300,
    auto_submit_on_timeout BOOLEAN NOT NULL DEFAULT TRUE,
    result_release_mode VARCHAR(32) NOT NULL DEFAULT 'MANUAL_PUBLISH',
    capture_evidence_on_alert BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_policy_release_mode CHECK (result_release_mode IN ('IMMEDIATE', 'AFTER_SESSION_CLOSE', 'MANUAL_PUBLISH'))
);

CREATE TABLE exams (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_id UUID NOT NULL REFERENCES subjects(id),
    code VARCHAR(48) NOT NULL UNIQUE,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    current_version_no INT NOT NULL DEFAULT 1,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    owner_id UUID NOT NULL REFERENCES users(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_exam_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED'))
);
CREATE INDEX idx_exams_subject_status ON exams(subject_id, status);

CREATE TABLE exam_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exam_id UUID NOT NULL REFERENCES exams(id),
    version_no INT NOT NULL,
    title_snapshot VARCHAR(200) NOT NULL,
    duration_minutes INT NOT NULL DEFAULT 60,
    total_points NUMERIC(7,2) NOT NULL DEFAULT 0.00,
    passing_score NUMERIC(7,2) NOT NULL DEFAULT 5.00,
    shuffle_questions BOOLEAN NOT NULL DEFAULT TRUE,
    shuffle_options BOOLEAN NOT NULL DEFAULT TRUE,
    variant_count INT NOT NULL DEFAULT 1,
    policy_id UUID REFERENCES exam_policies(id),
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,
    published_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_exam_version UNIQUE (exam_id, version_no),
    CONSTRAINT chk_exam_ver_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'SUPERSEDED')),
    CONSTRAINT chk_exam_ver_duration CHECK (duration_minutes >= 5),
    CONSTRAINT chk_exam_ver_variants CHECK (variant_count >= 1 AND variant_count <= 20)
);

CREATE TABLE exam_version_questions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exam_version_id UUID NOT NULL REFERENCES exam_versions(id) ON DELETE CASCADE,
    source_question_id UUID NOT NULL REFERENCES questions(id),
    source_question_version_id UUID NOT NULL REFERENCES question_versions(id),
    content_snapshot TEXT NOT NULL,
    explanation_snapshot TEXT,
    question_type VARCHAR(32) NOT NULL,
    points NUMERIC(6,2) NOT NULL,
    display_order INT NOT NULL,
    variant_code VARCHAR(16) NOT NULL DEFAULT 'M01'
);
CREATE INDEX idx_evq_version_variant ON exam_version_questions(exam_version_id, variant_code, display_order);

CREATE TABLE exam_question_options (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exam_version_question_id UUID NOT NULL REFERENCES exam_version_questions(id) ON DELETE CASCADE,
    source_option_id UUID NOT NULL REFERENCES question_options(id),
    label_snapshot TEXT NOT NULL,
    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
    display_order INT NOT NULL
);
CREATE INDEX idx_eqo_evq ON exam_question_options(exam_version_question_id, display_order);

-- Seed 2 default reusable exam policies
INSERT INTO exam_policies (
    name, allow_back_navigation, allow_review_before_submit,
    require_face_verification, require_liveness, enable_continuous_ai, ai_check_interval_seconds,
    enable_browser_monitoring, require_fullscreen, allow_reconnect_resume, max_reconnect_grace_seconds,
    auto_submit_on_timeout, result_release_mode, capture_evidence_on_alert
) VALUES
    ('Chính sách chuẩn — Giám sát đầy đủ', TRUE, TRUE, TRUE, TRUE, TRUE, 45, TRUE, TRUE, TRUE, 300, TRUE, 'MANUAL_PUBLISH', TRUE),
    ('Chính sách cơ bản — Luyện tập', TRUE, TRUE, FALSE, FALSE, FALSE, 60, TRUE, FALSE, TRUE, 600, TRUE, 'IMMEDIATE', FALSE);

