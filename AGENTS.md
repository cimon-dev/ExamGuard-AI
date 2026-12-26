# AGENTS.md — Luật Kỹ Thuật, Giao Diện & Quy Trình Bắt Buộc (ExamGuard AI)

Tài liệu này là luật bất khả xâm phạm cho mọi AI Coding Agent và lập trình viên tham gia dự án **ExamGuard AI**. Nguồn đối chiếu chuẩn là `ExamGuard_AI_Master_Specification_v2.md` và bộ kế hoạch trong `docs/plans/`.

---

## 1. Kiến trúc & Công nghệ đã khóa (KHÔNG tự ý đổi)

- **Kiến trúc:** Modular Monolith (`apps/api` — Java 21 + Spring Boot 3.4 + Maven Wrapper) + 1 AI Service độc lập (`apps/ai-service` — Python 3.11 + FastAPI + OpenCV + InsightFace/MediaPipe) + 1 Web Frontend (`apps/web` — React + TypeScript strict + Vite + pnpm + Tailwind + shadcn primitives).
- **Hạ tầng:** PostgreSQL 16 (Flyway migrations), Redis 7 (rate limit, session/token revocation, realtime state), MinIO (private object storage nội bộ), Nginx (reverse proxy 1 cổng duy nhất, đồng nhất giữa Docker local và VPS production).
- **Ranh giới bất biến:**
  - KHÔNG tách microservice cho từng module nghiệp vụ.
  - `apps/ai-service` **KHÔNG BAO GIỜ** kết nối trực tiếp tới PostgreSQL nghiệp vụ; AI chỉ trả kết quả phân tích + độ tin cậy + độ trễ, còn `apps/api` mới quyết định trạng thái `ExamAttempt`.
  - `PostgreSQL`, `Redis`, `MinIO`, `ai-service` chỉ nằm trong mạng Docker nội bộ (`internal_net`), không public ra Internet.
  - Môi trường build/test chuẩn cho Backend và AI chạy qua Docker (Java 21 / Python 3.11) để đồng nhất 100% với VPS Linux.

---

## 2. 10 Nguyên tắc Nghiệp vụ Bất biến (§3 Master Spec v2)

1. **Server-authoritative:** Đồng hồ thi, trạng thái `ExamAttempt`, điểm số và đáp án cuối do Backend quyết định tuyệt đối.
2. **Trạng thái lưu trung thực:** Chỉ hiển thị `Đã lưu` khi server trả HTTP 2xx xác nhận; thao tác chưa đồng bộ phải hiển thị `Chờ đồng bộ`.
3. **Không xóa vật lý lịch sử:** Không hard-delete `exam_attempts`, `student_answers`, `answer_history`, `attempt_interventions`, `exam_results`, `audit_logs`. Dùng trạng thái (`VOIDED`, `ARCHIVED`, `DISABLED`) và bảng version/history.
4. **Hành động nhạy cảm phải có khóa 4 lớp:** Kiểm tra `Permission` + `Data Scope` + hộp thoại xác nhận nêu hậu quả + nhập `reason` bắt buộc + ghi `audit_logs` (before/after).
5. **AI là tín hiệu hỗ trợ, không phải quan tòa:** Không bao giờ tự động kết luận gian lận hoặc tự động hủy bài chỉ từ 1 sự kiện AI/trình duyệt.
6. **Least Privilege & Scope Check:** Mọi endpoint đều kiểm tra phân quyền & phạm vi dữ liệu ở Backend; ẩn nút ở Frontend không phải bảo mật.
7. **Privacy by Design (Luật BVDLCN 2025):** Có consent trước khi thu thập khuôn mặt; không lưu ảnh thô dài hạn; embedding mã hóa **AES-256-GCM** trước khi lưu DB; evidence lưu private trên MinIO, phục vụ qua signed URL ngắn hạn (60s) có kiểm quyền; có Retention & Deletion job tự động.
8. **Mất mạng không đồng nghĩa mất bài thi:** Phải có autosave idempotent + pending queue + cơ chế reconnect khôi phục đúng attempt hiện tại (không tạo attempt mới, không reset timer).
9. **Bất biến đề thi đã phát hành:** Exam đã `PUBLISHED` đóng băng snapshot câu hỏi/đáp án; sửa đề phải tạo `exam_version` mới; không bao giờ trả `is_correct` hay `explanation` trong API thí sinh trước khi được phép.
10. **Truy vết đầy đủ:** Mọi can thiệp của giáo viên/giám thị/admin đều lưu `actor_id`, `timestamp`, `reason`, `before_state`, `after_state`, `trace_id`.

---

## 3. Quy tắc Giao diện Tối giản & Ngôn ngữ Người dùng (`NR-03`, `NR-04`, `NR-05`)

> Đây là luật ưu tiên cao nhất về Frontend. Mọi màn hình vi phạm mục này đều bị đánh **FAIL** ở cổng `Re-Verified`.

### 3.1. BẮT BUỘC (MUST)
- **Tối giản màu sắc (Monochrome-leaning):**
  - Nền chính `#FFFFFF`, nền phụ `#F7F8FA`, chữ chính `#17191C`, chữ phụ `#68707A`, viền `#DDE1E6`.
  - Chỉ dùng **1 màu nhấn duy nhất**: `#2457A6` (cho nút hành động chính, link, focus).
  - Màu trạng thái (`#237A4B` xanh, `#A96812` vàng, `#B42318` đỏ, `#2563A6` dương) chỉ dùng ở chấm/nhãn cực tiết chế kèm chữ rõ nghĩa.
- **Không bo tròn (`border-radius: 0px`):** Áp dụng đồng nhất cho button, input, select, card, bảng, dialog, drawer, tab, badge, dropdown.
- **Ít khối, bố cục phẳng, khoảng cách gọn:**
  - Tối đa **2–3 khối chính** trên mỗi màn hình; phân tách bằng đường kẻ `1px solid #DDE1E6` thay vì bọc nhiều card lồng nhau.
  - Không để khoảng trống khổng lồ vô nghĩa; spacing theo bội số `4px`, page padding `20px–24px`, row bảng `44px–48px`.
  - Sidebar cố định `232px–240px`, Header `52px`. Riêng `ExamShell` (màn hình làm bài của thí sinh) **KHÔNG có sidebar quản trị**.
- **Bảng dữ liệu là trung tâm:** Có lọc, tìm kiếm, sắp xếp, phân trang phía server; có đủ 4 trạng thái (đang tải, rỗng, có dữ liệu, lỗi); cập nhật realtime KHÔNG được làm mất vị trí cuộn đang xem.
- **Khả năng truy cập:** Label luôn nằm trên input, focus ring rõ ràng, điều khiển được bằng bàn phím (`Tab`, `Enter`, `Esc`), không dùng emoji trong UI nghiệp vụ (dùng Lucide icon 16–18px).

### 3.2. CẤM TUYỆT ĐỐI (NEVER — Chống mẫu thiết kế thừa kiểu AI)
- **CẤM** gradient nền, glassmorphism, hiệu ứng phát sáng (glow), đổ bóng dày (`box-shadow`).
- **CẤM** bo góc tròn lớn hoặc nút dạng viên thuốc (`rounded-full`, `rounded-xl`, `rounded-lg`).
- **CẤM** dashboard toàn KPI card trang trí, bento grid, widget không phục vụ trực tiếp thao tác.
- **CẤM** đoạn văn mô tả dài dưới tiêu đề trang (subtitle kiểu "Chào mừng bạn đến với hệ thống quản lý... Hãy sử dụng các công cụ bên dưới để..."). Tiêu đề rõ nghĩa thì KHÔNG thêm dòng giải thích thừa.
- **CẤM** gắn badge nhiều màu cho mọi cột dữ liệu.
- **CẤM** số liệu mock giả hoặc nút bấm không nối hành động thật.

### 3.3. Ngôn ngữ Người dùng & Cấm Báo Lỗi Kiểu Dev (`NR-05`)
- Mọi nhãn, nút bấm, thông báo phải viết bằng **tiếng Việt ngắn gọn, tự nhiên, đi thẳng vào thao tác**.
- **CẤM TUYỆT ĐỐI** hiển thị cho người dùng:
  - Stack trace, tên class Java/Python, câu SQL, mã HTTP thô (`500 Internal Server Error`, `403 Forbidden`).
  - Tên biến/field kỹ thuật (`attempt_id must not be null`, `ERR_NETWORK`, `JWT expired`, `AxiosError`, `undefined`).
- **Bắt buộc dùng cơ chế ánh xạ tập trung:**
  - Backend luôn trả `{ code, traceId, timestamp, fieldErrors? }` với mã lỗi chuẩn (ví dụ: `AUTH_INVALID_CREDENTIALS`, `NETWORK_OFFLINE`, `ATTEMPT_EXPIRED`, `AI_SERVICE_UNAVAILABLE`).
  - Frontend bắt buộc map qua `apps/web/src/lib/error-messages.ts` thành câu tiếng Việt ngắn gọn có hướng xử lý, ví dụ:
    - `AUTH_SESSION_EXPIRED` → *"Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục."*
    - `NETWORK_OFFLINE` → *"Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng."*
    - `AI_SERVICE_UNAVAILABLE` → *"Hệ thống xác thực khuôn mặt tạm gián đoạn. Vui lòng thử lại hoặc báo giám thị."*
    - `INTERNAL_ERROR` → *"Hệ thống đang bận. Vui lòng thử lại sau ít phút."* (chỉ ghi `traceId` vào log hỗ trợ kỹ thuật, không nhồi chi tiết dev lên màn hình chính).

---

## 4. Quy tắc Code, Bảo mật & Git (§13, §16, §20)

- **Backend (Java 21 / Spring Boot):**
  - Controller mỏng (chỉ nhận request, validate DTO, gọi service, trả response).
  - Không bao giờ trả JPA Entity trực tiếp ra API; luôn dùng DTO + Mapper tách biệt.
  - Transaction đặt ở tầng Service use-case; sử dụng optimistic locking / idempotency key cho autosave, submit và can thiệp attempt.
  - Global Exception Handler xử lý mọi ngoại lệ; cấu hình CORS allowlist; password hash bằng BCrypt/Argon2.
- **Frontend (React / TS strict):**
  - Bật `strict: true`, hạn chế tuyệt đối `any`.
  - TanStack Query cho server state; Zustand chỉ cho state UI dùng chung thật sự cần thiết; React Hook Form + Zod cho mọi form.
  - Mọi trang phải xử lý đủ trạng thái: `loading`, `empty`, `error`, `permission denied`, `network offline`.
- **AI Service (Python 3.11 / FastAPI):**
  - Load model 1 lần khi startup (lifespan); có `/health` và `/ready`; có giới hạn kích thước ảnh đầu vào và timeout.
  - Bọc model sau interface thống nhất (`FaceModelAdapter`) để dễ đối chiếu ArcFace / FaceNet.
  - **CẤM LOG** ảnh base64, raw frame, face embedding, mật khẩu, JWT token ở mọi tầng.
- **Git & Commit:**
  - Nhánh `main` (ổn định), `develop` (tích hợp), `feature/<slug>`, `fix/<slug>`.
  - Không commit `.env`, secrets, weights model bị hạn chế bản quyền, ảnh sinh trắc thật.

---

## 5. Quy trình Thực thi & Cổng Kiểm tra 2 Lớp (`NR-06`)

Mọi tính năng triển khai theo **Vertical Slice**:
`Đọc Plan Pha` → `Flyway Migration` → `Backend (Entity/Repo/Service/Controller/Audit)` → `AI Service (nếu có)` → `Frontend Integration` → `Automated Tests` → `Đánh dấu [x] Done` → **Cổng Kiểm tra lại độc lập (`Re-Verified`)** → `Đánh dấu [x] Re-Verified` → `Cập nhật 00-MASTER-TRACKER.md` → `Git Commit`.

**Điều kiện để được tích `[x] Re-Verified`:**
1. Toàn bộ automated tests của pha (Backend Testcontainers, AI pytest, Frontend typecheck/lint/Vitest/Playwright) **pass 100%**.
2. Kiểm tra chéo 100% yêu cầu trong file plan pha tương ứng (`docs/plans/`) khớp với `ExamGuard_AI_Master_Specification_v2.md`.
3. Kiểm tra bảo mật cơ bản: RBAC/Scope check, không lộ đáp án, không log biometric/secrets, audit log ghi đúng before/after.
4. Kiểm tra giao diện thực tế trên trình duyệt thật (Chrome/Edge): đạt đủ tiêu chuẩn `NR-03`, `NR-04`, `NR-05` (0px radius, ít màu, ít khối, không mô tả thừa, không báo lỗi kiểu dev).

