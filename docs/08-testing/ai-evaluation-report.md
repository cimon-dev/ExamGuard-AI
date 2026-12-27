# Báo cáo Đánh giá Tổng hợp Hệ thống AI (Chương 4 KLTN — ExamGuard AI)

- **Đối chiếu:** `ExamGuard_AI_Master_Specification_v2.md` (§8, §9, §18, §21) và Đề cương KLTN (Bảng 2.1 Mục 2–3, Chương 4).
- **Môi trường đánh giá:** Docker `python:3.11-slim` **CPU-only** (`ONNX Runtime CPUExecutionProvider` & `PyTorch CPU`), đồng nhất với cấu hình VPS thực tế không có GPU.
- **Mã nguồn tái lập:** [experiments/ai-benchmark/benchmark_models.py](../../experiments/ai-benchmark/benchmark_models.py), [experiments/ai-benchmark/liveness_poc.py](../../experiments/ai-benchmark/liveness_poc.py) và bộ kiểm thử tự động [apps/ai-service/app/tests/test_ai_service.py](../../apps/ai-service/app/tests/test_ai_service.py).

---

## 1. Tổng hợp Kết quả Thực nghiệm Xác thực Khuôn mặt (LFW Balanced 400 Pairs)

Bộ thực nghiệm sử dụng chuẩn **Labeled Faces in the Wild (LFW)** (`subset="test"`, 200 cặp cùng người genuine + 200 cặp khác người impostor, tổng 800 ảnh), đánh giá trên cùng phần cứng CPU:

| Mô hình | Detection Rate | ROC AUC | EER | TAR @ FAR ≤ 1% | Actual FAR | FRR @ FAR ≤ 1% | TAR @ FAR ≤ 0.1% | Ngưỡng @ FAR ≤ 1% | Latency Mean (CPU) | Latency P95 (CPU) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **InsightFace `buffalo_s`** (SCRFD-500M + ArcFace MobileFaceNet) | 99.00% | 0.99441 | **1.01%** | **98.48%** | 0.50% | 1.52% | **97.97%** | `0.2489` | **188.19 ms** | **260.71 ms** |
| **InsightFace `buffalo_l`** (SCRFD-10G + ArcFace ResNet50) | 98.25% | 0.99523 | **0.51%** | **98.98%** | 0.00% | 1.02% | **98.98%** | `0.2357` | **383.12 ms** | **515.24 ms** |
| **FaceNet** (`MTCNN` + `InceptionResnetV1` VGGFace2) | 99.50% | 0.99586 | 1.76% | 97.00% | 0.51% | 3.00% | 93.00% | `0.4528` | 81.57 ms | 110.94 ms |

**Biểu đồ gốc:** [roc_comparison.png](../07-ai-research/diagrams/roc_comparison.png) · [far_frr_curve.png](../07-ai-research/diagrams/far_frr_curve.png).

### So sánh với Chỉ tiêu Đề cương (Bảng 2.1)
1. **Độ chính xác (`TAR ≥ 95%`, `FAR ≤ 1%`):** `InsightFace buffalo_s` đạt **98.48% TAR** tại **0.50% FAR** (`EER = 1.01%`), vượt chỉ tiêu đề cương +3.48%; ở vùng nghiêm ngặt `FAR ≤ 0.1%` vẫn giữ **97.97%**, vượt xa FaceNet (93.00%).
2. **Độ trễ (`≤ 2 giây/lượt`):** Trung bình **188.2 ms/ảnh** (P95 **260.7 ms**) trên CPU-only. Toàn bộ luồng verify kèm 3–6 frame liveness hoàn thành trong **< 1.0 giây**, đạt chỉ tiêu ≤ 2 giây ngay trên VPS không GPU.
3. **Lựa chọn ngưỡng vận hành:** Hệ thống cấu hình mặc định `ai.similarity_threshold = 0.35` (có thể điều chỉnh động tại `/admin/settings` kèm nhật ký kiểm toán), cao hơn ngưỡng tối ưu LFW (`0.25`) nhằm dự phòng biên an toàn chống giả mạo trên webcam sinh viên, đồng thời vẫn cho phép rơi về `MANUAL_REVIEW` thay vì đánh trượt oan nếu thí sinh thử sai quá `max_verify_retries = 3` lần.

---

## 2. Đánh giá Active Liveness & Chống Giả mạo (ISO/IEC 30107-1)

Hệ thống kết hợp **thử thách ngẫu nhiên một lần có nonce + TTL 45 giây** (`BLINK`, `TURN_LEFT`, `TURN_RIGHT`, tiêu thụ nguyên tử trong PostgreSQL chống replay) với kiểm tra chất lượng khung hình (độ nét Laplacian, độ sáng, kích thước khuôn mặt, góc chính diện `NOT_FRONTAL`):

| Kịch bản tấn công giả mạo (PAD) | Số mẫu thử | Tỷ lệ chặn | APCER | Độ trễ TB |
|---|---:|---:|---:|---:|
| Ảnh in cố định trước camera (6 frame + nhiễu cảm biến σ=0.8) | 40 | **100.0%** (40/40) | **0.0000** | 8.93 ms |
| Ảnh hiển thị trên màn hình điện thoại có rung/dịch chuyển tay 2D (`BLINK` EAR) | 40 | **100.0%** (40/40) | **0.0000** | — |
| Kiểm thử đơn vị hồi quy `ai-service` (payload > 8MB → 413, no-face, multi-face, static-photo, headPose) | 9 test cases | **100.0%** (9/9) | — | < 100 ms |

---

## 3. Phân tích Nguyên nhân Sai sót & Cơ chế Giảm Báo Nhầm (Anti-False-Positive)

1. **Điều kiện ánh sáng ngược sáng / quá tối, đeo kính phản quang hoặc ngồi lệch camera:**
   - Giảm chất lượng embedding gây tăng `FRR` (từ chối nhầm thí sinh thật).
   - **Biện pháp kỹ thuật đã cài đặt:** Kiểm tra chất lượng ảnh trước khi trích xuất (`blur`, `brightness`, `face_size_ratio`, `NOT_FRONTAL`) và trả mã lỗi tiếng Việt rõ ràng hướng dẫn thí sinh điều chỉnh ánh sáng/góc mặt; quá 3 lần không đạt chuyển sang `MANUAL_REVIEW` để giám thị phê duyệt thủ công thay vì chặn cứng.
2. **Giám sát liên tục trong khi thi (Continuous AI):**
   - 1 khung hình bị lệch mặt/không thấy mặt đơn lẻ **KHÔNG** tạo cảnh báo (bắt buộc ≥ 2 lần liên tiếp cho `NO_FACE`/`MULTIPLE_FACES` hoặc xác nhận lại 1 frame ngay sau 2 giây cho `IDENTITY_MISMATCH`).
   - Khi `ai-service` tạm quá tải/gián đoạn (`SERVICE_UNAVAILABLE`), hệ thống **không bao giờ cộng điểm rủi ro hay kết luận gian lận**, mà ghi nhận sự cố kỹ thuật và cho phép thí sinh tiếp tục bài thi an toàn.

---

## 4. Giới hạn Khoa học & Đạo đức Dữ liệu (Trung thực theo §21 & Luật BVDLCN 2025)

- **Giới hạn kỹ thuật:** Active Liveness MVP chặn tốt ảnh in 2D và ảnh màn hình tĩnh, nhưng chưa cam kết chống tuyệt đối tấn công video phát lại tinh vi hoặc deepfake thời gian thực tốc độ cao; do đó **AI chỉ là tín hiệu hỗ trợ (`advisory`)**, mọi quyết định học vụ đều do giảng viên/giám thị có biên bản và kiểm toán.
- **Bảo vệ dữ liệu cá nhân:** Có phiếu đồng ý (`consent_accepted` + `consent_version`) trước khi thu thập khuôn mặt; không lưu ảnh thô đăng ký dài hạn; embedding 512 chiều mã hóa **AES-256-GCM** trước khi lưu PostgreSQL; bằng chứng giám sát lưu private trên MinIO, phục vụ qua signed URL 60 giây có kiểm quyền & ghi `audit_logs`, và tự động xóa vật lý khi hết hạn bởi `PrivacyRetentionJobService`.
- **Giấy phép mô hình:** Thư viện `insightface` dùng giấy phép MIT; bộ trọng số pretrained `buffalo_s`/`buffalo_l` thuộc diện nghiên cứu học thuật phi thương mại (Non-Commercial Research Only), phù hợp với phạm vi Khóa luận Tốt nghiệp và không commit vào Git.

