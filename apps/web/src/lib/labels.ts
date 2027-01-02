/**
 * Nhãn tiếng Việt cho các mã nghiệp vụ backend trả về. Mã lạ luôn rơi về "Khác" để người dùng không thấy mã thô.
 */
type LabelMap = Readonly<Record<string, string>>;

const UNKNOWN = 'Khác';

export function labelOf(map: LabelMap, code: string | null | undefined): string {
  if (!code) return '—';
  return map[code] ?? UNKNOWN;
}

export const ROLE_LABELS: LabelMap = {
  ADMIN: 'Quản trị viên',
  TEACHER: 'Giảng viên',
  PROCTOR: 'Giám thị',
  STUDENT: 'Thí sinh',
  SYSTEM: 'Hệ thống',
  SECURITY: 'Hệ thống',
  USER: 'Người dùng',
};

export function roleNames(codes: readonly string[]): string {
  return codes.length > 0 ? codes.map((code) => labelOf(ROLE_LABELS, code)).join(', ') : '—';
}

export const PERMISSION_MODULE_LABELS: LabelMap = {
  USERS: 'Tài khoản',
  ROLES: 'Phân quyền',
  ORGANIZATION: 'Khoa, môn, lớp',
  QUESTIONS: 'Ngân hàng câu hỏi',
  EXAMS: 'Đề thi',
  SESSIONS: 'Ca thi',
  ATTEMPTS: 'Lượt thi',
  PROCTORING: 'Giám sát',
  INCIDENTS: 'Sự cố',
  RESULTS: 'Kết quả',
  AUDIT: 'Nhật ký',
  SYSTEM: 'Hệ thống',
  BIOMETRIC: 'Dữ liệu khuôn mặt',
};

export const AUDIT_ACTION_LABELS: LabelMap = {
  USER_CREATE: 'Tạo tài khoản',
  USER_UPDATE: 'Sửa tài khoản',
  USER_IMPORT: 'Nhập tài khoản từ tệp',
  USER_ENABLE: 'Kích hoạt tài khoản',
  USER_DISABLE: 'Vô hiệu hóa tài khoản',
  USER_ROLES_UPDATE: 'Đổi vai trò tài khoản',
  USER_PERMISSION_OVERRIDE_ADD: 'Cấp quyền riêng',
  ROLE_PERMISSIONS_UPDATE: 'Sửa quyền của vai trò',
  AUTH_CHANGE_PASSWORD: 'Đổi mật khẩu',
  AUTH_RESET_PASSWORD: 'Đặt lại mật khẩu',
  AUTH_REFRESH_REUSE_DETECTED: 'Phát hiện phiên bị dùng lại',

  ORG_CREATE: 'Tạo đơn vị',
  DEPT_CREATE: 'Tạo khoa',
  DEPT_ARCHIVE: 'Lưu trữ khoa',
  TERM_CREATE: 'Tạo học kỳ',
  SUBJECT_CREATE: 'Tạo môn học',
  SUBJECT_ARCHIVE: 'Lưu trữ môn học',
  CLASS_CREATE: 'Tạo lớp',
  CLASS_ARCHIVE: 'Lưu trữ lớp',
  CLASS_STUDENTS_ENROLL: 'Thêm sinh viên vào lớp',
  CLASS_STUDENTS_IMPORT: 'Nhập sinh viên từ tệp',
  CLASS_STUDENT_REMOVE: 'Gỡ sinh viên khỏi lớp',
  CLASS_TEACHER_ASSIGN: 'Phân công giảng viên',
  CLASS_TEACHER_REMOVE: 'Gỡ giảng viên khỏi lớp',

  QUESTION_CREATE: 'Tạo câu hỏi',
  QUESTION_UPDATE_VERSION: 'Sửa câu hỏi',
  QUESTION_ARCHIVE: 'Lưu trữ câu hỏi',
  QUESTION_IMPORT: 'Nhập câu hỏi từ tệp',
  QUESTION_CATEGORY_CREATE: 'Tạo danh mục câu hỏi',
  QUESTION_ATTACHMENT_UPLOAD: 'Tải ảnh câu hỏi',

  EXAM_CREATE: 'Tạo đề thi',
  EXAM_UPDATE: 'Sửa đề thi',
  EXAM_CLONE: 'Sao chép đề thi',
  EXAM_PUBLISH: 'Phát hành đề thi',
  EXAM_NEW_VERSION: 'Tạo phiên bản đề mới',
  EXAM_ARCHIVE: 'Lưu trữ đề thi',
  EXAM_TEMPLATE_CREATE: 'Tạo mẫu đề',
  EXAM_POLICY_CREATE: 'Tạo chính sách thi',
  EXAM_POLICY_UPDATE: 'Sửa chính sách thi',
  EXAM_REISSUE: 'Cấp đề mới cho thí sinh',
  EXAM_RESHUFFLE: 'Trộn lại đề',

  SESSION_CREATE: 'Tạo ca thi',
  SESSION_POLICY_UPDATE: 'Sửa chính sách ca thi',
  SESSION_ASSIGN_STUDENTS: 'Thêm thí sinh vào ca',
  SESSION_REMOVE_STUDENT: 'Gỡ thí sinh khỏi ca',
  SESSION_ASSIGN_PROCTOR: 'Phân công giám thị',
  SESSION_GRANT_RETAKE: 'Cho thi lại',
  SESSION_STATUS_SCHEDULED: 'Lên lịch ca thi',
  SESSION_STATUS_READY: 'Mở check-in',
  SESSION_STATUS_LIVE: 'Mở ca thi',
  SESSION_STATUS_PAUSED: 'Tạm dừng ca thi',
  SESSION_STATUS_CLOSED: 'Đóng ca thi',
  SESSION_STATUS_CANCELLED: 'Hủy ca thi',
  SESSION_STATUS_ARCHIVED: 'Lưu trữ ca thi',
  STUDENT_ACCESS_LOCK: 'Khóa quyền vào thi',
  STUDENT_ACCESS_UNLOCK: 'Mở khóa quyền vào thi',

  ATTEMPT_START: 'Bắt đầu làm bài',
  ATTEMPT_SUBMIT: 'Nộp bài',
  ATTEMPT_FACE_VERIFIED: 'Xác thực khuôn mặt',
  ATTEMPT_CHECKIN_MANUAL_REVIEW: 'Chuyển giám thị duyệt',
  ATTEMPT_CHECKIN_MANUAL_APPROVE: 'Duyệt check-in',
  ATTEMPT_REQUEST_REVERIFY: 'Yêu cầu xác thực lại',
  ATTEMPT_REVERIFY_RESULT: 'Kết quả xác thực lại',
  ATTEMPT_EXTEND_TIME: 'Gia hạn giờ làm bài',
  ATTEMPT_PAUSE: 'Tạm dừng lượt thi',
  ATTEMPT_RESUME: 'Tiếp tục lượt thi',
  ATTEMPT_FORCE_SUBMIT: 'Thu bài',
  ATTEMPT_RESET: 'Đặt lại lượt thi',
  ATTEMPT_REOPEN: 'Mở lại bài thi',
  ATTEMPT_VOID: 'Hủy lượt thi',
  ATTEMPT_RESTORE_SNAPSHOT: 'Khôi phục bài làm',
  ATTEMPT_SEND_MESSAGE: 'Gửi hướng dẫn cho thí sinh',

  PROCTORING_ALERT_REVIEW: 'Xem xét cảnh báo',
  EVIDENCE_ACCESS_GRANTED: 'Xem ảnh bằng chứng',
  INCIDENT_OPEN: 'Tạo sự cố',
  INCIDENT_ASSIGN: 'Phân công xử lý sự cố',
  INCIDENT_ACKNOWLEDGED: 'Tiếp nhận sự cố',
  INCIDENT_IN_PROGRESS: 'Xử lý sự cố',
  INCIDENT_WAITING_STUDENT: 'Sự cố chờ thí sinh',
  INCIDENT_WAITING_TEACHER: 'Sự cố chờ giảng viên',
  INCIDENT_WAITING_SYSTEM: 'Sự cố chờ kỹ thuật',
  INCIDENT_RESOLVED: 'Khắc phục sự cố',
  INCIDENT_CLOSED: 'Đóng sự cố',
  INCIDENT_REOPENED: 'Mở lại sự cố',

  RESULT_PUBLISH: 'Công bố điểm',
  RESULT_RECALCULATE: 'Chấm lại câu hỏi',
  REPORT_EXPORTED: 'Xuất báo cáo',

  FACE_PROFILE_ENROLLED: 'Đăng ký khuôn mặt',
  FACE_PROFILE_UPDATED: 'Cập nhật khuôn mặt mẫu',
  FACE_PROFILE_SELF_PURGED: 'Tự xóa khuôn mặt mẫu',
  FACE_PROFILE_ADMIN_PURGED: 'Xóa khuôn mặt mẫu',
  FACE_PROFILE_RETENTION_PURGED: 'Xóa khuôn mặt mẫu hết hạn',
  EVIDENCE_RETENTION_PURGED: 'Xóa ảnh bằng chứng hết hạn',
  PRIVACY_RETENTION_TRIGGERED: 'Chạy dọn dữ liệu hết hạn',
  SYSTEM_SETTING_UPDATE: 'Sửa cấu hình hệ thống',
};

export const AUDIT_ENTITY_LABELS: LabelMap = {
  USER: 'Tài khoản',
  ROLE: 'Vai trò',
  TOKEN_FAMILY: 'Phiên đăng nhập',
  ORGANIZATION: 'Đơn vị',
  DEPARTMENT: 'Khoa',
  ACADEMIC_TERM: 'Học kỳ',
  SUBJECT: 'Môn học',
  CLASS: 'Lớp học',
  QUESTION: 'Câu hỏi',
  QUESTION_CATEGORY: 'Danh mục câu hỏi',
  EXAM: 'Đề thi',
  EXAM_TEMPLATE: 'Mẫu đề',
  EXAM_POLICY: 'Chính sách thi',
  EXAM_SESSION: 'Ca thi',
  EXAM_SESSION_STUDENT: 'Thí sinh trong ca',
  EXAM_ATTEMPT: 'Lượt thi',
  EXAM_INCIDENT: 'Sự cố',
  PROCTORING_ALERT: 'Cảnh báo giám sát',
  EVIDENCE_ASSET: 'Ảnh bằng chứng',
  FACE_PROFILE: 'Khuôn mặt mẫu',
  REPORT_EXPORT: 'Báo cáo',
  SYSTEM_SETTING: 'Cấu hình',
  SYSTEM_JOB: 'Tác vụ nền',
};

/** Sự kiện thô do trình duyệt hoặc AI ghi nhận trong giờ thi. */
export const PROCTORING_EVENT_LABELS: LabelMap = {
  TAB_HIDDEN: 'Rời tab thi',
  TAB_VISIBLE: 'Quay lại tab thi',
  TAB_RETURN: 'Quay lại tab thi',
  WINDOW_BLUR: 'Rời cửa sổ thi',
  WINDOW_FOCUS: 'Quay lại cửa sổ thi',
  FULLSCREEN_EXIT: 'Thoát toàn màn hình',
  COPY: 'Sao chép',
  CUT: 'Cắt nội dung',
  PASTE: 'Dán nội dung',
  CONTEXT_MENU: 'Mở menu chuột phải',
  RESTRICTED_SHORTCUT: 'Dùng phím tắt bị chặn',
  DEVTOOLS_HEURISTIC: 'Có dấu hiệu mở công cụ trình duyệt',
  PAGE_RELOAD: 'Tải lại trang',
  OFFLINE: 'Mất mạng',
  ONLINE: 'Có mạng trở lại',
  CAMERA_DISCONNECTED: 'Camera bị ngắt',
  CAMERA_TRACK_ENDED: 'Camera bị ngắt',
  CAMERA_CAPTURE_FAILED: 'Không chụp được từ camera',
  CAMERA_OBSTRUCTED: 'Camera bị che hoặc quá tối',
  FACE_OK: 'Khuôn mặt hợp lệ',
  NO_FACE: 'Không thấy khuôn mặt',
  MULTIPLE_FACES: 'Nhiều khuôn mặt',
  IDENTITY_MISMATCH_SIGNAL: 'Khuôn mặt chưa khớp',
  AI_CONTINUOUS_UNAVAILABLE: 'Kiểm tra khuôn mặt tạm gián đoạn',
};

export const PROCTORING_SOURCE_LABELS: LabelMap = {
  BROWSER: 'Trình duyệt',
  AI_CONTINUOUS: 'Camera',
  SYSTEM: 'Hệ thống',
};

/** Cảnh báo tổng hợp từ nhiều sự kiện thô. */
export const PROCTORING_ALERT_LABELS: LabelMap = {
  FOCUS_LOSS_REPEATED: 'Rời tab / Mất tiêu điểm lặp lại',
  FULLSCREEN_EXIT_REPEATED: 'Thoát chế độ toàn màn hình',
  CAMERA_DISCONNECTED: 'Camera bị ngắt kết nối',
  CAMERA_OBSTRUCTED: 'Camera bị che khuất / quá tối',
  NO_FACE_PERSISTENT: 'Không thấy khuôn mặt liên tiếp',
  MULTIPLE_FACES_PERSISTENT: 'Nhiều khuôn mặt trong khung hình',
  IDENTITY_MISMATCH: 'Khuôn mặt chưa khớp mẫu đăng ký',
  DEVTOOLS_HEURISTIC: 'Có dấu hiệu mở công cụ trình duyệt',
  CLIPBOARD_OR_SHORTCUT_REPEATED: 'Sao chép/dán hoặc phím tắt lặp lại',
};

export const ALERT_STATUS_LABELS: LabelMap = {
  OPEN: 'Chờ xem xét',
  ACKNOWLEDGED: 'Đã ghi nhận',
  FALSE_POSITIVE: 'Báo nhầm (đã loại)',
  CONFIRMED_REVIEW: 'Đã xác nhận xem xét',
};

export const INCIDENT_TYPE_LABELS: LabelMap = {
  NETWORK_DISCONNECT: 'Mất kết nối mạng',
  DUPLICATE_DEVICE_SESSION: 'Trùng thiết bị đăng nhập',
  ANSWER_SYNC_CONFLICT: 'Xung đột đồng bộ đáp án',
  AI_SERVICE_UNAVAILABLE: 'Gián đoạn dịch vụ AI',
  FACE_REPEATED_MISMATCH: 'Xác thực khuôn mặt không khớp',
  PROCTORING_ESCALATION: 'Chuyển từ cảnh báo giám sát',
  DEVICE_ISSUE: 'Sự cố thiết bị / camera',
  EXAM_ISSUE: 'Sự cố đề thi',
  OTHER: 'Sự cố khác',
};

/** Sự cố chuyển từ cảnh báo giám sát mang mã PROCTORING_ kèm loại cảnh báo. */
export function incidentTypeLabel(code: string): string {
  const own = INCIDENT_TYPE_LABELS[code];
  if (own) return own;
  if (code.startsWith('PROCTORING_')) return labelOf(PROCTORING_ALERT_LABELS, code.slice('PROCTORING_'.length));
  return UNKNOWN;
}

export const INCIDENT_STATUS_LABELS: LabelMap = {
  OPEN: 'Mới mở',
  ACKNOWLEDGED: 'Đã tiếp nhận',
  IN_PROGRESS: 'Đang xử lý',
  WAITING_STUDENT: 'Chờ thí sinh',
  WAITING_TEACHER: 'Chờ giảng viên',
  WAITING_SYSTEM: 'Chờ kỹ thuật',
  RESOLVED: 'Đã khắc phục',
  CLOSED: 'Đã đóng',
  REOPENED: 'Mở lại',
};

/** Can thiệp vào lượt thi và thao tác khôi phục dùng chung một bộ nhãn. */
export const INTERVENTION_LABELS: LabelMap = {
  PAUSE: 'Tạm dừng',
  RESUME: 'Tiếp tục',
  FORCE_SUBMIT: 'Thu bài',
  RESET: 'Đặt lại lượt thi',
  VOID: 'Hủy lượt thi',
  REOPEN: 'Mở lại bài thi',
  REISSUE_EXAM: 'Cấp đề mới',
  RESHUFFLE: 'Trộn lại đề',
  FORCE_REVERIFY: 'Yêu cầu xác thực lại',
  REVERIFY: 'Xác thực lại',
  CONFIRM_IDENTITY: 'Xác nhận danh tính trực tiếp',
  LOCK: 'Khóa quyền vào thi',
  UNLOCK: 'Mở khóa quyền vào thi',
  MESSAGE: 'Gửi hướng dẫn',
  EXTEND_TIME: 'Gia hạn giờ',
  EXTEND: 'Gia hạn giờ',
  RESTORE_SNAPSHOT: 'Khôi phục bài làm',
  RECONNECT: 'Kết nối lại',
  REISSUE_AUTH: 'Cấp lại phiên đăng nhập',
};

/** Mốc trong dòng thời gian sự cố; mã có tiền tố được ghép từ nhãn trạng thái và nhãn khôi phục. */
export function incidentEventLabel(code: string): string {
  if (code === 'INCIDENT_OPENED') return 'Tạo sự cố';
  if (code === 'INCIDENT_ASSIGNED') return 'Phân công xử lý';
  if (code === 'NOTE') return 'Ghi chú';
  if (code.startsWith('STATUS_')) return labelOf(INCIDENT_STATUS_LABELS, code.slice('STATUS_'.length));
  if (code.startsWith('RECOVERY_')) return labelOf(INTERVENTION_LABELS, code.slice('RECOVERY_'.length));
  return UNKNOWN;
}

export const SNAPSHOT_LABELS: LabelMap = {
  CHECKPOINT: 'Bản lưu định kỳ',
  PRE_RESET: 'Trước khi đặt lại',
  SUBMIT: 'Khi nộp bài',
  AUTO_SUBMIT: 'Khi hết giờ',
  FORCE_SUBMIT: 'Khi thu bài',
};

export const EXTENSION_SCOPE_LABELS: LabelMap = {
  INDIVIDUAL: 'một thí sinh',
  GROUP: 'nhóm thí sinh',
  SESSION: 'cả ca thi',
};

export const DIFFICULTY_LABELS: LabelMap = {
  EASY: 'Dễ',
  MEDIUM: 'Trung bình',
  HARD: 'Khó',
};

export const REPORT_TYPE_LABELS: LabelMap = {
  EXAM_RESULTS: 'Kết quả thi',
  PROCTORING_SUMMARY: 'Tổng hợp giám sát',
  RECOVERY_REPORT: 'Sự cố và khôi phục',
  AUDIT_EXPORT: 'Nhật ký hệ thống',
};

export const EXPORT_STATUS_LABELS: LabelMap = {
  PENDING: 'Đang tạo',
  READY: 'Sẵn sàng',
  FAILED: 'Thất bại',
};

export const JOB_LABELS: LabelMap = {
  EVIDENCE_RETENTION_PURGE: 'Xóa ảnh bằng chứng hết hạn',
  FACE_PROFILE_RETENTION_PURGE: 'Xóa khuôn mặt mẫu hết hạn',
};

export const JOB_STATUS_LABELS: LabelMap = {
  RUNNING: 'Đang chạy',
  SUCCESS: 'Hoàn tất',
  FAILED: 'Thất bại',
};

export interface SettingMeta {
  label: string;
  unit?: string;
}

export const SETTING_META: Readonly<Record<string, SettingMeta>> = {
  'ai.face_model_name': { label: 'Mô hình nhận diện khuôn mặt' },
  'ai.similarity_threshold': { label: 'Ngưỡng khớp khuôn mặt' },
  'retention.evidence_days': { label: 'Lưu ảnh bằng chứng', unit: 'ngày' },
  'retention.face_profile_days': { label: 'Lưu khuôn mặt mẫu', unit: 'ngày' },
  'auth.max_failed_logins': { label: 'Số lần đăng nhập sai tối đa', unit: 'lần' },
  'auth.lockout_minutes': { label: 'Thời gian tạm khóa tài khoản', unit: 'phút' },
};

export const SETTING_CATEGORY_LABELS: LabelMap = {
  AI: 'Nhận diện khuôn mặt',
  PRIVACY: 'Lưu trữ dữ liệu',
  SECURITY: 'Đăng nhập',
};

const BROWSERS: ReadonlyArray<readonly [RegExp, string]> = [
  [/Edg(?:A|iOS)?\//, 'Edge'],
  [/OPR\//, 'Opera'],
  [/(?:Firefox|FxiOS)\//, 'Firefox'],
  [/(?:Chrome|CriOS)\//, 'Chrome'],
  [/Safari\//, 'Safari'],
];

const PLATFORMS: ReadonlyArray<readonly [RegExp, string]> = [
  [/Android/, 'Android'],
  [/iPhone|iPad/, 'iOS'],
  [/Windows/, 'Windows'],
  [/Mac OS X|Macintosh/, 'macOS'],
  [/Linux/, 'Linux'],
];

/** Rút gọn chuỗi nhận dạng trình duyệt thành "Chrome trên Windows". */
export function deviceName(userAgent: string | null | undefined): string {
  if (!userAgent) return 'Thiết bị không rõ';
  const browser = BROWSERS.find(([pattern]) => pattern.test(userAgent))?.[1];
  const platform = PLATFORMS.find(([pattern]) => pattern.test(userAgent))?.[1];
  if (browser && platform) return `${browser} trên ${platform}`;
  return browser ?? platform ?? 'Thiết bị không rõ';
}
