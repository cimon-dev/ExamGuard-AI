# ExamGuard AI — Master Execution & Re-Verification Tracker

> **Tài liệu nguồn đối chiếu:** [ExamGuard_AI_Master_Specification_v2.md](../../ExamGuard_AI_Master_Specification_v2.md) (§1–§24), [DeCuong-KLTN-Nguyen Si Hai Nguyen.docx](../../DeCuong-KLTN-Nguyen%20Si%20Hai%20Nguyen.docx) và [AGENTS.md](../../AGENTS.md) (`NR-01` – `NR-06`).

## Quy tắc cập nhật Tracker (`NR-06`)
1. Mọi pha chỉ chuyển sang **`Done`** khi 100% checkbox thực hiện trong file plan pha tương ứng đã hoàn thành.
2. Mọi pha chỉ chuyển sang **`Re-Verified`** sau khi chạy lại kiểm tra độc lập (automated tests pass 100%, đối chiếu Spec §, kiểm tra bảo mật, kiểm tra giao diện thực tế theo `NR-03..NR-05`).
3. Không chuyển sang pha tiếp theo nếu pha hiện tại chưa vượt qua cổng `Re-Verified`.

---

## Bảng Tiến Độ Tổng Thể (Phase 0 → Phase 9)

| Pha | Tên Pha / Vertical Slice | Đối chiếu Master Spec v2 & Rules | Flyway | Plan Chi Tiết | Done | Re-Verified | Commit |
|---|---|---|---|---|---|---|---|
| **Phase 0** | Nền móng Quy tắc, Thiết kế Lõi & Hệ thống Plan | §1–§4, §7, §10–§14, §20, `NR-01..06` | — | [01-phase0-foundation-and-specs.md](./01-phase0-foundation-and-specs.md) | `[x]` | `[x]` | `5b78bd6` |
| **Phase 1** | Khung Monorepo, Docker/VPS & AI PoC Benchmark | §1, §8, §12, §19, Đề cương Mục 2–4, `NR-02` | — | [02-phase1-monorepo-docker-and-ai-poc.md](./02-phase1-monorepo-docker-and-ai-poc.md) | `[x]` | `[x]` | `37fe5b3` |
| **Phase 2** | UI Foundation Tối giản & Error Mapper Người dùng | §13, §14, `NR-03`, `NR-04`, `NR-05` | — | [03-phase2-ui-foundation-and-copy-system.md](./03-phase2-ui-foundation-and-copy-system.md) | `[x]` | `[x]` | `90eab92` |
| **Phase 3** | Slice 1: Identity, RBAC, Organization & Audit Nền | §4, §5.A, §5.B, §5.O (base), §10, §16 | `V1` (19 bảng) | [04-phase3-identity-rbac-and-org.md](./04-phase3-identity-rbac-and-org.md) | `[x]` | `[x]` | `4ee47e6` |
| **Phase 4** | Slice 2: Question Bank & Exam Builder Versioning | §5.C, §5.D, §3 (#9), §10 | `V2` (13 bảng) | [05-phase4-questions-and-exam-versioning.md](./05-phase4-questions-and-exam-versioning.md) | `[x]` | `[x]` | `a516707`, `e473a9e` |
| **Phase 5** | Slice 3: Exam Sessions, Workspace, Autosave & Scoring | §5.E, §5.F, §5.G, §6, §7, §10 | `V3` (13 bảng) | [06-phase5-sessions-workspace-and-scoring.md](./06-phase5-sessions-workspace-and-scoring.md) | `[x]` | `[x]` | `7be62d0` |
| **Phase 6** | Slice 4: Face Enrollment, Verification & Active Liveness | §5.H, §8, §10, §16 (Luật BVDLCN 2025) | `V4` (6 bảng) | [07-phase6-face-verification-and-liveness.md](./07-phase6-face-verification-and-liveness.md) | `[x]` | `[x]` | `bb0858f` |
| **Phase 7** | Slice 5: Browser & Continuous AI Proctoring + WS Alerts | §5.I, §5.J, §9, §10, §11 | `V5` (4 bảng) | [08-phase7-browser-and-continuous-proctoring.md](./08-phase7-browser-and-continuous-proctoring.md) | `[x]` | `[x]` | `57c5f07` |
| **Phase 8** | Slice 6: Teacher Control Center, Incidents & Notifications | §5.K, §5.L, §5.M, §6, §10 | `V6` (10 bảng) | [09-phase8-teacher-control-and-incidents.md](./09-phase8-teacher-control-and-incidents.md) | `[x]` | `[x]` | `9ab61bd` |
| **Phase 9** | Slice 7: Analytics, Retention, Full Test & VPS Deploy | §5.N, §5.O, §16–§18, §21–§22, `NR-02` | — | [10-phase9-analytics-hardening-and-vps-deploy.md](./10-phase9-analytics-hardening-and-vps-deploy.md) | `[x]` | `[x]` | `main` |

---

## Kiểm tra Phủ Kín Master Spec v2 (§1–§24)

- `[x]` **§1–§3** Công nghệ, Phạm vi, 10 Nguyên tắc bất biến
- `[x]` **§4** 4 Vai trò & Toàn bộ Permission Codes + Data Scope
- `[x]` **§5.A–§5.O** Đủ 15 phân hệ chức năng (A→O)
- `[x]` **§6–§7** Đủ 6 luồng nghiệp vụ chính & 13 trạng thái Attempt + Server Timer
- `[x]` **§8–§9** So sánh ≥2 model AI, Liveness MVP, Threat Matrix, Explainable Risk Score
- `[x]` **§10** Đủ 65/65 bảng dữ liệu qua 6 mốc Flyway (`V1`–`V6`)
- `[x]` **§11–§12** Chuẩn REST `/api/v1`, STOMP WebSocket, Internal AI HTTP, Monorepo
- `[x]` **§13–§14 + `NR-03..05`** Code rules, Minimal UI (`0px`, ít màu, ít khối), Error Mapping tiếng Việt
- `[x]` **§16–§18** Bảo mật, Quyền riêng tư (Luật BVDLCN 2025), Functional/AI/Browser/Load tests
- `[x]` **§21–§22 + `NR-02`** 12 bước Demo chuẩn, Giới hạn khoa học trung thực, Deploy VPS sẵn sàng
