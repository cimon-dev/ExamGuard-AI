import { Children, useEffect, useMemo, useState, type ReactNode } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import {
  Clock,
  Eye,
  Lock,
  MessageSquare,
  Pause,
  Play,
  RefreshCw,
  RotateCcw,
  ScanFace,
  Shuffle,
  Unlock,
} from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  DataTable,
  Dialog,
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
  Textarea,
  useToast,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { examsApi } from '@/features/exams/exams.api';
import { incidentsApi } from '@/features/incidents/incidents.api';
import { proctoringApi } from '@/features/proctoring/proctoring.api';
import { SIGNAL_SEVERITY_META } from '@/features/proctoring/severity';
import { sessionsApi } from '@/features/sessions/sessions.api';
import { authTokenStore } from '@/lib/auth-storage';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime, formatTime } from '@/lib/format';
import {
  EXTENSION_SCOPE_LABELS,
  INCIDENT_STATUS_LABELS,
  INTERVENTION_LABELS,
  PROCTORING_ALERT_LABELS,
  SNAPSHOT_LABELS,
  labelOf,
} from '@/lib/labels';
import {
  controlApi,
  createControlSessionStompClient,
  type ControlStudentRow,
} from './control.api';

const ATTEMPT_STATUS_META: Record<
  string,
  { label: string; tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger' }
> = {
  NOT_STARTED: { label: 'Chưa vào thi', tone: 'neutral' },
  AUTHENTICATING: { label: 'Đang xác thực', tone: 'info' },
  READY: { label: 'Sẵn sàng', tone: 'info' },
  IN_PROGRESS: { label: 'Đang thi', tone: 'success' },
  PAUSED: { label: 'Tạm dừng', tone: 'warning' },
  INTERRUPTED: { label: 'Gián đoạn', tone: 'warning' },
  RECONNECTING: { label: 'Đang kết nối lại', tone: 'info' },
  REQUIRES_REVIEW: { label: 'Chờ duyệt', tone: 'warning' },
  SUBMITTED: { label: 'Đã nộp', tone: 'neutral' },
  AUTO_SUBMITTED: { label: 'Tự động nộp', tone: 'neutral' },
  VOIDED: { label: 'Đã hủy lượt', tone: 'danger' },
  RESET: { label: 'Đã đặt lại', tone: 'neutral' },
  EXPIRED: { label: 'Hết hạn', tone: 'neutral' },
};

/** Same list as the server: states in which the student has started and not yet finished. */
const IN_EXAM_STATUSES = ['IN_PROGRESS', 'PAUSED', 'INTERRUPTED', 'RECONNECTING'];

const CONNECTION_META: Record<string, { label: string; tone: 'success' | 'warning' | 'neutral' }> = {
  ONLINE: { label: 'Trực tuyến', tone: 'success' },
  STALE: { label: 'Chậm phản hồi', tone: 'warning' },
  OFFLINE: { label: 'Ngoại tuyến', tone: 'neutral' },
};

const INCIDENT_SEVERITY_LABELS = {
  LOW: 'Thấp',
  MEDIUM: 'Trung bình',
  HIGH: 'Cao',
  CRITICAL: 'Khẩn cấp',
};

function attemptStatusMeta(status: string) {
  return ATTEMPT_STATUS_META[status] ?? { label: 'Khác', tone: 'neutral' as const };
}

function formatSeconds(sec: number): string {
  const safe = Math.max(0, Math.floor(sec));
  const m = Math.floor(safe / 60);
  const s = safe % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

type ConfirmActionSpec = {
  title: string;
  consequence: string;
  confirmLabel: string;
  tone: 'warning' | 'danger';
  execute: (reason: string) => Promise<void>;
};

/** Nhóm nút trong bảng chi tiết; người không có quyền với nút nào thì tiêu đề cũng ẩn. */
function ActionGroup({ title, children }: { title: string; children: ReactNode }) {
  if (Children.toArray(children).length === 0) return null;
  return (
    <section className="space-y-2">
      <h3 className="text-[13px] leading-5 font-semibold text-ink">{title}</h3>
      <div className="flex flex-wrap gap-2">{children}</div>
    </section>
  );
}

function LogRow({ title, time, children }: { title: ReactNode; time: string; children?: ReactNode }) {
  return (
    <div className="px-3 py-2 space-y-0.5 text-[13px] text-ink">
      <div className="flex items-baseline justify-between gap-3">
        <span className="font-medium">{title}</span>
        <span className="text-[12px] leading-4 text-muted tabular-nums whitespace-nowrap">{time}</span>
      </div>
      {children}
    </div>
  );
}

export function TeacherControlCenterPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
  const navigate = useNavigate();
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const accessToken = authTokenStore.getAccessToken();

  const [wsConnected, setWsConnected] = useState(false);
  const [statusFilter, setStatusFilter] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const pageSize = 25;

  // Selected student/attempt Drawer (persists cleanly across live updates)
  const [selectedRow, setSelectedRow] = useState<ControlStudentRow | null>(null);
  const [drawerTab, setDrawerTab] = useState('overview');

  // Action Dialogs
  const [confirmSpec, setConfirmSpec] = useState<ConfirmActionSpec | null>(null);
  const [confirmLoading, setConfirmLoading] = useState(false);

  // Extend time dialog (individual or session)
  const [extendTarget, setExtendTarget] = useState<{ mode: 'ATTEMPT' | 'SESSION'; attemptId?: string; label: string } | null>(null);
  const [extendMinutes, setExtendMinutes] = useState('5');
  const [extendReason, setExtendReason] = useState('');
  const [extendIncidentId, setExtendIncidentId] = useState('');

  // Send message dialog
  const [messageAttemptId, setMessageAttemptId] = useState<string | null>(null);
  const [messageBody, setMessageBody] = useState('');
  const [messageReason, setMessageReason] = useState('');

  // Reopen dialog
  const [reopenAttemptId, setReopenAttemptId] = useState<string | null>(null);
  const [reopenMinutes, setReopenMinutes] = useState('10');
  const [reopenReason, setReopenReason] = useState('');

  // Reissue Exam dialog
  const [reissueAttemptId, setReissueAttemptId] = useState<string | null>(null);
  const [reissueVersionId, setReissueVersionId] = useState('');
  const [reissueReason, setReissueReason] = useState('');

  // Quick Create Incident dialog
  const [quickIncOpen, setQuickIncOpen] = useState(false);
  const [quickIncSummary, setQuickIncSummary] = useState('');
  const [quickIncSeverity, setQuickIncSeverity] = useState<'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'>('HIGH');

  const dashboardQuery = useQuery({
    queryKey: ['control-dashboard', sessionId, statusFilter, search, page],
    queryFn: () =>
      controlApi.getSessionControl(sessionId!, {
        status: statusFilter || undefined,
        q: search.trim() || undefined,
        page,
        size: pageSize,
      }),
    enabled: Boolean(sessionId),
    placeholderData: keepPreviousData,
    refetchInterval: 10_000,
  });

  // The server decides per session: a teacher who only proctors here has the assignment's rights.
  const canManage = dashboardQuery.data?.canManage ?? false;
  const canExtendTime = dashboardQuery.data?.canExtendTime ?? false;
  const canPauseResume = dashboardQuery.data?.canPauseResume ?? false;
  const hasPerm = (p: string) => canManage && (user?.permissions.includes(p) ?? false);

  // The drawer follows the latest table row, so a student who starts while it is open gets their attempt.
  const liveRow = selectedRow
    ? (dashboardQuery.data?.students.find((s) => s.studentId === selectedRow.studentId) ?? selectedRow)
    : null;
  const activeAttemptId = liveRow?.attemptId ?? null;

  const detailQuery = useQuery({
    queryKey: ['control-attempt-detail', activeAttemptId],
    queryFn: () => controlApi.getAttemptDetail(activeAttemptId!),
    enabled: Boolean(activeAttemptId),
  });

  const proctorTimelineQuery = useQuery({
    queryKey: ['control-proctor-timeline', activeAttemptId],
    queryFn: () => proctoringApi.getAttemptTimeline(activeAttemptId!),
    enabled: Boolean(activeAttemptId) && drawerTab === 'proctoring',
  });

  const publishedExamsQuery = useQuery({
    queryKey: ['published-exams-for-reissue'],
    queryFn: () => examsApi.search({ status: 'PUBLISHED', page: 0, size: 50 }),
    enabled: Boolean(reissueAttemptId),
  });

  // Live STOMP updates
  useEffect(() => {
    if (!sessionId || !accessToken) return;
    const client = createControlSessionStompClient({
      accessToken,
      sessionId,
      onConnected: () => setWsConnected(true),
      onDisconnected: () => setWsConnected(false),
      onUpdate: () => {
        void queryClient.invalidateQueries({ queryKey: ['control-dashboard', sessionId] });
        if (activeAttemptId) {
          void queryClient.invalidateQueries({ queryKey: ['control-attempt-detail', activeAttemptId] });
        }
      },
    });
    client.activate();
    return () => {
      void client.deactivate();
    };
  }, [sessionId, accessToken, activeAttemptId, queryClient]);

  const refreshAll = () => {
    void queryClient.invalidateQueries({ queryKey: ['control-dashboard', sessionId] });
    if (activeAttemptId) {
      void queryClient.invalidateQueries({ queryKey: ['control-attempt-detail', activeAttemptId] });
    }
  };

  const runConfirmSpec = async (reason: string) => {
    if (!confirmSpec) return;
    setConfirmLoading(true);
    try {
      await confirmSpec.execute(reason);
      setConfirmSpec(null);
      refreshAll();
    } catch (err) {
      notify(extractUserError(err).message, 'danger');
    } finally {
      setConfirmLoading(false);
    }
  };

  const extendMutation = useMutation({
    mutationFn: async () => {
      const mins = Number(extendMinutes);
      if (!extendTarget) return;
      if (extendTarget.mode === 'SESSION') {
        await controlApi.extendSessionTime(sessionId!, mins, 'SESSION', extendReason.trim());
      } else if (extendTarget.attemptId) {
        await controlApi.extendAttemptTime(
          extendTarget.attemptId,
          mins,
          extendReason.trim(),
          extendIncidentId || undefined,
        );
      }
    },
    onSuccess: () => {
      notify(`Đã gia hạn thêm ${extendMinutes} phút.`, 'success');
      setExtendTarget(null);
      setExtendReason('');
      setExtendIncidentId('');
      refreshAll();
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const sendMessageMutation = useMutation({
    mutationFn: () => controlApi.sendMessage(messageAttemptId!, messageBody.trim(), messageReason.trim()),
    onSuccess: () => {
      notify('Đã gửi hướng dẫn tới màn hình thí sinh.', 'success');
      setMessageAttemptId(null);
      setMessageBody('');
      setMessageReason('');
      refreshAll();
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const reopenMutation = useMutation({
    mutationFn: () => controlApi.reopenAttempt(reopenAttemptId!, Number(reopenMinutes), reopenReason.trim()),
    onSuccess: () => {
      notify('Đã mở lại lượt thi.', 'success');
      setReopenAttemptId(null);
      setReopenReason('');
      refreshAll();
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const reissueMutation = useMutation({
    mutationFn: () => controlApi.reissueExam(reissueAttemptId!, reissueVersionId, reissueReason.trim()),
    onSuccess: (res) => {
      notify(`Đã cấp phát đề mới (lượt #${res.newAttemptNo}).`, 'success');
      setReissueAttemptId(null);
      setReissueVersionId('');
      setReissueReason('');
      setSelectedRow((prev) => (prev ? { ...prev, attemptId: res.newAttemptId } : prev));
      refreshAll();
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const quickIncidentMutation = useMutation({
    mutationFn: () =>
      incidentsApi.create({
        sessionId: sessionId!,
        attemptId: liveRow?.attemptId ?? undefined,
        studentId: liveRow?.studentId ?? undefined,
        incidentType: 'DEVICE_ISSUE',
        severity: quickIncSeverity,
        summary: quickIncSummary.trim(),
      }),
    onSuccess: () => {
      notify('Đã mở sự cố mới cho thí sinh.', 'success');
      setQuickIncOpen(false);
      setQuickIncSummary('');
      refreshAll();
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<ControlStudentRow>[]>(
    () => [
      {
        accessorKey: 'fullName',
        header: 'Thí sinh',
        cell: ({ row }) => (
          <div>
            <button
              type="button"
              className="text-left text-[13px] font-medium text-primary hover:underline cursor-pointer"
              onClick={() => {
                setSelectedRow(row.original);
                setDrawerTab('overview');
              }}
            >
              {row.original.fullName}
            </button>
            <div className="text-[12px] leading-4 text-muted tabular-nums">
              {row.original.studentCode ?? row.original.username}
              {row.original.attemptNo ? ` · Lượt #${row.original.attemptNo}` : ''}
              {row.original.accessStatus === 'LOCKED' ? ' · Đã khóa' : ''}
              {row.original.reverifyRequestedAt ? ' · Chờ xác thực lại' : ''}
            </div>
          </div>
        ),
      },
      {
        accessorKey: 'attemptStatus',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const meta = attemptStatusMeta(row.original.attemptStatus);
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        accessorKey: 'remainingSeconds',
        header: 'Còn lại',
        meta: { align: 'right' },
        cell: ({ row }) => (row.original.attemptId ? formatSeconds(row.original.remainingSeconds) : '—'),
      },
      {
        accessorKey: 'connectionState',
        header: 'Kết nối',
        cell: ({ row }) => {
          const m = CONNECTION_META[row.original.connectionState] ?? CONNECTION_META.OFFLINE!;
          return <StatusTag tone={m.tone} label={m.label} />;
        },
      },
      {
        id: 'alertsIncidents',
        header: 'Cảnh báo / Sự cố',
        cell: ({ row }) => (
          <span className="whitespace-nowrap">
            {row.original.openAlertCount > 0 ? (
              <span className="font-medium">{row.original.openAlertCount} cảnh báo</span>
            ) : (
              <span className="text-muted">0 cảnh báo</span>
            )}
            {' · '}
            {row.original.openIncidentCount > 0 ? (
              <span className="font-medium text-status-danger">{row.original.openIncidentCount} sự cố</span>
            ) : (
              <span className="text-muted">0 sự cố</span>
            )}
          </span>
        ),
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => {
          const r = row.original;
          return (
            <div className="flex items-center justify-end gap-1">
              {canExtendTime && r.attemptId && (r.attemptStatus === 'IN_PROGRESS' || r.attemptStatus === 'PAUSED') ? (
                <Button
                  variant="ghost"
                  size="row"
                  onClick={() => {
                    setExtendIncidentId('');
                    setExtendTarget({ mode: 'ATTEMPT', attemptId: r.attemptId!, label: r.fullName });
                    setExtendMinutes('5');
                    setExtendReason('');
                  }}
                >
                  <Clock className="h-4 w-4" aria-hidden="true" />
                  <span>+Giờ</span>
                </Button>
              ) : null}
              {canPauseResume && r.attemptId && r.attemptStatus === 'IN_PROGRESS' ? (
                <Button
                  variant="ghost"
                  size="row"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Tạm dừng bài thi — ${r.fullName}`,
                      consequence: 'Màn hình làm bài của thí sinh sẽ khóa tạm và đồng hồ dừng lại cho đến khi bạn mở tiếp tục.',
                      confirmLabel: 'Tạm dừng',
                      tone: 'warning',
                      execute: async (reason) => {
                        await controlApi.pauseAttempt(r.attemptId!, reason);
                        notify('Đã tạm dừng bài thi của thí sinh.', 'success');
                      },
                    })
                  }
                >
                  <Pause className="h-4 w-4" aria-hidden="true" />
                  <span>Dừng</span>
                </Button>
              ) : null}
              {canPauseResume && r.attemptId && r.attemptStatus === 'PAUSED' ? (
                <Button
                  variant="ghost"
                  size="row"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Tiếp tục bài thi — ${r.fullName}`,
                      consequence: 'Thí sinh được tiếp tục làm bài và hệ thống tự cộng bù đúng khoảng thời gian đã tạm dừng.',
                      confirmLabel: 'Tiếp tục',
                      tone: 'warning',
                      execute: async (reason) => {
                        await controlApi.resumeAttempt(r.attemptId!, reason);
                        notify('Đã cho thí sinh tiếp tục làm bài.', 'success');
                      },
                    })
                  }
                >
                  <Play className="h-4 w-4" aria-hidden="true" />
                  <span>Tiếp tục</span>
                </Button>
              ) : null}
              <Button
                variant="secondary"
                size="row"
                onClick={() => {
                  setSelectedRow(r);
                  setDrawerTab('overview');
                }}
              >
                Điều hành
              </Button>
            </div>
          );
        },
      },
    ],
    [canExtendTime, canPauseResume, notify],
  );

  if (!dashboardQuery.data) {
    return (
      <RoleShell pageTitle="Điều hành ca thi" back="/teacher/sessions">
        {dashboardQuery.isLoading ? (
          <LoadingState message="Đang tải trung tâm điều hành ca thi..." />
        ) : (
          <ErrorState
            message={extractUserError(dashboardQuery.error).message}
            onRetry={() => void dashboardQuery.refetch()}
          />
        )}
      </RoleShell>
    );
  }

  const data = dashboardQuery.data;
  const c = data.counters;
  // Lần tải mới bị lỗi thì vẫn giữ số liệu cũ, nhưng không được báo là trực tuyến.
  const isLive = wsConnected && !dashboardQuery.isError;
  const detail = detailQuery.data;

  return (
    <RoleShell
      pageTitle={`Điều hành · ${data.sessionCode}`}
      titleMeta={data.sessionTitle}
      back="/teacher/sessions"
      pageActions={
        <>
          <Button variant="ghost" size="sm" onClick={() => navigate(`/proctor/sessions/${sessionId}`)}>
            <Eye className="h-4 w-4" aria-hidden="true" />
            <span>Giám sát</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={refreshAll}>
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <SummaryStrip
          items={[
            { label: 'Tổng', value: c.totalStudents },
            { label: 'Đang thi', value: c.inProgress },
            { label: 'Tạm dừng', value: c.paused },
            { label: 'Gián đoạn', value: c.interrupted + c.reconnecting },
            { label: 'Chờ duyệt', value: c.requiresReview },
            { label: 'Cảnh báo', value: c.openAlerts },
            { label: 'Sự cố mở', value: c.openIncidents, alert: true },
            { label: 'Đã nộp', value: c.submitted + c.autoSubmitted },
          ]}
          end={
            <>
              <StatusTag
                tone={isLive ? 'success' : 'warning'}
                label={isLive ? 'Trực tuyến' : 'Đang đồng bộ'}
                className="mr-2"
              />

              {canManage && canExtendTime ? (
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => {
                    setExtendIncidentId('');
                    setExtendTarget({ mode: 'SESSION', label: `Toàn ca ${data.sessionCode}` });
                    setExtendMinutes('5');
                    setExtendReason('');
                  }}
                >
                  Gia hạn toàn ca
                </Button>
              ) : null}

              {data.sessionStatus === 'LIVE' && hasPerm('SESSION_START') ? (
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Tạm dừng toàn ca ${data.sessionCode}`,
                      consequence: 'Toàn bộ ca thi sẽ chuyển sang trạng thái Tạm dừng cho đến khi bạn mở tiếp tục.',
                      confirmLabel: 'Tạm dừng ca',
                      tone: 'warning',
                      execute: async (reason) => {
                        await sessionsApi.transition(sessionId!, 'PAUSED', reason);
                        notify('Đã tạm dừng ca thi.', 'success');
                      },
                    })
                  }
                >
                  Tạm dừng ca
                </Button>
              ) : null}

              {data.sessionStatus === 'PAUSED' && hasPerm('SESSION_START') ? (
                <Button
                  variant="primary"
                  size="sm"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Tiếp tục ca thi ${data.sessionCode}`,
                      consequence: 'Ca thi sẽ mở lại trạng thái đang diễn ra để thí sinh tiếp tục làm bài.',
                      confirmLabel: 'Tiếp tục ca',
                      tone: 'warning',
                      execute: async (reason) => {
                        await sessionsApi.transition(sessionId!, 'LIVE', reason);
                        notify('Đã mở tiếp tục ca thi.', 'success');
                      },
                    })
                  }
                >
                  Tiếp tục ca
                </Button>
              ) : null}

              {(data.sessionStatus === 'LIVE' || data.sessionStatus === 'PAUSED') && hasPerm('SESSION_CLOSE') ? (
                <Button
                  variant="dangerOutline"
                  size="sm"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Đóng ca thi ${data.sessionCode}`,
                      consequence: 'Hệ thống sẽ thu bài toàn bộ lượt đang làm và chốt điểm ca thi. Thao tác không thể đảo ngược.',
                      confirmLabel: 'Đóng ca',
                      tone: 'danger',
                      execute: async (reason) => {
                        await sessionsApi.transition(sessionId!, 'CLOSED', reason);
                        notify('Đã đóng ca thi.', 'success');
                      },
                    })
                  }
                >
                  Đóng ca
                </Button>
              ) : null}
            </>
          }
        />

        <DataTable
          columns={columns}
          data={data.students}
          getRowId={(student) => student.studentId}
          fetching={dashboardQuery.isPlaceholderData}
          refreshing={dashboardQuery.isFetching}
          emptyMessage="Chưa có thí sinh nào phù hợp điều kiện lọc"
          searchValue={search}
          onSearchChange={(value) => {
            setSearch(value);
            setPage(0);
          }}
          searchLabel="Tìm kiếm thí sinh"
          searchPlaceholder="Tìm theo tên, mã SV, tài khoản..."
          filterSlot={
            <Select
              aria-label="Lọc theo trạng thái bài thi"
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              className="w-full sm:w-[168px] text-[13px]"
            >
              <option value="">Tất cả trạng thái</option>
              {Object.entries(ATTEMPT_STATUS_META).map(([k, m]) => (
                <option key={k} value={k}>
                  {m.label}
                </option>
              ))}
            </Select>
          }
          pagination={{
            page,
            size: pageSize,
            totalItems: data.totalItems,
            totalPages: data.totalPages,
            onPageChange: setPage,
          }}
        />
      </div>

      {/* Student Control Drawer */}
      <Drawer
        open={Boolean(liveRow)}
        onClose={() => setSelectedRow(null)}
        title={liveRow ? `${liveRow.fullName} (${liveRow.studentCode ?? liveRow.username})` : 'Chi tiết thí sinh'}
        widthClass="max-w-[680px]"
      >
        {!liveRow ? null : !liveRow.attemptId ? (
          <div className="space-y-4">
            <InlineAlert tone="info" message="Thí sinh chưa bắt đầu lượt làm bài nào trong ca thi này." />
            <div className="flex flex-wrap gap-2">
              {!canManage || liveRow.accessStatus === 'REMOVED' ? null : liveRow.accessStatus !== 'LOCKED' ? (
                <Button
                  variant="dangerOutline"
                  size="sm"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Khóa quyền truy cập — ${liveRow.fullName}`,
                      consequence: 'Thí sinh sẽ không thể vào phòng thi cho đến khi được mở khóa lại.',
                      confirmLabel: 'Khóa truy cập',
                      tone: 'danger',
                      execute: async (reason) => {
                        await controlApi.setStudentAccess(sessionId!, liveRow.studentId, 'LOCK', reason);
                        notify('Đã khóa quyền vào ca thi của thí sinh.', 'success');
                      },
                    })
                  }
                >
                  <Lock className="h-4 w-4" aria-hidden="true" />
                  <span>Khóa truy cập</span>
                </Button>
              ) : (
                <Button
                  variant="primary"
                  size="sm"
                  onClick={() =>
                    setConfirmSpec({
                      title: `Mở khóa truy cập — ${liveRow.fullName}`,
                      consequence: 'Khôi phục quyền vào phòng thi của thí sinh.',
                      confirmLabel: 'Mở khóa',
                      tone: 'warning',
                      execute: async (reason) => {
                        await controlApi.setStudentAccess(sessionId!, liveRow.studentId, 'UNLOCK', reason);
                        notify('Đã mở khóa truy cập cho thí sinh.', 'success');
                      },
                    })
                  }
                >
                  <Unlock className="h-4 w-4" aria-hidden="true" />
                  <span>Mở khóa truy cập</span>
                </Button>
              )}
            </div>
          </div>
        ) : detailQuery.isLoading ? (
          <LoadingState bare message="Đang tải dữ liệu bài thi..." />
        ) : !detail ? (
          <ErrorState
            bare
            message={extractUserError(detailQuery.error).message}
            onRetry={() => void detailQuery.refetch()}
          />
        ) : (
          <div className="space-y-4">
            <Tabs
              activeId={drawerTab}
              onChange={setDrawerTab}
              items={[
                { id: 'overview', label: 'Tổng quan' },
                { id: 'answers', label: 'Bài làm', count: detail.answers.length },
                { id: 'timeline', label: 'Dòng thời gian' },
                { id: 'proctoring', label: 'Giám sát' },
                { id: 'incidents', label: 'Sự cố', count: detail.incidents.length },
                { id: 'interventions', label: 'Can thiệp', count: detail.interventions.length },
              ]}
            />

            {/* Tab 1: Overview & Control Actions */}
            {drawerTab === 'overview' ? (
              <div className="space-y-5">
                <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-2 border-b border-line pb-4 text-[13px] tabular-nums">
                  {(
                    [
                      ['Trạng thái', <StatusTag key="status" {...attemptStatusMeta(detail.status)} />],
                      ['Lượt thi', `#${detail.attemptNo}`],
                      ['Còn lại', formatSeconds(detail.remainingSeconds)],
                      ['Hạn nộp', formatTime(detail.deadlineAt, true)],
                      ['Đã gia hạn', `${Math.round(detail.extendedSeconds / 60)} phút`],
                      ['Đã tạm dừng', formatSeconds(detail.accumulatedPauseSeconds)],
                      ['Điểm rủi ro', detail.riskScore],
                    ] satisfies [string, ReactNode][]
                  ).map(([label, value]) => (
                    <div key={label} className="grid grid-cols-[96px_minmax(0,1fr)] gap-3">
                      <dt className="text-muted">{label}</dt>
                      <dd className="font-medium text-ink">{value}</dd>
                    </div>
                  ))}
                </dl>

                <ActionGroup title="Trong giờ thi">
                  {canExtendTime && (detail.status === 'IN_PROGRESS' || detail.status === 'PAUSED') && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() => {
                        setExtendIncidentId('');
                        setExtendTarget({ mode: 'ATTEMPT', attemptId: detail.attemptId, label: detail.studentName });
                        setExtendMinutes('5');
                        setExtendReason('');
                      }}
                    >
                      <Clock className="h-4 w-4" aria-hidden="true" />
                      <span>Gia hạn giờ</span>
                    </Button>
                  )}

                  {canPauseResume && detail.status === 'IN_PROGRESS' && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Tạm dừng bài thi — ${detail.studentName}`,
                          consequence: 'Màn hình thi khóa tạm, đồng hồ giữ nguyên và bài làm được lưu lại.',
                          confirmLabel: 'Tạm dừng',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.pauseAttempt(detail.attemptId, reason);
                            notify('Đã tạm dừng bài thi.', 'success');
                          },
                        })
                      }
                    >
                      <Pause className="h-4 w-4" aria-hidden="true" />
                      <span>Tạm dừng</span>
                    </Button>
                  )}

                  {canPauseResume && detail.status === 'PAUSED' && (
                    <Button
                      variant="primary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Tiếp tục bài thi — ${detail.studentName}`,
                          consequence: 'Thí sinh tiếp tục làm bài, hạn nộp tự động cộng bù đúng thời gian tạm dừng.',
                          confirmLabel: 'Tiếp tục',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.resumeAttempt(detail.attemptId, reason);
                            notify('Đã mở tiếp tục bài thi.', 'success');
                          },
                        })
                      }
                    >
                      <Play className="h-4 w-4" aria-hidden="true" />
                      <span>Tiếp tục</span>
                    </Button>
                  )}

                  {detail.reverifyRequestedAt ? (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Xác nhận danh tính — ${detail.studentName}`,
                          consequence:
                            'Yêu cầu xác thực lại khuôn mặt được đóng với kết quả đã kiểm tra trực tiếp. Chỉ xác nhận khi đã đối chiếu giấy tờ của thí sinh.',
                          confirmLabel: 'Xác nhận',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.confirmIdentity(detail.attemptId, reason);
                            notify('Đã xác nhận danh tính của thí sinh.', 'success');
                          },
                        })
                      }
                    >
                      <ScanFace className="h-4 w-4" aria-hidden="true" />
                      <span>Đã kiểm tra trực tiếp</span>
                    </Button>
                  ) : IN_EXAM_STATUSES.includes(detail.status) ? (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Yêu cầu xác thực lại — ${detail.studentName}`,
                          consequence: 'Màn hình thi của thí sinh sẽ hiện thông báo yêu cầu xác thực khuôn mặt lại ngay lập tức.',
                          confirmLabel: 'Gửi yêu cầu',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.requestReverification(detail.attemptId, reason);
                            notify('Đã gửi yêu cầu xác thực lại tới thí sinh.', 'success');
                          },
                        })
                      }
                    >
                      <ScanFace className="h-4 w-4" aria-hidden="true" />
                      <span>Yêu cầu xác thực lại</span>
                    </Button>
                  ) : null}

                  <Button
                    variant="secondary"
                    size="sm"
                    onClick={() => {
                      setMessageAttemptId(detail.attemptId);
                      setMessageBody('');
                      setMessageReason('');
                    }}
                  >
                    <MessageSquare className="h-4 w-4" aria-hidden="true" />
                    <span>Gửi hướng dẫn</span>
                  </Button>
                </ActionGroup>

                <ActionGroup title="Lượt thi">
                  {hasPerm('EXAM_RESHUFFLE') && (detail.status === 'IN_PROGRESS' || detail.status === 'PAUSED') && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Trộn lại thứ tự câu & đáp án — ${detail.studentName}`,
                          consequence: 'Thứ tự hiển thị câu hỏi và đáp án sẽ đảo lại ngay; mọi đáp án đã chọn vẫn được bảo toàn nguyên vẹn theo mã định danh.',
                          confirmLabel: 'Trộn lại đề',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.reshuffleAttempt(detail.attemptId, reason);
                            notify('Đã trộn lại thứ tự câu và đáp án.', 'success');
                          },
                        })
                      }
                    >
                      <Shuffle className="h-4 w-4" aria-hidden="true" />
                      <span>Trộn lại đề</span>
                    </Button>
                  )}

                  {hasPerm('ATTEMPT_RESET') && !['RESET', 'VOIDED'].includes(detail.status) && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Đặt lại lượt thi — ${detail.studentName}`,
                          consequence: 'Lượt hiện tại chuyển sang trạng thái Đã đặt lại (giữ nguyên lịch sử đáp án và các bản lưu), đồng thời tạo lượt thi mới sạch để thí sinh làm lại.',
                          confirmLabel: 'Đặt lại lượt thi',
                          tone: 'danger',
                          execute: async (reason) => {
                            const res = await controlApi.resetAttempt(detail.attemptId, false, reason);
                            notify(`Đã tạo lượt thi mới #${res.newAttemptNo}.`, 'success');
                            setSelectedRow((prev) => (prev ? { ...prev, attemptId: res.newAttemptId } : prev));
                          },
                        })
                      }
                    >
                      <RotateCcw className="h-4 w-4" aria-hidden="true" />
                      <span>Đặt lại lượt thi</span>
                    </Button>
                  )}

                  {hasPerm('EXAM_REISSUE') && !['RESET', 'VOIDED'].includes(detail.status) && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() => {
                        setReissueAttemptId(detail.attemptId);
                        setReissueVersionId(data.examVersionId);
                        setReissueReason('');
                      }}
                    >
                      Cấp phát đề mới
                    </Button>
                  )}

                  {hasPerm('ATTEMPT_REOPEN') && ['SUBMITTED', 'AUTO_SUBMITTED'].includes(detail.status) && (
                    <Button
                      variant="primary"
                      size="sm"
                      onClick={() => {
                        setReopenAttemptId(detail.attemptId);
                        setReopenMinutes('10');
                        setReopenReason('');
                      }}
                    >
                      Mở lại bài thi
                    </Button>
                  )}

                  {hasPerm('ATTEMPT_RESET') && !['LOCKED', 'REMOVED'].includes(liveRow.accessStatus) && (
                    <Button
                      variant="secondary"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Cấp quyền thi lại — ${detail.studentName}`,
                          consequence: 'Thí sinh sẽ được phép vào lại ca thi để thực hiện thêm 1 lượt làm bài mới.',
                          confirmLabel: 'Cấp thi lại',
                          tone: 'warning',
                          execute: async (reason) => {
                            await controlApi.grantRetake(sessionId!, detail.studentId, reason);
                            notify('Đã cấp quyền thi lại cho thí sinh.', 'success');
                          },
                        })
                      }
                    >
                      Cấp thi lại
                    </Button>
                  )}
                </ActionGroup>

                <ActionGroup title="Kết thúc và khóa">
                  {canManage && IN_EXAM_STATUSES.includes(detail.status) && (
                    <Button
                      variant="dangerOutline"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Thu bài ngay — ${detail.studentName}`,
                          consequence: 'Hệ thống sẽ chốt và chấm điểm ngay toàn bộ đáp án hiện đã lưu trên máy chủ. Thí sinh không thể tiếp tục làm bài.',
                          confirmLabel: 'Thu bài ngay',
                          tone: 'danger',
                          execute: async (reason) => {
                            await controlApi.forceSubmitAttempt(detail.attemptId, reason);
                            notify('Đã thu bài thi của thí sinh.', 'success');
                          },
                        })
                      }
                    >
                      Thu bài ngay
                    </Button>
                  )}

                  {hasPerm('ATTEMPT_VOID') && !['VOIDED', 'RESET'].includes(detail.status) && (
                    <Button
                      variant="dangerOutline"
                      size="sm"
                      onClick={() =>
                        setConfirmSpec({
                          title: `Hủy hiệu lực lượt thi — ${detail.studentName}`,
                          consequence: 'Lượt thi sẽ bị đánh dấu Đã hủy lượt (không xóa dữ liệu lịch sử) và không tính kết quả.',
                          confirmLabel: 'Hủy lượt thi',
                          tone: 'danger',
                          execute: async (reason) => {
                            await controlApi.voidAttempt(detail.attemptId, reason);
                            notify('Đã hủy hiệu lực lượt thi.', 'success');
                          },
                        })
                      }
                    >
                      Hủy lượt thi
                    </Button>
                  )}

                  {canManage && liveRow.accessStatus !== 'REMOVED' && (
                    <Button
                      variant={liveRow.accessStatus === 'LOCKED' ? 'secondary' : 'dangerOutline'}
                      size="sm"
                      onClick={() => {
                        const isLocked = liveRow.accessStatus === 'LOCKED';
                        setConfirmSpec({
                          title: isLocked ? `Mở khóa truy cập — ${detail.studentName}` : `Khóa truy cập — ${detail.studentName}`,
                          consequence: isLocked
                            ? 'Khôi phục quyền truy cập ca thi của thí sinh.'
                            : 'Chặn thí sinh truy cập hoặc kết nối lại ca thi cho đến khi được mở khóa.',
                          confirmLabel: isLocked ? 'Mở khóa' : 'Khóa truy cập',
                          tone: isLocked ? 'warning' : 'danger',
                          execute: async (reason) => {
                            await controlApi.setStudentAccess(sessionId!, detail.studentId, isLocked ? 'UNLOCK' : 'LOCK', reason);
                            notify(isLocked ? 'Đã mở khóa truy cập.' : 'Đã khóa truy cập thí sinh.', 'success');
                          },
                        });
                      }}
                    >
                      {liveRow.accessStatus === 'LOCKED' ? 'Mở khóa truy cập' : 'Khóa truy cập'}
                    </Button>
                  )}
                </ActionGroup>
              </div>
            ) : null}

            {/* Tab 2: Answers & Snapshots */}
            {drawerTab === 'answers' ? (
              <div className="space-y-4">
                <div className="space-y-2">
                  <div className="text-[13px] font-semibold text-ink">Đáp án hiện tại trên máy chủ</div>
                  <div className="divide-y divide-line border border-line">
                    {detail.answers.map((a) => (
                      <LogRow
                        key={a.examVersionQuestionId}
                        title={`Câu ${a.displayOrder}`}
                        time={a.savedAt ? `Lưu lúc ${formatTime(a.savedAt, true)} (v${a.answerVersion})` : 'Chưa trả lời'}
                      >
                        <div className="text-muted line-clamp-1">{a.content}</div>
                        <div>
                          Đã chọn:{' '}
                          <span className="font-medium">{a.selectedLabels.length > 0 ? a.selectedLabels.join('; ') : '—'}</span>
                        </div>
                      </LogRow>
                    ))}
                  </div>
                </div>

                <div className="space-y-2">
                  <div className="text-[13px] font-semibold text-ink">Bản lưu bài làm</div>
                  {detail.snapshots.length === 0 ? (
                    <div className="text-[13px] text-muted">Chưa có bản lưu nào.</div>
                  ) : (
                    <div className="divide-y divide-line border border-line">
                      {detail.snapshots.map((sn) => (
                        <div key={sn.id} className="px-3 py-2 flex items-center justify-between gap-3 text-[13px]">
                          <div>
                            <div className="font-medium text-ink">{labelOf(SNAPSHOT_LABELS, sn.snapshotType)}</div>
                            <div className="text-[12px] leading-4 text-muted tabular-nums">
                              {sn.answerCount} câu đã lưu · {formatDateTime(sn.createdAt, true)}
                            </div>
                          </div>
                          {hasPerm('ATTEMPT_RESET') && (detail.status === 'IN_PROGRESS' || detail.status === 'PAUSED') ? (
                            <Button
                              variant="secondary"
                              size="row"
                              onClick={() =>
                                setConfirmSpec({
                                  title: 'Khôi phục bài làm từ bản lưu',
                                  consequence: 'Đáp án hiện tại sẽ được khôi phục về đúng trạng thái tại thời điểm tạo bản lưu này.',
                                  confirmLabel: 'Khôi phục',
                                  tone: 'warning',
                                  execute: async (reason) => {
                                    await controlApi.restoreSnapshot(detail.attemptId, sn.id, reason);
                                    notify('Đã khôi phục bài làm từ bản lưu.', 'success');
                                  },
                                })
                              }
                            >
                              Khôi phục
                            </Button>
                          ) : null}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            ) : null}

            {/* Tab 3: Merged Timeline */}
            {drawerTab === 'timeline' ? (
              <div className="space-y-2">
                {detail.interventions.length === 0 && detail.extensions.length === 0 && detail.recoveryActions.length === 0 ? (
                  <div className="text-[13px] text-muted">Chưa ghi nhận mốc can thiệp hay gia hạn nào.</div>
                ) : (
                  <div className="divide-y divide-line border border-line">
                    {detail.interventions.map((iv) => (
                      <LogRow
                        key={iv.id}
                        title={labelOf(INTERVENTION_LABELS, iv.actionType)}
                        time={formatDateTime(iv.createdAt, true)}
                      >
                        <div>{iv.reason}</div>
                        <div className="text-[12px] leading-4 text-muted">Thực hiện bởi: {iv.actorName}</div>
                      </LogRow>
                    ))}
                  </div>
                )}
              </div>
            ) : null}

            {/* Tab 4: Proctoring Summary */}
            {drawerTab === 'proctoring' ? (
              <div className="space-y-3">
                {proctorTimelineQuery.isLoading ? (
                  <LoadingState bare message="Đang tải dữ liệu giám sát..." />
                ) : proctorTimelineQuery.data ? (
                  <>
                    <div className="flex items-center justify-between gap-3 text-[13px] tabular-nums">
                      <span>
                        Cảnh báo: <strong>{proctorTimelineQuery.data.alerts.length}</strong> · Sự kiện:{' '}
                        <strong>{proctorTimelineQuery.data.events.length}</strong>
                      </span>
                      <Button variant="ghost" size="sm" onClick={() => navigate(`/proctor/sessions/${sessionId}`)}>
                        Mở màn hình giám sát
                      </Button>
                    </div>
                    <div className="divide-y divide-line border border-line">
                      {proctorTimelineQuery.data.alerts.length === 0 ? (
                        <div className="px-3 py-4 text-[13px] text-muted">Không có cảnh báo giám sát nào.</div>
                      ) : (
                        proctorTimelineQuery.data.alerts.map((al) => (
                          <LogRow
                            key={al.id}
                            title={labelOf(PROCTORING_ALERT_LABELS, al.alertType)}
                            time={formatTime(al.lastSeenAt, true)}
                          >
                            <div className="text-muted">
                              {typeof al.explanation?.summary === 'string'
                                ? al.explanation.summary
                                : `Mức ${SIGNAL_SEVERITY_META[al.severity].label.toLowerCase()} · ${al.signalCount} tín hiệu`}
                            </div>
                          </LogRow>
                        ))
                      )}
                    </div>
                  </>
                ) : proctorTimelineQuery.error ? (
                  <ErrorState
                    bare
                    message={extractUserError(proctorTimelineQuery.error).message}
                    onRetry={() => void proctorTimelineQuery.refetch()}
                  />
                ) : null}
              </div>
            ) : null}

            {/* Tab 5: Incidents */}
            {drawerTab === 'incidents' ? (
              <div className="space-y-3">
                <div className="flex justify-between items-center">
                  <span className="text-[13px] font-semibold text-ink">Sự cố của thí sinh</span>
                  <Button variant="secondary" size="sm" onClick={() => setQuickIncOpen(true)}>
                    Mở sự cố mới
                  </Button>
                </div>
                {detail.incidents.length === 0 ? (
                  <div className="text-[13px] text-muted">Chưa có sự cố nào cho lượt thi này.</div>
                ) : (
                  <div className="divide-y divide-line border border-line">
                    {detail.incidents.map((inc) => (
                      <div key={inc.id} className="px-3 py-2 text-[13px] flex items-center justify-between gap-3">
                        <div>
                          <div className="font-medium text-ink">{inc.summary}</div>
                          <div className="text-[12px] leading-4 text-muted tabular-nums">
                            {labelOf(INCIDENT_STATUS_LABELS, inc.status)} · {labelOf(INCIDENT_SEVERITY_LABELS, inc.severity)} ·{' '}
                            {formatDateTime(inc.openedAt, true)}
                          </div>
                        </div>
                        <Button variant="ghost" size="row" onClick={() => navigate('/teacher/incidents')}>
                          Xử lý
                        </Button>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            ) : null}

            {/* Tab 6: Interventions & Extensions */}
            {drawerTab === 'interventions' ? (
              <div className="space-y-4">
                <div className="space-y-2">
                  <div className="text-[13px] font-semibold text-ink">Lịch sử gia hạn ({detail.extensions.length})</div>
                  {detail.extensions.length === 0 ? (
                    <div className="text-[13px] text-muted">Chưa có lần gia hạn nào.</div>
                  ) : (
                    <div className="divide-y divide-line border border-line">
                      {detail.extensions.map((ex) => (
                        <LogRow
                          key={ex.id}
                          title={`+${ex.addedMinutes} phút (${labelOf(EXTENSION_SCOPE_LABELS, ex.scope)})`}
                          time={formatDateTime(ex.createdAt, true)}
                        >
                          <div className="text-muted">{ex.reason} · {ex.actorName}</div>
                        </LogRow>
                      ))}
                    </div>
                  )}
                </div>

                <div className="space-y-2">
                  <div className="text-[13px] font-semibold text-ink">Nhật ký can thiệp ({detail.interventions.length})</div>
                  {detail.interventions.length === 0 ? (
                    <div className="text-[13px] text-muted">Chưa có can thiệp nào.</div>
                  ) : (
                    <div className="divide-y divide-line border border-line">
                      {detail.interventions.map((iv) => (
                        <LogRow
                          key={iv.id}
                          title={labelOf(INTERVENTION_LABELS, iv.actionType)}
                          time={formatDateTime(iv.createdAt, true)}
                        >
                          <div className="text-muted">{iv.reason} · {iv.actorName}</div>
                        </LogRow>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            ) : null}
          </div>
        )}
      </Drawer>

      {/* Generic 4-Layer Confirm Dialog */}
      <ConfirmActionDialog
        open={Boolean(confirmSpec)}
        onClose={() => setConfirmSpec(null)}
        title={confirmSpec?.title ?? ''}
        consequence={confirmSpec?.consequence ?? ''}
        confirmLabel={confirmSpec?.confirmLabel ?? 'Xác nhận'}
        tone={confirmSpec?.tone ?? 'warning'}
        loading={confirmLoading}
        onConfirm={runConfirmSpec}
      />

      {/* Extend Time Dialog */}
      <Dialog
        open={Boolean(extendTarget)}
        onClose={() => setExtendTarget(null)}
        title={`Gia hạn thời gian — ${extendTarget?.label ?? ''}`}
        footer={
          <>
            <Button variant="secondary" onClick={() => setExtendTarget(null)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              disabled={!extendMinutes || Number(extendMinutes) < 1 || extendReason.trim().length < 5}
              loading={extendMutation.isPending}
              onClick={() => extendMutation.mutate()}
            >
              Xác nhận gia hạn
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <InlineAlert
            tone="warning"
            message="Đồng hồ phía thí sinh sẽ tự động cập nhật tăng thêm thời gian ngay lập tức và lưu vết kiểm toán."
          />
          <FormField label="Số phút gia hạn (1 - 180)" htmlFor="extend-minutes" required>
            <Input
              id="extend-minutes"
              type="number"
              min={1}
              max={180}
              value={extendMinutes}
              onChange={(e) => setExtendMinutes(e.target.value)}
            />
          </FormField>
          {extendTarget?.mode === 'ATTEMPT' && detail && detail.incidents.length > 0 ? (
            <FormField label="Liên kết sự cố (tùy chọn)" htmlFor="extend-incident">
              <Select
                id="extend-incident"
                value={extendIncidentId}
                onChange={(e) => setExtendIncidentId(e.target.value)}
              >
                <option value="">Không liên kết</option>
                {detail.incidents.map((inc) => (
                  <option key={inc.id} value={inc.id}>
                    {inc.summary} ({labelOf(INCIDENT_STATUS_LABELS, inc.status)})
                  </option>
                ))}
              </Select>
            </FormField>
          ) : null}
          <FormField label="Lý do gia hạn" htmlFor="extend-reason" required>
            <Textarea
              id="extend-reason"
              rows={3}
              value={extendReason}
              onChange={(e) => setExtendReason(e.target.value)}
              placeholder="Ví dụ: Bù thời gian mất kết nối mạng phòng thi..."
            />
          </FormField>
        </div>
      </Dialog>

      {/* Send Message Dialog */}
      <Dialog
        open={Boolean(messageAttemptId)}
        onClose={() => setMessageAttemptId(null)}
        title="Gửi hướng dẫn tới thí sinh"
        footer={
          <>
            <Button variant="secondary" onClick={() => setMessageAttemptId(null)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              disabled={messageBody.trim().length < 3 || messageReason.trim().length < 5}
              loading={sendMessageMutation.isPending}
              onClick={() => sendMessageMutation.mutate()}
            >
              Gửi ngay
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <FormField label="Nội dung hiển thị trên màn hình thí sinh" htmlFor="ctrl-msg-body" required>
            <Textarea
              id="ctrl-msg-body"
              rows={3}
              value={messageBody}
              onChange={(e) => setMessageBody(e.target.value)}
              placeholder="Ví dụ: Vui lòng điều chỉnh góc camera chính diện."
            />
          </FormField>
          <FormField label="Lý do lưu nhật ký" htmlFor="ctrl-msg-reason" required>
            <Input
              id="ctrl-msg-reason"
              value={messageReason}
              onChange={(e) => setMessageReason(e.target.value)}
              placeholder="Nhắc nhở thí sinh trong ca thi..."
            />
          </FormField>
        </div>
      </Dialog>

      {/* Reopen Attempt Dialog */}
      <Dialog
        open={Boolean(reopenAttemptId)}
        onClose={() => setReopenAttemptId(null)}
        title="Mở lại bài thi đã nộp"
        footer={
          <>
            <Button variant="secondary" onClick={() => setReopenAttemptId(null)}>
              Hủy
            </Button>
            <Button
              variant="danger"
              disabled={Number(reopenMinutes) < 1 || reopenReason.trim().length < 5}
              loading={reopenMutation.isPending}
              onClick={() => reopenMutation.mutate()}
            >
              Xác nhận mở lại
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <InlineAlert
            tone="danger"
            message="Bài thi đã nộp sẽ được mở lại để thí sinh tiếp tục chỉnh sửa. Mọi thay đổi được ghi nhật ký kiểm toán."
          />
          <FormField label="Thời gian làm thêm (phút)" htmlFor="reopen-mins" required>
            <Input
              id="reopen-mins"
              type="number"
              min={1}
              max={180}
              value={reopenMinutes}
              onChange={(e) => setReopenMinutes(e.target.value)}
            />
          </FormField>
          <FormField label="Lý do mở lại bài" htmlFor="reopen-reason" required>
            <Textarea
              id="reopen-reason"
              rows={3}
              value={reopenReason}
              onChange={(e) => setReopenReason(e.target.value)}
              placeholder="Nhập biên bản / quyết định mở lại bài..."
            />
          </FormField>
        </div>
      </Dialog>

      {/* Reissue Exam Dialog */}
      <Dialog
        open={Boolean(reissueAttemptId)}
        onClose={() => setReissueAttemptId(null)}
        title="Cấp phát đề thi mới"
        footer={
          <>
            <Button variant="secondary" onClick={() => setReissueAttemptId(null)}>
              Hủy
            </Button>
            <Button
              variant="danger"
              disabled={!reissueVersionId || reissueReason.trim().length < 5}
              loading={reissueMutation.isPending}
              onClick={() => reissueMutation.mutate()}
            >
              Cấp phát đề mới
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <InlineAlert
            tone="danger"
            message="Lượt thi hiện tại sẽ chuyển sang trạng thái Đã hủy lượt (giữ nguyên dữ liệu cũ) và tạo lượt thi mới theo phiên bản đề đã chọn."
          />
          <FormField label="Chọn phiên bản đề đã phát hành" htmlFor="reissue-version" required>
            <Select
              id="reissue-version"
              value={reissueVersionId}
              onChange={(e) => setReissueVersionId(e.target.value)}
            >
              <option value="">Chọn đề thi...</option>
              <option value={data.examVersionId}>Đề của ca thi này</option>
              {(publishedExamsQuery.data?.items ?? [])
                .filter((e) => e.publishedVersionId && e.publishedVersionId !== data.examVersionId)
                .map((e) => (
                  <option key={e.publishedVersionId!} value={e.publishedVersionId!}>
                    {e.code} — {e.title} (v{e.currentVersionNo})
                  </option>
                ))}
            </Select>
          </FormField>
          <FormField label="Lý do cấp phát đề mới" htmlFor="reissue-reason" required>
            <Textarea
              id="reissue-reason"
              rows={3}
              value={reissueReason}
              onChange={(e) => setReissueReason(e.target.value)}
              placeholder="Nhập lý do thay/cấp lại đề thi..."
            />
          </FormField>
        </div>
      </Dialog>

      {/* Quick Create Incident Dialog */}
      <Dialog
        open={quickIncOpen}
        onClose={() => setQuickIncOpen(false)}
        title="Mở sự cố cho thí sinh"
        footer={
          <>
            <Button variant="secondary" onClick={() => setQuickIncOpen(false)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              disabled={quickIncSummary.trim().length < 5}
              loading={quickIncidentMutation.isPending}
              onClick={() => quickIncidentMutation.mutate()}
            >
              Tạo sự cố
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <FormField label="Mức độ" htmlFor="qinc-sev" required>
            <Select
              id="qinc-sev"
              value={quickIncSeverity}
              onChange={(e) => setQuickIncSeverity(e.target.value as 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL')}
            >
              {Object.entries(INCIDENT_SEVERITY_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
          </FormField>
          <FormField label="Tóm tắt sự cố" htmlFor="qinc-sum" required>
            <Input
              id="qinc-sum"
              value={quickIncSummary}
              onChange={(e) => setQuickIncSummary(e.target.value)}
              placeholder="Mô tả ngắn sự cố đang gặp..."
            />
          </FormField>
        </div>
      </Dialog>
    </RoleShell>
  );
}
