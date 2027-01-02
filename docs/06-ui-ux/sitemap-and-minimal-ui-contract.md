# Sitemap Giao diện Tối giản, Design Tokens & Bảng Ánh Xạ Lỗi Người Dùng

Đối chiếu: `ExamGuard_AI_Master_Specification_v2.md` (§14) và các quy tắc mới **`NR-03`**, **`NR-04`**, **`NR-05`**.

---

## 1. Design Tokens Chuẩn (`apps/web/src/styles/tokens.css`)

```css
:root {
  /* Palette tối giản (Monochrome-leaning) */
  --bg-page: #FFFFFF;
  --bg-subtle: #F7F8FA;
  --bg-hover: #F0F2F5;
  --text-primary: #17191C;
  --text-secondary: #68707A;
  --border-default: #DDE1E6;
  --border-strong: #B8C0CC;

  /* 1 màu nhấn duy nhất */
  --accent-primary: #2457A6;
  --accent-primary-hover: #1C4585;

  /* Màu trạng thái tiết chế (chỉ dùng cho chấm trạng thái/chữ nhỏ) */
  --status-success: #237A4B;
  --status-warning: #A96812;
  --status-danger: #B42318;
  --status-info: #2563A6;

  /* Hình học & Không gian */
  --radius: 0px;
  --shadow: none;
  --sidebar-width: 240px;
  --header-height: 52px;
  --font-sans: "Inter", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
}
```

### Quy tắc cấu trúc màn hình (Bắt buộc kiểm tra ở mọi cổng `Re-Verified`)
- **Tối đa 2–3 khối chính/trang** (ví dụ: Thanh tiêu đề + nút hành động | Thanh lọc gọn 1 dòng | Bảng dữ liệu chính).
- **Không dùng card lồng card**, không dùng grid KPI trang trí đầu trang, không viết đoạn văn mô tả dưới tiêu đề trang.
- **Khoảng cách gọn:** padding trang `20px`, khoảng cách giữa các vùng `12px–16px`, đường kẻ phân cách `1px solid #DDE1E6`.

---

## 2. Sitemap & Kiểm soát Khối cho Từng Vai trò

### 2.1. Public / Auth
| Route | Màn hình | Đúng các khối được phép (≤ 3 khối) | Cấm đưa vào |
|---|---|---|---|
| `/login` | Đăng nhập | 1 hộp phẳng giữa màn hình: Tên hệ thống + Form (Tài khoản, Mật khẩu, Quên mật khẩu, Nút Đăng nhập) | Ảnh nền trang trí, danh sách tính năng, banner quảng cáo |
| `/forgot-password`, `/reset-password` | Khôi phục mật khẩu | 1 form ngắn + thông báo trạng thái | Đoạn hướng dẫn dài dòng |
| `/change-password` | Thay mật khẩu được cấp ở lần đăng nhập đầu | 1 form ngắn, các trang khác chưa mở cho đến khi đổi xong | Đoạn hướng dẫn dài dòng |

### 2.2. Administrator (`AppShell`: Sidebar 240px + Header 52px)
| Route | Màn hình | Khối được phép | Cấm đưa vào |
|---|---|---|---|
| `/admin/users` | Quản lý tài khoản | (1) Header + nút `Thêm tài khoản` / `Nhập Excel` (2) Thanh lọc 1 dòng (3) Bảng tài khoản | Thống kê số user dạng 4 KPI card đầu trang |
| `/admin/roles` | Phân quyền | (1) Danh sách 4 vai trò (2) Ma trận checkbox quyền theo phân hệ | Biểu đồ trang trí |
| `/admin/organization` | Khoa / Môn / Lớp | (1) Tabs phẳng `Khoa` / `Môn học` / `Lớp học` / `Học kỳ` (2) Thanh lọc (3) Bảng + Drawer sửa | Card tổng quan |
| `/admin/audit-logs` | Nhật ký hệ thống | (1) Thanh lọc (người thực hiện, hành động, thời gian) (2) Bảng log + Drawer xem Before/After | Biểu đồ thống kê thừa |
| `/admin/settings` | Cấu hình & Sức khỏe | (1) Tab `Cấu hình AI & Lưu trữ` (form lưu ngưỡng, thời hạn xóa) (2) Tab `Trạng thái dịch vụ` (bảng 6 dòng: API/AI/DB/Redis/MinIO/Jobs) | Widget đồng hồ tốc độ / gauge giả |

### 2.3. Teacher (`AppShell`)
| Route | Màn hình | Khối được phép | Cấm đưa vào |
|---|---|---|---|
| `/teacher/questions` | Ngân hàng câu hỏi | (1) Header + `Thêm câu hỏi` / `Nhập tệp` (2) Thanh lọc 1 dòng (môn, độ khó, trạng thái) (3) Bảng câu hỏi | Thẻ thống kê số câu theo độ khó |
| `/teacher/exams` | Quản lý đề thi | (1) Header + `Tạo đề thi` (2) Thanh lọc (3) Bảng đề thi kèm phiên bản & trạng thái | Mô tả giải thích quy trình |
| `/teacher/exams/:id` | Soạn / Phiên bản đề | (1) Thanh trạng thái + nút `Phát hành` / `Tạo phiên bản mới` (2) Tab `Câu hỏi` / `Chính sách thi` / `Phiên bản` | Card bọc từng câu hỏi dày đặc |
| `/teacher/sessions` | Quản lý ca thi | (1) Header + `Tạo ca thi` (2) Thanh lọc (3) Bảng ca thi (mở thẳng tới Điều hành ca) | Banner lịch thi |
| `/teacher/sessions/:id/control` | **Trung tâm Điều hành Ca thi** | (1) Thanh tổng số gọn 1 dòng (dạng text ngăn bằng vạch dọc: `Đang thi: 42 | Gián đoạn: 2 | Cảnh báo: 3 | Đã nộp: 5` + nút thao tác toàn ca) (2) Bảng danh sách thí sinh trực tiếp (3) Drawer chi tiết thí sinh (Tabs: Tổng quan / Bài làm / Giám sát / Sự cố / Can thiệp) | Hàng dài KPI card màu mè chiếm nửa màn hình |
| `/teacher/incidents` | Quản lý sự cố | (1) Thanh lọc trạng thái/mức độ (2) Bảng sự cố + Drawer xử lý & khôi phục | Widget biểu đồ không cần thiết |
| `/teacher/results/:sessionId` | Kết quả & Thống kê | (1) Thanh hành động (`Công bố điểm`, `Xuất Excel`, `Điều chỉnh câu lỗi`) (2) Bảng điểm thí sinh (3) Tab `Phân tích đề & Giám sát` | Thẻ số liệu lặp lại nội dung bảng |

### 2.4. Proctor (`AppShell` — menu gọn chỉ gồm Ca được phân công & Sự cố)
| Route | Màn hình | Khối được phép | Cấm đưa vào |
|---|---|---|---|
| `/proctor/sessions` | Ca thi giám sát | (1) Bảng ca thi được phân công | Menu quản trị/tạo đề |
| `/proctor/sessions/:id` | Màn hình giám sát | Dùng chung cấu trúc phẳng của `/control`, chỉ hiện các nút thao tác thuộc quyền được cấp | Nút vô hiệu hóa gây nhiễu nếu không có quyền |

### 2.5. Student (`ExamShell` — Không có Sidebar quản trị)
| Route | Màn hình | Khối được phép | Cấm đưa vào |
|---|---|---|---|
| `/student/sessions` | Danh sách ca thi | (1) Header đơn giản (Tên + Đăng xuất) (2) Bảng ca thi của tôi (Nút `Vào thi` / `Xem kết quả`) | Dashboard chào mừng, thống kê điểm ảo |
| `/student/sessions/:id/check-in` | Kiểm tra & Xác thực | (1) Thanh tiến trình 3 bước phẳng (`1. Quy chế → 2. Camera → 3. Xác thực khuôn mặt`) (2) Khung thao tác bước hiện tại | Văn bản quy chế dài tràn màn hình (để khung cuộn gọn + checkbox đồng ý) |
| `/student/attempts/:id` | **Không gian làm bài (`ExamShell`)** | (1) Thanh trên cố định 48px: Tên bài thi, Đồng hồ server, Trạng thái lưu (`Đã lưu` / `Chờ đồng bộ`), Nút `Nộp bài` (2) Cột trái rộng: Nội dung câu hỏi + Đáp án + `Đánh dấu xem lại` + Trước/Sau (3) Cột phải hẹp 240px: Lưới số câu hỏi + Khung camera nhỏ gọn | Sidebar menu, banner thông báo thừa, biểu đồ tiến độ rườm rà |
| `/student/attempts/:id/receipt` | Biên nhận & Kết quả | (1) Bảng thông tin nộp bài (Thời gian nộp, Số câu đã trả lời, Điểm nếu đã công bố) + Nút quay lại | Confetti / hiệu ứng chúc mừng kiểu AI |

---

## 3. Bảng Ánh Xạ Lỗi Chuẩn (`NR-05` — Cấm Tuyệt Đối Lỗi Kiểu Dev)

Frontend bắt buộc dùng hàm `getUserErrorMessage(errorCode)` từ `apps/web/src/lib/error-messages.ts`. Bất kỳ lỗi không xác định nào đều rơi về câu mặc định an toàn — **không bao giờ hiển thị `error.message` thô của Axios/Java/Python**.

| `errorCode` từ Backend / Client | Thông báo hiển thị cho người dùng (Tiếng Việt ngắn, rõ cách xử lý) |
|---|---|
| `AUTH_INVALID_CREDENTIALS` | Tài khoản hoặc mật khẩu không đúng. |
| `AUTH_ACCOUNT_LOCKED` | Tài khoản tạm khóa do đăng nhập sai nhiều lần. Vui lòng thử lại sau ít phút. |
| `AUTH_ACCOUNT_DISABLED` | Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ quản trị viên. |
| `AUTH_SESSION_EXPIRED` | Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục. |
| `PASSWORD_CHANGE_REQUIRED` | Bạn cần thay mật khẩu được cấp trước khi tiếp tục. |
| `PASSWORD_UNCHANGED` | Mật khẩu mới phải khác mật khẩu hiện tại. |
| `ACCESS_DENIED` | Bạn không có quyền thực hiện thao tác này. |
| `NETWORK_OFFLINE` | Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng. |
| `REQUEST_TIMEOUT` | Kết nối chậm, yêu cầu chưa hoàn tất. Vui lòng thử lại. |
| `VALIDATION_FAILED` | Vui lòng kiểm tra lại các trường thông tin được đánh dấu. |
| `QUESTION_IN_USE` | Câu hỏi đang thuộc đề thi đã phát hành, không thể xóa trực tiếp. |
| `EXAM_ALREADY_PUBLISHED` | Đề thi đã phát hành không thể sửa trực tiếp. Hãy tạo phiên bản mới. |
| `SESSION_NOT_OPEN` | Ca thi chưa mở hoặc đã kết thúc. |
| `STUDENT_NOT_IN_SESSION` | Bạn không có trong danh sách thí sinh của ca thi này. |
| `ATTEMPT_ALREADY_SUBMITTED` | Bài thi đã được nộp và không thể chỉnh sửa thêm. |
| `ATTEMPT_TIME_EXPIRED` | Đã hết thời gian làm bài. Hệ thống đang hoàn tất nộp bài của bạn. |
| `ATTEMPT_PAUSED` | Bài thi đang tạm dừng theo yêu cầu của giám thị. |
| `ATTEMPT_VOIDED` | Lượt thi này đã bị hủy hiệu lực. Vui lòng kiểm tra thông báo từ giảng viên. |
| `ANSWER_SYNC_CONFLICT` | Phát hiện xung đột đồng bộ bài làm. Hệ thống đã ghi nhận để giảng viên hỗ trợ. |
| `FACE_CONSENT_REQUIRED` | Bạn cần xác nhận đồng ý sử dụng dữ liệu khuôn mặt trước khi tiếp tục. |
| `FACE_LOW_QUALITY` | Hình ảnh chưa rõ khuôn mặt. Hãy ngồi chính diện, đủ sáng và thử lại. |
| `FACE_MULTIPLE_DETECTED` | Phát hiện nhiều hơn một khuôn mặt trong khung hình. Vui lòng chỉ để mình bạn trước camera. |
| `FACE_NOT_DETECTED` | Không tìm thấy khuôn mặt. Vui lòng nhìn thẳng vào camera. |
| `LIVENESS_FAILED` | Chưa xác nhận được cử động theo yêu cầu. Vui lòng làm chậm theo hướng dẫn và thử lại. |
| `FACE_NOT_MATCHED` | Khuôn mặt chưa khớp với dữ liệu đã đăng ký. Vui lòng thử lại hoặc báo giám thị. |
| `AI_SERVICE_UNAVAILABLE` | Hệ thống xác thực khuôn mặt tạm gián đoạn. Vui lòng thử lại hoặc chờ giám thị xác nhận. |
| `EVIDENCE_LINK_EXPIRED` | Liên kết xem ảnh đã hết hạn. Vui lòng tải lại để xem. |
| `CONFLICT_CONCURRENT_UPDATE` | Dữ liệu vừa được cập nhật bởi thao tác khác. Vui lòng tải lại trang. |
| `INTERNAL_ERROR` *(fallback)* | Hệ thống đang bận. Vui lòng thử lại sau ít phút. |
