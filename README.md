# ExamGuard AI — Nền tảng Thi Trực tuyến & Giám sát Thông minh

Hệ thống tổ chức thi trực tuyến an toàn, tối giản và có khả năng kiểm toán đầy đủ, kết hợp xác thực khuôn mặt & Active Liveness (InsightFace/ArcFace), giám sát trình duyệt + AI liên tục (tín hiệu hỗ trợ — không tự ý kết luận gian lận), trung tâm điều hành ca thi thời gian thực và tuân thủ Luật Bảo vệ Dữ liệu Cá nhân 2025.

## Kiến trúc & Công nghệ
- **Backend (`apps/api`):** Modular Monolith — Java 21, Spring Boot 3.4, PostgreSQL 16 (Flyway `V0`–`V6`, đủ 65 bảng), Redis 7, MinIO (private object storage), WebSocket STOMP.
- **AI Service (`apps/ai-service`):** Python 3.11, FastAPI, OpenCV, InsightFace (`buffalo_s` / `buffalo_l` CPU-only) — cô lập hoàn toàn khỏi DB nghiệp vụ.
- **Frontend (`apps/web`):** React 19, TypeScript strict, Vite, Tailwind CSS, TanStack Query/Table, giao diện tối giản phẳng (`0px` radius, bảng màu monochrome + `#2457A6`, ánh xạ lỗi tiếng Việt chuẩn người dùng).
- **Hạ tầng (`infra/`):** Nginx reverse proxy 1 cổng duy nhất, Docker Compose cho cả local (`docker-compose.yml`) và VPS production (`docker-compose.prod.yml`).

## Khởi chạy nhanh môi trường Local (Docker)
```bash
docker compose up -d --build
```
- Ứng dụng web: `http://localhost`
- Tài khoản quản trị mặc định (dev): `admin` / `Admin@123456`
- Hộp thư kiểm thử SMTP (Mailpit): `http://127.0.0.1:8025`

## Triển khai VPS Production
Xem hướng dẫn chi tiết tại [docs/09-deployment/vps-deployment-guide.md](./docs/09-deployment/vps-deployment-guide.md) và cấu hình mẫu [.env.prod.example](./.env.prod.example).

## Tài liệu Kiểm thử & Thực nghiệm
- [Báo cáo Đánh giá AI (LFW + Active Liveness)](./docs/08-testing/ai-evaluation-report.md)
- [Báo cáo Kiểm tải k6 (50+ thí sinh đồng thời)](./docs/08-testing/load-test-report.md)
- [Bảng Kiểm toán Bảo mật & Quyền riêng tư](./docs/08-testing/security-audit-checklist.md)
- [Bảng Theo dõi Tiến độ & Nghiệm thu (Phase 0–9)](./docs/plans/00-MASTER-TRACKER.md)

