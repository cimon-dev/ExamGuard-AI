import { useState } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  DataTable,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { deviceName, roleNames } from '@/lib/labels';
import { ChangePasswordForm } from './ChangePasswordForm';
import { authApi, type ActiveSessionItem, type LoginEventItem } from './auth.api';
import { useAuthStore } from './auth.store';

export function AccountPage() {
  const user = useAuthStore((s) => s.user);
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const [tab, setTab] = useState('profile');
  const [historyPage, setHistoryPage] = useState(0);
  const [revokeTarget, setRevokeTarget] = useState<ActiveSessionItem | null>(null);

  const sessionsQuery = useQuery({
    queryKey: ['auth-sessions'],
    queryFn: () => authApi.listActiveSessions(),
    enabled: tab === 'sessions',
  });

  const revokeMutation = useMutation({
    mutationFn: (sessionId: string) => authApi.revokeSession(sessionId),
    onSuccess: () => {
      notify('Đã thu hồi phiên đăng nhập.', 'info');
      setRevokeTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['auth-sessions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const historyQuery = useQuery({
    queryKey: ['auth-login-history', historyPage],
    queryFn: () => authApi.listLoginHistory(historyPage, 10),
    enabled: tab === 'history',
    placeholderData: keepPreviousData,
  });

  const sessionColumns: ColumnDef<ActiveSessionItem, unknown>[] = [
    { accessorKey: 'ipAddress', header: 'Địa chỉ IP', cell: ({ row }) => row.original.ipAddress ?? '—' },
    {
      accessorKey: 'userAgent',
      header: 'Thiết bị / Trình duyệt',
      cell: ({ row }) => deviceName(row.original.userAgent),
    },
    {
      accessorKey: 'lastSeenAt',
      header: 'Hoạt động gần nhất',
      cell: ({ row }) => formatDateTime(row.original.lastSeenAt),
    },
    {
      id: 'state',
      header: 'Trạng thái',
      cell: ({ row }) => (row.original.current ? <StatusTag label="Phiên hiện tại" tone="success" /> : <StatusTag label="Đang hoạt động" tone="info" />),
    },
    {
      id: 'actions',
      header: 'Thao tác',
      cell: ({ row }) =>
        row.original.current ? null : (
          <div className="flex items-center justify-end gap-1">
            <Button variant="ghost" size="row" onClick={() => setRevokeTarget(row.original)}>
              Thu hồi
            </Button>
          </div>
        ),
    },
  ];

  const historyColumns: ColumnDef<LoginEventItem, unknown>[] = [
    {
      accessorKey: 'createdAt',
      header: 'Thời gian',
      cell: ({ row }) => formatDateTime(row.original.createdAt),
    },
    {
      accessorKey: 'success',
      header: 'Kết quả',
      cell: ({ row }) => (row.original.success ? <StatusTag label="Thành công" tone="success" /> : <StatusTag label="Thất bại" tone="danger" />),
    },
    { accessorKey: 'ipAddress', header: 'IP', cell: ({ row }) => row.original.ipAddress ?? '—' },
    {
      accessorKey: 'userAgent',
      header: 'Trình duyệt',
      cell: ({ row }) => deviceName(row.original.userAgent),
    },
  ];

  return (
    <RoleShell pageTitle="Tài khoản cá nhân">
      <div className="flex flex-col gap-4">
        <Tabs
          activeId={tab}
          onChange={setTab}
          items={[
            { id: 'profile', label: 'Thông tin & Đổi mật khẩu' },
            { id: 'sessions', label: 'Phiên đăng nhập' },
            { id: 'history', label: 'Lịch sử đăng nhập' },
          ]}
        />

        {tab === 'profile' && user && (
          <div className="flex flex-col gap-5 max-w-[560px]">
            <section className="flex flex-col gap-3">
              <h2 className="text-[13px] leading-5 font-semibold text-ink">Thông tin tài khoản</h2>
              <dl className="grid grid-cols-[140px_minmax(0,1fr)] gap-y-2 break-words">
                <dt className="text-muted">Họ và tên</dt>
                <dd className="font-medium">{user.fullName}</dd>
                <dt className="text-muted">Tài khoản</dt>
                <dd>{user.username}</dd>
                <dt className="text-muted">Email</dt>
                <dd>{user.email}</dd>
                <dt className="text-muted">Mã SV / CB</dt>
                <dd>{user.studentOrStaffCode ?? '—'}</dd>
                <dt className="text-muted">Vai trò</dt>
                <dd>{roleNames(user.roles)}</dd>
              </dl>
            </section>

            <section className="flex flex-col gap-4 max-w-[360px] border-t border-line pt-5">
              <h2 className="text-[13px] leading-5 font-semibold text-ink">Đổi mật khẩu</h2>
              <ChangePasswordForm
                onChanged={() => {
                  notify('Đã đổi mật khẩu thành công.', 'success');
                  void queryClient.invalidateQueries({ queryKey: ['auth-sessions'] });
                }}
              />
            </section>
          </div>
        )}

        {tab === 'sessions' && (
          <DataTable
            columns={sessionColumns}
            data={sessionsQuery.data ?? []}
            loading={sessionsQuery.isLoading}
            errorMessage={sessionsQuery.error ? extractUserError(sessionsQuery.error).message : null}
            onRetry={() => void sessionsQuery.refetch()}
            emptyMessage="Không có phiên đăng nhập nào đang hoạt động."
          />
        )}

        {tab === 'history' && (
          <DataTable
            columns={historyColumns}
            data={historyQuery.data?.items ?? []}
            loading={historyQuery.isLoading}
            fetching={historyQuery.isPlaceholderData}
            refreshing={historyQuery.isFetching}
            errorMessage={historyQuery.error ? extractUserError(historyQuery.error).message : null}
            onRetry={() => void historyQuery.refetch()}
            emptyMessage="Chưa có lịch sử đăng nhập."
            pagination={
              historyQuery.data
                ? {
                    page: historyQuery.data.page,
                    size: historyQuery.data.size,
                    totalItems: historyQuery.data.totalItems,
                    totalPages: historyQuery.data.totalPages,
                    onPageChange: setHistoryPage,
                  }
                : undefined
            }
          />
        )}
      </div>

      <ConfirmActionDialog
        open={Boolean(revokeTarget)}
        onClose={() => setRevokeTarget(null)}
        title="Thu hồi phiên đăng nhập"
        consequence={`${deviceName(revokeTarget?.userAgent)}${revokeTarget?.ipAddress ? ` (IP ${revokeTarget.ipAddress})` : ''} sẽ bị đăng xuất và phải đăng nhập lại.`}
        confirmLabel="Thu hồi"
        requireReason={false}
        loading={revokeMutation.isPending}
        onConfirm={() => {
          if (revokeTarget) revokeMutation.mutate(revokeTarget.id);
        }}
      />
    </RoleShell>
  );
}

