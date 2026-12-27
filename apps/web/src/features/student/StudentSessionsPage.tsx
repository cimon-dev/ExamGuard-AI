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

  const columns = useMemo<ColumnDef<StudentSessionCardItem>[]>(
    () => [
      {
        accessorKey: 'code',
        header: 'Mã ca',
        cell: ({ row }) => <span className="font-mono text-[13px] font-medium text-ink">{row.original.code}</span>,
      },
      {
        accessorKey: 'title',
        header: 'Bài thi / Ca thi',
        cell: ({ row }) => (
          <div>
            <div className="text-[13px] font-medium text-ink">{row.original.title}</div>
            <div className="text-[11px] text-muted">{row.original.examTitle}</div>
          </div>
        ),
      },
      {
        id: 'window',
        header: 'Thời gian',
        cell: ({ row }) => (
          <div className="text-[12px] text-muted tabular-nums">
            <div>{new Date(row.original.startsAt).toLocaleString('vi-VN')}</div>
            <div>đến {new Date(row.original.endsAt).toLocaleString('vi-VN')}</div>
          </div>
        ),
      },
      {
        accessorKey: 'durationMinutes',
        header: 'Thời lượng',
        cell: ({ row }) => <span className="tabular-nums text-[13px]">{row.original.durationMinutes} phút</span>,
      },
      {
        accessorKey: 'sessionStatus',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const s = row.original;
          if (s.latestAttemptStatus === 'SUBMITTED' || s.latestAttemptStatus === 'AUTO_SUBMITTED') {
            return <StatusTag tone="success" label="Đã nộp bài" />;
          }
          if (s.latestAttemptStatus === 'IN_PROGRESS' || s.latestAttemptStatus === 'INTERRUPTED') {
            return <StatusTag tone="warning" label="Đang làm bài" />;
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
        id: 'action',
        header: 'Thao tác',
        cell: ({ row }) => {
          const s = row.original;
          if (s.latestAttemptId && (s.latestAttemptStatus === 'SUBMITTED' || s.latestAttemptStatus === 'AUTO_SUBMITTED')) {
            return (
              <Button variant="secondary" size="sm" onClick={() => navigate(`/student/attempts/${s.latestAttemptId}/receipt`)}>
                <ReceiptText className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Biên nhận</span>
              </Button>
            );
          }
          if (s.latestAttemptId && (s.latestAttemptStatus === 'IN_PROGRESS' || s.latestAttemptStatus === 'INTERRUPTED' || s.latestAttemptStatus === 'RECONNECTING')) {
            return (
              <Button variant="primary" size="sm" onClick={() => navigate(`/student/attempts/${s.latestAttemptId}`)}>
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Tiếp tục làm bài</span>
              </Button>
            );
          }
          if (s.requireFaceVerification) {
            const canCheckIn = s.sessionStatus === 'READY' || s.sessionStatus === 'LIVE';
            return (
              <Button
                variant="primary"
                size="sm"
                disabled={!canCheckIn}
                onClick={() => navigate(`/student/sessions/${s.sessionId}/check-in`)}
              >
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{s.latestAttemptStatus === 'READY' ? 'Vào làm bài' : 'Check-in & Vào thi'}</span>
              </Button>
            );
          }
          const canEnter = s.sessionStatus === 'LIVE';
          return (
            <Button variant="primary" size="sm" disabled={!canEnter} onClick={() => setConfirmSession(s)}>
              <Play className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Vào thi</span>
            </Button>
          );
        },
      },
    ],
    [navigate],
  );

  return (
    <RoleShell pageTitle="Ca thi của tôi">
      <DataTable
        columns={columns}
        data={sessionsQuery.data ?? []}
        loading={sessionsQuery.isLoading}
        errorMessage={sessionsQuery.error ? extractUserError(sessionsQuery.error).message : null}
        onRetry={() => void sessionsQuery.refetch()}
        emptyMessage="Hiện chưa có ca thi nào được gán cho bạn."
      />

      <Dialog
        open={Boolean(confirmSession)}
        onClose={() => setConfirmSession(null)}
        title="Xác nhận vào phòng thi"
        footer={
          <div className="flex justify-end gap-2">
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
          </div>
        }
      >
        {confirmSession ? (
          <div className="space-y-2 text-[13px] text-ink">
            <div className="font-medium">{confirmSession.title}</div>
            <div className="text-muted">Thời lượng: {confirmSession.durationMinutes} phút. Đồng hồ được tính theo máy chủ ngay khi bắt đầu.</div>
            <div className="text-muted">Bài làm được tự động lưu. Nếu mất mạng tạm thời, đáp án sẽ được giữ trên máy và tự đồng bộ khi có mạng lại.</div>
          </div>
        ) : null}
      </Dialog>
    </RoleShell>
  );
}

