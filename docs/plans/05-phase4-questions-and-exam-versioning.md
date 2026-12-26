# Phase 4 (Slice 2) — Ngân hàng Câu hỏi & Trình tạo Đề thi có Versioning

- **Đối chiếu Master Spec v2:** §5.C, §5.D, §3 (Nguyên tắc #9), §10 (13 bảng `V2`), §11.
- **Flyway Migration:** `V2__questions_exams.sql` (`question_categories`, `questions`, `question_versions`, `question_options`, `question_option_versions`, `question_tags`, `question_attachments`, `exam_templates`, `exam_policies`, `exams`, `exam_versions`, `exam_version_questions`, `exam_question_options`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [ ] Viết `V2__questions_exams.sql` đủ 13 bảng với toàn bộ khóa ngoại, unique `(question_id, version_no)`, `(exam_id, version_no)`, index tìm kiếm theo `subject_id`, `category_id`, `difficulty`, `status`.

### B. Backend (`apps/api`)
- [ ] Module `questions`:
  - [ ] Hỗ trợ `SINGLE_CHOICE`, `MULTIPLE_CHOICE`, `TRUE_FALSE`, và câu hỏi đính kèm ảnh (lưu MinIO private bucket, kiểm tra MIME/size upload).
  - [ ] CRUD, tìm kiếm/lọc phân trang phía server, tag, clone câu hỏi, preview, archive (không xóa cứng câu đã dùng trong đề phát hành).
  - [ ] Tự động sinh `question_versions` và `question_option_versions` mỗi khi sửa nội dung/đáp án; API xem lịch sử phiên bản.
  - [ ] Import/Export CSV/XLSX câu hỏi có kiểm tra định dạng & báo cáo lỗi rõ ràng từng dòng.
- [ ] Module `exams`:
  - [ ] Quản lý `exam_templates` (blueprint theo chương/độ khó/số câu) và `exam_policies` (cấu hình hành vi làm bài, AI, browser monitoring, reconnect, auto-submit, công bố điểm).
  - [ ] Tạo đề thủ công hoặc sinh tự động theo Blueprint; cấu hình số câu, điểm, thời lượng, trộn câu/đáp án, nhiều mã đề (`variant_code`).
  - [ ] **Publish Snapshot bất biến:** Khi `POST /api/v1/exams/{id}/publish`, đóng băng toàn bộ câu hỏi + lựa chọn + đáp án đúng vào `exam_versions`, `exam_version_questions`, `exam_question_options`.
  - [ ] Sửa đề đã Publish bắt buộc tạo `exam_version` mới; hỗ trợ clone đề, archive, và API so sánh giữa 2 phiên bản đề (`version compare`).
  - [ ] Đảm bảo lớp DTO/Mapper cho thí sinh tuyệt đối không chứa `is_correct` hay `explanation_snapshot`.

### C. Frontend (`apps/web`)
- [ ] `/teacher/questions`: Bảng lọc phẳng (môn, chuyên đề, độ khó, trạng thái), trang tạo/sửa câu hỏi hỗ trợ đính kèm ảnh, modal Import/Export, drawer xem lịch sử phiên bản.
- [ ] `/teacher/exams` & `/teacher/exams/:id`: Danh sách đề thi, trình tạo đề (chọn tay hoặc sinh theo Blueprint), cấu hình Chính sách thi (`exam_policies`), xem trước đề (Preview), phát hành (`Publish`), tạo phiên bản mới và xem so sánh phiên bản.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] **Backend Integration Tests (Testcontainers):**
  - [ ] Sửa nội dung hoặc đáp án câu hỏi gốc sau khi Exam đã Publish → snapshot trong `exam_version_questions` và `exam_question_options` của version cũ **không hề thay đổi**.
  - [ ] Cố gắng sửa trực tiếp một `exam_version` đã `PUBLISHED` bị từ chối với mã `EXAM_ALREADY_PUBLISHED`.
  - [ ] Kiểm tra scope: Teacher chỉ sửa/xem câu hỏi & đề thuộc môn/phạm vi được giao (hoặc có quyền chia sẻ).
  - [ ] Kiểm thử upload ảnh câu hỏi lưu MinIO đúng định dạng, chặn file không hợp lệ (ví dụ `.exe`/`.html`).
  - [ ] Kiểm thử import 500 câu hỏi (gồm dòng hợp lệ & dòng lỗi) trả về thống kê chính xác và thời gian nhanh.
- [ ] **E2E Playwright:** Teacher tạo câu hỏi (có ảnh + nhiều loại) → tạo đề bằng Blueprint → Preview → Publish v1 → sửa câu hỏi gốc → kiểm tra v1 giữ nguyên → tạo v2 và so sánh v1 vs v2.
- [ ] **Audit UI & Copy (`NR-03..05`):** Không dùng thẻ thống kê thừa, không bọc card lồng nhau, các thông báo lỗi validation hiển thị sát field bằng tiếng Việt tự nhiên.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

