import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { ArrowLeft, Eye, Image as ImageIcon, RefreshCw } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  DataTable,
  Drawer,
  ErrorState,
  FormField,
  InlineAlert,
  Input,
  LoadingState,
  Select,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { authTokenStore } from '@/lib/auth-storage';
import { extractUserError } from '@/lib/error-messages';
import {
  createSessionStompClient,
  proctoringApi,
  type AlertStatus,
  type AlertView,
  type MonitoredStudentItem,
  type ReviewDecision,
  type SessionMonitorResponse,
  type SeverityLevel,
} from './proctoring.api';

const ATTEMPT_STATUS_LABELS: Record<string, { label: string; tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger' }> = {
  NOT_STARTED: { label: 'Chưa vào thi', tone: 'neutral' },
  AUTHENTICATING: { label: 'Đang xác thực', tone: 'info' },
  READY: { label: 'Sẵn sàng', tone: 'info' },
  IN_PROGRESS: { label: 'Đang làm bài', tone: 'success' },
  PAUSED: { label: 'Tạm dừng', tone: 'warning' },
  INTERRUPTED: { label: 'Gián đoạn', tone: 'warning' },
  RECONNECTING: { label: 'Đang kết nối lại', tone: 'info' },
  REQUIRES_REVIEW: { label: 'Chờ giám thị', tone: 'warning' },
  SUBMITTED: { label: 'Đã nộp bài', tone: 'neutral' },
  AUTO_SUBMITTED: { label: 'Hết giờ nộp', tone: 'neutral' },
  VOIDED: { label: 'Đã hủy lượt', tone: 'danger' },
  RESET: { label: 'Đã đặt lại', tone: 'neutral' },
  EXPIRED: { label: 'Hết hạn', tone: 'neutral' },
};

const SEVERITY_TONE: Record<SeverityLevel, { label: string; tone: 'neutral' | 'info' | 'warning' | 'danger' }> = {
  INFO: { label: 'Thông tin', tone: 'neutral' },
  LOW: { label: 'Thấp', tone: 'info' },
  MEDIUM: { label: 'Trung bình', tone: 'warning' },
  HIGH: { label: 'Cao', tone: 'danger' },
  CRITICAL: { label: 'Rất cao', tone: 'danger' },
};

const ALERT_STATUS_LABEL: Record<AlertStatus, string> = {
  OPEN: 'Chờ xem xét',
  ACKNOWLEDGED: 'Đã ghi nhận',
  FALSE_POSITIVE: 'Báo nhầm (đã loại)',
  CONFIRMED_REVIEW: 'Đã xác nhận xem xét',
};

const SIGNAL_TYPE_LABELS: Record<string, string> = {
  FOCUS_LOSS_REPEATED: 'Rời tab / Mất tiêu điểm lặp lại',
  FULLSCREEN_EXIT_REPEATED: 'Thoát chế độ toàn màn hình',
  CAMERA_DISCONNECTED: 'Camera bị ngắt kết nối',
  CAMERA_OBSTRUCTED: 'Camera bị che khuất / quá tối',
  NO_FACE_PERSISTENT: 'Không thấy khuôn mặt liên tiếp',
  MULTIPLE_FACES_PERSISTENT: 'Nhiều khuôn mặt trong khung hình',
  IDENTITY_MISMATCH: 'Khuôn mặt chưa khớp mẫu đăng ký',
  DEVTOOLS_HEURISTIC: 'Tín hiệu phụ mở DevTools (heuristic)',
  CLIPBOARD_OR_SHORTCUT_REPEATED: 'Sao chép/dán hoặc phím tắt lặp lại',
};

function EvidencePreview({ evidenceId }: { evidenceId: string }) {
  const [url, setUrl] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const loadSignedUrl = async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await proctoringApi.getEvidenceAccessUrl(evidenceId);
      setUrl(res.url);
    } catch (err) {
      setError(extractUserError(err).message);
    } finally {
      setLoading(false);
    }
  };

  if (url) {
    return (
      <div className="space-y-1.5 pt-2">
        <img
          src={url}
          alt="Ảnh bằng chứng giám sát"
          className="max-h-48 border border-line object-contain bg-subtle"
          onError={() => {
            setUrl(null);
            setError('Liên kết xem ảnh đã hết hạn (60 giây). Bấm tải lại để xem.');
          }}
        />
        <div className="text-[11px] text-muted">Liên kết có hiệu lực 60 giây và đã ghi nhật ký kiểm toán.</div>
      </div>
    );
  }

  return (
    <div className="pt-2 space-y-1.5">
      {error ? <InlineAlert tone="warning" message={error} /> : null}
      <Button variant="secondary" size="sm" loading={loading} onClick={() => void loadSignedUrl()}>
        <ImageIcon className="h-3.5 w-3.5" aria-hidden="true" />
        <span>Xem ảnh bằng chứng (60s)</span>
      </Button>
    </div>
  );
}

export function ProctorMonitorPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
  const navigate = useNavigate();
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const accessToken = authTokenStore.getAccessToken();
  const user = useAuthStore((s) => s.user);

  const [wsConnected, setWsConnected] = useState(false);
  const [search, setSearch] = useState('');
  const [onlyWithAlerts, setOnlyWithAlerts] = useState(false);

  // Drawer stays open across realtime updates (NR-03 table stability)
  const [selectedAttemptId, setSelectedAttemptId] = useState<string | null>(null);
  const [drawerTab, setDrawerTab] = useState('alerts');

  // Inline review state per alert
  const [reviewingAlertId, setReviewingAlertId] = useState<string | null>(null);
  const [reviewDecision, setReviewDecision] = useState<ReviewDecision>('FALSE_POSITIVE');
  const [reviewNote, setReviewNote] = useState('');

  const monitorQuery = useQuery({
    queryKey: ['proctor-monitor', sessionId],
    queryFn: () => proctoringApi.getSessionMonitor(sessionId!),
    enabled: Boolean(sessionId),
  });

  const timelineQuery = useQuery({
    queryKey: ['proctor-timeline', selectedAttemptId],
    queryFn: () => proctoringApi.getAttemptTimeline(selectedAttemptId!),
    enabled: Boolean(selectedAttemptId),
  });

  // Live STOMP WebSocket subscription — updates cache in-place without resetting scroll or closing drawer
  useEffect(() => {
    if (!sessionId || !accessToken) return;

    const client = createSessionStompClient({
      accessToken,
      sessionId,
      onConnected: () => setWsConnected(true),
      onDisconnected: () => setWsConnected(false),
      onStudentStatus: (msg) => {
        queryClient.setQueryData<SessionMonitorResponse>(['proctor-monitor', sessionId], (prev) => {
          if (!prev) return prev;
          const nextStudents = prev.students.map((st) =>
            st.studentId === msg.studentId
              ? {
                  ...st,
                  attemptId: msg.attemptId,
                  attemptStatus: msg.attemptStatus,
                  riskScore: msg.riskScore,
                  openAlertCount: msg.openAlertCount,
                  latestSignalType: msg.latestSignalType ?? st.latestSignalType,
                  latestSignalAt: msg.timestamp,
                }
              : st,
          );
          const totalOpen = nextStudents.reduce((acc, s) => acc + s.openAlertCount, 0);
          return { ...prev, openAlertCount: totalOpen, students: nextStudents };
        });
        if (selectedAttemptId && selectedAttemptId === msg.attemptId) {
          void queryClient.invalidateQueries({ queryKey: ['proctor-timeline', selectedAttemptId] });
        }
      },
      onAlert: (msg) => {
        queryClient.setQueryData<SessionMonitorResponse>(['proctor-monitor', sessionId], (prev) => {
          if (!prev) return prev;
          const rest = prev.recentAlerts.filter((a) => a.id !== msg.alert.id);
          return { ...prev, recentAlerts: [msg.alert, ...rest].slice(0, 30) };
        });
        if (selectedAttemptId && selectedAttemptId === msg.attemptId) {
          void queryClient.invalidateQueries({ queryKey: ['proctor-timeline', selectedAttemptId] });
        }
      },
    });

    return () => {
      setWsConnected(false);
      void client.deactivate();
    };
  }, [sessionId, accessToken, queryClient, selectedAttemptId]);

  const reviewMutation = useMutation({
    mutationFn: ({ alertId, decision, note }: { alertId: string; decision: ReviewDecision; note: string }) =>
      proctoringApi.reviewAlert(alertId, decision, note),
    onSuccess: () => {
      notify('Đã lưu kết quả xem xét tín hiệu.', 'success');
      setReviewingAlertId(null);
      setReviewNote('');
      void queryClient.invalidateQueries({ queryKey: ['proctor-monitor', sessionId] });
      if (selectedAttemptId) {
        void queryClient.invalidateQueries({ queryKey: ['proctor-timeline', selectedAttemptId] });
      }
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const filteredStudents = useMemo(() => {
    const list = monitorQuery.data?.students ?? [];
    const q = search.trim().toLowerCase();
    return list.filter((s) => {
      if (onlyWithAlerts && s.openAlertCount === 0 && s.riskScore <= 0) return false;
      if (!q) return true;
      return (
        s.fullName.toLowerCase().includes(q) ||
        s.username.toLowerCase().includes(q) ||
        (s.studentCode ?? '').toLowerCase().includes(q)
      );
    });
  }, [monitorQuery.data?.students, search, onlyWithAlerts]);

  const columns = useMemo<ColumnDef<MonitoredStudentItem>[]>(
    () => [
      {
        accessorKey: 'fullName',
        header: 'Thí sinh',
        cell: ({ row }) => (
          <div>
            <div className="text-[13px] font-medium text-ink">{row.original.fullName}</div>
            <div className="text-[11px] text-muted">
              {row.original.username} {row.original.studentCode ? `· ${row.original.studentCode}` : ''} · Mã {row.original.assignedVariantCode}
            </div>
          </div>
        ),
      },
      {
        accessorKey: 'attemptStatus',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const meta = ATTEMPT_STATUS_LABELS[row.original.attemptStatus] ?? {
            label: row.original.attemptStatus,
            tone: 'neutral' as const,
          };
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        accessorKey: 'riskScore',
        header: 'Điểm rủi ro',
        cell: ({ row }) => {
          const score = Number(row.original.riskScore ?? 0);
          return (
            <span
              className={`tabular-nums text-[13px] font-semibold ${
                score >= 40 ? 'text-status-danger' : score >= 15 ? 'text-status-warning' : 'text-ink'
              }`}
            >
              {score.toFixed(0)} / 100
            </span>
          );
        },
      },
      {
        accessorKey: 'openAlertCount',
        header: 'Tín hiệu mở',
        cell: ({ row }) => (
          <span className={`tabular-nums text-[13px] ${row.original.openAlertCount > 0 ? 'font-medium text-status-warning' : 'text-muted'}`}>
            {row.original.openAlertCount}
          </span>
        ),
      },
      {
        accessorKey: 'latestSignalType',
        header: 'Tín hiệu gần nhất',
        cell: ({ row }) => (
          <div className="text-[12px] text-muted">
            <div>{row.original.latestSignalType ? (SIGNAL_TYPE_LABELS[row.original.latestSignalType] ?? row.original.latestSignalType) : '—'}</div>
            {row.original.latestSignalAt ? (
              <div className="tabular-nums text-[11px]">{new Date(row.original.latestSignalAt).toLocaleTimeString('vi-VN')}</div>
            ) : null}
          </div>
        ),
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) =>
          row.original.attemptId ? (
            <Button
              variant="secondary"
              size="sm"
              onClick={() => {
                setSelectedAttemptId(row.original.attemptId);
                setDrawerTab('alerts');
                setReviewingAlertId(null);
              }}
            >
              <Eye className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Xem chi tiết</span>
            </Button>
          ) : (
            <span className="text-[12px] text-muted">—</span>
          ),
      },
    ],
    [],
  );

  if (monitorQuery.isLoading) {
    return (
      <RoleShell pageTitle="Giám sát ca thi">
        <LoadingState message="Đang tải dữ liệu giám sát ca thi..." />
      </RoleShell>
    );
  }

  if (monitorQuery.error || !monitorQuery.data) {
    return (
      <RoleShell pageTitle="Giám sát ca thi">
        <ErrorState
          message={monitorQuery.error ? extractUserError(monitorQuery.error).message : 'Không tải được dữ liệu giám sát.'}
          onRetry={() => void monitorQuery.refetch()}
        />
      </RoleShell>
    );
  }

  const data = monitorQuery.data;
  const canReview = Boolean(user?.permissions.includes('PROCTORING_REVIEW'));

  return (
    <RoleShell
      pageTitle={`Giám sát — ${data.sessionCode}`}
      pageActions={
        <div className="flex items-center gap-2">
          <Button variant="ghost" size="sm" onClick={() => navigate('/proctor/sessions')}>
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Danh sách ca</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => void monitorQuery.refetch()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
        </div>
      }
    >
      {/* Block 1: Single-line flat summary strip + filter bar */}
      <div className="mb-4 border border-line bg-page divide-y divide-line">
        <div className="flex flex-wrap items-center justify-between gap-4 px-4 py-2.5 text-[13px]">
          <div className="flex flex-wrap items-center gap-4">
            <span className="font-medium text-ink">{data.sessionTitle}</span>
            <span className="text-line">|</span>
            <span className="tabular-nums text-muted">
              Đang thi: <strong className="text-ink">{data.inProgressCount}</strong>
            </span>
            <span className="tabular-nums text-muted">
              Đã nộp: <strong className="text-ink">{data.submittedCount}</strong>
            </span>
            <span className="tabular-nums text-muted">
              Chờ duyệt: <strong className="text-ink">{data.requiresReviewCount}</strong>
            </span>
            <span className="tabular-nums text-muted">
              Tín hiệu cần xem: <strong className="text-status-warning">{data.openAlertCount}</strong>
            </span>
          </div>
          <StatusTag
            tone={wsConnected ? 'success' : 'warning'}
            label={wsConnected ? 'Trực tiếp' : 'Đang đồng bộ lại'}
          />
        </div>

        <div className="flex flex-wrap items-center gap-4 px-4 py-2.5 bg-subtle">
          <div className="w-full sm:w-72">
            <Input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Tìm tên, tài khoản hoặc mã SV..."
              aria-label="Tìm thí sinh"
            />
          </div>
          <label className="flex items-center gap-2 text-[13px] text-ink cursor-pointer">
            <Checkbox checked={onlyWithAlerts} onChange={(e) => setOnlyWithAlerts(e.target.checked)} />
            <span>Chỉ hiện thí sinh có tín hiệu bất thường</span>
          </label>
        </div>
      </div>

      {/* Block 2: Live Student Monitoring Table */}
      <DataTable
        columns={columns}
        data={filteredStudents}
        emptyMessage="Không có thí sinh nào khớp bộ lọc hiện tại."
      />

      {/* Student Proctoring Detail Drawer */}
      <Drawer
        open={Boolean(selectedAttemptId)}
        onClose={() => setSelectedAttemptId(null)}
        title={timelineQuery.data ? `Giám sát — ${timelineQuery.data.studentName}` : 'Chi tiết giám sát'}
        widthClass="max-w-2xl"
      >
        {timelineQuery.isLoading ? (
          <LoadingState message="Đang tải dòng thời gian giám sát..." />
        ) : timelineQuery.error || !timelineQuery.data ? (
          <ErrorState
            message={timelineQuery.error ? extractUserError(timelineQuery.error).message : 'Không tải được chi tiết.'}
            onRetry={() => void timelineQuery.refetch()}
          />
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between border border-line bg-subtle px-3.5 py-2.5 text-[13px]">
              <div>
                <span className="text-muted">Điểm rủi ro tổng hợp: </span>
                <strong className="tabular-nums text-ink">{Number(timelineQuery.data.riskScore).toFixed(0)} / 100</strong>
              </div>
              <span className="text-[12px] text-muted">Tín hiệu bất thường cần xem xét</span>
            </div>

            <Tabs
              activeId={drawerTab}
              onChange={setDrawerTab}
              items={[
                { id: 'alerts', label: `Cảnh báo (${timelineQuery.data.alerts.length})` },
                { id: 'events', label: `Dòng thời gian (${timelineQuery.data.events.length})` },
              ]}
            />

            {drawerTab === 'alerts' ? (
              <div className="space-y-3">
                {timelineQuery.data.alerts.length === 0 ? (
                  <div className="border border-line p-4 text-center text-[13px] text-muted">
                    Chưa ghi nhận tín hiệu cảnh báo nào cho lượt thi này.
                  </div>
                ) : (
                  timelineQuery.data.alerts.map((alert: AlertView) => {
                    const sev = SEVERITY_TONE[alert.severity];
                    const exp = alert.explanation ?? {};
                    const isReviewing = reviewingAlertId === alert.id;
                    return (
                      <div key={alert.id} className="border border-line bg-page p-3.5 space-y-2 text-[13px]">
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-medium text-ink">
                            {SIGNAL_TYPE_LABELS[alert.alertType] ?? alert.alertType}
                          </span>
                          <StatusTag tone={sev.tone} label={sev.label} />
                        </div>

                        <div className="text-[12px] text-muted">
                          {typeof exp.summary === 'string' ? exp.summary : 'Tín hiệu bất thường cần giám thị xem xét.'}
                        </div>

                        <div className="flex flex-wrap items-center gap-4 border-t border-line pt-2 text-[12px] text-muted tabular-nums">
                          <span>Số lần: {alert.signalCount}</span>
                          <span>
                            Đóng góp điểm rủi ro:{' '}
                            <strong className={alert.status === 'FALSE_POSITIVE' ? 'line-through text-muted' : 'text-ink'}>
                              +{Number(alert.riskContribution).toFixed(0)}
                            </strong>
                          </span>
                          <span>Trạng thái: {ALERT_STATUS_LABEL[alert.status]}</span>
                        </div>

                        {alert.evidenceAssetId ? <EvidencePreview evidenceId={alert.evidenceAssetId} /> : null}

                        {canReview ? (
                          isReviewing ? (
                            <div className="border-t border-line pt-3 space-y-2.5 bg-subtle p-3">
                              <FormField label="Kết luận xem xét" htmlFor={`rev-dec-${alert.id}`} required>
                                <Select
                                  id={`rev-dec-${alert.id}`}
                                  value={reviewDecision}
                                  onChange={(e) => setReviewDecision(e.target.value as ReviewDecision)}
                                >
                                  <option value="FALSE_POSITIVE">Báo nhầm (False Positive — trừ điểm rủi ro)</option>
                                  <option value="NORMAL">Bình thường (đã xác minh ổn định)</option>
                                  <option value="NEEDS_FOLLOWUP">Cần theo dõi thêm</option>
                                  <option value="ESCALATE_INCIDENT">Chuyển lập biên bản sự cố</option>
                                </Select>
                              </FormField>
                              <FormField label="Ghi chú giám thị" htmlFor={`rev-note-${alert.id}`} required>
                                <Input
                                  id={`rev-note-${alert.id}`}
                                  value={reviewNote}
                                  onChange={(e) => setReviewNote(e.target.value)}
                                  placeholder="Nhập nhận xét ngắn gọn..."
                                />
                              </FormField>
                              <div className="flex justify-end gap-2">
                                <Button variant="secondary" size="sm" onClick={() => setReviewingAlertId(null)}>
                                  Hủy
                                </Button>
                                <Button
                                  variant="primary"
                                  size="sm"
                                  disabled={reviewNote.trim().length < 3}
                                  loading={reviewMutation.isPending}
                                  onClick={() =>
                                    reviewMutation.mutate({
                                      alertId: alert.id,
                                      decision: reviewDecision,
                                      note: reviewNote.trim(),
                                    })
                                  }
                                >
                                  Lưu đánh giá
                                </Button>
                              </div>
                            </div>
                          ) : (
                            <div className="pt-1">
                              <Button
                                variant="secondary"
                                size="sm"
                                onClick={() => {
                                  setReviewingAlertId(alert.id);
                                  setReviewDecision('FALSE_POSITIVE');
                                  setReviewNote('');
                                }}
                              >
                                Đánh giá tín hiệu
                              </Button>
                            </div>
                          )
                        ) : null}
                      </div>
                    );
                  })
                )}
              </div>
            ) : (
              <div className="border border-line divide-y divide-line">
                {timelineQuery.data.events.length === 0 ? (
                  <div className="p-4 text-center text-[13px] text-muted">Chưa có sự kiện nào được ghi nhận.</div>
                ) : (
                  timelineQuery.data.events.map((ev) => {
                    const sev = SEVERITY_TONE[ev.severity];
                    return (
                      <div key={ev.id} className="flex items-center justify-between px-3 py-2 text-[12px]">
                        <div>
                          <span className="font-mono text-ink">{ev.eventType}</span>
                          <span className="ml-2 text-muted">({ev.source})</span>
                          {ev.durationMs ? <span className="ml-2 text-muted tabular-nums">{Math.round(ev.durationMs / 1000)}s</span> : null}
                        </div>
                        <div className="flex items-center gap-3">
                          <StatusTag tone={sev.tone} label={sev.label} />
                          <span className="tabular-nums text-muted">
                            {new Date(ev.serverTimestamp).toLocaleTimeString('vi-VN')}
                          </span>
                        </div>
                      </div>
                    );
                  })
                )}
              </div>
            )}
          </div>
        )}
      </Drawer>
    </RoleShell>
  );
}
