-- Phase 6 (Slice 4): Face Enrollment, Verification & Active Liveness (6 tables)
-- 1-to-1 match with docs/04-database/erd-and-migrations.md and Master Spec v2 §10 (#46-#51).

-- ============================================================================
-- 1. MODEL REGISTRY (AI models, thresholds & license compliance metadata)
-- ============================================================================

CREATE TABLE model_registry (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_name VARCHAR(64) NOT NULL,
    model_version VARCHAR(32) NOT NULL,
    task_type VARCHAR(24) NOT NULL,
    license_type VARCHAR(160) NOT NULL,
    default_threshold NUMERIC(5,4) NOT NULL,
    metrics_json JSONB,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    registered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_model_registry UNIQUE (model_name, model_version),
    CONSTRAINT chk_model_task_type CHECK (task_type IN ('FACE_EMBEDDING', 'LIVENESS'))
);

-- Seed Phase 1 benchmarked models (see docs/07-ai-research/poc-benchmark-report.md)
INSERT INTO model_registry (model_name, model_version, task_type, license_type, default_threshold, metrics_json, is_active) VALUES
    (
        'buffalo_s',
        '1.0.0',
        'FACE_EMBEDDING',
        'Non-Commercial Research Only (InsightFace WebFace600K pretrained weights; library code MIT)',
        0.3500,
        '{"dataset":"LFW-400","detectionRate":0.9900,"rocAuc":0.99441,"eer":0.0101,"tarAtFar1Pct":0.9848,"tarAtFar01Pct":0.9797,"lfwOptimalThreshold":0.2489,"meanLatencyMsCpu":188.19,"p95LatencyMsCpu":260.71}'::jsonb,
        TRUE
    ),
    (
        'buffalo_l',
        '1.0.0',
        'FACE_EMBEDDING',
        'Non-Commercial Research Only (InsightFace WebFace600K pretrained weights; library code MIT)',
        0.3500,
        '{"dataset":"LFW-400","detectionRate":0.9825,"rocAuc":0.99523,"eer":0.0051,"tarAtFar1Pct":0.9898,"tarAtFar01Pct":0.9898,"lfwOptimalThreshold":0.2357,"meanLatencyMsCpu":383.12,"p95LatencyMsCpu":515.24}'::jsonb,
        FALSE
    ),
    (
        'mediapipe_facemesh_active_liveness',
        '1.0.0',
        'LIVENESS',
        'Apache-2.0 (MediaPipe FaceMesh landmarks + temporal motion heuristic)',
        0.5000,
        '{"printedPhotoApcer":0.0,"screen2dApcer":0.0,"meanLatencyMsCpu":8.93}'::jsonb,
        TRUE
    );

-- ============================================================================
-- 2. FACE PROFILES & VERSION HISTORY (AES-256-GCM Encrypted Embeddings Only)
-- ============================================================================

CREATE TABLE face_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(id),
    consent_accepted BOOLEAN NOT NULL,
    consent_version VARCHAR(32) NOT NULL,
    consented_at TIMESTAMPTZ NOT NULL,
    encrypted_embedding BYTEA,
    encryption_key_version SMALLINT NOT NULL DEFAULT 1,
    model_registry_id UUID REFERENCES model_registry(id),
    quality_score NUMERIC(5,4),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    retention_expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_face_profile_status CHECK (status IN ('ACTIVE', 'REVOKED', 'PURGED')),
    CONSTRAINT chk_face_profile_ciphertext CHECK (
        (status = 'PURGED' AND encrypted_embedding IS NULL)
        OR (status <> 'PURGED' AND encrypted_embedding IS NOT NULL)
    )
);
CREATE INDEX idx_face_profiles_status_retention ON face_profiles(status, retention_expires_at);

CREATE TABLE face_profile_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    face_profile_id UUID NOT NULL REFERENCES face_profiles(id),
    version_no INT NOT NULL,
    encrypted_embedding BYTEA,
    encryption_key_version SMALLINT NOT NULL,
    model_registry_id UUID REFERENCES model_registry(id),
    quality_score NUMERIC(5,4),
    replaced_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_face_profile_ver UNIQUE (face_profile_id, version_no)
);

-- ============================================================================
-- 3. VERIFICATION, ACTIVE LIVENESS & AI INFERENCE METADATA LOGS
-- ============================================================================

CREATE TABLE face_verification_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID REFERENCES exam_attempts(id),
    user_id UUID NOT NULL REFERENCES users(id),
    phase VARCHAR(24) NOT NULL,
    model_registry_id UUID REFERENCES model_registry(id),
    similarity_score NUMERIC(6,4),
    threshold_used NUMERIC(6,4),
    decision VARCHAR(24) NOT NULL,
    quality_json JSONB,
    latency_ms INT,
    trace_id VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_face_verify_phase CHECK (phase IN ('ENROLL', 'PRE_EXAM', 'CONTINUOUS', 'REVERIFY')),
    CONSTRAINT chk_face_verify_decision CHECK (decision IN ('VERIFIED', 'NOT_VERIFIED', 'RETRY_REQUIRED', 'MANUAL_REVIEW', 'SERVICE_UNAVAILABLE'))
);
CREATE INDEX idx_face_verify_attempt ON face_verification_logs(attempt_id, created_at DESC);
CREATE INDEX idx_face_verify_user ON face_verification_logs(user_id, created_at DESC);

CREATE TABLE liveness_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    verification_log_id UUID REFERENCES face_verification_logs(id),
    attempt_id UUID REFERENCES exam_attempts(id),
    user_id UUID NOT NULL REFERENCES users(id),
    challenge_nonce VARCHAR(128) NOT NULL UNIQUE,
    challenge_type VARCHAR(24) NOT NULL,
    challenge_expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    passed BOOLEAN,
    liveness_score NUMERIC(6,4),
    frame_count INT,
    latency_ms INT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_liveness_challenge_type CHECK (challenge_type IN ('BLINK', 'TURN_LEFT', 'TURN_RIGHT'))
);
CREATE INDEX idx_liveness_attempt ON liveness_logs(attempt_id, created_at DESC);
CREATE INDEX idx_liveness_user ON liveness_logs(user_id, created_at DESC);

-- Strictly metadata only: NEVER store raw frames, base64 strings, or face embeddings
CREATE TABLE ai_inference_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trace_id VARCHAR(64),
    task VARCHAR(32) NOT NULL,
    model_name VARCHAR(64),
    model_version VARCHAR(32),
    status VARCHAR(32) NOT NULL,
    http_status INT,
    latency_ms INT,
    error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_ai_inference_trace ON ai_inference_logs(trace_id);
CREATE INDEX idx_ai_inference_created ON ai_inference_logs(created_at DESC);
