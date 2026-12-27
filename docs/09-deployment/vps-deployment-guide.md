# Hướng dẫn Triển khai & Vận hành VPS Production (ExamGuard AI)

- **Kiến trúc triển khai:** Single-host Docker Compose (`docker-compose.prod.yml`) với 1 cổng công khai duy nhất qua Nginx HTTPS (`80/443`).
- **Mạng tách biệt:** `edge_net` (chỉ Nginx public) và `internal_net` (`internal: true` cho `postgres`, `redis`, `minio`, `ai-service`, `api`, `web` — không mở cổng trực tiếp ra Internet).
- **Cấu hình VPS tối thiểu khuyến nghị:** Ubuntu 22.04/24.04 LTS, **4 vCPU**, **8 GB RAM** (CPU-only cho `InsightFace buffalo_s`), **40 GB SSD**, tên miền trỏ bản ghi `A` về IP VPS.

---

## 1. Chuẩn bị VPS & Firewall

```bash
sudo apt update && sudo apt install -y ca-certificates curl gnupg ufw openssl

# Cài đặt Docker Engine & Docker Compose plugin
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER

# Mở tối thiểu 3 cổng: SSH (22), HTTP (80), HTTPS (443)
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw --force enable
```

---

## 2. Cấu hình Biến môi trường Production (`.env.prod`)

```bash
git clone <repo-url> /opt/examguard-ai
cd /opt/examguard-ai
cp .env.prod.example .env.prod
chmod 600 .env.prod
```

Sinh toàn bộ khóa bí mật ngẫu nhiên (tuyệt đối không dùng giá trị dev mặc định):

```bash
# 32-byte Base64 AES-256-GCM key cho mã hóa vector khuôn mặt (BIOMETRIC_AES_KEY_V1)
openssl rand -base64 32

# JWT_SECRET, AI_INTERNAL_SECRET, EVIDENCE_SIGNING_SECRET (>= 48 bytes hex)
openssl rand -hex 48
```

Điền đầy đủ `DOMAIN`, `CERTBOT_EMAIL`, `CORS_ALLOWED_ORIGINS`, mật khẩu `POSTGRES_PASSWORD`, `REDIS_PASSWORD`, `MINIO_ROOT_PASSWORD` và các secret vừa sinh vào `.env.prod`.

> **Lưu ý khởi tạo Admin lần đầu:** Chỉ bật `BOOTSTRAP_ADMIN_ENABLED=true` kèm `BOOTSTRAP_ADMIN_PASSWORD` mạnh trong lần khởi động đầu tiên, sau khi đăng nhập đổi mật khẩu hãy đặt lại `BOOTSTRAP_ADMIN_ENABLED=false` và chạy lại `deploy-vps.sh`.

---

## 3. Cấp chứng chỉ SSL/TLS (Let's Encrypt) & Triển khai

```bash
# Bước 1: Xin chứng chỉ TLS lần đầu cho tên miền đã trỏ DNS
chmod +x infra/scripts/*.sh
./infra/scripts/init-ssl-certbot.sh .env.prod

# Bước 2: Build và khởi chạy toàn bộ hệ thống production
./infra/scripts/deploy-vps.sh .env.prod
```

Kiểm tra nhanh từ bên ngoài:
- Truy cập `https://<DOMAIN>/` hiển thị giao diện đăng nhập ExamGuard AI.
- `https://<DOMAIN>/swagger-ui/index.html` và `/actuator/health` trả **404** (đã khóa bởi `infra/nginx/prod.conf` và `application-prod.yml`).

---

## 4. Sao lưu, Khôi phục & Tự động Gia hạn TLS

### Cron sao lưu PostgreSQL hàng ngày (03:00 sáng) & gia hạn SSL
```bash
crontab -e
```
Thêm 2 dòng:
```cron
0 3 * * * /opt/examguard-ai/infra/scripts/backup-postgres.sh >> /var/log/examguard-backup.log 2>&1
15 4 * * * docker run --rm -v examguard-ai-prod_certbot_conf:/etc/letsencrypt -v examguard-ai-prod_certbot_www:/var/www/certbot certbot/certbot renew --quiet && docker compose -f /opt/examguard-ai/docker-compose.prod.yml exec -T nginx nginx -s reload
```

### Khôi phục cơ sở dữ liệu khi cần
```bash
./infra/scripts/restore-postgres.sh backups/postgres/examguard-YYYYMMDDTHHMMSSZ.sql.gz
```

---

## 5. Vận hành Dọn dẹp Quyền riêng tư (Luật BVDLCN 2025)
- Job tự động chạy lúc **02:00** mỗi ngày (`PrivacyRetentionJobService`) để xóa ảnh bằng chứng quá `retention.evidence_days` khỏi MinIO và xóa ciphertext vector khuôn mặt quá `retention.face_profile_days` hoặc đã thu hồi consent.
- Quản trị viên có thể theo dõi lịch sử job và tình trạng dịch vụ tại màn hình **`/admin/settings` → Tình trạng dịch vụ & Tác vụ nền**.

