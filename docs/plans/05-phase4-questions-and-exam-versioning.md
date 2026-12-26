# Phase 4 (Slice 2) — Ngân hàng Câu hỏi & Trình tạo Đề thi có Versioning

- **Đối chiếu Master Spec v2:** §5.C, §5.D, §3 (Nguyên tắc #9), §10 (13 bảng `V2`), §11.
- **Flyway Migration:** `V2__questions_exams.sql` (`question_categories`, `questions`, `question_versions`, `question_options`, `question_option_versions`, `question_tags`, `question_attachments`, `exam_templates`, `exam_policies`, `exams`, `exam_versions`, `exam_version_questions`, `exam_question_options`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [x] Viết `V2__questions_exams.sql` đủ 13 bảng với toàn bộ khóa ngoại, unique `(question_id, version_no)`, `(exam_id, version_no)`, index tìm kiếm theo `subject_id`, `category_id`, `difficulty`, `status`, cùng 2 `exam_policies` mặc định.

### B. Backend (`apps/api`)
- [x] Module `questions`:
  - [x] Hỗ trợ `SINGLE_CHOICE`, `MULTIPLE_CHOICE`, `TRUE_FALSE`, và câu hỏi đính kèm ảnh (lưu MinIO private bucket, kiểm tra MIME + magic bytes PNG/JPEG/WebP + giới hạn 5MB + khởi tạo bucket thread-safe).
  - [x] CRUD, tìm kiếm/lọc phân trang phía server (`JpaSpecificationExecutor`), tag, clone câu hỏi, preview, archive mềm có lý do bắt buộc (không xóa cứng câu đã dùng trong đề phát hành).
  - [x] Tự động sinh `question_versions` và `question_option_versions` mỗi khi sửa nội dung/đáp án; API xem lịch sử phiên bản.
  - [x] Import/Export CSV/XLSX câu hỏi (Apache POI) có kiểm tra định dạng & báo cáo lỗi rõ ràng từng dòng.
- [x] Module `exams`:
  - [x] Quản lý `exam_templates` (blueprint theo chương/độ khó/số câu) và `exam_policies` (cấu hình hành vi làm bài, AI, browser monitoring, reconnect, auto-submit, công bố điểm).
  - [x] Tạo đề thủ công hoặc sinh tự động theo Blueprint; cấu hình số câu, điểm, thời lượng, trộn câu/đáp án, nhiều mã đề (`variant_code` `M01..M20`).
  - [x] **Publish Snapshot bất biến:** Khi `POST /api/v1/exams/{id}/publish`, đóng băng toàn bộ câu hỏi + lựa chọn + đáp án đúng vào `exam_versions`, `exam_version_questions`, `exam_question_options` và khóa chỉnh sửa trực tiếp (`409 EXAM_ALREADY_PUBLISHED`).
  - [x] Sửa đề đã Publish bắt buộc tạo `exam_version` mới; hỗ trợ clone đề, archive, và API so sánh giữa 2 phiên bản đề (`version compare`).
  - [x] Lớp DTO `StudentExamPreviewResponse` / `StudentQuestionPreview` / `StudentOptionPreview` tách biệt hoàn toàn, vật lý không chứa `correct` hay `explanationSnapshot`.

### C. Frontend (`apps/web`)
- [x] `/teacher/questions`: Bảng lọc phẳng (môn, chuyên đề, độ khó, loại câu, trạng thái), Drawer tạo/sửa câu hỏi hỗ trợ đính kèm ảnh MinIO, modal Import/Export CSV/XLSX kèm báo lỗi tiếng Việt từng dòng, drawer xem lịch sử phiên bản.
- [x] `/teacher/exams` & `/teacher/exams/:id`: Danh sách đề thi, trình tạo đề (chọn tay hoặc sinh theo Blueprint), quản lý Chính sách thi (`exam_policies`), xem trước góc nhìn thí sinh (không lộ đáp án/giải thích), phát hành (`Publish` khóa 4 lớp), tạo phiên bản mới và bảng so sánh phiên bản `v1 vs v2`.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Backend Integration Tests (`Phase4QuestionExamIntegrationTest` trên Docker PostgreSQL 16 + Redis 7 + MinIO):**
  - [x] Sửa nội dung hoặc đáp án câu hỏi gốc sau khi Exam đã Publish → snapshot trong `exam_version_questions` và `exam_question_options` của `v1` **không hề thay đổi**.
  - [x] Cố gắng sửa trực tiếp một `exam_version` đã `PUBLISHED` bị từ chối với mã `409 EXAM_ALREADY_PUBLISHED`.
  - [x] Kiểm tra scope: Teacher B không thể sửa câu hỏi của Teacher A (`403 ACCESS_DENIED`).
  - [x] Kiểm thử upload ảnh PNG thật lưu MinIO + tải lại byte-for-byte, chặn file giả mạo `.exe`/HTML khai báo `image/png` (`400 INVALID_FILE_TYPE` qua magic bytes).
  - [x] Kiểm thử import 500 câu hỏi (495 hợp lệ + 5 dòng lỗi) trả về thống kê chính xác và thời gian nhanh (< 2 giây).
- [x] **E2E Playwright (Chrome & Edge 2/2 PASS):** Tạo câu hỏi có ảnh PNG + câu Đúng/Sai → tạo đề bằng Blueprint (2 mã đề) → Xem trước thí sinh (không lộ đáp án/giải thích) → Publish v1 (nhập lý do kiểm toán) → sửa câu hỏi gốc → kiểm tra v1 giữ nguyên → tạo v2 và so sánh v1 vs v2 (`Đã sửa` — `Đổi nội dung câu hỏi`), 0 console error.
- [x] **Audit UI & Copy (`NR-03..05`):** Đã kiểm tra ảnh chụp thực tế 1440px (0px radius, ít màu, không thẻ KPI thừa, không lỗi kiểu dev; phát hiện và sửa ngay 3 lỗi thực tế: `tagRepository.flush()` tránh xung đột unique khi sửa tag, `synchronized ensureBucket` tránh race condition MinIO, và khớp trường `totalItems` phân trang).

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase4-verified` *(cập nhật trong git log nhánh `main`)*
- **Ghi chú:** Toàn bộ 9/9 Backend integration tests, 7/7 Frontend unit tests, và 2/2 Playwright E2E (Chrome & Edge) pass 100%; `PasswordLeak=False`, `JwtLeak=False`, `StackTraceCount=0`.
