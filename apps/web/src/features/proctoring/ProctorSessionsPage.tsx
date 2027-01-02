import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Eye } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, DataTable, StatusTag } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { proctoringApi, type ProctorSessionItem } from './proctoring.api';

const STATUS_META: Record<string, { label: string; tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger' }> = {
  DRAFT: { label: 'Nháp', tone: 'neutral' },
  SCHEDULED: { label: 'Đã lên lịch', tone: 'info' },
  READY: { label: 'Mở check-in', tone: 'info' },
  LIVE: { label: 'Đang diễn ra', tone: 'success' },
  PAUSED: { label: 'Tạm dừng', tone: 'warning' },
  CLOSED: { label: 'Đã đóng', tone: 'neutral' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger' },
  ARCHIVED: { label: 'Đã lưu trữ', tone: 'neutral' },
};

export function ProctorSessionsPage() {
  const navigate = useNavigate();

  const query = useQuery({
    queryKey: ['proctor-sessions'],
    queryFn: () => proctoringApi.listMonitorableSessions(),
  });

  const columns = useMemo<ColumnDef<ProctorSessionItem>[]>(
    () => [
      {
        accessorKey: 'code',
        header: 'Mã ca',
        cell: ({ row }) => <span className="font-medium">{row.original.code}</span>,
      },
      {
        accessorKey: 'title',
        header: 'Ca thi / Đề thi',
        cell: ({ row }) => (
          <div>
            <div className="font-medium">{row.original.title}</div>
            <div className="text-[12px] leading-4 text-muted">{row.original.examTitle}</div>
          </div>
        ),
      },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const meta = STATUS_META[row.original.status] ?? { label: 'Khác', tone: 'neutral' as const };
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        accessorKey: 'activeAttemptCount',
        header: 'Đang thi / Tổng',
        meta: { align: 'right' },
        cell: ({ row }) => (
          <span>
            {row.original.activeAttemptCount} / {row.original.studentCount}
          </span>
        ),
      },
      {
        accessorKey: 'openAlertCount',
        header: 'Tín hiệu cần xem',
        meta: { align: 'right' },
        cell: ({ row }) => (
          <span className={row.original.openAlertCount > 0 ? 'font-medium' : 'text-muted'}>
            {row.original.openAlertCount}
          </span>
        ),
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => (
          <div className="flex items-center justify-end gap-1">
            <Button variant="secondary" size="row" onClick={() => navigate(`/proctor/sessions/${row.original.sessionId}`)}>
              <Eye className="h-4 w-4" aria-hidden="true" />
              <span>Mở giám sát</span>
            </Button>
          </div>
        ),
      },
    ],
    [navigate],
  );

  return (
    <RoleShell pageTitle="Giám sát ca thi">
      <DataTable
        columns={columns}
        data={query.data ?? []}
        loading={query.isLoading}
        errorMessage={query.error ? extractUserError(query.error).message : null}
        onRetry={() => void query.refetch()}
        emptyMessage="Hiện chưa có ca thi nào được phân công giám sát."
      />
    </RoleShell>
  );
}
