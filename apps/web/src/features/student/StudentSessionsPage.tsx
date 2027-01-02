import { useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Play, ReceiptText } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, DataTable, Dialog, StatusTag, useToast } from '@/components/ui';
import { attemptsApi } from '@/features/attempts/attempts.api';
import { sessionsApi, type SessionStatus, type StudentSessionCardItem } from '@/features/sessions/sessions.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime, formatRange } from '@/lib/format';

const SESSION_LABELS: Record<SessionStatus, { label: string; tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger' }> = {
  DRAFT: { label: 'Nháp', tone: 'neutral' },
  SCHEDULED: { label: 'Sắp diễn ra', tone: 'info' },
  READY: { label: 'Mở check-in', tone: 'info' },
  LIVE: { label: 'Đang mở', tone: 'success' },
  PAUSED: { label: 'Tạm dừng', tone: 'warning' },
  CLOSED: { label: 'Đã kết thúc', tone: 'neutral' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger' },
  ARCHIVED: { label: 'Đã lưu trữ', tone: 'neutral' },
};

/** Đã bắt đầu làm bài và chưa nộp; tạm dừng vẫn thuộc nhóm này nên thí sinh quay lại đúng lượt cũ. */
const IN_EXAM_STATUSES = new Set(['IN_PROGRESS', 'PAUSED', 'INTERRUPTED', 'RECONNECTING']);

function isSubmitted(s: StudentSessionCardItem): boolean {
  return s.latestAttemptStatus === 'SUBMITTED' || s.latestAttemptStatus === 'AUTO_SUBMITTED';
}

function isSessionOpen(s: StudentSessionCardItem): boolean {
  return ['SCHEDULED', 'READY', 'LIVE', 'PAUSED'].includes(s.sessionStatus);
}

/** Đã nộp bài nhưng còn được thi thêm một lượt. */
function hasAnotherAttempt(s: StudentSessionCardItem): boolean {
  return isSubmitted(s) && s.attemptAvailable && isSessionOpen(s);
}

/** Lý do chưa có nút vào thi. */
function entryHint(s: StudentSessionCardItem): string {
  if (s.sessionStatus === 'PAUSED') return 'Chờ mở lại';
  if (s.sessionStatus !== 'SCHEDULED' && s.sessionStatus !== 'READY') return '—';
  const opensAt = s.requireFaceVerification ? s.checkinOpenAt : s.startsAt;
  return Date.parse(opensAt) > Date.now() ? `Mở lúc ${formatDateTime(opensAt)}` : 'Chờ mở ca';
}

export function StudentSessionsPage() {
  const navigate = useNavigate();
  const { notify } = useToast();
  const [confirmSession, setConfirmSession] = useState<StudentSessionCardItem | null>(null);

  const sessionsQuery = useQuery({
    queryKey: ['student-sessions'],
    queryFn: () => sessionsApi.listMyStudentSessions(),
  });

  const enterAndStartMutation = useMutation({
    mutationFn: async (item: StudentSessionCardItem) => {
      const state = await attemptsApi.enterSession(item.sessionId);
      if (state.status === 'AUTHENTICATING') {
        await attemptsApi.verifyReady(state.attemptId);
      }
      if (state.status === 'READY' || state.status === 'AUTHENTICATING') {
        await attemptsApi.start(state.attemptId);
      }
      return state.attemptId;
    },
    onSuccess: (attemptId) => {
      setConfirmSession(null);
      navigate(`/student/attempts/${attemptId}`);
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<StudentSessionCardItem>[]>(() => {
    const entryAction = (s: StudentSessionCardItem) => {
      if (s.accessStatus === 'LOCKED') {
        return <span className="text-muted">Liên hệ giám thị</span>;
      }
      if (s.latestAttemptId && s.latestAttemptStatus && IN_EXAM_STATUSES.has(s.latestAttemptStatus)) {
        return (
          <Button variant="primary" size="row" onClick={() => navigate(`/student/attempts/${s.latestAttemptId}`)}>
            <Play className="h-4 w-4" aria-hidden="true" />
            <span>Tiếp tục làm bài</span>
          </Button>
        );
      }
      if (isSessionOpen(s) && !s.attemptAvailable) {
        return <span className="text-muted">{Date.parse(s.endsAt) < Date.now() ? 'Đã hết giờ' : 'Liên hệ giám thị'}</span>;
      }
      const canEnter = s.sessionStatus === 'LIVE' || (s.requireFaceVerification && s.sessionStatus === 'READY');
      if (!canEnter) {
        return <span className="text-muted">{entryHint(s)}</span>;
      }
      if (s.requireFaceVerification) {
        return (
          <Button variant="primary" size="row" onClick={() => navigate(`/student/sessions/${s.sessionId}/check-in`)}>
            <Play className="h-4 w-4" aria-hidden="true" />
            <span>{s.latestAttemptStatus === 'READY' ? 'Vào làm bài' : 'Check-in & Vào thi'}</span>
          </Button>
        );
      }
      return (
        <Button variant="primary" size="row" onClick={() => setConfirmSession(s)}>
          <Play className="h-4 w-4" aria-hidden="true" />
          <span>Vào thi</span>
        </Button>
      );
    };

    return [
      {
        accessorKey: 'code',
        header: 'Mã ca',
        meta: { className: 'max-md:hidden' },
        cell: ({ row }) => <span className="whitespace-nowrap">{row.original.code}</span>,
      },
      {
        accessorKey: 'title',
        header: 'Bài thi / Ca thi',
        cell: ({ row }) => (
          <div className="py-1.5">
            <div className="font-medium text-ink">{row.original.title}</div>
            <div className="text-[12px] leading-4 text-muted">{row.original.examTitle}</div>
          </div>
        ),
      },
      {
        id: 'window',
        header: 'Thời gian',
        cell: ({ row }) => {
          const range = formatRange(row.original.startsAt, row.original.endsAt);
          return (
            <div className="whitespace-nowrap">
              <div className="text-ink">{range.primary}</div>
              <div className="text-[12px] leading-4 text-muted">{range.secondary}</div>
            </div>
          );
        },
      },
      {
        accessorKey: 'durationMinutes',
        header: 'Thời lượng',
        meta: { align: 'right', className: 'max-md:hidden' },
        cell: ({ row }) => <span className="whitespace-nowrap">{row.original.durationMinutes} phút</span>,
      },
      {
        accessorKey: 'sessionStatus',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const s = row.original;
          if (hasAnotherAttempt(s)) {
            return <StatusTag tone="info" label={s.accessStatus === 'RETAKE_GRANTED' ? 'Được thi lại' : 'Còn lượt thi'} />;
          }
          if (isSubmitted(s)) {
            return <StatusTag tone="success" label="Đã nộp bài" />;
          }
          if (s.accessStatus === 'LOCKED') {
            return <StatusTag tone="danger" label="Tạm khóa" />;
          }
          if (s.latestAttemptStatus === 'PAUSED') {
            return <StatusTag tone="warning" label="Tạm dừng" />;
          }
          if (s.latestAttemptStatus && IN_EXAM_STATUSES.has(s.latestAttemptStatus)) {
            return <StatusTag tone="info" label="Đang làm bài" />;
          }
          if (s.latestAttemptStatus === 'VOIDED') {
            return <StatusTag tone="danger" label="Đã hủy lượt" />;
          }
          if (s.latestAttemptStatus === 'REQUIRES_REVIEW') {
            return <StatusTag tone="warning" label="Chờ giám thị duyệt" />;
          }
          if (s.latestAttemptStatus === 'READY') {
            return <StatusTag tone="success" label="Đã xác thực" />;
          }
          const meta = SESSION_LABELS[s.sessionStatus];
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => {
          const s = row.original;
          const entry = isSubmitted(s) && !hasAnotherAttempt(s) ? null : entryAction(s);
          if (!s.latestSubmittedAttemptId) return entry;
          return (
            <div className="flex items-center justify-end gap-2 whitespace-nowrap max-md:flex-col max-md:items-stretch max-md:py-1.5">
              {entry}
              <Button variant="secondary" size="row" onClick={() => navigate(`/student/attempts/${s.latestSubmittedAttemptId}/receipt`)}>
                <ReceiptText className="h-4 w-4" aria-hidden="true" />
                <span>Biên nhận</span>
              </Button>
            </div>
          );
        },
      },
    ];
  }, [navigate]);

  return (
    <RoleShell pageTitle="Ca thi của tôi">
      <DataTable
        columns={columns}
        data={sessionsQuery.data ?? []}
        loading={sessionsQuery.isLoading}
        errorMessage={sessionsQuery.error ? extractUserError(sessionsQuery.error).message : null}
        onRetry={() => void sessionsQuery.refetch()}
        emptyMessage="Hiện chưa có ca thi nào được gán cho bạn."
        minWidthClass=""
      />

      <Dialog
        open={Boolean(confirmSession)}
        onClose={() => setConfirmSession(null)}
        title="Xác nhận vào phòng thi"
        footer={
          <>
            <Button variant="secondary" onClick={() => setConfirmSession(null)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              loading={enterAndStartMutation.isPending}
              onClick={() => confirmSession && enterAndStartMutation.mutate(confirmSession)}
            >
              Bắt đầu làm bài
            </Button>
          </>
        }
      >
        {confirmSession ? (
          <div className="space-y-2">
            <div className="font-medium">{confirmSession.title}</div>
            <div className="text-muted">Thời lượng: {confirmSession.durationMinutes} phút. Đồng hồ được tính theo máy chủ ngay khi bắt đầu.</div>
            <div className="text-muted">Bài làm được tự động lưu. Nếu mất mạng tạm thời, đáp án sẽ được giữ trên máy và tự đồng bộ khi có mạng lại.</div>
          </div>
        ) : null}
      </Dialog>
    </RoleShell>
  );
}

