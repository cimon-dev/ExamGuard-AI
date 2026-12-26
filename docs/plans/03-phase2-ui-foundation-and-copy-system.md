# Phase 2 — UI Foundation Tối giản & Hệ thống Ánh xạ Lỗi Người dùng

- **Đối chiếu Master Spec v2:** §13 (Frontend rules), §14 (UI/UX design contract).
- **Đối chiếu Quy tắc mới:** `NR-03` (Ít màu, `0px` radius, ít khối, khoảng cách gọn), `NR-04` (Cấm AI-slop), `NR-05` (Ngôn ngữ người dùng, cấm lỗi dev).

---

## 1. Danh sách Thực hiện (`Done`)

- [x] Cấu hình `apps/web/src/styles/tokens.css` và Tailwind config: khóa `--radius: 0px`, palette `#FFFFFF` / `#F7F8FA` / `#17191C` / `#68707A` / `#DDE1E6` / `#2457A6`, font Inter, spacing 4px, shadow `none`.
- [x] Xây dựng bộ UI Primitives tối giản (`apps/web/src/components/ui/`):
  - [x] `Button`, `Input`, `Textarea`, `Select`, `Checkbox`, `Switch`, `Label`, `FormField` (label trên input, lỗi sát field).
  - [x] `Dialog` & `ConfirmActionDialog` (bắt buộc hỗ trợ nêu hậu quả + ô nhập `reason` cho hành động nhạy cảm).
  - [x] `Drawer`, `Tabs`, `StatusTag` (chỉ text + chấm màu tiết chế), `InlineAlert` / `ToastProvider`.
  - [x] `DataTable` (TanStack Table chuẩn: thanh tìm kiếm/lọc 1 dòng, sort, pagination server-side, trạng thái `loading`/`empty`/`error`, giữ nguyên vị trí cuộn khi dữ liệu cập nhật realtime).
- [x] Xây dựng 2 Layout Shells (`apps/web/src/app/layouts/`):
  - [x] `AppShell`: Sidebar phẳng 240px + Header 52px + vùng nội dung tối đa 2–3 khối phẳng.
  - [x] `ExamShell`: Không sidebar quản trị, header cố định 48px gọn tối đa cho không gian làm bài.
- [x] Xây dựng tầng HTTP Client (`apps/web/src/lib/http.ts`) có tự động đính kèm `Authorization`, `Idempotency-Key`, refresh token queue chống race condition, và bắt lỗi tập trung.
- [x] Xây dựng **User Error Mapper** (`apps/web/src/lib/error-messages.ts`) phủ 100% bảng `errorCode` (28 mã) trong `sitemap-and-minimal-ui-contract.md` + fallback tiếng Việt an toàn, chặn rò rỉ thông báo lỗi kiểu dev.
- [x] Dựng trang `/dev/ui-preview` (chỉ bật khi `import.meta.env.DEV`) trình diễn tất cả primitives, DataTable, Form, ConfirmActionDialog, các trạng thái rỗng/lỗi/mất mạng/mất quyền và `ExamShell`.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] Chạy `pnpm --dir apps/web typecheck`, `lint`, `test` (4 file / 7 tests Vitest kiểm thử `error-messages.ts`, `ConfirmActionDialog`, `DataTable`, `App`) pass 100%.
- [x] Kiểm tra trình duyệt thật bằng Playwright (`e2e/phase2-ui-foundation.spec.ts`) trên cả **Chrome** và **Edge** (1440×900 và 1280×720) đạt 2/2 PASS với 0 console error.
- [x] **Audit `NR-03` & `NR-04` (Anti-AI-Slop):**
  - [x] Mọi thành phần đều có `border-radius: 0px` và `box-shadow: none` (đã đo computed style bằng Playwright + xem trực tiếp ảnh chụp màn hình).
  - [x] Không có gradient, glassmorphism, KPI card trang trí, đoạn văn giới thiệu dài thừa, emoji nghiệp vụ.
  - [x] Mật độ khoảng cách gọn, đường viền `1px` sắc nét, không bị tràn ngang (horizontal overflow = `false` ở cả 1440px và 1280px). Đã dời `ToastProvider` xuống `bottom-4 right-4` để không che nút Header.
- [x] **Audit `NR-05`:** Giả lập HTTP 500 / Network Error / 403 / 401 / 503 / Validation error đều hiển thị đúng câu tiếng Việt ngắn gọn, tuyệt đối không xuất hiện `AxiosError`, `500 Internal Server Error` hay stack trace.
- [x] Kiểm tra điều hướng bàn phím (`Esc` đóng Drawer & ConfirmActionDialog) và focus ring trên mọi nút/input/dialog.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase2-ui-foundation`
- **Ghi chú:** Đã bổ sung SVG favicon tối giản loại bỏ 404 console và dời vị trí Toast xuống góc dưới phải sau khi thẩm định trực quan ảnh chụp `ExamShell`.

