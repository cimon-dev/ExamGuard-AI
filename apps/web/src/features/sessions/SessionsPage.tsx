import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { BarChart3, Eye, Plus, SlidersHorizontal, Users } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  DataTable,
  Drawer,
  FormField,
  InlineAlert,
  Input,
  Select,
  StatusTag,
  useToast,
} from '@/components/ui';
import { examsApi } from '@/features/exams/exams.api';
import { faceApi } from '@/features/face/face.api';
import { orgApi } from '@/features/organization/org.api';
import { usersApi } from '@/features/users/users.api';
import { extractUserError } from '@/lib/error-messages';
import { sessionsApi, type SessionStatus, type SessionSummaryItem } from './sessions.api';

const SESSION_STATUS_META: Record<SessionStatus, { label: string; tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger' }> = {
  DRAFT: { label: 'Nháp', tone: 'neutral' },
  SCHEDULED: { label: 'Đã lên lịch', tone: 'info' },
  READY: { label: 'Mở check-in', tone: 'info' },
  LIVE: { label: 'Đang diễn ra', tone: 'success' },
  PAUSED: { label: 'Tạm dừng', tone: 'warning' },
  CLOSED: { label: 'Đã đóng', tone: 'neutral' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger' },
  ARCHIVED: { label: 'Đã lưu trữ', tone: 'neutral' },
};

function toLocalDatetimeInputValue(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function SessionsPage() {
  const navigate = useNavigate();
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const [statusFilter, setStatusFilter] = useState('');
  const [searchText, setSearchText] = useState('');
  const [page, setPage] = useState(0);
  const pageSize = 15;

  // Create Session Drawer
  const [createOpen, setCreateOpen] = useState(false);
  const [examVersionId, setExamVersionId] = useState('');
  const [classId, setClassId] = useState('');
  const [code, setCode] = useState('');
  const [title, setTitle] = useState('');
  const [checkinAt, setCheckinAt] = useState('');
  const [startsAt, setStartsAt] = useState('');
  const [endsAt, setEndsAt] = useState('');
  const [durationMinutes, setDurationMinutes] = useState('45');
  const [gracePeriodSeconds, setGracePeriodSeconds] = useState('30');
  const [maxAttempts, setMaxAttempts] = useState('1');
  const [formError, setFormError] = useState<string | null>(null);

  // Detail & Roster Drawer
  const [detailSessionId, setDetailSessionId] = useState<string | null>(null);
  const [addStudentId, setAddStudentId] = useState('');
  const [approveTarget, setApproveTarget] = useState<{ attemptId: string; fullName: string } | null>(null);

  // Confirm status transition
  const [transitionTarget, setTransitionTarget] = useState<{
    session: SessionSummaryItem;
    targetStatus: SessionStatus;
    title: string;
    consequence: string;
    requireReason: boolean;
    tone: 'warning' | 'danger';
  } | null>(null);

  const sessionsQuery = useQuery({
    queryKey: ['sessions', statusFilter, searchText, page],
    queryFn: () =>
      sessionsApi.search({
        status: statusFilter || undefined,
        q: searchText.trim() || undefined,
        page,
        size: pageSize,
      }),
  });

  const publishedExamsQuery = useQuery({
    queryKey: ['published-exams-for-session'],
    queryFn: () => examsApi.search({ status: 'PUBLISHED', page: 0, size: 100 }),
    enabled: createOpen,
  });

  const classesQuery = useQuery({
    queryKey: ['classes-for-session'],
    queryFn: () => orgApi.listClasses(),
    enabled: createOpen,
  });

  const detailQuery = useQuery({
    queryKey: ['session-detail', detailSessionId],
    queryFn: () => sessionsApi.getDetail(detailSessionId!),
    enabled: Boolean(detailSessionId),
  });

  const studentsLookupQuery = useQuery({
    queryKey: ['students-lookup-for-session'],
    queryFn: () => usersApi.list({ role: 'STUDENT', status: 'ACTIVE', page: 0, size: 100 }),
    enabled: Boolean(detailSessionId),
  });

  const openCreateDrawer = () => {
    const now = new Date();
    const checkin = new Date(now.getTime() - 5 * 60_000);
    const start = new Date(now.getTime());
    const end = new Date(now.getTime() + 90 * 60_000);
    setExamVersionId('');
    setClassId('');
    setCode('');
    setTitle('');
    setCheckinAt(toLocalDatetimeInputValue(checkin));
    setStartsAt(toLocalDatetimeInputValue(start));
    setEndsAt(toLocalDatetimeInputValue(end));
    setDurationMinutes('45');
    setGracePeriodSeconds('30');
    setMaxAttempts('1');
    setFormError(null);
    setCreateOpen(true);
  };

  const createMutation = useMutation({
    mutationFn: async () => {
      if (!examVersionId) throw new Error('Vui lòng chọn đề thi đã phát hành.');
      if (!code.trim()) throw new Error('Vui lòng nhập mã ca thi.');
      if (!title.trim()) throw new Error('Vui lòng nhập tên ca thi.');
      if (!checkinAt || !startsAt || !endsAt) throw new Error('Vui lòng nhập đầy đủ khung giờ.');
      return sessionsApi.create({
        examVersionId,
        classId: classId || null,
        code: code.trim(),
        title: title.trim(),
        checkinOpenAt: new Date(checkinAt).toISOString(),
        startsAt: new Date(startsAt).toISOString(),
        endsAt: new Date(endsAt).toISOString(),
        durationMinutes: Math.max(5, Number(durationMinutes) || 45),
        gracePeriodSeconds: Math.max(0, Number(gracePeriodSeconds) || 30),
        maxAttempts: Math.max(1, Number(maxAttempts) || 1),
      });
    },
    onSuccess: (created) => {
      notify('Đã tạo ca thi mới.', 'success');
      setCreateOpen(false);
      setDetailSessionId(created.summary.id);
      void queryClient.invalidateQueries({ queryKey: ['sessions'] });
    },
    onError: (err) => {
      setFormError(err instanceof Error && !('isAxiosError' in err) ? err.message : extractUserError(err).message);
    },
  });

  const transitionMutation = useMutation({
    mutationFn: ({ id, targetStatus, reason }: { id: string; targetStatus: SessionStatus; reason?: string }) =>
      sessionsApi.transition(id, targetStatus, reason),
    onSuccess: (updated) => {
      notify(`Đã chuyển ca thi sang trạng thái ${SESSION_STATUS_META[updated.status].label}.`, 'success');
      setTransitionTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['sessions'] });
      void queryClient.invalidateQueries({ queryKey: ['session-detail', updated.id] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const addStudentMutation = useMutation({
    mutationFn: () => sessionsApi.assignStudents(detailSessionId!, { studentIds: [addStudentId] }),
    onSuccess: () => {
      notify('Đã thêm thí sinh vào ca thi.', 'success');
      setAddStudentId('');
      void queryClient.invalidateQueries({ queryKey: ['session-detail', detailSessionId] });
      void queryClient.invalidateQueries({ queryKey: ['sessions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const removeStudentMutation = useMutation({
    mutationFn: (studentId: string) => sessionsApi.removeStudent(detailSessionId!, studentId),
    onSuccess: () => {
      notify('Đã gỡ thí sinh khỏi ca thi.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['session-detail', detailSessionId] });
      void queryClient.invalidateQueries({ queryKey: ['sessions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const approveCheckInMutation = useMutation({
    mutationFn: ({ attemptId, reason }: { attemptId: string; reason: string }) =>
      faceApi.approveCheckIn(attemptId, reason),
    onSuccess: () => {
      notify('Đã phê duyệt check-in cho thí sinh.', 'success');
      setApproveTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['session-detail', detailSessionId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<SessionSummaryItem>[]>(
    () => [
      {
        accessorKey: 'code',
        header: 'Mã ca',
        cell: ({ row }) => (
          <button
            type="button"
            className="font-mono text-[13px] font-medium text-primary hover:underline"
            onClick={() => setDetailSessionId(row.original.id)}
          >
            {row.original.code}
          </button>
        ),
      },
      {
        accessorKey: 'title',
        header: 'Ca thi / Đề thi',
        cell: ({ row }) => (
          <div>
            <div className="text-[13px] font-medium text-ink">{row.original.title}</div>
            <div className="text-[11px] text-muted">
              {row.original.examTitle} (v{row.original.examVersionNo}) · {row.original.durationMinutes} phút
            </div>
          </div>
        ),
      },
      {
        id: 'schedule',
        header: 'Khung giờ',
        cell: ({ row }) => (
          <div className="text-[12px] text-muted tabular-nums">
            <div>Bắt đầu: {new Date(row.original.startsAt).toLocaleString('vi-VN')}</div>
            <div>Kết thúc: {new Date(row.original.endsAt).toLocaleString('vi-VN')}</div>
          </div>
        ),
      },
      {
        accessorKey: 'studentCount',
        header: 'Thí sinh',
        cell: ({ row }) => <span className="tabular-nums text-[13px]">{row.original.studentCount}</span>,
      },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const meta = SESSION_STATUS_META[row.original.status];
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => {
          const s = row.original;
          return (
            <div className="flex flex-wrap items-center gap-1.5">
              <Button variant="ghost" size="sm" onClick={() => setDetailSessionId(s.id)}>
                <Users className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Danh sách</span>
              </Button>
              {s.status === 'DRAFT' ? (
                <Button variant="secondary" size="sm" onClick={() => transitionMutation.mutate({ id: s.id, targetStatus: 'SCHEDULED' })}>
                  Lên lịch
                </Button>
              ) : null}
              {s.status === 'SCHEDULED' ? (
                <Button variant="secondary" size="sm" onClick={() => transitionMutation.mutate({ id: s.id, targetStatus: 'READY' })}>
                  Mở check-in
                </Button>
              ) : null}
              {s.status === 'READY' ? (
                <Button variant="primary" size="sm" onClick={() => transitionMutation.mutate({ id: s.id, targetStatus: 'LIVE' })}>
                  Mở ca thi
                </Button>
              ) : null}
              {s.status === 'LIVE' ? (
                <>
                  <Button
                    variant="secondary"
                    size="sm"
                    onClick={() =>
                      setTransitionTarget({
                        session: s,
                        targetStatus: 'PAUSED',
                        title: `Tạm dừng ca thi ${s.code}`,
                        consequence: 'Đồng hồ làm bài của toàn bộ thí sinh đang thi sẽ tạm dừng cho đến khi bạn mở lại.',
                        requireReason: true,
                        tone: 'warning',
                      })
                    }
                  >
                    Tạm dừng
                  </Button>
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() =>
                      setTransitionTarget({
                        session: s,
                        targetStatus: 'CLOSED',
                        title: `Đóng ca thi ${s.code}`,
                        consequence: 'Hệ thống sẽ tự động thu bài các lượt đang làm và chấm điểm. Thao tác này không thể đảo ngược.',
                        requireReason: false,
                        tone: 'danger',
                      })
                    }
                  >
                    Đóng ca
                  </Button>
                </>
              ) : null}
              {s.status === 'PAUSED' ? (
                <Button variant="primary" size="sm" onClick={() => transitionMutation.mutate({ id: s.id, targetStatus: 'LIVE' })}>
                  Tiếp tục ca
                </Button>
              ) : null}
              <Button variant="secondary" size="sm" onClick={() => navigate(`/teacher/sessions/${s.id}/control`)}>
                <SlidersHorizontal className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Điều hành</span>
              </Button>
              <Button variant="ghost" size="sm" onClick={() => navigate(`/proctor/sessions/${s.id}`)}>
                <Eye className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Giám sát</span>
              </Button>
              <Button variant="ghost" size="sm" onClick={() => navigate(`/teacher/results/${s.id}`)}>
                <BarChart3 className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Kết quả</span>
              </Button>
            </div>
          );
        },
      },
    ],
    [navigate, transitionMutation],
  );

  return (
    <RoleShell
      pageTitle="Ca thi"
      pageActions={
        <Button variant="primary" size="sm" onClick={openCreateDrawer}>
          <Plus className="h-4 w-4" aria-hidden="true" />
          <span>Tạo ca thi</span>
        </Button>
      }
    >
      {/* Flat Filter Bar */}
      <div className="mb-4 grid grid-cols-1 gap-2 border border-line bg-page p-3 md:grid-cols-3">
        <Input
          value={searchText}
          onChange={(e) => {
            setSearchText(e.target.value);
            setPage(0);
          }}
          placeholder="Tìm theo mã hoặc tên ca thi..."
          aria-label="Tìm ca thi"
        />
        <Select
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value);
            setPage(0);
          }}
          aria-label="Lọc theo trạng thái ca thi"
        >
          <option value="">Mọi trạng thái</option>
          <option value="DRAFT">Nháp</option>
          <option value="SCHEDULED">Đã lên lịch</option>
          <option value="READY">Mở check-in</option>
          <option value="LIVE">Đang diễn ra</option>
          <option value="PAUSED">Tạm dừng</option>
          <option value="CLOSED">Đã đóng</option>
        </Select>
      </div>

      {/* Main DataTable */}
      <DataTable
        columns={columns}
        data={sessionsQuery.data?.items ?? []}
        loading={sessionsQuery.isLoading}
        errorMessage={sessionsQuery.error ? extractUserError(sessionsQuery.error).message : null}
        onRetry={() => void sessionsQuery.refetch()}
        emptyMessage="Chưa có ca thi nào. Bấm Tạo ca thi để tổ chức ca thi từ đề đã phát hành."
        pagination={{
          page,
          size: pageSize,
          totalItems: sessionsQuery.data?.totalItems ?? 0,
          totalPages: sessionsQuery.data?.totalPages ?? 0,
          onPageChange: setPage,
        }}
      />

      {/* Create Session Drawer */}
      <Drawer
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Tạo ca thi mới"
        widthClass="max-w-xl"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setCreateOpen(false)}>
              Hủy
            </Button>
            <Button variant="primary" loading={createMutation.isPending} onClick={() => createMutation.mutate()}>
              Tạo ca thi
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          {formError ? <InlineAlert tone="danger" message={formError} /> : null}
          <FormField label="Đề thi đã phát hành" htmlFor="sess-exam" required>
            <Select id="sess-exam" value={examVersionId} onChange={(e) => setExamVersionId(e.target.value)}>
              <option value="">Chọn đề thi</option>
              {(publishedExamsQuery.data?.items ?? [])
                .filter((ex) => Boolean(ex.publishedVersionId))
                .map((ex) => (
                  <option key={ex.id} value={ex.publishedVersionId!}>
                    {ex.code} — {ex.title} (v{ex.currentVersionNo})
                  </option>
                ))}
            </Select>
          </FormField>

          <FormField label="Nạp thí sinh từ lớp học (tùy chọn)" htmlFor="sess-class">
            <Select id="sess-class" value={classId} onChange={(e) => setClassId(e.target.value)}>
              <option value="">Không chọn — thêm thí sinh thủ công sau</option>
              {(classesQuery.data ?? []).map((c) => (
                <option key={c.id} value={c.id}>
                  {c.code} — {c.name}
                </option>
              ))}
            </Select>
          </FormField>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <FormField label="Mã ca thi" htmlFor="sess-code" required>
              <Input id="sess-code" value={code} onChange={(e) => setCode(e.target.value)} placeholder="VD: CA-GK-01" />
            </FormField>
            <FormField label="Thời lượng (phút)" htmlFor="sess-dur" required>
              <Input id="sess-dur" type="number" min="5" max="360" value={durationMinutes} onChange={(e) => setDurationMinutes(e.target.value)} />
            </FormField>
          </div>

          <FormField label="Tên ca thi" htmlFor="sess-title" required>
            <Input id="sess-title" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="VD: Ca 1 — Kiểm tra giữa kỳ" />
          </FormField>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <FormField label="Mở check-in" htmlFor="sess-checkin" required>
              <Input id="sess-checkin" type="datetime-local" value={checkinAt} onChange={(e) => setCheckinAt(e.target.value)} />
            </FormField>
            <FormField label="Bắt đầu" htmlFor="sess-start" required>
              <Input id="sess-start" type="datetime-local" value={startsAt} onChange={(e) => setStartsAt(e.target.value)} />
            </FormField>
            <FormField label="Kết thúc" htmlFor="sess-end" required>
              <Input id="sess-end" type="datetime-local" value={endsAt} onChange={(e) => setEndsAt(e.target.value)} />
            </FormField>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <FormField label="Thời gian ân hạn nộp (giây)" htmlFor="sess-grace">
              <Input id="sess-grace" type="number" min="0" max="600" value={gracePeriodSeconds} onChange={(e) => setGracePeriodSeconds(e.target.value)} />
            </FormField>
            <FormField label="Số lượt thi tối đa" htmlFor="sess-attempts">
              <Input id="sess-attempts" type="number" min="1" max="10" value={maxAttempts} onChange={(e) => setMaxAttempts(e.target.value)} />
            </FormField>
          </div>
        </div>
      </Drawer>

      {/* Session Roster & Policy Drawer */}
      <Drawer
        open={Boolean(detailSessionId)}
        onClose={() => setDetailSessionId(null)}
        title={detailQuery.data ? `Ca thi ${detailQuery.data.summary.code}` : 'Chi tiết ca thi'}
        widthClass="max-w-2xl"
      >
        {detailQuery.isLoading ? (
          <div className="py-8 text-center text-[13px] text-muted">Đang tải thông tin ca thi...</div>
        ) : detailQuery.data ? (
          <div className="space-y-5">
            <div className="flex items-center justify-between border border-line bg-subtle px-3 py-2 text-[13px]">
              <span className="font-medium text-ink">{detailQuery.data.summary.title}</span>
              <StatusTag
                tone={SESSION_STATUS_META[detailQuery.data.summary.status].tone}
                label={SESSION_STATUS_META[detailQuery.data.summary.status].label}
              />
            </div>

            {/* Add student */}
            <div className="space-y-2">
              <div className="text-[13px] font-medium text-ink">Danh sách thí sinh ({detailQuery.data.students.filter((s) => s.accessStatus !== 'REMOVED').length})</div>
              <div className="flex gap-2">
                <Select value={addStudentId} onChange={(e) => setAddStudentId(e.target.value)} aria-label="Chọn thí sinh thêm vào ca">
                  <option value="">Chọn thí sinh cần thêm...</option>
                  {(studentsLookupQuery.data?.items ?? []).map((u) => (
                    <option key={u.id} value={u.id}>
                      {u.username} — {u.fullName} {u.studentOrStaffCode ? `(${u.studentOrStaffCode})` : ''}
                    </option>
                  ))}
                </Select>
                <Button
                  variant="primary"
                  size="sm"
                  disabled={!addStudentId}
                  loading={addStudentMutation.isPending}
                  onClick={() => addStudentMutation.mutate()}
                >
                  Thêm
                </Button>
              </div>

              <div className="border border-line divide-y divide-line">
                {detailQuery.data.students.filter((s) => s.accessStatus !== 'REMOVED').length === 0 ? (
                  <div className="p-4 text-center text-[13px] text-muted">Chưa có thí sinh nào trong ca thi này.</div>
                ) : (
                  detailQuery.data.students
                    .filter((s) => s.accessStatus !== 'REMOVED')
                    .map((st) => (
                      <div key={st.studentId} className="flex items-center justify-between px-3 py-2 text-[13px]">
                        <div>
                          <span className="font-medium text-ink">{st.fullName}</span>
                          <span className="ml-2 text-[12px] text-muted">
                            {st.username} {st.studentCode ? `· ${st.studentCode}` : ''}
                          </span>
                        </div>
                        <div className="flex items-center gap-3">
                          {st.latestAttemptId &&
                          (st.latestAttemptStatus === 'REQUIRES_REVIEW' || st.latestAttemptStatus === 'AUTHENTICATING') ? (
                            <Button
                              variant="secondary"
                              size="sm"
                              onClick={() => setApproveTarget({ attemptId: st.latestAttemptId!, fullName: st.fullName })}
                            >
                              Duyệt check-in
                            </Button>
                          ) : null}
                          <span className="font-mono text-[12px] text-muted">Mã {st.assignedVariantCode}</span>
                          <Button variant="ghost" size="sm" onClick={() => removeStudentMutation.mutate(st.studentId)}>
                            Gỡ
                          </Button>
                        </div>
                      </div>
                    ))
                )}
              </div>
            </div>
          </div>
        ) : null}
      </Drawer>

      {/* Manual Check-In Approval Confirm Dialog */}
      <ConfirmActionDialog
        open={Boolean(approveTarget)}
        onClose={() => setApproveTarget(null)}
        title={`Phê duyệt check-in — ${approveTarget?.fullName ?? ''}`}
        consequence="Thí sinh sẽ được chuyển sang trạng thái sẵn sàng và có thể bấm Bắt đầu làm bài. Thao tác này được lưu nhật ký kiểm toán."
        confirmLabel="Xác nhận duyệt"
        tone="warning"
        loading={approveCheckInMutation.isPending}
        onConfirm={(reason) => {
          if (approveTarget) {
            approveCheckInMutation.mutate({ attemptId: approveTarget.attemptId, reason });
          }
        }}
      />

      {/* Transition Confirm Dialog */}
      <ConfirmActionDialog
        open={Boolean(transitionTarget)}
        onClose={() => setTransitionTarget(null)}
        title={transitionTarget?.title ?? ''}
        consequence={transitionTarget?.consequence ?? ''}
        confirmLabel="Xác nhận"
        tone={transitionTarget?.tone ?? 'warning'}
        requireReason={transitionTarget?.requireReason ?? false}
        loading={transitionMutation.isPending}
        onConfirm={(reason) => {
          if (transitionTarget) {
            transitionMutation.mutate({
              id: transitionTarget.session.id,
              targetStatus: transitionTarget.targetStatus,
              reason,
            });
          }
        }}
      />
    </RoleShell>
  );
}

