import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Eye, Image as ImageIcon, RefreshCw } from 'lucide-react';
import { useParams } from 'react-router-dom';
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
  SummaryStrip,
  Tabs,
  useToast,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { authTokenStore } from '@/lib/auth-storage';
import { extractUserError } from '@/lib/error-messages';
import { formatTime } from '@/lib/format';
import {
  ALERT_STATUS_LABELS,
  INTERVENTION_LABELS,
  PROCTORING_ALERT_LABELS,
  PROCTORING_EVENT_LABELS,
  PROCTORING_SOURCE_LABELS,
  labelOf,
} from '@/lib/labels';
import {
  createSessionStompClient,
  proctoringApi,
  type AlertView,
  type MonitoredStudentItem,
  type ReviewDecision,
  type SessionMonitorResponse,
} from './proctoring.api';
import { SIGNAL_SEVERITY_META } from './severity';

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

/** Tín hiệu gần nhất là mã cảnh báo khi tải trang, nhưng là mã sự kiện hoặc can thiệp khi cập nhật trực tiếp. */
const LATEST_SIGNAL_LABELS = {
  ...INTERVENTION_LABELS,
  REVERIFY_PASSED: 'Đã xác thực lại',
  REVERIFY_FAILED: 'Xác thực lại chưa đạt',
  ...PROCTORING_EVENT_LABELS,
  ...PROCTORING_ALERT_LABELS,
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
        <div className="text-[12px] leading-4 text-muted">Liên kết có hiệu lực 60 giây và đã ghi nhật ký kiểm toán.</div>
      </div>
    );
  }

  return (
    <div className="pt-2 space-y-1.5">
      {error ? <InlineAlert tone="warning" message={error} /> : null}
      <Button variant="secondary" size="sm" loading={loading} onClick={() => void loadSignedUrl()}>
        <ImageIcon className="h-4 w-4" aria-hidden="true" />
        <span>Xem ảnh bằng chứng (60s)</span>
      </Button>
    </div>
  );
}

export function ProctorMonitorPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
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
            <div className="font-medium">{row.original.fullName}</div>
            <div className="text-[12px] leading-4 text-muted">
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
            label: 'Khác',
            tone: 'neutral' as const,
          };
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        accessorKey: 'riskScore',
        header: 'Điểm rủi ro',
        meta: { align: 'right' },
        cell: ({ row }) => {
          const score = Number(row.original.riskScore ?? 0);
          return (
            <span className={score >= 40 ? 'font-semibold text-status-danger' : 'font-semibold'}>
              {score.toFixed(0)} / 100
            </span>
          );
        },
      },
      {
        accessorKey: 'openAlertCount',
        header: 'Tín hiệu mở',
        meta: { align: 'right' },
        cell: ({ row }) => (
          <span className={row.original.openAlertCount > 0 ? 'font-medium' : 'text-muted'}>
            {row.original.openAlertCount}
          </span>
        ),
      },
      {
        accessorKey: 'latestSignalType',
        header: 'Tín hiệu gần nhất',
        cell: ({ row }) => (
          <div>
            <div>{labelOf(LATEST_SIGNAL_LABELS, row.original.latestSignalType)}</div>
            {row.original.latestSignalAt ? (
              <div className="text-[12px] leading-4 text-muted">{formatTime(row.original.latestSignalAt, true)}</div>
            ) : null}
          </div>
        ),
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) =>
          row.original.attemptId ? (
            <div className="flex items-center justify-end gap-1">
              <Button
                variant="secondary"
                size="row"
                onClick={() => {
                  setSelectedAttemptId(row.original.attemptId);
                  setDrawerTab('alerts');
                  setReviewingAlertId(null);
                }}
              >
                <Eye className="h-4 w-4" aria-hidden="true" />
                <span>Xem chi tiết</span>
              </Button>
            </div>
          ) : (
            <span className="text-muted">—</span>
          ),
      },
    ],
    [],
  );

  if (!monitorQuery.data) {
    return (
      <RoleShell pageTitle="Giám sát ca thi" back="/proctor/sessions">
        {monitorQuery.isLoading ? (
          <LoadingState message="Đang tải dữ liệu giám sát ca thi..." />
        ) : (
          <ErrorState
            message={monitorQuery.error ? extractUserError(monitorQuery.error).message : 'Không tải được dữ liệu giám sát.'}
            onRetry={() => void monitorQuery.refetch()}
          />
        )}
      </RoleShell>
    );
  }

  const data = monitorQuery.data;
  // Lần tải mới bị lỗi thì vẫn giữ số liệu cũ, nhưng không được báo là trực tiếp.
  const isLive = wsConnected && !monitorQuery.isError;
  const canReview = Boolean(user?.permissions.includes('PROCTORING_REVIEW'));

  return (
    <RoleShell
      pageTitle={`Giám sát — ${data.sessionCode}`}
      titleMeta={data.sessionTitle}
      back="/proctor/sessions"
      pageActions={
        <Button variant="secondary" size="sm" onClick={() => void monitorQuery.refetch()}>
          <RefreshCw className="h-4 w-4" aria-hidden="true" />
          <span>Làm mới</span>
        </Button>
      }
    >
      <div className="space-y-4">
        <SummaryStrip
          items={[
            { label: 'Đang thi', value: data.inProgressCount },
            { label: 'Đã nộp', value: data.submittedCount },
            { label: 'Chờ duyệt', value: data.requiresReviewCount },
            { label: 'Tín hiệu cần xem', value: data.openAlertCount },
          ]}
          end={<StatusTag tone={isLive ? 'success' : 'warning'} label={isLive ? 'Trực tiếp' : 'Đang đồng bộ lại'} />}
        />

        <DataTable
          columns={columns}
          data={filteredStudents}
          getRowId={(student) => student.studentId}
          emptyMessage="Không có thí sinh nào khớp bộ lọc hiện tại."
          searchValue={search}
          onSearchChange={setSearch}
          searchLabel="Tìm thí sinh"
          searchPlaceholder="Tìm tên, tài khoản hoặc mã SV..."
          filterSlot={
            <Checkbox
              label="Chỉ hiện thí sinh có tín hiệu bất thường"
              checked={onlyWithAlerts}
              onChange={(e) => setOnlyWithAlerts(e.target.checked)}
            />
          }
        />
      </div>

      {/* Student Proctoring Detail Drawer */}
      <Drawer
        open={Boolean(selectedAttemptId)}
        onClose={() => setSelectedAttemptId(null)}
        title={timelineQuery.data ? `Giám sát — ${timelineQuery.data.studentName}` : 'Chi tiết giám sát'}
        widthClass="max-w-2xl"
      >
        {timelineQuery.isLoading ? (
          <LoadingState bare message="Đang tải dòng thời gian giám sát..." />
        ) : !timelineQuery.data ? (
          <ErrorState
            bare
            message={timelineQuery.error ? extractUserError(timelineQuery.error).message : 'Không tải được chi tiết.'}
            onRetry={() => void timelineQuery.refetch()}
          />
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between gap-3 border border-line bg-subtle px-3 py-2.5 text-[13px]">
              <div>
                <span className="text-muted">Điểm rủi ro tổng hợp: </span>
                <strong className="tabular-nums text-ink">{Number(timelineQuery.data.riskScore).toFixed(0)} / 100</strong>
              </div>
              <span className="text-[12px] leading-4 text-muted">Tín hiệu bất thường cần xem xét</span>
            </div>

            <Tabs
              activeId={drawerTab}
              onChange={setDrawerTab}
              items={[
                { id: 'alerts', label: 'Cảnh báo', count: timelineQuery.data.alerts.length },
                { id: 'events', label: 'Dòng thời gian', count: timelineQuery.data.events.length },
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
                    const sev = SIGNAL_SEVERITY_META[alert.severity];
                    const exp = alert.explanation ?? {};
                    const isReviewing = reviewingAlertId === alert.id;
                    return (
                      <div key={alert.id} className="border border-line bg-page p-3 space-y-2 text-[13px]">
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-medium text-ink">{labelOf(PROCTORING_ALERT_LABELS, alert.alertType)}</span>
                          <StatusTag tone={sev.tone} label={sev.label} />
                        </div>

                        <div className="text-muted">
                          {typeof exp.summary === 'string' ? exp.summary : 'Tín hiệu bất thường cần giám thị xem xét.'}
                        </div>

                        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-2 text-[12px] leading-4 text-muted tabular-nums">
                          <span>Số lần: {alert.signalCount}</span>
                          <span>
                            Đóng góp điểm rủi ro:{' '}
                            <strong className={alert.status === 'FALSE_POSITIVE' ? 'line-through text-muted' : 'text-ink'}>
                              +{Number(alert.riskContribution).toFixed(0)}
                            </strong>
                          </span>
                          <span>Trạng thái: {labelOf(ALERT_STATUS_LABELS, alert.status)}</span>
                        </div>

                        {alert.evidenceAssetId ? <EvidencePreview evidenceId={alert.evidenceAssetId} /> : null}

                        {canReview ? (
                          isReviewing ? (
                            <div className="border-t border-line pt-3 space-y-3">
                              <FormField label="Kết luận xem xét" htmlFor={`rev-dec-${alert.id}`} required>
                                <Select
                                  id={`rev-dec-${alert.id}`}
                                  value={reviewDecision}
                                  onChange={(e) => setReviewDecision(e.target.value as ReviewDecision)}
                                >
                                  <option value="FALSE_POSITIVE">Báo nhầm (trừ điểm rủi ro)</option>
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
                    const sev = SIGNAL_SEVERITY_META[ev.severity];
                    return (
                      <div key={ev.id} className="flex items-center justify-between gap-3 px-3 py-2 text-[13px]">
                        <div>
                          <span className="text-ink">{labelOf(PROCTORING_EVENT_LABELS, ev.eventType)}</span>
                          <span className="ml-2 text-[12px] text-muted">({labelOf(PROCTORING_SOURCE_LABELS, ev.source)})</span>
                          {ev.durationMs ? <span className="ml-2 text-[12px] text-muted tabular-nums">{Math.round(ev.durationMs / 1000)}s</span> : null}
                        </div>
                        <div className="flex items-center gap-3">
                          <StatusTag tone={sev.tone} label={sev.label} />
                          <span className="text-[12px] text-muted tabular-nums">{formatTime(ev.serverTimestamp, true)}</span>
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
