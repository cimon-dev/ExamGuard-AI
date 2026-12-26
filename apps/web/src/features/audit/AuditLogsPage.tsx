import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Eye } from 'lucide-react';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, DataTable, Drawer, Input, Select } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { auditApi, type AuditLogItem } from './audit.api';

function prettyJson(raw: string | null): string {
  if (!raw) return '—';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

export function AuditLogsPage() {
  const [actionCode, setActionCode] = useState('');
  const [entityType, setEntityType] = useState('');
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<AuditLogItem | null>(null);

  const query = useQuery({
    queryKey: ['audit-logs', actionCode, entityType, page],
    queryFn: () =>
      auditApi.list({
        actionCode: actionCode || undefined,
        entityType: entityType || undefined,
        page,
        size: 20,
      }),
  });

  const columns = useMemo<ColumnDef<AuditLogItem, unknown>[]>(
    () => [
      {
        accessorKey: 'createdAt',
        header: 'Thời gian',
        cell: ({ row }) => <span className="tabular-nums">{new Date(row.original.createdAt).toLocaleString('vi-VN')}</span>,
      },
      { accessorKey: 'actorRole', header: 'Vai trò', cell: ({ row }) => row.original.actorRole ?? 'SYSTEM' },
      { accessorKey: 'actionCode', header: 'Hành động' },
      { accessorKey: 'entityType', header: 'Đối tượng' },
      {
        accessorKey: 'reason',
        header: 'Lý do',
        cell: ({ row }) => <span className="truncate block max-w-[260px]">{row.original.reason ?? '—'}</span>,
      },
      {
        id: 'detail',
        header: 'Chi tiết',
        cell: ({ row }) => (
          <Button size="sm" variant="ghost" onClick={() => setSelected(row.original)}>
            <Eye className="h-4 w-4" aria-hidden="true" />
            <span>Xem</span>
          </Button>
        ),
      },
    ],
    [],
  );

  return (
    <RoleShell pageTitle="Nhật ký kiểm toán hệ thống">
      <DataTable
        columns={columns}
        data={query.data?.items ?? []}
        loading={query.isLoading}
        errorMessage={query.error ? extractUserError(query.error).message : null}
        onRetry={() => void query.refetch()}
        emptyMessage="Chưa có bản ghi nhật ký nào."
        filterSlot={
          <>
            <Input
              aria-label="Lọc theo mã hành động"
              placeholder="Mã hành động (VD: USER_CREATE)..."
              value={actionCode}
              onChange={(e) => {
                setActionCode(e.target.value);
                setPage(0);
              }}
              className="w-[240px] h-[36px]"
            />
            <Select
              aria-label="Lọc đối tượng"
              value={entityType}
              onChange={(e) => {
                setEntityType(e.target.value);
                setPage(0);
              }}
              className="w-[180px] h-[36px]"
              placeholderOption="Tất cả đối tượng"
              options={[
                { value: 'USER', label: 'Tài khoản (USER)' },
                { value: 'ROLE', label: 'Vai trò (ROLE)' },
                { value: 'ORGANIZATION', label: 'Đơn vị' },
                { value: 'DEPARTMENT', label: 'Khoa' },
                { value: 'SUBJECT', label: 'Môn học' },
                { value: 'CLASS', label: 'Lớp học' },
                { value: 'TOKEN_FAMILY', label: 'Bảo mật phiên' },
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
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected ? `Chi tiết kiểm toán — ${selected.actionCode}` : ''}
        widthClass="max-w-[580px]"
      >
        {selected && (
          <div className="flex flex-col gap-4 text-[13px]">
            <dl className="grid grid-cols-[130px_1fr] gap-y-2 border-b border-line pb-4">
              <dt className="text-muted">Thời gian</dt>
              <dd className="tabular-nums">{new Date(selected.createdAt).toLocaleString('vi-VN')}</dd>
              <dt className="text-muted">Vai trò thực hiện</dt>
              <dd>{selected.actorRole ?? 'SYSTEM'}</dd>
              <dt className="text-muted">Đối tượng</dt>
              <dd>{selected.entityType} ({selected.entityId ?? '—'})</dd>
              <dt className="text-muted">Lý do</dt>
              <dd>{selected.reason ?? '—'}</dd>
              <dt className="text-muted">Trace ID</dt>
              <dd className="font-mono text-[12px]">{selected.traceId ?? '—'}</dd>
            </dl>
            <div>
              <div className="font-semibold mb-1.5">Trước thay đổi (Before)</div>
              <pre className="border border-line bg-subtle p-3 overflow-x-auto text-[12px]">{prettyJson(selected.beforeJson)}</pre>
            </div>
            <div>
              <div className="font-semibold mb-1.5">Sau thay đổi (After)</div>
              <pre className="border border-line bg-subtle p-3 overflow-x-auto text-[12px]">{prettyJson(selected.afterJson)}</pre>
            </div>
          </div>
        )}
      </Drawer>
    </RoleShell>
  );
}

