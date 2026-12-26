# ExamGuard AI --- Master Specification v2.0

## Mục đích

Tài liệu nguồn chuẩn để phân tích, thiết kế, triển khai, kiểm thử và
đánh giá hệ thống thi trực tuyến ExamGuard AI. Tài liệu tổng hợp đề
cương gốc và các phần mở rộng đã thảo luận. Các mở rộng cần được giảng
viên hướng dẫn xác nhận trước khi coi là phạm vi khóa luận chính thức.

## 1. Quyết định công nghệ

  ------------------------------------------------------------------------------
  Lớp                     Công nghệ chốt          Vai trò
  ----------------------- ----------------------- ------------------------------
  Frontend                ReactJS + TypeScript +  Ứng dụng Admin, Teacher,
                          Vite                    Proctor, Student

  UI                      Tailwind CSS + CSS      Design system thống nhất, tùy
                          variables + shadcn      biến radius 0
                          primitives              

  Routing                 React Router            Route theo vai trò/module

  Server state            TanStack Query          Fetch/cache/mutation

  Client state            Zustand có giới hạn     State UI dùng chung

  Forms                   React Hook Form + Zod   Form và validation

  Tables                  TanStack Table          Bảng dữ liệu

  Backend                 Java 21 LTS + Spring    Nghiệp vụ, auth, exam,
                          Boot 3.x                attempt, scoring, audit

  Persistence             Spring Data JPA +       ORM và database
                          PostgreSQL              

  Migration               Flyway                  Version schema

  Security                Spring Security + JWT   Authentication/authorization

  API docs                Springdoc OpenAPI       API contract

  Realtime                WebSocket               Alerts, timer, student status,
                                                  control events

  AI                      Python + FastAPI        Face/CV inference

  CV                      OpenCV                  Xử lý ảnh

  Face models             PoC so sánh             Embedding, verification
                          ArcFace/InsightFace với 
                          FaceNet/DeepFace        

  Deployment              Docker + Docker Compose Dev/test/demo

  Tests                   JUnit, Mockito,         Unit/integration/E2E/AI
                          Testcontainers, Vitest, 
                          Playwright, pytest      
  ------------------------------------------------------------------------------

**Kiến trúc:** modular monolith Spring Boot + một Python AI service +
một React frontend + PostgreSQL. Không tách microservice cho từng
module. Không đổi stack khỏi đề cương gốc nếu chưa có quyết định được
duyệt. AI service không truy cập trực tiếp database nghiệp vụ; backend
là nơi quyết định trạng thái attempt.

## 2. Nền tảng đề cương và phạm vi

Đề cương gốc xác định thi trắc nghiệm trên máy tính cá nhân có webcam,
ưu tiên Chrome/Edge; quản lý tài khoản/phân quyền; ngân hàng câu hỏi;
tạo đề và trộn câu hỏi/đáp án; ca thi; làm bài có server timer và
autosave; chấm tự động; face enrollment có consent; xác thực trước thi;
liveness cơ bản; browser event logging; màn hình nhật ký cho giám thị.
Mở rộng gốc gồm kiểm tra khuôn mặt định kỳ, no-face/multiple-faces,
WebSocket alerts, auto-lock/auto-submit, thống kê nâng cao. Ngoài phạm
vi cam kết: chống thiết bị thứ hai/VM/remote control tuyệt đối, phát
hiện deepfake toàn diện, mobile app, triển khai quy mô lớn, huấn luyện
lại face model.

### Phân tầng

-   **P0 Core MVP:** auth/RBAC, user, question bank, exam/version,
    session, exam workspace, server timer, autosave, submit, scoring,
    pre-exam face verification, liveness cơ bản, browser event logs,
    proctor log view, audit.
-   **P1 Extended Core:** continuous face checks,
    no-face/multiple-face/identity mismatch, realtime alerts, Teacher
    Control Center, extend/pause/resume, re-login/recovery, incident
    workflow, reset/void/reopen, exam reissue có versioning.
-   **P2 Advanced:** import/export, templates, retake/makeup, analytics,
    risk score có giải thích, notification, evidence retention theo
    policy, báo cáo recovery.
-   **P3 Research/Future:** PAD nâng cao, deepfake research, head
    pose/gaze, heuristic VM/remote control, mobile, scale-out.

Mỗi tính năng mới phải có mã, mục tiêu, actor, use case, ngoại lệ, dữ
liệu, API, quyền, rủi ro, test case, priority và tác động khóa luận.
"Làm được bằng code" không đồng nghĩa phải đưa vào MVP.

## 3. Mục tiêu và nguyên tắc

ExamGuard AI tự động hóa tổ chức thi, xác thực danh tính, ghi nhận tín
hiệu bất thường và hỗ trợ giáo viên điều hành/khôi phục. Chỉ tiêu đề
cương là mục tiêu cần kiểm chứng, không phải kết quả đã đạt: TAR mục
tiêu ≥95%, FAR ≤1%, latency xác thực ≤2 giây trong điều kiện thử nghiệm
xác định; kiểm tra ảnh in/ảnh màn hình; browser events trên Chrome/Edge;
load test số thí sinh thống nhất GVHD (đề cương nêu ví dụ 50); đo FAR,
FRR, TAR@FAR, EER, latency.

Nguyên tắc bất biến: 1. Server-authoritative timer, attempt state, score
và đáp án cuối. 2. Chỉ báo Saved khi server xác nhận; Pending sync phải
khác Saved. 3. Không xóa vật lý lịch sử attempt/answer/intervention. 4.
Sensitive actions cần permission, reason, confirmation và audit. 5. AI
tạo tín hiệu, không tự kết luận gian lận từ một event. 6. Least
privilege và scope check. 7. Privacy by design, data minimization,
retention. 8. Mất mạng không đồng nghĩa mất attempt. 9. Exam và answer
key có version. 10. Mọi can thiệp phải có actor, timestamp, reason,
before/after.

## 4. Vai trò và phân quyền

### Administrator

Quản lý tài khoản, role/permission, cấu hình, tổ chức, health, audit,
retention. Không mặc định có quyền xem biometric raw data.

### Teacher

Quản lý question bank/exam/session trong phạm vi được giao; phân công
thí sinh/giám thị; xem kết quả; điều hành ca thi; gia hạn, pause/resume,
recovery, reset/reissue theo permission.

### Proctor

Theo dõi ca được phân công; xem student status, alerts,
timeline/evidence được phép; ghi chú, review, yêu cầu re-verification;
chỉ reset/extend nếu được cấp quyền riêng.

### Student

Đăng nhập, consent/enroll face, kiểm tra thiết bị, xác thực, làm bài,
xem trạng thái autosave, gửi yêu cầu hỗ trợ, xem kết quả khi được công
bố.

Permission code đề xuất: `USER_READ/CREATE/UPDATE/DISABLE`,
`QUESTION_READ/CREATE/UPDATE`, `EXAM_CREATE/PUBLISH/VERSION`,
`SESSION_CREATE/START/CLOSE`,
`ATTEMPT_READ/EXTEND_TIME/PAUSE/RESUME/RESET/REOPEN/VOID`,
`EXAM_REISSUE/RESHUFFLE`, `PROCTORING_READ/REVIEW`,
`INCIDENT_ASSIGN/RESOLVE`, `RESULT_READ/EXPORT/PUBLISH`, `AUDIT_READ`,
`SYSTEM_CONFIG`. Backend bắt buộc kiểm tra quyền và data scope; ẩn nút
frontend không phải bảo mật.

## 5. Danh mục phân hệ và chức năng

### A. Authentication & Account

-   Login/logout, refresh token rotation, change password, forgot/reset
    password nếu SMTP có cấu hình.
-   Admin CRUD/disable user, role assignment, import CSV/XLSX.
-   Login history, active sessions, lockout/rate limit.
-   2FA/TOTP là P2 nếu thời gian và yêu cầu phù hợp.
-   Phân biệt auth session hết hạn với exam attempt còn hiệu lực.

### B. Organization / Class / Subject

-   Tổ chức, lớp, môn, học kỳ, năm học, phân công giáo viên, danh sách
    sinh viên.
-   Import/export danh sách.
-   Không xóa cứng dữ liệu đã liên kết kỳ thi; archive/inactive.

### C. Question Bank

-   Single choice P0; multiple choice/true-false/image question P1 nếu
    cần.
-   Nội dung, loại, môn/chủ đề/chương, độ khó, options, correct answer,
    explanation, points, status, owner, version.
-   CRUD, search/filter/pagination, clone, preview, import/export,
    archive, version history.
-   Correct answer không được trả về Student API trước thời điểm được
    phép.
-   Đề đã publish phải snapshot nội dung/options/answer key.

### D. Exam Builder & Versioning

-   Tạo đề thủ công hoặc sinh theo blueprint/chủ đề/độ khó.
-   Chọn số câu, điểm, thời lượng, shuffle question/option, nhiều mã đề.
-   Preview, draft, publish, clone, version compare, archive.
-   Policy: back navigation, review, AI verification, browser
    monitoring, resume, auto-submit, result release.
-   Exam đã publish không sửa tại chỗ; tạo version mới. Session khóa vào
    một version cụ thể.

### E. Exam Session

-   Tạo ca, chọn exam version, lịch mở/đóng, duration, grace period,
    check-in window.
-   Gán thí sinh, teacher, proctor; giới hạn attempt; cấu hình
    AI/browser/recovery policy.
-   Draft/Scheduled/Ready/Live/Paused/Closed/Cancelled/Archived.
-   Không cho người ngoài danh sách vào nếu chưa được cấp quyền; thay
    đổi policy đang chạy phải version và audit.

### F. Student Exam Workspace

Trước thi: hiển thị quy chế/consent, kiểm tra
browser/camera/network/fullscreen, face verification và liveness. Trong
thi: timer server, question navigation, answer selection, mark for
review, autosave, network/camera/proctoring status, warnings, submit
confirmation. Sau thi: receipt, trạng thái nộp, kết quả khi được phép.
Autosave: debounce + periodic checkpoint, idempotency key, answer
version, pending queue, conflict handling. Không báo lưu thành công khi
chưa server-confirmed. Submit idempotent; double-click không tạo
duplicate attempt/submit.

### G. Scoring & Results

-   Auto scoring, total, rounding policy, per-question score, result
    publication, export.
-   Question-error handling: exclude question, accept multiple answers,
    award points, recalculate; tạo result revision và audit
    before/after.
-   Result luôn liên kết exam version và attempt có hiệu lực.

### H. Face Enrollment & Verification

-   Consent, webcam capture, quality check, face detection/alignment,
    embedding, protected storage, model/version metadata.
-   Pre-exam verification: capture → quality → liveness → embedding →
    similarity → threshold → decision.
-   Result: VERIFIED / NOT_VERIFIED / RETRY_REQUIRED / MANUAL_REVIEW /
    SERVICE_UNAVAILABLE.
-   Frontend không tự quyết định verified; embedding không trả cho
    client/log.
-   Không lưu ảnh/video thô vô thời hạn.

### I. Continuous AI Proctoring

-   Face present/no-face, face count, identity consistency, tracking,
    camera state, quality, head pose/gaze (nếu đủ năng lực), liveness
    re-check.
-   Client-side lightweight detection; backend điều phối; AI service xử
    lý frame định kỳ/trigger; backend tổng hợp signal; dashboard nhận
    event qua WebSocket.
-   Tần suất PoC để benchmark: client detect mỗi 1--2 giây; server
    verification mỗi 30--60 giây hoặc theo event; liveness
    random/trigger. Đây là thông số thử nghiệm, không phải tối ưu đã
    chứng minh.
-   Mismatch: kiểm tra quality, lấy mẫu thêm, retry, tạo alert khi lặp,
    yêu cầu reverify/review; không auto-punish.
-   Severity INFO/LOW/MEDIUM/HIGH/CRITICAL theo policy đã đánh giá.

### J. Browser Proctoring

Ghi Page Visibility, blur/focus, fullscreen exit, copy/cut/paste,
contextmenu, reload/navigation, camera track ended, offline/online,
repeated focus loss, keyboard shortcut heuristic, DevTools heuristic.
Ghi event type, attempt/session, client/server timestamp, duration,
browser metadata tối thiểu, sequence, policy severity, evidence ref.
Giới hạn: browser không kiểm soát OS, không phát hiện chắc chắn thiết bị
thứ hai, DevTools heuristic không tuyệt đối, không ngăn thiết bị ngoài
chụp màn hình, fullscreen không phải kiosk mode. Gọi là tín hiệu bất
thường, không phải bằng chứng kết luận.

### K. Teacher Exam Control Center

Dashboard gồm số thí sinh, chưa bắt đầu, đang xác thực, đang thi, gián
đoạn, reconnecting, cảnh báo, incident mở, đã nộp, auto-submit, cần
review. Bảng thí sinh có status, time remaining, connection, camera, AI
status, alerts, incident, last update, permitted actions. Detail tabs:
Overview, Answers, Timeline, Proctoring, Incidents, Interventions,
Snapshots.

**Time Management:** gia hạn cá nhân/nhóm/toàn ca, deadline mới,
pause/resume, bù thời gian, force submit. Lưu deadline cũ/mới, minutes,
actor, timestamp, reason, scope, approval nếu cần. Server tính giờ.

**Session Recovery:** xử lý đóng browser, crash, restart, mất mạng,
token expiry, camera disconnect, refresh. Re-login kiểm tra attempt
active, device policy, reverify nếu cần, khôi phục answers
server-confirmed và timer server; không tạo attempt mới/không reset
timer.

**Attempt Management:** xem history/snapshot; reset all/partial theo
policy; restore snapshot; new attempt; void/reopen/retake/review. Reset
không delete: attempt cũ VOIDED, giữ history; attempt mới liên kết
`previous_attempt_id`.

**Exam Configuration Control:** reshuffle giữ mapping theo
question/option ID; reissue từ cùng bank tạo version; replace bằng đề
khác thường void attempt cũ và tạo attempt mới. Không âm thầm thay nội
dung đang làm.

**Exam Control:** pause/resume, lock/unlock, submit on behalf, reopen,
retake, close, remove/restore access, send instruction, force
re-auth/camera check.

**Proctoring Controls:** yêu cầu face/liveness check, xem events, mark
false positive, ghi kết luận, override theo quyền và reason.

### L. Incident & Recovery

Incident types: network loss, browser crash, session expired, camera
disconnect, no/multiple face, mismatch, liveness fail, AI unavailable,
answer save fail, timer issue, exam content error, duplicate device
session, unexpected submit, manual intervention. Record:
id/type/severity/attempt/session/student, timestamps, description,
evidence refs, assignee, status, resolution, closer. Lifecycle: OPEN →
ACKNOWLEDGED → IN_PROGRESS → WAITING\_\* → RESOLVED → CLOSED; có
REOPENED. Recovery actions: reconnect, reissue auth session, resume,
extend, reverify, restore snapshot, reset, reissue exam, void, force
submit. Mọi action liên kết incident và audit.

### M. Notifications

In-app: assigned exam, reminder, time extension, reverify, incident,
result. Email nếu SMTP cấu hình. Không hardcode credentials.

### N. Analytics & Reports

Exam: registered/participated/submitted/auto-submitted, completion,
mean/median/distribution, pass/fail, duration, question stats.
Proctoring: events by type, alerts by severity, no/multiple face,
mismatch, liveness retries, tab/fullscreen/camera/network. Recovery:
incident counts/type, recovery success, mean resolution time,
resume/void/reset counts. Phân biệt raw events, alerts và reviewed
incidents.

### O. Audit & System Administration

Audit logs, user activity, permissions, model/threshold config,
retention policy, service health (API/AI/DB/WebSocket/jobs),
version/build info.

## 6. Luồng nghiệp vụ

### Full lifecycle

Admin accounts → Teacher question bank → exam draft/publish → create
session → assign students/proctors → Student check-in → device test →
consent/enrollment → face+liveness → create attempt → answer/autosave →
browser/AI events → proctor review → incident/recovery if needed →
submit/auto-submit → scoring → teacher review → publish result →
audit/report.

### Network loss

Client báo mất mạng và trạng thái answer chưa xác nhận; không submit;
pending operations giữ tạm có giới hạn; backend ghi interruption khi
policy yêu cầu; reconnect gọi recovery; backend xác định
attempt/deadline; trả answer version; đồng bộ pending theo
sequence/idempotency; conflict tạo incident. Không cam kết khôi phục dữ
liệu chưa từng server-confirmed nếu thiết bị mất hoàn toàn.

### Token expired

Auth refresh/re-login; backend kiểm tra attempt còn active; kiểm tra
device policy; reverify nếu policy yêu cầu; trả timer từ server; tiếp
tục đúng attempt.

### Extend time

Teacher chọn attempt, nhập phút/deadline và reason; backend
permission-check + transaction; lưu old/new deadline; WebSocket event;
client đồng bộ timer.

### Reset attempt

Confirmation + reason; old attempt VOIDED; preserve answers/snapshots;
create new attempt linked to old; issue exam version/time; notify
student; audit.

### Exam replacement

Reshuffle giữ ID mapping; sửa câu lỗi tạo revision/result policy; đề
khác hoàn toàn tạo attempt mới hoặc void attempt cũ; không sửa ngầm.

## 7. State machine và timer

Attempt states: NOT_STARTED, AUTHENTICATING, READY, IN_PROGRESS,
INTERRUPTED, RECONNECTING, REQUIRES_REVIEW, PAUSED, SUBMITTED,
AUTO_SUBMITTED, RESET, VOIDED, EXPIRED. Backend enforce transition;
client chỉ gọi command, không gửi state tùy ý. Timer: started_at,
deadline_at, paused_at, accumulated_pause; server authoritative; client
refresh/reconnect lấy state mới; auto-submit job idempotent. Answers:
key theo attempt_id + question_id; option_id không phải display index;
answer history versioned/append-only; submit snapshot; post-submit
immutable trừ khi reopen có quyền.

## 8. AI model và output

PoC so sánh ít nhất hai mô hình (ví dụ ArcFace/InsightFace và
FaceNet/DeepFace), không huấn luyện lại theo đề cương. Chọn threshold từ
FAR/FRR curve. Kiểm tra license của code, pretrained model và weights;
đề cương cảnh báo một số InsightFace weights chỉ dùng phi thương mại.
Không mặc định license package bao trùm weights. Pipeline: frame capture
→ quality → detection → alignment → embedding → similarity → threshold →
liveness → policy decision → persist metadata → event. AI response nên
có requestId, task, status, decision, confidence, threshold,
model/version, quality, latency, timestamp. AI service không cập nhật
attempt trực tiếp. Liveness MVP: random blink/head-turn challenge,
landmarks/motion, đo khả năng chặn ảnh in/ảnh màn hình. Nâng cao:
passive liveness, texture/motion cues, temporal analysis, PAD. Không
tuyên bố chống replay/deepfake tuyệt đối. AI failure: timeout, model not
loaded, OOM, invalid frame, no/multiple face, overload. Có timeout/retry
limit/health/readiness/correlation ID; service unavailable không đồng
nghĩa gian lận.

## 9. Threat matrix

  --------------------------------------------------------------------------
  Scenario           Detection         Scope             Limitation
  ------------------ ----------------- ----------------- -------------------
  Impersonation      Face verify       P0/P1             quality/threshold
                                                         dependent

  Printed photo      Liveness          P0                spoof nâng cao có
                                                         thể vượt

  Screen replay      Liveness temporal P0                không bảo đảm chống
                                                         mọi replay

  Tab/window         Visibility/blur   P0                không thấy thiết bị
                                                         khác

  Fullscreen exit    Fullscreen API    P0                không phải kiosk

  Copy/paste/right   Browser events    P0                bypass possible
  click                                                  

  DevTools           Heuristic         P0 phụ trợ        false
                                                         positive/negative

  No/multiple face   Periodic          P1                camera framing
                     detection                           

  Identity switch    Periodic          P1                cần nhiều mẫu
                     verification                        

  Second             Không cam kết     P3                ngoài khả năng web
  device/VM/remote                                       

  Deepfake           PAD research      P3                không bảo đảm
  --------------------------------------------------------------------------

Risk score chỉ hỗ trợ ưu tiên review, phải giải thích signal, có thể
mark false positive, hiệu chỉnh bằng thực nghiệm; không tự động kết
luận/hủy bài.

## 10. Database baseline

### Identity

`users`, `user_profiles`, `roles`, `permissions`, `role_permissions`,
`user_roles`, `user_permission_overrides` (nếu cần), `refresh_tokens`,
`login_events`, `active_sessions`.

### Organization

`organizations`, `departments`, `classes`, `subjects`, `academic_terms`,
`class_students`, `teacher_assignments`.

### Question/exam

`question_categories`, `questions`, `question_versions`,
`question_options`, `question_option_versions`, `question_tags`,
`question_attachments`, `exams`, `exam_versions`,
`exam_version_questions`, `exam_question_options`, `exam_templates`,
`exam_policies`.

### Session/attempt

`exam_sessions`, `exam_session_students`, `exam_session_proctors`,
`exam_session_policy_versions`, `exam_attempts`, `attempt_questions`,
`student_answers`, `answer_history`, `attempt_snapshots`,
`attempt_extensions`, `attempt_interventions`,
`attempt_device_sessions`.

### AI/proctoring

`face_profiles`, `face_profile_versions`, `face_verification_logs`,
`liveness_logs`, `ai_inference_logs`, `proctoring_events`,
`proctoring_alerts`, `proctoring_reviews`, `evidence_assets`.

### Incident/report/system

`exam_incidents`, `incident_events`, `incident_assignments`,
`incident_actions`, `recovery_actions`, `exam_results`,
`exam_result_details`, `result_revisions`, `report_exports`,
`notifications`, `audit_logs`, `system_settings`, `model_registry`,
`background_job_logs`.

Quy tắc: FK/unique/index theo access patterns; transaction cho nghiệp
vụ; idempotency; optimistic locking khi cần; không hard delete lịch sử;
biometric không nằm trong logs/JSON; evidence file storage riêng, DB lưu
metadata; migrations Flyway.

## 11. API và realtime

Prefix `/api/v1`, JSON, UTC ISO-8601, pagination thống nhất, error code,
traceId, validation backend, idempotency key. Nhóm endpoints: - Auth:
`/auth/login`, `/refresh`, `/logout`, `/me`. - Users/Roles: `/users`,
`/roles`, `/permissions`. - Questions: `/questions`,
`/questions/{id}/versions`, `/questions/import`. - Exams: `/exams`,
`/exams/{id}/versions`, `/publish`, `/preview`. - Sessions:
`/exam-sessions`, `/{id}/dashboard`, `/publish`, `/close`. - Student:
`/check-in`, `/attempts/{id}/start`, `/answers/{questionId}`, `/submit`,
`/heartbeat`, `/reconnect`. - Teacher: `/extend-time`, `/pause`,
`/resume`, `/reset`, `/void`, `/reopen`, `/reissue-exam`,
`/force-submit`, `/request-reverification`. - Proctoring:
`/proctoring/events`, `/verification`, `/alerts`, `/review`. -
Incidents: `/incidents`, `/{id}/assign`, `/actions`, `/resolve`,
`/close`. - Results: `/results`, `/publish`, `/recalculate`, `/reports`.
WebSocket topics: session overview/student-status/alerts; attempt
timer/control/recovery; incident updates. WebSocket là notification
channel; DB + REST là source of truth. Backend ↔ AI: internal HTTP,
service auth, timeout, payload size limit, no image/base64 logs,
correlation ID; AI service không truy cập DB nghiệp vụ.

## 12. Cấu trúc thư mục monorepo

``` text
examguard-ai/
├── apps/
│   ├── web/
│   │   └── src/
│   │       ├── app/{router,providers,layouts,config}/
│   │       ├── components/{ui,data-display,feedback,form}/
│   │       ├── features/
│   │       │   ├── auth/ users/ roles/ organization/ classes/ subjects/
│   │       │   ├── question-bank/ exams/ exam-sessions/ exam-workspace/
│   │       │   ├── face-enrollment/ proctoring/ teacher-control/ incidents/
│   │       │   └── results/ reports/ system-settings/
│   │       ├── hooks/ lib/ services/ stores/ styles/ types/ utils/
│   │       └── main.tsx
│   ├── api/
│   │   └── src/main/java/com/examguard/
│   │       ├── common/ config/ security/
│   │       └── modules/{auth,users,roles,permissions,organization,classes,subjects,
│   │           questions,exams,exam_sessions,attempts,answers,scoring,results,
│   │           face_profiles,face_verification,liveness,proctoring,incidents,
│   │           recovery,teacher_control,notifications,reports,audit,system_settings}/
│   │       └── resources/{application.yml,db/migration/}
│   └── ai-service/
│       └── app/{api/routes,core,schemas,models,services,utils,tests}/
├── packages/api-contracts/
├── infra/{docker,nginx,scripts,monitoring}/
├── docs/{00-overview,01-requirements,02-business-flows,03-architecture,04-database,
│        05-api,06-ui-ux,07-ai-research,08-testing,09-deployment,10-decisions,diagrams}/
├── .github/workflows/
├── AGENTS.md
├── README.md
└── docker-compose.yml
```

Feature frontend nên có `api/`, `components/`, `hooks/`, `pages/`,
`schemas/`, `types/`, `utils/`, `index.ts`. Backend module có
`controller/`, `service/`, `repository/`, `entity/`, `dto/request`,
`dto/response`, `mapper/`, `validation/`, `exception/`. Module nhỏ được
phép gộp folder, nhưng không nhập nhằng trách nhiệm.

## 13. Quy tắc phân vùng code

-   Domain-first, tên folder/file phản ánh nghiệp vụ; không dùng
    `HelperNew`, `CommonService2`.
-   Shared chỉ chứa logic thật sự dùng chung, cùng ngữ nghĩa, contract
    ổn định.
-   Feature-specific giữ trong feature, ví dụ `AttemptRecoveryPolicy`,
    `ExamShuffleStrategy`.
-   Không circular dependencies, không mega-file, không utils folder
    chứa mọi thứ.
-   Frontend: strict TypeScript, tránh `any`; component tập trung
    render; business rules ở domain/backend; TanStack Query cho server
    state; Zustand có giới hạn; RHF+Zod cho form; mọi màn hình có
    loading/error/empty/permission states; không mock data trong feature
    được tuyên bố hoàn tất.
-   Backend: controller mỏng; service orchestration; repository truy cập
    DB; entity không phải DTO; không trả entity trực tiếp; transaction
    tại use-case boundary; validate, global exception handler, audit,
    permission, idempotency; state transition qua command.
-   AI: model wrapper interface; load model một lần; health/readiness;
    timeout; input size limit; model/version/confidence/latency; không
    log biometric; AI không tự quyết attempt.
-   Naming: React component PascalCase; hook `useX`; API `.api.ts`;
    query `.queries.ts`; schema `.schema.ts`; Java class PascalCase,
    method camelCase; Python snake_case.
-   Git: main/develop/feature/fix; commit nhỏ; không commit secrets,
    biometric, restricted weights; PR nêu thay đổi, test, screenshot.
-   Logging: structured, correlation ID, không log
    password/token/ảnh/embedding.

## 14. UI/UX design contract

**Phong cách chốt:** Minimal Institutional Product UI -- giao diện
nghiệp vụ giáo dục nghiêm túc, gọn, rõ, ít trang trí, mật độ thông tin
hợp lý. Tham chiếu tinh thần Linear/Vercel/GitHub nhưng không sao chép.

### MUST

-   Radius mặc định **0px** cho
    button/input/card/table/dialog/badge/dropdown/tabs/navigation.
-   Light theme mặc định; nền trắng, surface trắng, vùng phụ xám rất
    nhạt.
-   Border 1px rõ; shadow mặc định none.
-   Typography Inter hoặc system sans; body 14--15px, table 13--14px,
    title 22--26px.
-   Spacing theo bội số 4px; page padding 24--32px; sidebar 232--256px.
-   Button 34--38px; input 36--40px.
-   Lucide icons thống nhất, 16/18/20px; không dùng emoji trong UI
    nghiệp vụ.
-   Bảng là thành phần trọng tâm: header rõ, row 44--52px,
    filter/search/sort/pagination, empty/loading/error states.
-   Form label trên input, validation sát field, placeholder không thay
    label.
-   Focus ring và keyboard accessibility.
-   Mỗi trang thiết kế theo tác vụ, không áp một template cho tất cả.
-   Student exam workspace không có sidebar admin; tập trung câu hỏi,
    timer, navigator, save status.

### NEVER

-   Gradient nền chính, glassmorphism, glow, shadow dày.
-   Bo góc lớn/pill buttons.
-   Card/bento grid tràn lan.
-   Dashboard toàn KPI card.
-   Heading quá lớn, khoảng trắng khổng lồ.
-   Badge màu cho mọi metadata.
-   Icon/decoration vô nghĩa.
-   Mock metrics giả.
-   Nút không có action.
-   Một layout chung cho mọi module.

### Tokens gợi ý

`bg #FFFFFF`, `surface-muted #F7F8FA`, `text #17191C`,
`text-muted #68707A`, `border #DDE1E6`, `primary #2457A6`,
`success #237A4B`, `warning #A96812`, `danger #B42318`, `info #2563A6`.
Màu trạng thái chỉ dùng khi có ngữ nghĩa; text/icon vẫn phải mô tả trạng
thái. Layout: sidebar 232--256px, header 52--60px, content padding
24--32px, 4px spacing scale. Tables: không zebra đậm, action cuối, không
nhồi badge, realtime update không làm mất vị trí đang xem. Dialogs: dùng
cho hành động ngắn/xác nhận; form dài dùng page/drawer; destructive
dialog nêu hậu quả + reason. Mỗi page phải có initial/loading, empty,
success, error, permission denied, network unavailable, partial data,
disabled, validation, overflow/responsive states. UI review: mở browser,
kiểm tra screenshot, hierarchy, responsive, keyboard, states, không
overflow, không generic AI patterns.

## 15. GitHub UI Agent Skills được nghiên cứu

1.  **design-visual-frontend** --
    https://github.com/Xialiang98/design-visual-frontend\
    Skill cho thiết kế, triển khai và review frontend; phân loại giao
    diện theo tác vụ; chống card trang trí, metric giả, layout generic;
    chú trọng responsive/accessibility và visual evidence. Khuyến nghị
    dùng làm workflow review.

2.  **ihlamury/design-skills** --
    https://github.com/ihlamury/design-skills\
    87 design skills tham khảo design systems như Linear, Stripe, Figma,
    Apple; mỗi skill mô tả color, typography, spacing, border, layout,
    components, interaction states. Cài:
    `npx skills add ihlamury/design-skills`. Chọn Linear/Vercel làm tham
    chiếu, override radius về 0.

3.  **viniciuscsr/design-system-skills** --
    https://github.com/viniciuscsr/design-system-skills\
    Workflow diagnose/create/apply; tạo tokens, UI primitives, component
    docs, preview page và agent rules. Cài Claude:
    `npx @vinnycsr/design-system-skills --claude-only`; Cursor:
    `npx @vinnycsr/design-system-skills --cursor-only`. Repo mô tả hỗ
    trợ Claude Code/Cursor/Codex; xác minh compatibility với agent thực
    tế.

4.  **peteretelej/uiforagents** --
    https://github.com/peteretelej/uiforagents\
    Design identities cho React, token, component overrides, fonts,
    motion, prompt-pack. Cài:
    `npx skills add peteretelej/uiforagents -g`. Chỉ dùng identity phù
    hợp và không để nó override contract ExamGuard.

5.  **superdesigndev/superdesign-skill** --
    https://github.com/superdesigndev/superdesign-skill\
    Tham khảo workflow tạo và lặp thiết kế. Không coi là design system
    mặc định.

Không cài tất cả cùng lúc. Khuyến nghị tối đa 2--3 skill:
design-visual-frontend + ihlamury Linear/Vercel + design-system-skills
khi cần sinh token. Đọc SKILL.md/license, pin version/commit nếu có,
không cho script ghi đè code khi chưa review. Design contract ExamGuard
ưu tiên cao hơn skill bên ngoài.

## 16. Bảo mật và quyền riêng tư

-   Password hash BCrypt/Argon2; access token ngắn hạn; refresh
    rotation/revoke.
-   RBAC + data scope; rate limit; CORS allowlist; secure headers;
    validation; XSS/SQLi protection; upload validation.
-   Secrets qua env/secret manager; không commit.
-   Biometric consent, purpose limitation, data minimization, encryption
    in transit/at rest, access control, retention, deletion workflow.
-   Evidence không public; signed URL ngắn hạn nếu dùng object storage;
    DB chỉ lưu metadata.
-   Không lưu video liên tục nếu không có căn cứ, policy và năng lực lưu
    trữ.
-   Đề cương viện dẫn Luật Bảo vệ dữ liệu cá nhân 2025 và Nghị định
    356/2025/NĐ-CP; phải đối chiếu văn bản chính thức và hướng dẫn của
    trường trước triển khai thật; tài liệu này không thay tư vấn pháp
    lý.

## 17. Yêu cầu phi chức năng

Performance: pagination/server-side filters, không tải toàn bộ bank, AI
timeout/latency metrics, autosave không tạo request storm. Reliability:
autosave, idempotency, recovery, server timer, retry, health checks,
backup/restore. Compatibility: Chrome/Edge desktop/laptop, webcam phổ
thông; browser API khác nhau cần test. Maintainability: modular
architecture, API contracts, migrations, tests, ADR, code review.
Accessibility: keyboard, focus, labels, contrast, không chỉ dùng màu,
reduced motion.

## 18. Kiểm thử và nghiệm thu

### Functional

Auth/RBAC; question CRUD/version/import; exam publish/shuffle; session
assignment; attempt start/save/reconnect/submit/auto-submit; concurrent
updates; teacher extend/pause/resume/reset/reissue; incident lifecycle;
result revision; audit.

### AI evaluation

Thiết kế protocol trước: số người, số mẫu, ánh sáng, góc, kính/khẩu
trang, camera, spoof types, consent, train/test separation nếu có. Đo
FAR, FRR, TAR@FAR, EER, latency, PAD attack detection, false rejection
theo điều kiện, throughput. Không báo accuracy chung mà không mô tả
protocol.

### Browser

Tab hidden/visible, blur/focus, fullscreen, copy/paste, contextmenu,
reload, offline/online, camera unplug, permission denied, browser
restart trên Chrome/Edge.

### Load

Số concurrent thống nhất GVHD; đo login, start attempt, save answer,
submit, WebSocket, AI queue, CPU/RAM, DB pool, error rate, reconnect
burst. Test workload gần thực tế.

### Acceptance

Auth: role/scope đúng; Question: CRUD/search/version; Exam:
build/shuffle/publish; Session: create/assign/open/close; Workspace:
server timer/autosave/submit; Scoring: đúng version; Face:
enroll/verify/liveness/metrics; Browser: event logs; Continuous:
periodic checks/alerts/review; Teacher: extend/recovery/reset/reissue;
Incident: assign/action/resolve/audit; Reports: số liệu khớp nguồn;
Security: không lộ data; UI: đúng contract, không nút giả, đủ states.

## 19. Kế hoạch triển khai

0.  Chốt requirements, role, state machine, threat model, ERD, API,
    wireframe, ADR.
1.  AI PoC sớm, so sánh model, liveness, spoof test, latency, license.
2.  Foundation: monorepo, Docker, PostgreSQL, Flyway, Spring, React,
    FastAPI, auth/RBAC, CI.
3.  Core management: users, question bank, exam/version, session.
4.  Exam vertical slice: workspace, attempt, timer, autosave, submit,
    scoring.
5.  Face verification: enrollment, consent, verification, liveness.
6.  Browser proctoring: events, storage, proctor log screen.
7.  Continuous AI: periodic checks, face count, mismatch, WebSocket.
8.  Teacher Control Center: live overview, extend, pause/resume,
    recovery, reset/reissue.
9.  Incident, reports, notifications, result revisions, import/export.
10. Hardening: security, functional/load/browser/AI tests, UI review,
    docs, deployment.

Luôn triển khai vertical slice: requirement → DB → entity/repository →
service → API → permission/audit → frontend integration → UI → tests →
review → commit. Không làm toàn bộ frontend trước backend.

## 20. Quy tắc cho AI coding agent

Mô phỏng vai trò: Business Analyst, Architect, Backend Engineer,
Frontend Engineer, AI Engineer, QA, UI Reviewer. Trước code: đọc spec,
inspect code hiện tại, xác định module, use cases, edge cases,
schema/API impact, permissions, test plan; xin xác nhận khi thay đổi
architecture/schema lớn/business rule. Cấm: tự thêm scope; rewrite code
đang chạy không lý do; mock data rồi tuyên bố tích hợp; nút giả;
hardcode permission/timer; bỏ audit; log biometric; tự kết luận gian
lận; phá design contract; mega-file; duplicate logic; dependency lớn
không lý do; bỏ test. Definition of Ready: mục tiêu, actor, acceptance,
input/output, permissions, states/edge cases. Definition of Done: code
đúng module, API/DB docs cập nhật, permission/audit, tests pass, error
states, no accidental mock, review, docs, commit. Review loop:
implementer self-review → security/business reviewer → QA → UI
screenshot review → fix → regression → commit → update docs. Progress
report: changed behavior/files, API/DB, tests and results, risks, next
task, commit hash.

## 21. Rủi ro và câu hỏi cần GVHD xác nhận

Rủi ro: FAR/FRR không đạt; ánh sáng/góc; replay; AI latency; WebSocket
drop; autosave race; timer drift; reset/reissue mapping sai; DB
contention; browser differences; false positive; quyền can thiệp quá
rộng. Cần xác nhận: continuous proctoring có vào mục tiêu chính thức
không; periodic liveness policy; có lưu evidence và retention bao lâu;
concurrent users; dataset/participant; model license; 2FA; scope
class/subject; retake; grace period/recovery; đổi đề giữa ca; email;
biometric deletion policy; phần P2/P3 nào demo/bảo vệ. Không tuyên bố
ngăn gian lận 100%, AI biết chắc gian lận, không thể dùng thiết bị thứ
hai, phát hiện DevTools tuyệt đối, chống mọi deepfake, hoặc mất mạng
không bao giờ mất dữ liệu. Dùng các cụm "ghi nhận tín hiệu", "hỗ trợ
review", "xác thực theo threshold đã đánh giá", "khôi phục dữ liệu
server-confirmed".

## 22. Definition of Done và demo

Checklist sản phẩm: auth/RBAC, users, question bank, exam/version,
session, enrollment, verification, liveness, workspace, server timer,
autosave, reconnect, submit, scoring, browser proctoring, proctor
dashboard, continuous AI, realtime, teacher control, extend,
pause/resume, reset/void/reopen, reissue, incidents, audit, reports,
retention, Docker, docs.

Demo: 1. Admin tạo user/role. 2. Teacher tạo câu hỏi, đề, publish, tạo
session. 3. Student check-in, camera, face+liveness. 4. Student làm bài,
autosave. 5. Giả lập tab switch/network/camera issue. 6. Proctor nhận
alert. 7. Teacher xem attempt, extend/recover. 8. Student reconnect đúng
attempt. 9. Student submit. 10. Backend scoring. 11. Teacher review
incident, publish result. 12. Admin xem audit/report.

## 23. Tài liệu tham khảo

### Công nghệ

-   React: https://react.dev/
-   TypeScript: https://www.typescriptlang.org/docs/
-   Vite: https://vite.dev/
-   Tailwind: https://tailwindcss.com/docs
-   shadcn/ui: https://ui.shadcn.com/
-   TanStack Query: https://tanstack.com/query/latest
-   TanStack Table: https://tanstack.com/table/latest
-   Spring Boot: https://docs.spring.io/spring-boot/
-   Spring Security: https://docs.spring.io/spring-security/reference/
-   FastAPI: https://fastapi.tiangolo.com/
-   OpenCV: https://docs.opencv.org/
-   PostgreSQL: https://www.postgresql.org/docs/
-   Docker: https://docs.docker.com/
-   Playwright: https://playwright.dev/

### AI / Browser

-   InsightFace: https://github.com/deepinsight/insightface
-   DeepFace: https://github.com/serengil/deepface
-   Page Visibility:
    https://developer.mozilla.org/docs/Web/API/Page_Visibility_API
-   Fullscreen:
    https://developer.mozilla.org/docs/Web/API/Fullscreen_API
-   Media Capture:
    https://developer.mozilla.org/docs/Web/API/Media_Capture_and_Streams_API
-   Clipboard: https://developer.mozilla.org/docs/Web/API/Clipboard_API
-   ArcFace (Deng et al., 2019); FaceNet (Schroff et al., 2015);
    RetinaFace (Deng et al., 2020); ISO/IEC 30107-1:2023; LFW dataset:
    http://vis-www.cs.umass.edu/lfw/

### GitHub Agent Skills

-   https://github.com/Xialiang98/design-visual-frontend
-   https://github.com/ihlamury/design-skills
-   https://github.com/viniciuscsr/design-system-skills
-   https://github.com/peteretelej/uiforagents
-   https://github.com/superdesigndev/superdesign-skill

## 24. Product decision summary

  Hạng mục       Chốt
  -------------- --------------------------------------------------------
  Frontend       React + TS + Vite
  Backend        Java Spring Boot
  AI             Python FastAPI
  CV             OpenCV
  Face model     PoC so sánh, kiểm tra license
  DB             PostgreSQL
  Realtime       WebSocket
  UI             Tailwind + shadcn primitives custom
  Design         Minimal institutional, light, radius 0
  Architecture   Modular monolith + AI service
  Repo           Monorepo
  Core           Exam + verification + browser proctoring
  Extended       Continuous AI + teacher control + recovery + incidents
  Timer          Server authoritative
  Answers        Autosave + idempotency + history
  AI             Advisory signals + human review
  Privacy        Minimum data + retention + access control

**Kết luận:** Giá trị cốt lõi của ExamGuard AI không chỉ nằm ở nhận diện
khuôn mặt, mà ở sự kết hợp giữa nghiệp vụ thi, xác thực danh tính, giám
sát có giới hạn, khả năng khôi phục, công cụ điều hành giáo viên và dữ
liệu có thể kiểm toán. Mỗi tính năng phải có quy tắc, trạng thái, quyền,
dữ liệu, API và test tương ứng.
