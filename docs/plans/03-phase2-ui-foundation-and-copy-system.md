# Phase 2 — UI Foundation Tối giản & Hệ thống Ánh xạ Lỗi Người dùng

- **Đối chiếu Master Spec v2:** §13 (Frontend rules), §14 (UI/UX design contract).
- **Đối chiếu Quy tắc mới:** `NR-03` (Ít màu, `0px` radius, ít khối, khoảng cách gọn), `NR-04` (Cấm AI-slop), `NR-05` (Ngôn ngữ người dùng, cấm lỗi dev).

---

## 1. Danh sách Thực hiện (`Done`)

- [ ] Cấu hình `apps/web/src/styles/tokens.css` và Tailwind config: khóa `--radius: 0px`, palette `#FFFFFF` / `#F7F8FA` / `#17191C` / `#68707A` / `#DDE1E6` / `#2457A6`, font Inter, spacing 4px, shadow `none`.
- [ ] Xây dựng bộ UI Primitives tối giản (`apps/web/src/components/ui/`):
  - [ ] `Button`, `Input`, `Textarea`, `Select`, `Checkbox`, `Switch`, `Label`, `FormField` (label trên input, lỗi sát field).
  - [ ] `Dialog` & `ConfirmActionDialog` (bắt buộc hỗ trợ nêu hậu quả + ô nhập `reason` cho hành động nhạy cảm).
  - [ ] `Drawer`, `Tabs`, `StatusTag` (chỉ text + chấm màu tiết chế), `InlineAlert` / `Toast`.
  - [ ] `DataTable` (TanStack Table chuẩn: thanh tìm kiếm/lọc 1 dòng, sort, pagination server-side, trạng thái `loading`/`empty`/`error`, giữ nguyên vị trí cuộn khi dữ liệu cập nhật realtime).
- [ ] Xây dựng 2 Layout Shells (`apps/web/src/app/layouts/`):
  - [ ] `AppShell`: Sidebar phẳng 240px + Header 52px + vùng nội dung tối đa 2–3 khối phẳng.
  - [ ] `ExamShell`: Không sidebar quản trị, header cố định 48px gọn tối đa cho không gian làm bài.
- [ ] Xây dựng tầng HTTP Client (`apps/web/src/lib/http.ts`) có tự động đính kèm `Authorization`, `Idempotency-Key`, refresh token queue chống race condition, và bắt lỗi tập trung.
- [ ] Xây dựng **User Error Mapper** (`apps/web/src/lib/error-messages.ts`) phủ 100% bảng `errorCode` trong `sitemap-and-minimal-ui-contract.md` + fallback tiếng Việt an toàn, chặn rò rỉ thông báo lỗi kiểu dev.
- [ ] Dựng trang `/dev/ui-preview` (chỉ bật khi `MODE=development`) trình diễn tất cả primitives, DataTable, Form, ConfirmActionDialog, các trạng thái rỗng/lỗi/mất mạng/mất quyền.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] Chạy `pnpm --dir apps/web typecheck`, `lint`, `test` (Vitest kiểm thử `error-messages.ts`, `ConfirmActionDialog`, `DataTable` states) pass 100%.
- [ ] Mở trình duyệt thật kiểm tra `/dev/ui-preview` trên **Chrome** và **Edge** (1440×900 và 1280×720).
- [ ] **Audit `NR-03` & `NR-04` (Anti-AI-Slop):**
  - [ ] Mọi thành phần đều có `border-radius: 0px` và `box-shadow: none`.
  - [ ] Không có gradient, glassmorphism, KPI card trang trí, đoạn văn giới thiệu dài thừa, emoji nghiệp vụ.
  - [ ] Mật độ khoảng cách gọn, đường viền `1px` sắc nét, không bị tràn ngang (horizontal overflow).
- [ ] **Audit `NR-05`:** Giả lập HTTP 500 / Network Error / 403 / Validation error đều hiển thị đúng câu tiếng Việt ngắn gọn, tuyệt đối không xuất hiện `AxiosError`, `500 Internal Server Error` hay stack trace.
- [ ] Kiểm tra điều hướng bàn phím (`Tab`, `Enter`, `Esc`) và focus ring trên mọi nút/input/dialog.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

