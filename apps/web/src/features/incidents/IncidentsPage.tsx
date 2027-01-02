import { useMemo, useState } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { ArrowUpRight, Plus, RefreshCw } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  DataTable,
  Drawer,
  ErrorState,
  FormField,
  InlineAlert,
  Input,
  LoadingState,
  Select,
  StatusTag,
  Textarea,
  useToast,
  type StatusTone,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { sessionsApi } from '@/features/sessions/sessions.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import {
  INCIDENT_STATUS_LABELS,
  INCIDENT_TYPE_LABELS,
  INTERVENTION_LABELS,
  incidentEventLabel,
  incidentTypeLabel,
  labelOf,
} from '@/lib/labels';
import {
  incidentsApi,
  type IncidentSeverity,
  type IncidentStatus,
  type IncidentSummaryItem,
} from './incidents.api';

const STATUS_TONES: Record<IncidentStatus, StatusTone> = {
  OPEN: 'warning',
  ACKNOWLEDGED: 'info',
  IN_PROGRESS: 'warning',
  WAITING_STUDENT: 'warning',
  WAITING_TEACHER: 'warning',
  WAITING_SYSTEM: 'warning',
  RESOLVED: 'success',
  CLOSED: 'neutral',
  REOPENED: 'warning',
};

const SEVERITY_META: Record<IncidentSeverity, { label: string; tone: StatusTone }> = {
  LOW: { label: 'Thấp', tone: 'neutral' },
  MEDIUM: { label: 'Trung bình', tone: 'warning' },
  HIGH: { label: 'Cao', tone: 'danger' },
  CRITICAL: { label: 'Khẩn cấp', tone: 'danger' },
};

/** Khớp bảng INCIDENT_TRANSITIONS trong IncidentService; server từ chối mọi bước chuyển khác. */
const NEXT_TRANSITIONS: Record<IncidentStatus, IncidentStatus[]> = {
  OPEN: ['ACKNOWLEDGED', 'IN_PROGRESS', 'WAITING_STUDENT', 'WAITING_TEACHER', 'WAITING_SYSTEM', 'RESOLVED'],
  ACKNOWLEDGED: ['IN_PROGRESS', 'WAITING_STUDENT', 'WAITING_TEACHER', 'WAITING_SYSTEM', 'RESOLVED'],
  IN_PROGRESS: ['WAITING_STUDENT', 'WAITING_TEACHER', 'WAITING_SYSTEM', 'RESOLVED'],
  WAITING_STUDENT: ['IN_PROGRESS', 'RESOLVED'],
  WAITING_TEACHER: ['IN_PROGRESS', 'RESOLVED'],
  WAITING_SYSTEM: ['IN_PROGRESS', 'RESOLVED'],
  RESOLVED: ['CLOSED', 'IN_PROGRESS'],
  CLOSED: ['REOPENED'],
  REOPENED: ['IN_PROGRESS', 'WAITING_STUDENT', 'WAITING_TEACHER', 'WAITING_SYSTEM', 'RESOLVED'],
};

/** Ghi chú khôi phục của phiên bản trước chỉ chứa mã kỹ thuật; nhãn sự kiện đã nói đủ. */
const OLD_RECOVERY_NOTE = 'Thực thi khôi phục ';

export function IncidentsPage() {
  const navigate = useNavigate();
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);

  const [statusFilter, setStatusFilter] = useState('');
  const [severityFilter, setSeverityFilter] = useState('');
  const [page, setPage] = useState(0);
  const pageSize = 20;

  // Detail Drawer
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [targetStatus, setTargetStatus] = useState<IncidentStatus | ''>('');
  const [transitionNote, setTransitionNote] = useState('');
  const [newNote, setNewNote] = useState('');

  // Create Incident Drawer
  const [createOpen, setCreateOpen] = useState(false);
  const [createSessionId, setCreateSessionId] = useState('');
  const [createType, setCreateType] = useState('NETWORK_DISCONNECT');
  const [createSeverity, setCreateSeverity] = useState<IncidentSeverity>('MEDIUM');
  const [createSummary, setCreateSummary] = useState('');
  const [createDescription, setCreateDescription] = useState('');
  const [createError, setCreateError] = useState<string | null>(null);

  const canResolve = Boolean(user?.permissions.includes('INCIDENT_RESOLVE'));
  const canAssign = Boolean(user?.permissions.includes('INCIDENT_ASSIGN'));

  const listQuery = useQuery({
    queryKey: ['incidents', statusFilter, severityFilter, page],
    queryFn: () =>
      incidentsApi.search({
        status: statusFilter || undefined,
        severity: severityFilter || undefined,
        page,
        size: pageSize,
      }),
    placeholderData: keepPreviousData,
  });

  const detailQuery = useQuery({
    queryKey: ['incident-detail', selectedId],
    queryFn: () => incidentsApi.getDetail(selectedId!),
    enabled: Boolean(selectedId),
  });

  const sessionsQuery = useQuery({
    queryKey: ['sessions-for-incident'],
    queryFn: () => sessionsApi.search({ page: 0, size: 50 }),
    enabled: createOpen,
  });

  const createMutation = useMutation({
    mutationFn: () =>
      incidentsApi.create({
        sessionId: createSessionId,
        incidentType: createType,
        severity: createSeverity,
        summary: createSummary.trim(),
        description: createDescription.trim() || undefined,
      }),
    onSuccess: (created) => {
      notify('Đã tạo sự cố mới.', 'success');
      setCreateOpen(false);
      setCreateSummary('');
      setCreateDescription('');
      setCreateError(null);
      void queryClient.invalidateQueries({ queryKey: ['incidents'] });
      setSelectedId(created.summary.id);
    },
    onError: (err) => setCreateError(extractUserError(err).message),
  });

  const assignSelfMutation = useMutation({
    mutationFn: () => incidentsApi.assign(selectedId!, user!.id, 'Nhận xử lý sự cố'),
    onSuccess: () => {
      notify('Đã phân công bạn phụ trách sự cố này.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['incidents'] });
      void queryClient.invalidateQueries({ queryKey: ['incident-detail', selectedId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const transitionMutation = useMutation({
    mutationFn: () => incidentsApi.transition(selectedId!, targetStatus as IncidentStatus, transitionNote.trim()),
    onSuccess: () => {
      notify('Đã cập nhật trạng thái sự cố.', 'success');
      setTargetStatus('');
      setTransitionNote('');
      void queryClient.invalidateQueries({ queryKey: ['incidents'] });
      void queryClient.invalidateQueries({ queryKey: ['incident-detail', selectedId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const addNoteMutation = useMutation({
    mutationFn: () => incidentsApi.addNote(selectedId!, newNote.trim()),
    onSuccess: () => {
      notify('Đã lưu ghi chú sự cố.', 'success');
      setNewNote('');
      void queryClient.invalidateQueries({ queryKey: ['incident-detail', selectedId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<IncidentSummaryItem>[]>(
    () => [
      {
        accessorKey: 'sessionCode',
        header: 'Ca thi',
        cell: ({ row }) => <span className="whitespace-nowrap">{row.original.sessionCode ?? '—'}</span>,
      },
      {
        accessorKey: 'summary',
        header: 'Nội dung sự cố',
        cell: ({ row }) => (
          <div>
            <button
              type="button"
              onClick={() => {
                setSelectedId(row.original.id);
                setTargetStatus('');
                setTransitionNote('');
              }}
              className="text-left font-medium text-primary hover:underline cursor-pointer"
            >
              {row.original.summary}
            </button>
            <div className="text-[12px] leading-4 text-muted">
              {incidentTypeLabel(row.original.incidentType)}
              {row.original.studentName ? ` · ${row.original.studentName}` : ''}
            </div>
          </div>
        ),
      },
      {
        accessorKey: 'severity',
        header: 'Mức độ',
        cell: ({ row }) => {
          const m = SEVERITY_META[row.original.severity];
          return <StatusTag tone={m.tone} label={m.label} />;
        },
      },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => (
          <StatusTag
            tone={STATUS_TONES[row.original.status]}
            label={labelOf(INCIDENT_STATUS_LABELS, row.original.status)}
          />
        ),
      },
      {
        accessorKey: 'currentAssigneeName',
        header: 'Người phụ trách',
        cell: ({ row }) => <span>{row.original.currentAssigneeName ?? 'Chưa phân công'}</span>,
      },
      {
        accessorKey: 'openedAt',
        header: 'Thời điểm mở',
        cell: ({ row }) => (
          <span className="whitespace-nowrap text-muted">{formatDateTime(row.original.openedAt)}</span>
        ),
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => (
          <Button
            variant="ghost"
            size="row"
            onClick={() => {
              setSelectedId(row.original.id);
              setTargetStatus('');
              setTransitionNote('');
            }}
          >
            Xử lý
          </Button>
        ),
      },
    ],
    [],
  );

  const detail = detailQuery.data;
  const availableNextStates = detail ? NEXT_TRANSITIONS[detail.summary.status] : [];

  return (
    <RoleShell
      pageTitle="Quản lý sự cố"
      pageActions={
        <>
          <Button variant="secondary" size="sm" onClick={() => void listQuery.refetch()}>
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
          <Button
            variant="primary"
            size="sm"
            onClick={() => {
              setCreateError(null);
              setCreateOpen(true);
            }}
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Tạo sự cố</span>
          </Button>
        </>
      }
    >
      <DataTable
        columns={columns}
        data={listQuery.data?.items ?? []}
        loading={listQuery.isLoading}
        fetching={listQuery.isPlaceholderData}
        refreshing={listQuery.isFetching}
        errorMessage={listQuery.isError ? extractUserError(listQuery.error).message : null}
        onRetry={() => void listQuery.refetch()}
        emptyMessage="Chưa có sự cố nào phù hợp bộ lọc"
        filterSlot={
          <>
            <Select
              aria-label="Lọc trạng thái sự cố"
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              className="w-full sm:w-[176px] text-[13px]"
            >
              <option value="">Tất cả trạng thái</option>
              {Object.entries(INCIDENT_STATUS_LABELS).map(([code, label]) => (
                <option key={code} value={code}>
                  {label}
                </option>
              ))}
            </Select>
            <Select
              aria-label="Lọc mức độ sự cố"
              value={severityFilter}
              onChange={(e) => {
                setSeverityFilter(e.target.value);
                setPage(0);
              }}
              className="w-full sm:w-[176px] text-[13px]"
            >
              <option value="">Tất cả mức độ</option>
              {(Object.keys(SEVERITY_META) as IncidentSeverity[]).map((sev) => (
                <option key={sev} value={sev}>
                  {SEVERITY_META[sev].label}
                </option>
              ))}
            </Select>
          </>
        }
        pagination={{
          page,
          size: pageSize,
          totalItems: listQuery.data?.totalItems ?? 0,
          totalPages: listQuery.data?.totalPages ?? 0,
          onPageChange: setPage,
        }}
      />

      {/* Incident Detail Drawer */}
      <Drawer
        open={Boolean(selectedId)}
        onClose={() => setSelectedId(null)}
        title={detail ? `Sự cố · ${detail.summary.sessionCode ?? ''}` : 'Chi tiết sự cố'}
        widthClass="max-w-[680px]"
      >
        {detailQuery.isLoading ? (
          <LoadingState bare message="Đang tải chi tiết sự cố..." />
        ) : detailQuery.isError || !detail ? (
          <ErrorState
            bare
            message={extractUserError(detailQuery.error).message}
            onRetry={() => void detailQuery.refetch()}
          />
        ) : (
          <div className="space-y-5">
            {/* Summary */}
            <div className="border-b border-line pb-4 space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <StatusTag
                  tone={STATUS_TONES[detail.summary.status]}
                  label={labelOf(INCIDENT_STATUS_LABELS, detail.summary.status)}
                />
                <StatusTag
                  tone={SEVERITY_META[detail.summary.severity].tone}
                  label={SEVERITY_META[detail.summary.severity].label}
                />
                <span className="text-[12px] text-muted">
                  {incidentTypeLabel(detail.summary.incidentType)}
                </span>
              </div>
              <h3 className="text-[15px] font-semibold text-ink">{detail.summary.summary}</h3>
              {detail.description ? (
                <p className="text-[13px] text-muted whitespace-pre-wrap">{detail.description}</p>
              ) : null}
              <div className="flex flex-wrap items-center justify-between gap-2 pt-1 text-[12px] text-muted">
                <div>
                  Thí sinh: <strong className="text-ink">{detail.summary.studentName ?? 'Toàn ca / chung'}</strong> · Phụ trách:{' '}
                  <strong className="text-ink">{detail.summary.currentAssigneeName ?? 'Chưa phân công'}</strong>
                </div>
                <div className="flex items-center gap-2">
                  {canAssign && user && detail.summary.currentAssigneeId !== user.id ? (
                    <Button
                      variant="secondary"
                      size="sm"
                      loading={assignSelfMutation.isPending}
                      onClick={() => assignSelfMutation.mutate()}
                    >
                      Nhận xử lý
                    </Button>
                  ) : null}
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() => {
                      setSelectedId(null);
                      navigate(`/teacher/sessions/${detail.summary.sessionId}/control`);
                    }}
                  >
                    <span>Mở Điều hành ca</span>
                    <ArrowUpRight className="h-4 w-4" aria-hidden="true" />
                  </Button>
                </div>
              </div>
            </div>

            {/* Status Transition */}
            {canResolve && availableNextStates.length > 0 ? (
              <div className="border-b border-line pb-4 space-y-3">
                <div className="text-[13px] font-semibold text-ink">Chuyển trạng thái xử lý</div>
                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <FormField label="Trạng thái tiếp theo" htmlFor="incident-next-status" required>
                    <Select
                      id="incident-next-status"
                      value={targetStatus}
                      onChange={(e) => setTargetStatus(e.target.value as IncidentStatus)}
                    >
                      <option value="">Chọn trạng thái...</option>
                      {availableNextStates.map((st) => (
                        <option key={st} value={st}>
                          {labelOf(INCIDENT_STATUS_LABELS, st)}
                        </option>
                      ))}
                    </Select>
                  </FormField>
                  <FormField label="Ghi chú xác nhận (tối thiểu 5 ký tự)" htmlFor="incident-transition-note" required>
                    <Input
                      id="incident-transition-note"
                      value={transitionNote}
                      onChange={(e) => setTransitionNote(e.target.value)}
                      placeholder="Mô tả kết quả hoặc lý do chuyển trạng thái..."
                    />
                  </FormField>
                </div>
                <Button
                  variant="primary"
                  size="sm"
                  disabled={!targetStatus || transitionNote.trim().length < 5}
                  loading={transitionMutation.isPending}
                  onClick={() => transitionMutation.mutate()}
                >
                  Cập nhật trạng thái
                </Button>
              </div>
            ) : null}

            {/* Linked Recovery Actions */}
            <div className="border-b border-line pb-4 space-y-2">
              <div className="text-[13px] font-semibold text-ink">
                Thao tác khôi phục liên kết ({detail.recoveryActions.length})
              </div>
              {detail.recoveryActions.length === 0 ? (
                <div className="text-[12px] text-muted">Chưa có thao tác khôi phục nào gắn với sự cố này.</div>
              ) : (
                <div className="divide-y divide-line border border-line">
                  {detail.recoveryActions.map((ra) => (
                    <div key={ra.id} className="px-3 py-2 text-[12px] flex items-center justify-between gap-2">
                      <div>
                        <span className="font-medium text-ink">{labelOf(INTERVENTION_LABELS, ra.recoveryType)}</span>
                        <span className="text-muted"> · {ra.actorName}</span>
                      </div>
                      <span className="text-muted tabular-nums">{formatDateTime(ra.createdAt)}</span>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* Event Timeline & Add Note */}
            <div className="space-y-3">
              <div className="text-[13px] font-semibold text-ink">Dòng sự kiện ({detail.events.length})</div>
              <div className="flex gap-2">
                <Input
                  aria-label="Thêm ghi chú xử lý sự cố"
                  value={newNote}
                  onChange={(e) => setNewNote(e.target.value)}
                  placeholder="Ghi chú trao đổi hoặc biên bản ngắn..."
                />
                <Button
                  variant="secondary"
                  disabled={newNote.trim().length < 3}
                  loading={addNoteMutation.isPending}
                  onClick={() => addNoteMutation.mutate()}
                >
                  Lưu ghi chú
                </Button>
              </div>
              <div className="divide-y divide-line border border-line">
                {detail.events.map((ev) => (
                  <div key={ev.id} className="px-3 py-2.5 text-[12px] space-y-0.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium text-ink">{ev.actorName}</span>
                      <span className="text-muted tabular-nums">{formatDateTime(ev.createdAt)}</span>
                    </div>
                    <div className="text-ink">{incidentEventLabel(ev.eventType)}</div>
                    {ev.note && !ev.note.startsWith(OLD_RECOVERY_NOTE) ? (
                      <div className="break-words text-muted">{ev.note}</div>
                    ) : null}
                  </div>
                ))}
              </div>
            </div>
          </div>
        )}
      </Drawer>

      {/* Create Incident Drawer */}
      <Drawer
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Tạo sự cố mới"
        widthClass="max-w-[520px]"
        footer={
          <>
            <Button variant="secondary" onClick={() => setCreateOpen(false)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              disabled={!createSessionId || createSummary.trim().length < 5}
              loading={createMutation.isPending}
              onClick={() => createMutation.mutate()}
            >
              Tạo sự cố
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          {createError ? <InlineAlert tone="danger" message={createError} /> : null}
          <FormField label="Ca thi" htmlFor="inc-session" required>
            <Select
              id="inc-session"
              value={createSessionId}
              onChange={(e) => setCreateSessionId(e.target.value)}
            >
              <option value="">Chọn ca thi...</option>
              {(sessionsQuery.data?.items ?? []).map((s) => (
                <option key={s.id} value={s.id}>
                  {s.code} — {s.title}
                </option>
              ))}
            </Select>
          </FormField>
          <div className="grid grid-cols-2 gap-3">
            <FormField label="Loại sự cố" htmlFor="inc-type" required>
              <Select id="inc-type" value={createType} onChange={(e) => setCreateType(e.target.value)}>
                {Object.entries(INCIDENT_TYPE_LABELS).map(([k, label]) => (
                  <option key={k} value={k}>
                    {label}
                  </option>
                ))}
              </Select>
            </FormField>
            <FormField label="Mức độ" htmlFor="inc-severity" required>
              <Select
                id="inc-severity"
                value={createSeverity}
                onChange={(e) => setCreateSeverity(e.target.value as IncidentSeverity)}
              >
                {(Object.keys(SEVERITY_META) as IncidentSeverity[]).map((sev) => (
                  <option key={sev} value={sev}>
                    {SEVERITY_META[sev].label}
                  </option>
                ))}
              </Select>
            </FormField>
          </div>
          <FormField label="Tóm tắt sự cố" htmlFor="inc-summary" required>
            <Input
              id="inc-summary"
              value={createSummary}
              onChange={(e) => setCreateSummary(e.target.value)}
              placeholder="Ví dụ: Thí sinh mất kết nối mạng trong khi làm bài"
            />
          </FormField>
          <FormField label="Mô tả chi tiết" htmlFor="inc-desc">
            <Textarea
              id="inc-desc"
              rows={3}
              value={createDescription}
              onChange={(e) => setCreateDescription(e.target.value)}
              placeholder="Ghi nhận thời điểm, vị trí hoặc lỗi hiển thị..."
            />
          </FormField>
        </div>
      </Drawer>
    </RoleShell>
  );
}
