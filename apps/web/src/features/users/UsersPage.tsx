import { useMemo, useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Plus, Upload } from 'lucide-react';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  DataTable,
  Dialog,
  Drawer,
  FormField,
  InlineAlert,
  Input,
  Select,
  StatusTag,
  useToast,
} from '@/components/ui';
import { cn } from '@/lib/cn';
import { extractUserError, getFieldErrorMessage } from '@/lib/error-messages';
import { roleNames } from '@/lib/labels';
import { usersApi, type UserImportResult, type UserItem } from './users.api';

const ROLE_OPTIONS = [
  { code: 'ADMIN', label: 'Quản trị viên' },
  { code: 'TEACHER', label: 'Giảng viên' },
  { code: 'PROCTOR', label: 'Giám thị' },
  { code: 'STUDENT', label: 'Thí sinh' },
];

const createUserSchema = z.object({
  username: z.string().trim().min(3, 'Tên đăng nhập tối thiểu 3 ký tự.'),
  email: z.string().trim().email('Email không đúng định dạng.'),
  password: z.string().min(8, 'Mật khẩu tối thiểu 8 ký tự.'),
  fullName: z.string().trim().min(1, 'Vui lòng nhập họ và tên.'),
  studentOrStaffCode: z.string().trim().optional(),
  phone: z.string().trim().optional(),
  roleCode: z.string().min(1, 'Vui lòng chọn vai trò.'),
});

type CreateUserValues = z.infer<typeof createUserSchema>;

export function UsersPage() {
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const [search, setSearch] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [page, setPage] = useState(0);

  const [createOpen, setCreateOpen] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [editTarget, setEditTarget] = useState<UserItem | null>(null);
  const [editFullName, setEditFullName] = useState('');
  const [editEmail, setEditEmail] = useState('');
  const [editCode, setEditCode] = useState('');
  const [editPhone, setEditPhone] = useState('');
  const [editError, setEditError] = useState<string | null>(null);
  const [statusTarget, setStatusTarget] = useState<UserItem | null>(null);
  const [roleTarget, setRoleTarget] = useState<UserItem | null>(null);
  const [selectedRoleCodes, setSelectedRoleCodes] = useState<string[]>([]);
  const [roleReason, setRoleReason] = useState('');
  const [importOpen, setImportOpen] = useState(false);
  const [importResult, setImportResult] = useState<UserImportResult | null>(null);

  const query = useQuery({
    queryKey: ['users', search, roleFilter, statusFilter, page],
    queryFn: () =>
      usersApi.list({
        q: search || undefined,
        role: roleFilter || undefined,
        status: statusFilter || undefined,
        page,
        size: 15,
      }),
    placeholderData: keepPreviousData,
  });

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<CreateUserValues>({
    resolver: zodResolver(createUserSchema),
    defaultValues: { roleCode: 'STUDENT' },
  });

  const createMutation = useMutation({
    mutationFn: (v: CreateUserValues) =>
      usersApi.create({
        username: v.username,
        email: v.email,
        password: v.password,
        fullName: v.fullName,
        studentOrStaffCode: v.studentOrStaffCode || undefined,
        phone: v.phone || undefined,
        roleCodes: [v.roleCode],
      }),
    onSuccess: () => {
      notify('Đã tạo tài khoản mới.', 'success');
      setCreateOpen(false);
      setCreateError(null);
      reset();
      void queryClient.invalidateQueries({ queryKey: ['users'] });
    },
    onError: (err) => setCreateError(extractUserError(err).message),
  });

  const updateMutation = useMutation({
    mutationFn: () => {
      if (!editTarget) throw new Error('Missing target');
      return usersApi.update(editTarget.id, {
        email: editEmail.trim(),
        fullName: editFullName.trim(),
        studentOrStaffCode: editCode.trim() || undefined,
        phone: editPhone.trim() || undefined,
      });
    },
    onSuccess: () => {
      notify('Đã cập nhật thông tin tài khoản.', 'success');
      setEditTarget(null);
      setEditError(null);
      void queryClient.invalidateQueries({ queryKey: ['users'] });
    },
    onError: (err) => setEditError(extractUserError(err).message),
  });

  const statusMutation = useMutation({
    mutationFn: ({ user, reason }: { user: UserItem; reason: string }) =>
      usersApi.changeStatus(user.id, user.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE', reason),
    onSuccess: () => {
      notify('Đã cập nhật trạng thái tài khoản.', 'success');
      setStatusTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['users'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const rolesMutation = useMutation({
    mutationFn: () => {
      if (!roleTarget) throw new Error('Missing target');
      return usersApi.updateRoles(roleTarget.id, selectedRoleCodes, roleReason.trim());
    },
    onSuccess: () => {
      notify('Đã cập nhật vai trò tài khoản.', 'success');
      setRoleTarget(null);
      setRoleReason('');
      void queryClient.invalidateQueries({ queryKey: ['users'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const importMutation = useMutation({
    mutationFn: (file: File) => usersApi.importFile(file),
    onSuccess: (res) => {
      setImportResult(res);
      notify(`Đã nhập ${res.importedCount}/${res.totalRows} tài khoản.`, 'info');
      void queryClient.invalidateQueries({ queryKey: ['users'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<UserItem, unknown>[]>(
    () => [
      { accessorKey: 'username', header: 'Tài khoản' },
      { accessorKey: 'fullName', header: 'Họ và tên' },
      { accessorKey: 'studentOrStaffCode', header: 'Mã SV/CB', cell: ({ row }) => row.original.studentOrStaffCode ?? '—' },
      { accessorKey: 'email', header: 'Email' },
      {
        accessorKey: 'roles',
        header: 'Vai trò',
        cell: ({ row }) => roleNames(row.original.roles),
      },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const s = row.original.status;
          if (s === 'ACTIVE') return <StatusTag label="Hoạt động" tone="success" />;
          if (s === 'LOCKED') return <StatusTag label="Tạm khóa" tone="warning" />;
          return <StatusTag label="Vô hiệu hóa" tone="danger" />;
        },
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => (
          <div className="flex items-center justify-end gap-1">
            <Button
              variant="ghost"
              size="row"
              onClick={() => {
                setEditTarget(row.original);
                setEditFullName(row.original.fullName);
                setEditEmail(row.original.email);
                setEditCode(row.original.studentOrStaffCode ?? '');
                setEditPhone(row.original.phone ?? '');
                setEditError(null);
              }}
            >
              Sửa
            </Button>
            <Button
              variant="ghost"
              size="row"
              onClick={() => {
                setRoleTarget(row.original);
                setSelectedRoleCodes(row.original.roles);
                setRoleReason('');
              }}
            >
              Vai trò
            </Button>
            <Button
              variant="ghost"
              size="row"
              className={cn(
                'text-muted',
                row.original.status === 'ACTIVE' ? 'enabled:hover:text-status-danger' : 'enabled:hover:text-ink',
              )}
              onClick={() => setStatusTarget(row.original)}
            >
              {row.original.status === 'ACTIVE' ? 'Vô hiệu hóa' : 'Kích hoạt'}
            </Button>
          </div>
        ),
      },
    ],
    [],
  );

  return (
    <RoleShell
      pageTitle="Quản lý tài khoản"
      pageActions={
        <>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setImportResult(null);
              setImportOpen(true);
            }}
          >
            <Upload className="h-4 w-4" aria-hidden="true" />
            <span>Nhập CSV/Excel</span>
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
            <span>Thêm tài khoản</span>
          </Button>
        </>
      }
    >
      <DataTable
        columns={columns}
        data={query.data?.items ?? []}
        getRowId={(r) => r.id}
        loading={query.isLoading}
        fetching={query.isPlaceholderData}
        refreshing={query.isFetching}
        errorMessage={query.error ? extractUserError(query.error).message : null}
        onRetry={() => void query.refetch()}
        emptyMessage="Không tìm thấy tài khoản nào."
        searchValue={search}
        onSearchChange={(val) => {
          setSearch(val);
          setPage(0);
        }}
        searchPlaceholder="Tìm theo tài khoản, họ tên, mã, email..."
        filterSlot={
          <>
            <Select
              aria-label="Lọc vai trò"
              value={roleFilter}
              onChange={(e) => {
                setRoleFilter(e.target.value);
                setPage(0);
              }}
              className="w-[160px] h-[36px]"
              placeholderOption="Tất cả vai trò"
              options={ROLE_OPTIONS.map((r) => ({ value: r.code, label: r.label }))}
            />
            <Select
              aria-label="Lọc trạng thái"
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              className="w-[160px] h-[36px]"
              placeholderOption="Tất cả trạng thái"
              options={[
                { value: 'ACTIVE', label: 'Hoạt động' },
                { value: 'DISABLED', label: 'Vô hiệu hóa' },
                { value: 'LOCKED', label: 'Tạm khóa' },
              ]}
            />
          </>
        }
        pagination={
          query.data
            ? {
                page: query.data.page,
                size: query.data.size,
                totalItems: query.data.totalItems,
                totalPages: query.data.totalPages,
                onPageChange: setPage,
              }
            : undefined
        }
      />

      <Drawer
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Thêm tài khoản mới"
        footer={
          <>
            <Button variant="secondary" onClick={() => setCreateOpen(false)}>
              Hủy
            </Button>
            <Button type="submit" form="user-create-form" variant="primary" loading={createMutation.isPending}>
              Tạo tài khoản
            </Button>
          </>
        }
      >
        <form
          id="user-create-form"
          noValidate
          onSubmit={handleSubmit((v) => createMutation.mutate(v))}
          className="flex flex-col gap-3.5"
        >
          {createError && <InlineAlert tone="danger" message={createError} />}
          <FormField label="Tên đăng nhập" htmlFor="u-username" required error={errors.username?.message}>
            <Input id="u-username" hasError={Boolean(errors.username)} {...register('username')} />
          </FormField>
          <FormField label="Họ và tên" htmlFor="u-fullname" required error={errors.fullName?.message}>
            <Input id="u-fullname" hasError={Boolean(errors.fullName)} {...register('fullName')} />
          </FormField>
          <FormField label="Email" htmlFor="u-email" required error={errors.email?.message}>
            <Input id="u-email" type="email" hasError={Boolean(errors.email)} {...register('email')} />
          </FormField>
          <FormField label="Mật khẩu khởi tạo" htmlFor="u-pass" required error={errors.password?.message}>
            <Input id="u-pass" type="password" hasError={Boolean(errors.password)} {...register('password')} />
          </FormField>
          <FormField label="Mã sinh viên / Cán bộ" htmlFor="u-code">
            <Input id="u-code" {...register('studentOrStaffCode')} />
          </FormField>
          <FormField label="Vai trò" htmlFor="u-role" required error={errors.roleCode?.message}>
            <Select
              id="u-role"
              options={ROLE_OPTIONS.map((r) => ({ value: r.code, label: r.label }))}
              {...register('roleCode')}
            />
          </FormField>
        </form>
      </Drawer>

      <Drawer
        open={Boolean(editTarget)}
        onClose={() => setEditTarget(null)}
        title={editTarget ? `Sửa tài khoản — ${editTarget.username}` : ''}
        footer={
          <>
            <Button variant="secondary" onClick={() => setEditTarget(null)}>
              Hủy
            </Button>
            <Button type="submit" form="user-edit-form" variant="primary" loading={updateMutation.isPending}>
              Lưu thay đổi
            </Button>
          </>
        }
      >
        <form
          id="user-edit-form"
          onSubmit={(e) => {
            e.preventDefault();
            updateMutation.mutate();
          }}
          className="flex flex-col gap-3.5"
        >
          {editError && <InlineAlert tone="danger" message={editError} />}
          <FormField label="Họ và tên" htmlFor="eu-fullname" required>
            <Input id="eu-fullname" value={editFullName} onChange={(e) => setEditFullName(e.target.value)} required />
          </FormField>
          <FormField label="Email" htmlFor="eu-email" required>
            <Input id="eu-email" type="email" value={editEmail} onChange={(e) => setEditEmail(e.target.value)} required />
          </FormField>
          <FormField label="Mã sinh viên / Cán bộ" htmlFor="eu-code">
            <Input id="eu-code" value={editCode} onChange={(e) => setEditCode(e.target.value)} />
          </FormField>
          <FormField label="Số điện thoại" htmlFor="eu-phone">
            <Input id="eu-phone" value={editPhone} onChange={(e) => setEditPhone(e.target.value)} />
          </FormField>
        </form>
      </Drawer>

      <Dialog
        open={Boolean(roleTarget)}
        onClose={() => setRoleTarget(null)}
        title={roleTarget ? `Cập nhật vai trò — ${roleTarget.username}` : ''}
        footer={
          <>
            <Button variant="secondary" onClick={() => setRoleTarget(null)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              loading={rolesMutation.isPending}
              disabled={selectedRoleCodes.length === 0 || roleReason.trim().length < 5}
              onClick={() => rolesMutation.mutate()}
            >
              Lưu vai trò
            </Button>
          </>
        }
      >
        <div className="flex flex-col gap-3">
          <div className="flex flex-col gap-2">
            {ROLE_OPTIONS.map((r) => (
              <Checkbox
                key={r.code}
                id={`role-${r.code}`}
                label={r.label}
                checked={selectedRoleCodes.includes(r.code)}
                onChange={(e) => {
                  if (e.target.checked) setSelectedRoleCodes((prev) => [...prev, r.code]);
                  else setSelectedRoleCodes((prev) => prev.filter((c) => c !== r.code));
                }}
              />
            ))}
          </div>
          <FormField label="Lý do thay đổi" htmlFor="role-reason" required hint="Tối thiểu 5 ký tự để ghi nhật ký kiểm toán.">
            <Input id="role-reason" value={roleReason} onChange={(e) => setRoleReason(e.target.value)} />
          </FormField>
        </div>
      </Dialog>

      <ConfirmActionDialog
        open={Boolean(statusTarget)}
        onClose={() => setStatusTarget(null)}
        title={statusTarget?.status === 'ACTIVE' ? 'Vô hiệu hóa tài khoản' : 'Kích hoạt lại tài khoản'}
        consequence={
          statusTarget?.status === 'ACTIVE'
            ? `Tài khoản ${statusTarget.username} sẽ bị thu hồi toàn bộ phiên đăng nhập và không thể truy cập hệ thống.`
            : `Tài khoản ${statusTarget?.username ?? ''} sẽ được phép đăng nhập trở lại.`
        }
        confirmLabel={statusTarget?.status === 'ACTIVE' ? 'Vô hiệu hóa' : 'Kích hoạt'}
        tone={statusTarget?.status === 'ACTIVE' ? 'danger' : 'warning'}
        loading={statusMutation.isPending}
        onConfirm={(reason) => {
          if (statusTarget) statusMutation.mutate({ user: statusTarget, reason });
        }}
      />

      <Dialog open={importOpen} onClose={() => setImportOpen(false)} title="Nhập danh sách tài khoản (CSV / XLSX)">
        <div className="flex flex-col gap-3">
          <p className="text-[13px] text-muted">
            Cột chuẩn: <code className="text-ink">username, email, password, fullName, studentOrStaffCode, roleCode</code>
          </p>
          <FormField label="Tệp danh sách" htmlFor="users-import-file">
            <input
              id="users-import-file"
              type="file"
              accept=".csv,.xlsx"
              onChange={(e) => {
                const f = e.target.files?.[0];
                if (f) importMutation.mutate(f);
              }}
              className="text-[13px]"
            />
          </FormField>
          {importResult && (
            <div className="border border-line p-3 bg-subtle text-[13px] flex flex-col gap-2">
              <div>
                Thành công: <strong>{importResult.importedCount}</strong> / {importResult.totalRows} dòng (Bỏ qua: {importResult.skippedCount})
              </div>
              {importResult.errors.length > 0 && (
                <ul className="list-disc pl-5 text-status-danger space-y-1 max-h-40 overflow-y-auto">
                  {importResult.errors.map((err, i) => (
                    <li key={i}>
                      Dòng {err.rowNumber} ({err.field}): {getFieldErrorMessage(err.code)}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </div>
      </Dialog>
    </RoleShell>
  );
}

