import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, Checkbox, ConfirmActionDialog, ErrorState, LoadingState, useToast } from '@/components/ui';
import { cn } from '@/lib/cn';
import { extractUserError } from '@/lib/error-messages';
import { labelOf, PERMISSION_MODULE_LABELS } from '@/lib/labels';
import { rolesApi, type PermissionItem } from './roles.api';

export function RolesPage() {
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const rolesQuery = useQuery({ queryKey: ['roles'], queryFn: () => rolesApi.listRoles() });
  const permsQuery = useQuery({ queryKey: ['permissions'], queryFn: () => rolesApi.listPermissions() });

  const [selectedRoleId, setSelectedRoleId] = useState<string | null>(null);
  const [draftPerms, setDraftPerms] = useState<Set<string>>(new Set());
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [pendingRoleId, setPendingRoleId] = useState<string | null>(null);

  const activeRole = useMemo(() => {
    const list = rolesQuery.data ?? [];
    return list.find((r) => r.id === selectedRoleId) ?? list[0] ?? null;
  }, [rolesQuery.data, selectedRoleId]);

  useEffect(() => {
    if (activeRole) {
      setSelectedRoleId(activeRole.id);
      setDraftPerms(new Set(activeRole.permissionCodes));
    }
  }, [activeRole]);

  // Lượt render đầu chưa nạp quyền vào bản nháp, nên chỉ so sánh khi vai trò đã được chọn.
  const isDirty =
    activeRole !== null &&
    selectedRoleId === activeRole.id &&
    (draftPerms.size !== activeRole.permissionCodes.length ||
      activeRole.permissionCodes.some((code) => !draftPerms.has(code)));

  const selectRole = (roleId: string) => {
    if (roleId === activeRole?.id) return;
    if (isDirty) setPendingRoleId(roleId);
    else setSelectedRoleId(roleId);
  };

  const groupedPermissions = useMemo(() => {
    const map = new Map<string, PermissionItem[]>();
    for (const p of permsQuery.data ?? []) {
      const list = map.get(p.module) ?? [];
      list.push(p);
      map.set(p.module, list);
    }
    return Array.from(map.entries());
  }, [permsQuery.data]);

  const saveMutation = useMutation({
    mutationFn: (reason: string) => {
      if (!activeRole) throw new Error('No role selected');
      return rolesApi.updateRolePermissions(activeRole.id, Array.from(draftPerms), reason);
    },
    onSuccess: () => {
      notify('Đã cập nhật ma trận phân quyền.', 'success');
      setConfirmOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['roles'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  if (rolesQuery.isLoading || permsQuery.isLoading) {
    return (
      <RoleShell pageTitle="Phân quyền hệ thống">
        <LoadingState />
      </RoleShell>
    );
  }

  if (rolesQuery.error || permsQuery.error) {
    return (
      <RoleShell pageTitle="Phân quyền hệ thống">
        <ErrorState
          message={extractUserError(rolesQuery.error ?? permsQuery.error).message}
          onRetry={() => {
            void rolesQuery.refetch();
            void permsQuery.refetch();
          }}
        />
      </RoleShell>
    );
  }

  return (
    <RoleShell
      pageTitle="Phân quyền hệ thống"
      pageActions={
        activeRole ? (
          <Button variant="primary" size="sm" disabled={!isDirty} onClick={() => setConfirmOpen(true)}>
            Lưu thay đổi
          </Button>
        ) : null
      }
    >
      <div className="grid grid-cols-1 lg:grid-cols-[240px_1fr] gap-5">
        <section className="border border-line bg-page h-fit">
          <div className="px-3 py-2.5 border-b border-line bg-subtle text-[13px] font-semibold">Vai trò</div>
          <div className="flex flex-col">
            {(rolesQuery.data ?? []).map((role) => (
              <button
                key={role.id}
                type="button"
                onClick={() => selectRole(role.id)}
                className={cn(
                  'px-3 py-2.5 text-left border-b border-line last:border-b-0 border-l-2 cursor-pointer transition-colors',
                  role.id === activeRole?.id
                    ? 'border-l-primary bg-subtle font-medium text-primary'
                    : 'border-l-transparent hover:bg-hover text-ink',
                )}
              >
                <div className="text-[14px]">{role.name}</div>
                <div className="text-[12px] leading-4 font-normal text-muted">{role.permissionCodes.length} quyền</div>
              </button>
            ))}
          </div>
        </section>

        <section className="border border-line bg-page">
          <div className="px-4 py-2.5 border-b border-line bg-subtle flex items-center justify-between">
            <span className="text-[13px] font-semibold">{`Quyền của ${activeRole?.name ?? '—'}`}</span>
            <span className="text-[12px] text-muted tabular-nums">Đã chọn {draftPerms.size} quyền</span>
          </div>
          <div className="divide-y divide-line">
            {groupedPermissions.map(([moduleName, perms]) => (
              <div key={moduleName} className="p-4">
                <div className="text-[13px] font-semibold mb-2.5">{labelOf(PERMISSION_MODULE_LABELS, moduleName)}</div>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                  {perms.map((p) => (
                    <div key={p.code} title={p.code}>
                      <Checkbox
                        id={`perm-${p.code}`}
                        label={p.description ?? 'Quyền chưa có mô tả'}
                        checked={draftPerms.has(p.code)}
                        onChange={(e) => {
                          setDraftPerms((prev) => {
                            const next = new Set(prev);
                            if (e.target.checked) next.add(p.code);
                            else next.delete(p.code);
                            return next;
                          });
                        }}
                      />
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </div>
        </section>
      </div>

      <ConfirmActionDialog
        open={confirmOpen}
        onClose={() => setConfirmOpen(false)}
        title="Lưu thay đổi phân quyền"
        consequence={`Thay đổi quyền của vai trò ${activeRole?.name ?? ''} sẽ ảnh hưởng đến các phiên đăng nhập mới và được lưu vào nhật ký kiểm toán.`}
        confirmLabel="Xác nhận lưu"
        tone="warning"
        loading={saveMutation.isPending}
        onConfirm={(reason) => saveMutation.mutate(reason)}
      />

      <ConfirmActionDialog
        open={pendingRoleId !== null}
        onClose={() => setPendingRoleId(null)}
        title="Bỏ thay đổi chưa lưu"
        consequence={`Các quyền vừa sửa của vai trò ${activeRole?.name ?? ''} chưa được lưu và sẽ mất khi chuyển vai trò.`}
        confirmLabel="Bỏ thay đổi"
        cancelLabel="Tiếp tục sửa"
        tone="warning"
        requireReason={false}
        onConfirm={() => {
          setSelectedRoleId(pendingRoleId);
          setPendingRoleId(null);
        }}
      />
    </RoleShell>
  );
}

