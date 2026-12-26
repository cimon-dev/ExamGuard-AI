import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, DataTable, FormField, InlineAlert, Input, StatusTag, Tabs, useToast } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { authApi, type ActiveSessionItem, type LoginEventItem } from './auth.api';
import { useAuthStore } from './auth.store';

const changePwdSchema = z
  .object({
    currentPassword: z.string().min(1, 'Vui lòng nhập mật khẩu hiện tại.'),
    newPassword: z.string().min(8, 'Mật khẩu mới cần tối thiểu 8 ký tự.'),
    confirmPassword: z.string().min(8, 'Vui lòng xác nhận mật khẩu mới.'),
  })
  .refine((d) => d.newPassword === d.confirmPassword, {
    message: 'Mật khẩu xác nhận không khớp.',
    path: ['confirmPassword'],
  });

type ChangePwdValues = z.infer<typeof changePwdSchema>;

export function AccountPage() {
  const user = useAuthStore((s) => s.user);
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const [tab, setTab] = useState('profile');
  const [historyPage, setHistoryPage] = useState(0);
  const [pwdError, setPwdError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<ChangePwdValues>({ resolver: zodResolver(changePwdSchema) });

  const changePwdMutation = useMutation({
    mutationFn: (v: ChangePwdValues) => authApi.changePassword({ currentPassword: v.currentPassword, newPassword: v.newPassword }),
    onSuccess: () => {
      notify('Đã đổi mật khẩu thành công.', 'success');
      reset();
      setPwdError(null);
      void queryClient.invalidateQueries({ queryKey: ['auth-sessions'] });
    },
    onError: (err) => setPwdError(extractUserError(err).message),
  });

  const sessionsQuery = useQuery({
    queryKey: ['auth-sessions'],
    queryFn: () => authApi.listActiveSessions(),
    enabled: tab === 'sessions',
  });

  const revokeMutation = useMutation({
    mutationFn: (sessionId: string) => authApi.revokeSession(sessionId),
    onSuccess: () => {
      notify('Đã thu hồi phiên đăng nhập.', 'info');
      void queryClient.invalidateQueries({ queryKey: ['auth-sessions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const historyQuery = useQuery({
    queryKey: ['auth-login-history', historyPage],
    queryFn: () => authApi.listLoginHistory(historyPage, 10),
    enabled: tab === 'history',
  });

  const sessionColumns: ColumnDef<ActiveSessionItem, unknown>[] = [
    { accessorKey: 'ipAddress', header: 'Địa chỉ IP', cell: ({ row }) => row.original.ipAddress ?? '—' },
    {
      accessorKey: 'userAgent',
      header: 'Thiết bị / Trình duyệt',
      cell: ({ row }) => <span className="truncate block max-w-[340px]">{row.original.userAgent ?? '—'}</span>,
    },
    {
      accessorKey: 'lastSeenAt',
      header: 'Hoạt động gần nhất',
      cell: ({ row }) => <span className="tabular-nums">{new Date(row.original.lastSeenAt).toLocaleString('vi-VN')}</span>,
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
          <Button variant="secondary" size="sm" onClick={() => revokeMutation.mutate(row.original.id)}>
            Thu hồi
          </Button>
        ),
    },
  ];

  const historyColumns: ColumnDef<LoginEventItem, unknown>[] = [
    {
      accessorKey: 'createdAt',
      header: 'Thời gian',
      cell: ({ row }) => <span className="tabular-nums">{new Date(row.original.createdAt).toLocaleString('vi-VN')}</span>,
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
      cell: ({ row }) => <span className="truncate block max-w-[360px]">{row.original.userAgent ?? '—'}</span>,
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
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
            <section className="border border-line p-5 bg-page">
              <h2 className="text-[15px] font-semibold mb-4">Thông tin tài khoản</h2>
              <dl className="grid grid-cols-[140px_1fr] gap-y-2.5 text-[14px]">
                <dt className="text-muted">Họ và tên</dt>
                <dd className="font-medium">{user.fullName}</dd>
                <dt className="text-muted">Tài khoản</dt>
                <dd>{user.username}</dd>
                <dt className="text-muted">Email</dt>
                <dd>{user.email}</dd>
                <dt className="text-muted">Mã SV / CB</dt>
                <dd>{user.studentOrStaffCode ?? '—'}</dd>
                <dt className="text-muted">Vai trò</dt>
                <dd>{user.roles.join(', ')}</dd>
              </dl>
            </section>

            <form
              noValidate
              onSubmit={handleSubmit((v) => changePwdMutation.mutate(v))}
              className="border border-line p-5 bg-page flex flex-col gap-3"
            >
              <h2 className="text-[15px] font-semibold">Đổi mật khẩu</h2>
              {pwdError && <InlineAlert tone="danger" message={pwdError} />}
              <FormField label="Mật khẩu hiện tại" htmlFor="cp-cur" required error={errors.currentPassword?.message}>
                <Input id="cp-cur" type="password" hasError={Boolean(errors.currentPassword)} {...register('currentPassword')} />
              </FormField>
              <FormField label="Mật khẩu mới" htmlFor="cp-new" required error={errors.newPassword?.message}>
                <Input id="cp-new" type="password" hasError={Boolean(errors.newPassword)} {...register('newPassword')} />
              </FormField>
              <FormField label="Xác nhận mật khẩu mới" htmlFor="cp-cfm" required error={errors.confirmPassword?.message}>
                <Input id="cp-cfm" type="password" hasError={Boolean(errors.confirmPassword)} {...register('confirmPassword')} />
              </FormField>
              <div className="pt-2">
                <Button type="submit" variant="primary" loading={changePwdMutation.isPending}>
                  Cập nhật mật khẩu
                </Button>
              </div>
            </form>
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
    </RoleShell>
  );
}

