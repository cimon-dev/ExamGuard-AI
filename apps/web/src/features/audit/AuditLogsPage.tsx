import { useMemo, useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Eye } from 'lucide-react';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, DataTable, Drawer, Select } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { AUDIT_ACTION_LABELS, AUDIT_ENTITY_LABELS, labelOf, ROLE_LABELS } from '@/lib/labels';
import { auditApi, type AuditLogItem } from './audit.api';

function toSortedOptions(labels: Readonly<Record<string, string>>) {
  return Object.entries(labels)
    .map(([value, label]) => ({ value, label }))
    .sort((a, b) => a.label.localeCompare(b.label, 'vi'));
}

const ACTION_OPTIONS = toSortedOptions(AUDIT_ACTION_LABELS);
const ENTITY_OPTIONS = toSortedOptions(AUDIT_ENTITY_LABELS);

/** Lý do tiếng Anh trong các bản ghi cũ; bản ghi kiểm toán giữ nguyên nên chỉ đổi khi hiển thị. */
const OLD_REASONS: Readonly<Record<string, string>> = {
  'User changed password': 'Người dùng tự đổi mật khẩu',
  'Password reset via token': 'Đặt lại mật khẩu qua email',
  'Refresh token reuse detected; entire token family revoked':
    'Phiên đăng nhập bị dùng lại, đã thu hồi toàn bộ phiên liên quan',
};

function reasonText(reason: string | null): string {
  if (!reason) return '—';
  return OLD_REASONS[reason] ?? reason;
}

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
    placeholderData: keepPreviousData,
  });

  const columns = useMemo<ColumnDef<AuditLogItem, unknown>[]>(
    () => [
      {
        accessorKey: 'createdAt',
        header: 'Thời gian',
        cell: ({ row }) => <span className="tabular-nums">{formatDateTime(row.original.createdAt, true)}</span>,
      },
      { accessorKey: 'actorRole', header: 'Vai trò', cell: ({ row }) => labelOf(ROLE_LABELS, row.original.actorRole ?? 'SYSTEM') },
      { accessorKey: 'actionCode', header: 'Hành động', cell: ({ row }) => labelOf(AUDIT_ACTION_LABELS, row.original.actionCode) },
      { accessorKey: 'entityType', header: 'Đối tượng', cell: ({ row }) => labelOf(AUDIT_ENTITY_LABELS, row.original.entityType) },
      {
        accessorKey: 'reason',
        header: 'Lý do',
        cell: ({ row }) => <span className="truncate block max-w-[260px]">{reasonText(row.original.reason)}</span>,
      },
      {
        id: 'detail',
        header: 'Chi tiết',
        cell: ({ row }) => (
          <Button size="row" variant="ghost" onClick={() => setSelected(row.original)}>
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
        fetching={query.isPlaceholderData}
        refreshing={query.isFetching}
        errorMessage={query.error ? extractUserError(query.error).message : null}
        onRetry={() => void query.refetch()}
        emptyMessage="Chưa có bản ghi nhật ký nào."
        filterSlot={
          <>
            <Select
              aria-label="Lọc theo mã hành động"
              value={actionCode}
              onChange={(e) => {
                setActionCode(e.target.value);
                setPage(0);
              }}
              className="w-[240px] h-[36px]"
              placeholderOption="Tất cả hành động"
              options={ACTION_OPTIONS}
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
              options={ENTITY_OPTIONS}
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
        title={selected ? `Chi tiết kiểm toán — ${labelOf(AUDIT_ACTION_LABELS, selected.actionCode)}` : ''}
        widthClass="max-w-[580px]"
      >
        {selected && (
          <div className="flex flex-col gap-4 text-[13px]">
            <dl className="grid grid-cols-[130px_1fr] gap-y-2 border-b border-line pb-4">
              <dt className="text-muted">Thời gian</dt>
              <dd className="tabular-nums">{formatDateTime(selected.createdAt, true)}</dd>
              <dt className="text-muted">Vai trò thực hiện</dt>
              <dd>{labelOf(ROLE_LABELS, selected.actorRole ?? 'SYSTEM')}</dd>
              <dt className="text-muted">Đối tượng</dt>
              <dd>
                {labelOf(AUDIT_ENTITY_LABELS, selected.entityType)} ({selected.entityId ?? '—'})
              </dd>
              <dt className="text-muted">Lý do</dt>
              <dd>{reasonText(selected.reason)}</dd>
              <dt className="text-muted">Mã tra cứu</dt>
              <dd className="tabular-nums break-all">{selected.traceId ?? '—'}</dd>
            </dl>
            <div>
              <div className="font-semibold mb-1.5">Trước thay đổi</div>
              <pre className="border border-line bg-subtle p-3 overflow-x-auto text-[12px]">{prettyJson(selected.beforeJson)}</pre>
            </div>
            <div>
              <div className="font-semibold mb-1.5">Sau thay đổi</div>
              <pre className="border border-line bg-subtle p-3 overflow-x-auto text-[12px]">{prettyJson(selected.afterJson)}</pre>
            </div>
          </div>
        )}
      </Drawer>
    </RoleShell>
  );
}

