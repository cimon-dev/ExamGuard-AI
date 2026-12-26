-- Phase 3 (Slice 1): Identity (10) + Organization (7) + Audit & System Settings (2) = 19 tables
-- 1-to-1 match with docs/04-database/erd-and-migrations.md and Master Spec v2 §10.

-- ============================================================================
-- 1. IDENTITY (10 tables)
-- ============================================================================

CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username VARCHAR(64) NOT NULL UNIQUE,
    email VARCHAR(160) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    failed_login_count INT NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED'))
);

CREATE TABLE user_profiles (
    user_id UUID PRIMARY KEY REFERENCES users(id),
    full_name VARCHAR(160) NOT NULL,
    student_or_staff_code VARCHAR(64) UNIQUE,
    phone VARCHAR(32),
    avatar_object_key VARCHAR(255),
    locale VARCHAR(16) NOT NULL DEFAULT 'vi',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE roles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    is_system BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE permissions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(64) NOT NULL UNIQUE,
    module VARCHAR(48) NOT NULL,
    description VARCHAR(255)
);

CREATE TABLE role_permissions (
    role_id UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE user_roles (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id UUID NOT NULL REFERENCES roles(id) ON DELETE RESTRICT,
    assigned_by UUID REFERENCES users(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE user_permission_overrides (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    effect VARCHAR(16) NOT NULL,
    scope_type VARCHAR(32),
    scope_id UUID,
    reason VARCHAR(500) NOT NULL,
    granted_by UUID REFERENCES users(id),
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_override_effect CHECK (effect IN ('GRANT', 'DENY'))
);
CREATE INDEX idx_user_perm_overrides_user ON user_permission_overrides(user_id);

CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_family_id UUID NOT NULL,
    token_hash VARCHAR(128) NOT NULL UNIQUE,
    device_info VARCHAR(255),
    ip_address VARCHAR(64),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    replaced_by_token_id UUID REFERENCES refresh_tokens(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens(token_family_id);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);

CREATE TABLE login_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID REFERENCES users(id),
    username_attempted VARCHAR(160) NOT NULL,
    success BOOLEAN NOT NULL,
    failure_reason_code VARCHAR(64),
    ip_address VARCHAR(64),
    user_agent VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_login_events_user_created ON login_events(user_id, created_at DESC);

CREATE TABLE active_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_family_id UUID NOT NULL UNIQUE,
    device_fingerprint VARCHAR(255),
    ip_address VARCHAR(64),
    user_agent VARCHAR(500),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_active_sessions_user ON active_sessions(user_id);

-- ============================================================================
-- 2. ORGANIZATION / CLASS / SUBJECT (7 tables)
-- ============================================================================

CREATE TABLE organizations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_org_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE departments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations(id),
    code VARCHAR(32) NOT NULL,
    name VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_departments_org_code UNIQUE (organization_id, code),
    CONSTRAINT chk_dept_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE academic_terms (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations(id),
    code VARCHAR(32) NOT NULL,
    name VARCHAR(160) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_terms_org_code UNIQUE (organization_id, code),
    CONSTRAINT chk_terms_dates CHECK (end_date >= start_date),
    CONSTRAINT chk_terms_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE subjects (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    department_id UUID NOT NULL REFERENCES departments(id),
    code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    credits INT NOT NULL DEFAULT 3,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_subjects_credits CHECK (credits > 0),
    CONSTRAINT chk_subjects_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE classes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    department_id UUID NOT NULL REFERENCES departments(id),
    subject_id UUID NOT NULL REFERENCES subjects(id),
    academic_term_id UUID NOT NULL REFERENCES academic_terms(id),
    code VARCHAR(48) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_classes_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);
CREATE INDEX idx_classes_subject_term ON classes(subject_id, academic_term_id);

CREATE TABLE class_students (
    class_id UUID NOT NULL REFERENCES classes(id),
    student_id UUID NOT NULL REFERENCES users(id),
    enrolled_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    PRIMARY KEY (class_id, student_id),
    CONSTRAINT chk_class_students_status CHECK (status IN ('ACTIVE', 'REMOVED'))
);
CREATE INDEX idx_class_students_student ON class_students(student_id);

CREATE TABLE teacher_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    class_id UUID NOT NULL REFERENCES classes(id),
    teacher_id UUID NOT NULL REFERENCES users(id),
    role_in_class VARCHAR(32) NOT NULL DEFAULT 'LEAD_TEACHER',
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT uq_teacher_assignment UNIQUE (class_id, teacher_id),
    CONSTRAINT chk_teacher_assign_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
CREATE INDEX idx_teacher_assignments_teacher ON teacher_assignments(teacher_id);

-- ============================================================================
-- 3. AUDIT & SYSTEM SETTINGS (2 tables)
-- ============================================================================

CREATE TABLE audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id UUID REFERENCES users(id),
    actor_role VARCHAR(64),
    action_code VARCHAR(80) NOT NULL,
    entity_type VARCHAR(64) NOT NULL,
    entity_id VARCHAR(64),
    reason VARCHAR(500),
    before_json JSONB,
    after_json JSONB,
    ip_address VARCHAR(64),
    trace_id VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_audit_logs_entity ON audit_logs(entity_type, entity_id);
CREATE INDEX idx_audit_logs_actor_created ON audit_logs(actor_id, created_at DESC);
CREATE INDEX idx_audit_logs_created ON audit_logs(created_at DESC);
CREATE INDEX idx_audit_logs_trace ON audit_logs(trace_id);

CREATE TABLE system_settings (
    key VARCHAR(120) PRIMARY KEY,
    value_json JSONB NOT NULL,
    category VARCHAR(48) NOT NULL,
    description VARCHAR(255),
    updated_by UUID REFERENCES users(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================================
-- 4. SEED SYSTEM ROLES, PERMISSIONS & DEFAULT SETTINGS
-- ============================================================================

INSERT INTO roles (code, name, description, is_system) VALUES
    ('ADMIN', 'Quản trị viên', 'Quản lý tài khoản, phân quyền, tổ chức, cấu hình và nhật ký kiểm toán', TRUE),
    ('TEACHER', 'Giảng viên', 'Quản lý ngân hàng câu hỏi, đề thi, ca thi, điều hành và giám sát ca phụ trách', TRUE),
    ('PROCTOR', 'Giám thị', 'Giám sát ca thi được phân công, xem cảnh báo và xử lý sự cố theo quyền', TRUE),
    ('STUDENT', 'Thí sinh', 'Đăng ký khuôn mặt, xác thực danh tính, làm bài thi và xem kết quả', TRUE);

INSERT INTO permissions (code, module, description) VALUES
    ('USER_READ', 'USERS', 'Xem danh sách tài khoản'),
    ('USER_CREATE', 'USERS', 'Tạo tài khoản mới'),
    ('USER_UPDATE', 'USERS', 'Cập nhật thông tin tài khoản'),
    ('USER_DISABLE', 'USERS', 'Vô hiệu hóa hoặc kích hoạt lại tài khoản'),
    ('ROLE_READ', 'ROLES', 'Xem vai trò và ma trận quyền'),
    ('ROLE_UPDATE', 'ROLES', 'Cập nhật phân quyền và gán vai trò'),
    ('ORG_READ', 'ORGANIZATION', 'Xem danh mục tổ chức, khoa, học kỳ, môn, lớp'),
    ('ORG_MANAGE', 'ORGANIZATION', 'Quản lý tổ chức, khoa, học kỳ, môn, lớp và phân công'),
    ('QUESTION_READ', 'QUESTIONS', 'Xem ngân hàng câu hỏi'),
    ('QUESTION_CREATE', 'QUESTIONS', 'Tạo câu hỏi mới'),
    ('QUESTION_UPDATE', 'QUESTIONS', 'Cập nhật và lưu trữ câu hỏi'),
    ('EXAM_CREATE', 'EXAMS', 'Tạo và chỉnh sửa đề thi nháp'),
    ('EXAM_PUBLISH', 'EXAMS', 'Phát hành phiên bản đề thi'),
    ('EXAM_VERSION', 'EXAMS', 'Tạo và so sánh phiên bản đề thi'),
    ('SESSION_CREATE', 'SESSIONS', 'Tạo và cấu hình ca thi'),
    ('SESSION_START', 'SESSIONS', 'Mở và điều khiển trạng thái ca thi'),
    ('SESSION_CLOSE', 'SESSIONS', 'Đóng hoặc lưu trữ ca thi'),
    ('ATTEMPT_READ', 'ATTEMPTS', 'Xem trạng thái và chi tiết lượt thi'),
    ('ATTEMPT_EXTEND_TIME', 'ATTEMPTS', 'Gia hạn thời gian làm bài'),
    ('ATTEMPT_PAUSE', 'ATTEMPTS', 'Tạm dừng lượt thi'),
    ('ATTEMPT_RESUME', 'ATTEMPTS', 'Tiếp tục lượt thi'),
    ('ATTEMPT_RESET', 'ATTEMPTS', 'Đặt lại lượt thi (giữ nguyên lịch sử cũ)'),
    ('ATTEMPT_REOPEN', 'ATTEMPTS', 'Mở lại lượt thi đã nộp'),
    ('ATTEMPT_VOID', 'ATTEMPTS', 'Hủy hiệu lực lượt thi'),
    ('EXAM_REISSUE', 'EXAMS', 'Cấp phát lại phiên bản đề thi cho thí sinh'),
    ('EXAM_RESHUFFLE', 'EXAMS', 'Trộn lại thứ tự câu hỏi/đáp án giữ nguyên mapping'),
    ('PROCTORING_READ', 'PROCTORING', 'Xem nhật ký và cảnh báo giám sát'),
    ('PROCTORING_REVIEW', 'PROCTORING', 'Đánh dấu báo nhầm hoặc xác nhận cảnh báo giám sát'),
    ('INCIDENT_ASSIGN', 'INCIDENTS', 'Phân công xử lý sự cố phòng thi'),
    ('INCIDENT_RESOLVE', 'INCIDENTS', 'Thực thi khôi phục và đóng sự cố'),
    ('RESULT_READ', 'RESULTS', 'Xem kết quả và thống kê bài thi'),
    ('RESULT_EXPORT', 'RESULTS', 'Xuất báo cáo và bảng điểm'),
    ('RESULT_PUBLISH', 'RESULTS', 'Công bố kết quả cho thí sinh'),
    ('AUDIT_READ', 'AUDIT', 'Tra cứu nhật ký kiểm toán hệ thống'),
    ('SYSTEM_CONFIG', 'SYSTEM', 'Cấu hình thông số AI, bảo mật và chính sách lưu trữ'),
    ('BIOMETRIC_RAW_READ', 'BIOMETRIC', 'Quyền đặc biệt xem dữ liệu sinh trắc thô (mặc định tắt với Admin)');

-- ADMIN: all system permissions EXCEPT BIOMETRIC_RAW_READ (strictly per Master Spec v2 §4)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'ADMIN' AND p.code <> 'BIOMETRIC_RAW_READ';

-- TEACHER: Question, Exam, Session, Attempt Control, Proctoring (assigned sessions), Incidents, Results, Org read
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN (
    'ORG_READ',
    'QUESTION_READ', 'QUESTION_CREATE', 'QUESTION_UPDATE',
    'EXAM_CREATE', 'EXAM_PUBLISH', 'EXAM_VERSION', 'EXAM_REISSUE', 'EXAM_RESHUFFLE',
    'SESSION_CREATE', 'SESSION_START', 'SESSION_CLOSE',
    'ATTEMPT_READ', 'ATTEMPT_EXTEND_TIME', 'ATTEMPT_PAUSE', 'ATTEMPT_RESUME', 'ATTEMPT_RESET', 'ATTEMPT_REOPEN', 'ATTEMPT_VOID',
    'PROCTORING_READ', 'PROCTORING_REVIEW',
    'INCIDENT_ASSIGN', 'INCIDENT_RESOLVE',
    'RESULT_READ', 'RESULT_EXPORT', 'RESULT_PUBLISH'
)
WHERE r.code = 'TEACHER';

-- PROCTOR: Assigned session monitoring, review, incident triage (no reset/void/extend by default)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN (
    'ORG_READ',
    'ATTEMPT_READ',
    'PROCTORING_READ', 'PROCTORING_REVIEW',
    'INCIDENT_ASSIGN', 'INCIDENT_RESOLVE'
)
WHERE r.code = 'PROCTOR';

-- Default system settings
INSERT INTO system_settings (key, value_json, category, description) VALUES
    ('ai.similarity_threshold', '0.35'::jsonb, 'AI', 'Ngưỡng Cosine Similarity mặc định cho xác thực khuôn mặt'),
    ('ai.face_model_name', '"buffalo_s"'::jsonb, 'AI', 'Tên mô hình nhận diện khuôn mặt đang kích hoạt'),
    ('retention.evidence_days', '30'::jsonb, 'PRIVACY', 'Thời hạn lưu ảnh bằng chứng giám sát (ngày)'),
    ('retention.face_profile_days', '180'::jsonb, 'PRIVACY', 'Thời hạn lưu vector khuôn mặt sau kỳ học (ngày)'),
    ('auth.max_failed_logins', '5'::jsonb, 'SECURITY', 'Số lần đăng nhập sai tối đa trước khi khóa tạm'),
    ('auth.lockout_minutes', '15'::jsonb, 'SECURITY', 'Thời gian khóa tài khoản tạm thời (phút)');

