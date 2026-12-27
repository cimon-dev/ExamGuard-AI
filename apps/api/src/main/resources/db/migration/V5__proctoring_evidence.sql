-- Phase 7 (Slice 5): Browser & Continuous AI Proctoring + Private Evidence Storage (4 tables)
-- 1-to-1 match with docs/04-database/erd-and-migrations.md and Master Spec v2 §10 (#52-#55).

-- ============================================================================
-- 1. EVIDENCE ASSETS (Private MinIO Metadata + Retention + SHA-256)
-- ============================================================================

CREATE TABLE evidence_assets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    asset_type VARCHAR(32) NOT NULL,
    storage_bucket VARCHAR(64) NOT NULL,
    object_key VARCHAR(255) NOT NULL UNIQUE,
    mime_type VARCHAR(64) NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256_hash VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    retention_expires_at TIMESTAMPTZ NOT NULL,
    purged_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_evidence_asset_type CHECK (asset_type IN ('PROCTOR_SNAPSHOT', 'VERIFICATION_FAILURE')),
    CONSTRAINT chk_evidence_status CHECK (status IN ('ACTIVE', 'PURGED'))
);
CREATE INDEX idx_evidence_status_retention ON evidence_assets(status, retention_expires_at);
CREATE INDEX idx_evidence_attempt ON evidence_assets(attempt_id, created_at DESC);

-- ============================================================================
-- 2. PROCTORING EVENTS (Browser, Continuous AI & System Raw Signals)
-- ============================================================================

CREATE TABLE proctoring_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    source VARCHAR(24) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    client_timestamp TIMESTAMPTZ,
    server_timestamp TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    duration_ms INT,
    sequence_no BIGINT,
    metadata_json JSONB,
    evidence_asset_id UUID REFERENCES evidence_assets(id),
    CONSTRAINT chk_proctoring_source CHECK (source IN ('BROWSER', 'AI_CONTINUOUS', 'SYSTEM')),
    CONSTRAINT chk_proctoring_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);
CREATE INDEX idx_proctoring_events_attempt_ts ON proctoring_events(attempt_id, server_timestamp DESC);
CREATE INDEX idx_proctoring_events_session_sev ON proctoring_events(session_id, severity);
CREATE UNIQUE INDEX uq_proctoring_events_attempt_seq
    ON proctoring_events(attempt_id, source, sequence_no)
    WHERE sequence_no IS NOT NULL;

-- ============================================================================
-- 3. PROCTORING ALERTS (Filtered Signals + Explainable Risk Contribution)
-- ============================================================================

CREATE TABLE proctoring_alerts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    session_id UUID NOT NULL REFERENCES exam_sessions(id),
    alert_type VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    signal_count INT NOT NULL DEFAULT 1,
    risk_contribution NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    explanation_json JSONB NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    evidence_asset_id UUID REFERENCES evidence_assets(id),
    CONSTRAINT chk_alert_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_alert_status CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'FALSE_POSITIVE', 'CONFIRMED_REVIEW'))
);
CREATE INDEX idx_proctoring_alerts_session_status ON proctoring_alerts(session_id, status, last_seen_at DESC);
CREATE INDEX idx_proctoring_alerts_attempt ON proctoring_alerts(attempt_id, status);

-- ============================================================================
-- 4. PROCTORING REVIEWS (Human-in-the-loop Decisions & Audit Notes)
-- ============================================================================

CREATE TABLE proctoring_reviews (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_id UUID REFERENCES proctoring_alerts(id),
    attempt_id UUID NOT NULL REFERENCES exam_attempts(id),
    reviewer_id UUID NOT NULL REFERENCES users(id),
    decision VARCHAR(24) NOT NULL,
    note VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_proctoring_review_decision CHECK (decision IN ('FALSE_POSITIVE', 'NORMAL', 'NEEDS_FOLLOWUP', 'ESCALATE_INCIDENT'))
);
CREATE INDEX idx_proctoring_reviews_alert ON proctoring_reviews(alert_id, created_at DESC);
CREATE INDEX idx_proctoring_reviews_attempt ON proctoring_reviews(attempt_id, created_at DESC);
