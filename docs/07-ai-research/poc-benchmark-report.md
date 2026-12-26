# Báo cáo Thực nghiệm PoC & Lựa chọn Mô hình AI (Phase 1)

- **Đối chiếu:** `ExamGuard_AI_Master_Specification_v2.md` (§8, §18, §21) và `DeCuong-KLTN-Nguyen Si Hai Nguyen.docx` (Bảng 2.1 Mục 2–3, Mục 4).
- **Ngày chạy thực nghiệm:** `2026-12-27`
- **Môi trường đo:** Docker `python:3.11-slim` chạy **CPU-only** (`ONNX Runtime CPUExecutionProvider` & `PyTorch CPU`) nhằm phản ánh trung thực hiệu năng trên VPS phổ thông không có GPU.
- **Mã nguồn tái lập:** [experiments/ai-benchmark/benchmark_models.py](../../experiments/ai-benchmark/benchmark_models.py) và [experiments/ai-benchmark/liveness_poc.py](../../experiments/ai-benchmark/liveness_poc.py).

---

## 1. Thiết kế Giao thức Thực nghiệm (Protocol)

1. **Tập dữ liệu đối chiếu ban đầu:** Bộ chuẩn học thuật **Labeled Faces in the Wild (LFW)** (`fetch_lfw_pairs(subset="test", color=True)`), trích xuất **400 cặp ảnh cân bằng** gồm **200 cặp cùng người (genuine)** và **200 cặp khác người (impostor)** (tổng 800 ảnh kiểm định).
2. **Mô hình so sánh (3 mô hình thuộc 2 họ kiến trúc):**
   - `InsightFace buffalo_s` (Detector SCRFD-500M + ArcFace MobileFaceNet `w600k_mbf`, 512-dim).
   - `InsightFace buffalo_l` (Detector SCRFD-10G + ArcFace ResNet50 `w600k_r50`, 512-dim).
   - `FaceNet` (`MTCNN` + `InceptionResnetV1` pretrained trên VGGFace2, 512-dim).
3. **Chỉ tiêu đánh giá:** Tỷ lệ phát hiện mặt (`Detection Rate`), `ROC AUC`, `EER`, `TAR @ FAR ≤ 1%`, `FRR @ FAR ≤ 1%`, `TAR @ FAR ≤ 0.1%`, ngưỡng Cosine Similarity tương ứng và độ trễ xử lý mỗi ảnh trên CPU (`Mean`, `P50`, `P95`).

---

## 2. Kết quả So sánh Mô hình Xác thực Khuôn mặt trên LFW (CPU)

| Mô hình | Detection Rate | ROC AUC | EER | TAR @ FAR ≤ 1% | Actual FAR | FRR @ FAR ≤ 1% | TAR @ FAR ≤ 0.1% | Ngưỡng @ FAR ≤ 1% | Latency Mean (CPU) | Latency P95 (CPU) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **InsightFace `buffalo_s` (ArcFace)** | 99.00% (396/400) | 0.99441 | **1.01%** | **98.48%** | 0.50% | 1.52% | **97.97%** | `0.2489` | **188.19 ms** | **260.71 ms** |
| **InsightFace `buffalo_l` (ArcFace)** | 98.25% (393/400) | 0.99523 | **0.51%** | **98.98%** | 0.00% | 1.02% | **98.98%** | `0.2357` | **383.12 ms** | **515.24 ms** |
| **FaceNet (`InceptionResnetV1` VGGFace2)** | 99.50% (398/400) | 0.99586 | 1.76% | 97.00% | 0.51% | 3.00% | 93.00% | `0.4528` | 81.57 ms | 110.94 ms |

### Biểu đồ ROC và Đường cong FAR / FRR

![So sánh ROC trên tập LFW](./diagrams/roc_comparison.png)

![Đường cong FAR/FRR của mô hình tốt nhất](./diagrams/far_frr_curve.png)

### Phân tích & So sánh với Chỉ tiêu Đề cương (Bảng 2.1)
- **Độ chính xác (`TAR ≥ 95%`, `FAR ≤ 1%`):** Cả 3 mô hình đều vượt chỉ tiêu trên tập LFW, nhưng họ **ArcFace (`InsightFace`) vượt trội rõ rệt ở vùng FAR thấp**: tại `FAR ≤ 0.1%`, `buffalo_s` đạt **97.97%** và `buffalo_l` đạt **98.98%**, trong khi `FaceNet` tụt xuống **93.00%** (tỷ lệ từ chối nhầm FRR tăng gấp 2–3 lần).
- **Độ trễ (`≤ 2 giây/lượt xác thực`):** Trên CPU không GPU, `buffalo_s` tốn trung bình **188.2 ms/ảnh** (P95 **260.7 ms** — và khi chỉ bật `allowed_modules=['detection', 'recognition']` bỏ qua `genderage`/`1k3d68` sẽ còn nhanh hơn nữa). Ngay cả luồng verify kèm 3 frame mẫu + liveness vẫn nằm gọn dưới ngưỡng **≤ 1.0 giây**, dư dả so với chỉ tiêu **≤ 2.0 giây** trên VPS CPU.

---

## 3. Kết quả PoC Active Liveness & Chống Giả mạo Tĩnh (ISO/IEC 30107-1)

| Kịch bản tấn công giả mạo | Số mẫu thử | Tỷ lệ chặn thành công | APCER | Độ trễ trung bình |
|---|---:|---:|---:|---:|
| Ảnh in cố định trước camera (6 frame kèm nhiễu cảm biến σ=0.8) | 40 | **100.0%** (40/40) | **0.0000** | 8.93 ms |
| Ảnh hiển thị trên màn hình điện thoại có rung/dịch chuyển tay 2D (thử thách `BLINK` EAR) | 40 | **100.0%** (40/40) | **0.0000** | — |

**Giới hạn khoa học (trung thực theo §9 & §21):**
- Thử thách chủ động (`BLINK` qua Eye Aspect Ratio + `TURN_LEFT`/`TURN_RIGHT` qua góc yaw landmarks + kiểm tra chuyển động temporal) chặn hiệu quả ảnh in tĩnh và ảnh màn hình 2D.
- Không cam kết chống tuyệt đối tấn công video phát lại tinh vi (replay video đã quay đúng cử động) hoặc deepfake thời gian thực — đây là giới hạn ngoài phạm vi MVP và sẽ được phân tích rõ trong Chương 4 KLTN.

---

## 4. Quyết định Chốt Mô hình, Ngưỡng & Giấy phép

1. **Mô hình triển khai mặc định (`AI_FACE_MODEL_NAME`):** **`InsightFace buffalo_s` (ArcFace MobileFaceNet)** cho môi trường VPS CPU tiêu chuẩn (cân bằng tối ưu giữa `TAR@FAR≤1% = 98.48%` và tốc độ **~188 ms**); giữ khả năng chuyển nóng sang **`buffalo_l`** (`TAR@FAR≤1% = 98.98%`, `EER = 0.51%`) qua biến môi trường cho các kỳ thi đòi hỏi độ chặt tối đa.
2. **Ngưỡng so khớp Cosine ban đầu:** Đặt mặc định `AI_SIMILARITY_THRESHOLD=0.35` (cao hơn mốc tối ưu LFW `0.25` để tạo biên an toàn chống `FAR` trên webcam thực tế, và sẽ hiệu chỉnh lại trong Phase 6 & Phase 9 khi có bộ mẫu webcam thật với điều kiện ánh sáng, kính, góc nghiêng và có phiếu đồng ý của người tham gia).
3. **Kiểm tra Giấy phép (License Compliance — §8):**
   - Mã nguồn thư viện `insightface`: **MIT License**.
   - **Lưu ý quan trọng:** Các bộ trọng số huấn luyện sẵn (`buffalo_s`, `buffalo_l` từ WebFace600K) của dự án InsightFace được phát hành cho **mục đích nghiên cứu học thuật phi thương mại (Non-Commercial Research Only)** — hoàn toàn phù hợp phạm vi Khóa luận Tốt nghiệp; không đưa trọng số này vào kinh doanh thương mại nếu chưa có giấy phép tương ứng. Toàn bộ model weights không commit vào Git (được chặn trong `.gitignore`).

