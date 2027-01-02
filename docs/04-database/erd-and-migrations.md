# Thiết kế Cơ sở Dữ liệu & Lộ trình Flyway Migrations (Đủ 65 Bảng §10)

Đối chiếu 1-1 với `ExamGuard_AI_Master_Specification_v2.md` (§10 Database baseline, §3, §16).

---

## 1. Quy ước Chung cho Toàn bộ Schema (PostgreSQL 16)

- **Khóa chính:** `UUID` (sinh UUIDv7 ở tầng ứng dụng hoặc `gen_random_uuid()` mặc định) để tránh lộ thứ tự ID tuần tự và hỗ trợ idempotency.
- **Thời gian:** Tất cả cột thời gian dùng `TIMESTAMPTZ` lưu theo **UTC**.
- **Không xóa vật lý dữ liệu nghiệp vụ/lịch sử:** Sử dụng `status` (`ACTIVE`/`INACTIVE`/`ARCHIVED`/`VOIDED`), `archived_at`, `deleted_at` (soft-delete chỉ cho dữ liệu danh mục chưa ràng buộc).
- **Optimistic Locking:** Các bảng có khả năng xung đột ghi (`exam_attempts`, `student_answers`, `exam_sessions`, `exam_incidents`, `questions`, `exams`) đều có cột `version BIGINT NOT NULL DEFAULT 0`.
- **Bảo mật sinh trắc học:** Không lưu ảnh thô dài hạn trong DB; `face_profiles` lưu `encrypted_embedding BYTEA NOT NULL` (AES-256-GCM) + `encryption_key_version SMALLINT NOT NULL`.
- **JSONB có kiểm soát:** Chỉ dùng `JSONB` cho metadata/snapshot/before-after audit/risk breakdown — tuyệt đối không lưu dữ liệu sinh trắc học trong JSONB hay audit logs.

---

## 2. Phân bổ 65 Bảng vào 6 Mốc Flyway Migrations

### Migration `V1__identity_org_audit.sql` (19 bảng — Phase 3 / Slice 1)

#### Nhóm Identity (10 bảng)
1. `users` (`id`, `username UNIQUE`, `email UNIQUE`, `password_hash`, `status`, `failed_login_count`, `locked_until`, `must_change_password`, `created_at`, `updated_at`)
2. `user_profiles` (`user_id PK/FK->users`, `full_name`, `student_or_staff_code UNIQUE`, `phone`, `avatar_object_key`, `locale`, `updated_at`)
3. `roles` (`id`, `code UNIQUE` [`ADMIN`,`TEACHER`,`PROCTOR`,`STUDENT`], `name`, `description`, `is_system`)
4. `permissions` (`id`, `code UNIQUE`, `module`, `description`)
5. `role_permissions` (`role_id FK`, `permission_id FK`, PK `(role_id, permission_id)`)
6. `user_roles` (`user_id FK`, `role_id FK`, `assigned_by FK`, `assigned_at`, PK `(user_id, role_id)`)
7. `user_permission_overrides` (`id`, `user_id FK`, `permission_id FK`, `effect` [`GRANT`,`DENY`], `scope_type`, `scope_id`, `reason`, `granted_by FK`, `expires_at`, `created_at`)
8. `refresh_tokens` (`id`, `user_id FK`, `token_family_id`, `token_hash UNIQUE`, `device_info`, `ip_address`, `expires_at`, `revoked_at`, `replaced_by_token_id`, `created_at`)
9. `login_events` (`id`, `user_id FK nullable`, `username_attempted`, `success`, `failure_reason_code`, `ip_address`, `user_agent`, `created_at`)
10. `active_sessions` (`id`, `user_id FK`, `token_family_id`, `device_fingerprint`, `ip_address`, `user_agent`, `last_seen_at`, `revoked_at`, `created_at`)

#### Nhóm Organization (7 bảng)
11. `organizations` (`id`, `code UNIQUE`, `name`, `status`, `created_at`, `updated_at`)
12. `departments` (`id`, `organization_id FK`, `code`, `name`, `status`, UNIQUE `(organization_id, code)`)
13. `academic_terms` (`id`, `organization_id FK`, `code`, `name`, `start_date`, `end_date`, `status`, UNIQUE `(organization_id, code)`)
14. `subjects` (`id`, `department_id FK`, `code UNIQUE`, `name`, `credits`, `status`, `created_at`, `updated_at`)
15. `classes` (`id`, `department_id FK`, `subject_id FK`, `academic_term_id FK`, `code UNIQUE`, `name`, `status`, `created_at`, `updated_at`)
16. `class_students` (`class_id FK`, `student_id FK->users`, `enrolled_at`, `status`, PK `(class_id, student_id)`)
17. `teacher_assignments` (`id`, `class_id FK`, `teacher_id FK->users`, `role_in_class`, `assigned_at`, `status`, UNIQUE `(class_id, teacher_id)`)

#### Nhóm Audit & System cơ sở (2 bảng)
18. `audit_logs` (`id`, `actor_id FK nullable`, `actor_role`, `action_code`, `entity_type`, `entity_id`, `reason`, `before_json JSONB`, `after_json JSONB`, `ip_address`, `trace_id`, `created_at`) — Index `(entity_type, entity_id)`, `(actor_id, created_at DESC)`, `(trace_id)`.
19. `system_settings` (`key PK`, `value_json JSONB`, `category`, `description`, `updated_by FK`, `updated_at`).

---

### Migration `V2__questions_exams.sql` (13 bảng — Phase 4 / Slice 2)

20. `question_categories` (`id`, `subject_id FK`, `parent_id FK nullable`, `name`, `code`, `status`)
21. `questions` (`id`, `subject_id FK`, `category_id FK`, `question_type` [`SINGLE_CHOICE`,`MULTIPLE_CHOICE`,`TRUE_FALSE`], `difficulty` [`EASY`,`MEDIUM`,`HARD`], `current_version_no`, `default_points NUMERIC(6,2)`, `status` [`DRAFT`,`ACTIVE`,`ARCHIVED`], `owner_id FK->users`, `version`, `created_at`, `updated_at`)
22. `question_versions` (`id`, `question_id FK`, `version_no`, `content_text`, `explanation_text`, `points NUMERIC(6,2)`, `created_by FK`, `created_at`, UNIQUE `(question_id, version_no)`)
23. `question_options` (`id`, `question_id FK`, `sort_order`, `is_active`)
24. `question_option_versions` (`id`, `question_version_id FK`, `option_id FK->question_options`, `label_text`, `is_correct BOOLEAN`, `sort_order`, UNIQUE `(question_version_id, option_id)`)
25. `question_tags` (`id`, `question_id FK`, `tag_name`, UNIQUE `(question_id, tag_name)`)
26. `question_attachments` (`id`, `question_version_id FK`, `object_key`, `file_name`, `mime_type`, `size_bytes`, `created_at`)
27. `exam_templates` (`id`, `subject_id FK`, `name`, `blueprint_json JSONB`, `default_duration_minutes`, `created_by FK`, `status`, `created_at`)
28. `exam_policies` (`id`, `name`, `allow_back_navigation`, `allow_review_before_submit`, `require_face_verification`, `require_liveness`, `enable_continuous_ai`, `ai_check_interval_seconds`, `enable_browser_monitoring`, `require_fullscreen`, `allow_reconnect_resume`, `max_reconnect_grace_seconds`, `auto_submit_on_timeout`, `result_release_mode`, `capture_evidence_on_alert`, `created_by FK`, `created_at`)
29. `exams` (`id`, `subject_id FK`, `code UNIQUE`, `title`, `description`, `current_version_no`, `status` [`DRAFT`,`PUBLISHED`,`ARCHIVED`], `owner_id FK`, `version`, `created_at`, `updated_at`)
30. `exam_versions` (`id`, `exam_id FK`, `version_no`, `title_snapshot`, `duration_minutes`, `total_points NUMERIC(7,2)`, `passing_score NUMERIC(7,2)`, `shuffle_questions`, `shuffle_options`, `variant_count`, `policy_id FK->exam_policies`, `status` [`DRAFT`,`PUBLISHED`,`SUPERSEDED`], `published_at`, `published_by FK`, UNIQUE `(exam_id, version_no)`)
31. `exam_version_questions` (`id`, `exam_version_id FK`, `source_question_id FK`, `source_question_version_id FK`, `content_snapshot`, `explanation_snapshot`, `question_type`, `points NUMERIC(6,2)`, `display_order`, `variant_code`)
32. `exam_question_options` (`id`, `exam_version_question_id FK`, `source_option_id FK`, `label_snapshot`, `is_correct`, `display_order`)

---

### Migration `V3__sessions_attempts_scoring.sql` (13 bảng — Phase 5 / Slice 3)

33. `exam_sessions` (`id`, `class_id FK nullable`, `exam_version_id FK`, `code UNIQUE`, `title`, `checkin_open_at`, `starts_at`, `ends_at`, `duration_minutes`, `grace_period_seconds`, `max_attempts`, `status`, `active_policy_version_no`, `created_by FK`, `version`, `created_at`, `updated_at`)
34. `exam_session_students` (`id`, `session_id FK`, `student_id FK->users`, `access_status` [`ALLOWED`,`REMOVED`,`RETAKE_GRANTED`], `assigned_variant_code`, `assigned_at`, UNIQUE `(session_id, student_id)`)
35. `exam_session_proctors` (`id`, `session_id FK`, `user_id FK->users`, `role_type` [`TEACHER`,`PROCTOR`], `can_extend_time`, `can_pause_resume`, `assigned_at`, UNIQUE `(session_id, user_id)`)
36. `exam_session_policy_versions` (`id`, `session_id FK`, `version_no`, `policy_snapshot_json JSONB`, `change_reason`, `changed_by FK`, `created_at`, UNIQUE `(session_id, version_no)`)
37. `exam_attempts` (`id`, `session_id FK`, `exam_version_id FK`, `student_id FK->users`, `attempt_no`, `previous_attempt_id FK->exam_attempts nullable`, `status` [13 state §7], `checked_in_at`, `started_at`, `deadline_at`, `paused_at`, `accumulated_pause_seconds`, `extended_seconds`, `submitted_at`, `submission_type`, `last_heartbeat_at`, `risk_score NUMERIC(5,2)`, `version`, `created_at`, `updated_at`) — Index `(session_id, status)`, `(student_id, session_id)`.
38. `attempt_questions` (`id`, `attempt_id FK`, `exam_version_question_id FK`, `display_order`, `option_order_json JSONB`, `marked_for_review BOOLEAN DEFAULT FALSE`, UNIQUE `(attempt_id, exam_version_question_id)`)
39. `student_answers` (`id`, `attempt_id FK`, `exam_version_question_id FK`, `selected_option_ids_json JSONB`, `answer_version BIGINT`, `last_idempotency_key`, `saved_at`, `version`, UNIQUE `(attempt_id, exam_version_question_id)`)
40. `answer_history` (`id`, `attempt_id FK`, `exam_version_question_id FK`, `selected_option_ids_json JSONB`, `answer_version BIGINT`, `idempotency_key UNIQUE`, `client_sequence`, `recorded_at`) — Append-only.
41. `attempt_snapshots` (`id`, `attempt_id FK`, `snapshot_type` [`CHECKPOINT`,`PRE_RESET`,`SUBMIT`,`AUTO_SUBMIT`,`FORCE_SUBMIT`], `answers_snapshot_json JSONB`, `timer_snapshot_json JSONB`, `created_by FK nullable`, `created_at`)
42. `attempt_device_sessions` (`id`, `attempt_id FK`, `user_id FK`, `device_fingerprint`, `browser_family`, `browser_version`, `ip_address`, `is_active`, `connected_at`, `disconnected_at`)
43. `exam_results` (`id`, `attempt_id FK UNIQUE`, `session_id FK`, `exam_version_id FK`, `student_id FK`, `current_revision_no`, `raw_score NUMERIC(7,2)`, `final_score NUMERIC(7,2)`, `max_score NUMERIC(7,2)`, `passed BOOLEAN`, `is_published BOOLEAN DEFAULT FALSE`, `published_at`, `scored_at`)
44. `exam_result_details` (`id`, `result_id FK`, `exam_version_question_id FK`, `selected_option_ids_json JSONB`, `is_correct BOOLEAN`, `earned_points NUMERIC(6,2)`, `max_points NUMERIC(6,2)`, `grading_note`)
45. `result_revisions` (`id`, `result_id FK`, `revision_no`, `previous_score NUMERIC(7,2)`, `new_score NUMERIC(7,2)`, `adjustment_type` [`EXCLUDE_QUESTION`,`MULTI_CORRECT`,`AWARD_ALL`,`MANUAL_RECALC`], `reason`, `details_json JSONB`, `changed_by FK`, `created_at`)

---

### Migration `V4__face_liveness_ai.sql` (6 bảng — Phase 6 / Slice 4)

46. `model_registry` (`id`, `model_name`, `model_version`, `task_type` [`FACE_EMBEDDING`,`LIVENESS`], `license_type`, `default_threshold NUMERIC(5,4)`, `metrics_json JSONB`, `is_active`, `registered_at`, UNIQUE `(model_name, model_version)`)
47. `face_profiles` (`id`, `user_id FK UNIQUE`, `consent_accepted BOOLEAN NOT NULL`, `consent_version`, `consented_at`, `encrypted_embedding BYTEA NOT NULL`, `encryption_key_version SMALLINT NOT NULL`, `model_registry_id FK`, `quality_score NUMERIC(5,4)`, `status` [`ACTIVE`,`REVOKED`,`PURGED`], `retention_expires_at`, `created_at`, `updated_at`)
48. `face_profile_versions` (`id`, `face_profile_id FK`, `version_no`, `encrypted_embedding BYTEA`, `encryption_key_version`, `model_registry_id FK`, `quality_score`, `replaced_reason`, `created_at`)
49. `face_verification_logs` (`id`, `attempt_id FK nullable`, `user_id FK`, `phase` [`ENROLL`,`PRE_EXAM`,`CONTINUOUS`,`REVERIFY`], `model_registry_id FK`, `similarity_score NUMERIC(6,4)`, `threshold_used NUMERIC(6,4)`, `decision` [`VERIFIED`,`NOT_VERIFIED`,`RETRY_REQUIRED`,`MANUAL_REVIEW`,`SERVICE_UNAVAILABLE`], `quality_json JSONB`, `latency_ms`, `trace_id`, `created_at`)
50. `liveness_logs` (`id`, `verification_log_id FK nullable`, `attempt_id FK nullable`, `user_id FK`, `challenge_nonce UNIQUE`, `challenge_type` [`BLINK`,`TURN_LEFT`,`TURN_RIGHT`], `challenge_expires_at`, `passed BOOLEAN`, `liveness_score NUMERIC(6,4)`, `frame_count`, `latency_ms`, `created_at`)
51. `ai_inference_logs` (`id`, `trace_id`, `task`, `model_name`, `model_version`, `status`, `http_status`, `latency_ms`, `error_code`, `created_at`) — Tuyệt đối không lưu ảnh hay vector.

---

### Migration `V5__proctoring_evidence.sql` (4 bảng — Phase 7 / Slice 5)

52. `evidence_assets` (`id`, `attempt_id FK`, `session_id FK`, `asset_type` [`PROCTOR_SNAPSHOT`,`VERIFICATION_FAILURE`], `storage_bucket`, `object_key UNIQUE`, `mime_type`, `size_bytes`, `sha256_hash`, `status` [`ACTIVE`,`PURGED`], `retention_expires_at`, `purged_at`, `created_at`)
53. `proctoring_events` (`id`, `attempt_id FK`, `session_id FK`, `source` [`BROWSER`,`AI_CONTINUOUS`,`SYSTEM`], `event_type`, `severity` [`INFO`,`LOW`,`MEDIUM`,`HIGH`,`CRITICAL`], `client_timestamp`, `server_timestamp`, `duration_ms`, `sequence_no`, `metadata_json JSONB`, `evidence_asset_id FK nullable`) — Index `(attempt_id, server_timestamp DESC)`, `(session_id, severity)`.
54. `proctoring_alerts` (`id`, `attempt_id FK`, `session_id FK`, `alert_type`, `severity`, `signal_count`, `risk_contribution NUMERIC(5,2)`, `explanation_json JSONB`, `status` [`OPEN`,`ACKNOWLEDGED`,`FALSE_POSITIVE`,`CONFIRMED_REVIEW`], `first_seen_at`, `last_seen_at`, `evidence_asset_id FK nullable`)
55. `proctoring_reviews` (`id`, `alert_id FK nullable`, `attempt_id FK`, `reviewer_id FK->users`, `decision` [`FALSE_POSITIVE`,`NORMAL`,`NEEDS_FOLLOWUP`,`ESCALATE_INCIDENT`], `note`, `created_at`)

---

### Migration `V6__control_incidents_notifications.sql` (10 bảng — Phase 8 & 9 / Slice 6 & 7)

56. `attempt_extensions` (`id`, `attempt_id FK`, `session_id FK`, `scope` [`INDIVIDUAL`,`GROUP`,`SESSION`], `added_minutes`, `old_deadline_at`, `new_deadline_at`, `reason`, `actor_id FK`, `created_at`)
57. `attempt_interventions` (`id`, `attempt_id FK`, `session_id FK`, `action_type` [`PAUSE`,`RESUME`,`FORCE_SUBMIT`,`RESET`,`VOID`,`REOPEN`,`REISSUE_EXAM`,`RESHUFFLE`,`FORCE_REVERIFY`,`LOCK`,`UNLOCK`,`MESSAGE`], `reason`, `before_state_json JSONB`, `after_state_json JSONB`, `actor_id FK`, `incident_id FK nullable`, `created_at`)
58. `exam_incidents` (`id`, `session_id FK`, `attempt_id FK nullable`, `student_id FK nullable`, `incident_type`, `severity`, `status` [7 state §5.L], `summary`, `description`, `reported_by FK nullable`, `opened_at`, `resolved_at`, `closed_at`, `closed_by FK nullable`, `resolution_summary`, `version`, `updated_at`)
59. `incident_events` (`id`, `incident_id FK`, `event_type`, `note`, `evidence_asset_id FK nullable`, `actor_id FK nullable`, `created_at`)
60. `incident_assignments` (`id`, `incident_id FK`, `assignee_id FK->users`, `assigned_by FK`, `assigned_at`, `unassigned_at`)
61. `incident_actions` (`id`, `incident_id FK`, `action_code`, `note`, `actor_id FK`, `created_at`)
62. `recovery_actions` (`id`, `incident_id FK nullable`, `attempt_id FK`, `recovery_type` [`RECONNECT`,`REISSUE_AUTH`,`RESUME`,`EXTEND`,`REVERIFY`,`RESTORE_SNAPSHOT`,`RESET`,`REISSUE_EXAM`,`VOID`,`FORCE_SUBMIT`], `outcome` [`SUCCESS`,`FAILED`], `details_json JSONB`, `actor_id FK nullable`, `created_at`)
63. `notifications` (`id`, `recipient_id FK->users`, `channel` [`IN_APP`,`EMAIL`], `notification_type`, `title`, `body`, `action_url`, `is_read BOOLEAN DEFAULT FALSE`, `read_at`, `sent_at`, `delivery_status`, `created_at`)
64. `report_exports` (`id`, `report_type` [`EXAM_RESULTS`,`PROCTORING_SUMMARY`,`RECOVERY_REPORT`,`AUDIT_EXPORT`], `filters_json JSONB`, `format` [`CSV`,`XLSX`,`PDF`], `status` [`PENDING`,`READY`,`FAILED`], `object_key`, `requested_by FK`, `created_at`, `completed_at`)
65. `background_job_logs` (`id`, `job_name`, `started_at`, `finished_at`, `status` [`RUNNING`,`SUCCESS`,`FAILED`], `processed_count`, `summary_json JSONB`, `error_code`)

---

### Migration `V7__attempt_integrity.sql` (toàn vẹn lượt thi)

- `exam_session_students`: thêm trạng thái `LOCKED` (khóa tạm, mở lại được) và cột `status_before_lock`; `REMOVED` chỉ còn nghĩa là đã gỡ khỏi ca.
- `exam_attempts`: thêm `reverify_requested_at`, `reverify_reason` cho yêu cầu xác thực lại giữa giờ.
- `attempt_interventions.action_type`: thêm `CONFIRM_IDENTITY` khi giám thị xác nhận danh tính trực tiếp.
- `result_revisions.adjustment_type`: thêm `RESUBMISSION` khi bài đã mở lại được nộp và chấm lại; `changed_by` được phép `NULL` khi hệ thống tự nộp.
- Bảng mới `session_grading_adjustments`: sửa điểm do câu hỏi lỗi gắn với ca thi, áp dụng cả cho bài nộp sau.

### Migration `V8__retake_and_pause_origin.sql` (lượt thi lại, nguồn gốc tạm dừng)

- `exam_attempts.paused_with_session`: `TRUE` khi bị dừng cùng cả ca, `FALSE` khi giám thị dừng riêng thí sinh. Tiếp tục ca chỉ mở lại các lượt `TRUE`.
- `RETAKE_GRANTED` được dùng hết ngay khi thí sinh vào lượt thi lại (về `ALLOWED`); dữ liệu cũ đã dùng quyền này được chuyển tương ứng.
