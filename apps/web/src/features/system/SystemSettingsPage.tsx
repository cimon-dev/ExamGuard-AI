import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { RefreshCw, Trash2 } from 'lucide-react';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  DataTable,
  ErrorState,
  Input,
  LoadingState,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { JOB_LABELS, JOB_STATUS_LABELS, SETTING_CATEGORY_LABELS, SETTING_META, labelOf } from '@/lib/labels';
import {
  systemApi,
  type BackgroundJobLogItem,
  type ServiceComponentHealth,
  type SystemSettingItem,
} from './system.api';

function settingLabel(item: SystemSettingItem): string {
  return SETTING_META[item.key]?.label ?? item.description ?? 'Cấu hình khác';
}

function withUnit(item: SystemSettingItem, value: string | number | boolean): string {
  const unit = SETTING_META[item.key]?.unit;
  return unit ? `${value} ${unit}` : String(value);
}

/** So theo giá trị chứ không theo chữ: "0.40" và 0.4 là một, nên không mời lưu lại. */
function isChanged(item: SystemSettingItem, draft: string | undefined): boolean {
  if (draft === undefined) return false;
  const text = draft.trim();
  return typeof item.value === 'number' ? text === '' || Number(text) !== item.value : text !== String(item.value);
}

function groupByCategory(items: SystemSettingItem[]): [string, SystemSettingItem[]][] {
  const groups = new Map<string, SystemSettingItem[]>();
  for (const item of items) {
    const label = labelOf(SETTING_CATEGORY_LABELS, item.category);
    groups.set(label, [...(groups.get(label) ?? []), item]);
  }
  return [...groups];
}

const serviceColumns: ColumnDef<ServiceComponentHealth, unknown>[] = [
  {
    id: 'name',
    header: 'Thành phần',
    cell: ({ row }) => <span className="font-medium">{row.original.name}</span>,
  },
  {
    id: 'status',
    header: 'Trạng thái',
    meta: { className: 'w-36' },
    cell: ({ row }) => {
      const { status } = row.original;
      return (
        <StatusTag
          tone={status === 'UP' ? 'success' : status === 'DEGRADED' ? 'warning' : 'danger'}
          label={status === 'UP' ? 'Hoạt động' : status === 'DEGRADED' ? 'Suy giảm' : 'Gián đoạn'}
        />
      );
    },
  },
  {
    id: 'latency',
    header: 'Độ trễ',
    meta: { align: 'right', className: 'w-28' },
    cell: ({ row }) => `${row.original.latencyMs} ms`,
  },
  {
    id: 'info',
    header: 'Chi tiết',
    cell: ({ row }) => <span className="text-muted">{row.original.detail}</span>,
  },
];

const jobColumns: ColumnDef<BackgroundJobLogItem, unknown>[] = [
  {
    id: 'jobName',
    header: 'Tên tác vụ',
    cell: ({ row }) => labelOf(JOB_LABELS, row.original.jobName),
  },
  {
    id: 'status',
    header: 'Trạng thái',
    meta: { className: 'w-36' },
    cell: ({ row }) => {
      const { status } = row.original;
      return (
        <StatusTag
          tone={status === 'SUCCESS' ? 'success' : status === 'FAILED' ? 'danger' : 'warning'}
          label={labelOf(JOB_STATUS_LABELS, status)}
        />
      );
    },
  },
  {
    id: 'processedCount',
    header: 'Đã xử lý',
    meta: { align: 'right', className: 'w-28' },
    cell: ({ row }) => row.original.processedCount,
  },
  {
    id: 'startedAt',
    header: 'Bắt đầu',
    cell: ({ row }) => <span className="text-muted">{formatDateTime(row.original.startedAt, true)}</span>,
  },
  {
    id: 'finishedAt',
    header: 'Kết thúc',
    cell: ({ row }) => <span className="text-muted">{formatDateTime(row.original.finishedAt, true)}</span>,
  },
];

export function SystemSettingsPage() {
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const [activeTab, setActiveTab] = useState('settings');
  const [draftValues, setDraftValues] = useState<Record<string, string>>({});
  const [confirmSave, setConfirmSave] = useState<{ item: SystemSettingItem; parsedValue: string | number } | null>(null);
  const [confirmRetention, setConfirmRetention] = useState(false);

  const settingsQuery = useQuery({
    queryKey: ['admin-settings'],
    queryFn: () => systemApi.listSettings(),
  });

  const healthQuery = useQuery({
    queryKey: ['admin-health'],
    queryFn: () => systemApi.getHealth(),
    enabled: activeTab === 'health',
  });

  const updateMutation = useMutation({
    mutationFn: ({ key, value, reason }: { key: string; value: string | number | boolean; reason: string }) =>
      systemApi.updateSetting(key, value, reason),
    onSuccess: () => {
      notify('Đã cập nhật cấu hình hệ thống và lưu nhật ký kiểm toán.', 'success');
      setConfirmSave(null);
      void queryClient.invalidateQueries({ queryKey: ['admin-settings'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const retentionMutation = useMutation({
    mutationFn: (reason: string) => systemApi.runRetentionNow(reason),
    onSuccess: (res) => {
      notify(
        `Đã hoàn tất dọn dẹp: ${res.evidencePurged} ảnh bằng chứng, ${res.faceProfilesPurged} hồ sơ khuôn mặt quá hạn.`,
        'success',
      );
      setConfirmRetention(false);
      void queryClient.invalidateQueries({ queryKey: ['admin-health'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const handleRequestSave = (item: SystemSettingItem) => {
    const raw = (draftValues[item.key] ?? String(item.value)).trim();
    const parsed: string | number = typeof item.value === 'number' ? Number(raw) : raw;
    if (raw === '' || Number.isNaN(parsed)) {
      notify(raw === '' ? 'Vui lòng nhập giá trị trước khi lưu.' : 'Giá trị cấu hình phải là số hợp lệ.', 'warning');
      return;
    }
    setConfirmSave({ item, parsedValue: parsed });
  };

  return (
    <RoleShell
      pageTitle="Cấu hình hệ thống"
      pageActions={
        <Button
          variant="secondary"
          size="sm"
          onClick={() => {
            void settingsQuery.refetch();
            void healthQuery.refetch();
          }}
        >
          <RefreshCw className="h-4 w-4" aria-hidden="true" />
          <span>Làm mới</span>
        </Button>
      }
    >
      <div className="space-y-4">
        <Tabs
          activeId={activeTab}
          onChange={setActiveTab}
          items={[
            { id: 'settings', label: 'Thông số AI & Bảo mật' },
            { id: 'health', label: 'Tình trạng dịch vụ & Tác vụ nền' },
          ]}
        />

        {/* Tab 1: Settings */}
        {activeTab === 'settings' ? (
          settingsQuery.isLoading ? (
            <LoadingState message="Đang tải cấu hình hệ thống..." />
          ) : settingsQuery.isError ? (
            <ErrorState message={extractUserError(settingsQuery.error).message} onRetry={() => void settingsQuery.refetch()} />
          ) : (
            <div className="max-w-[760px] border border-line relative overflow-x-auto">
              <table className="w-full min-w-[560px] border-collapse text-[13px] text-ink">
                <thead className="border-b border-line bg-subtle text-left text-[12px] text-muted">
                  <tr>
                    <th scope="col" className="h-[40px] px-3 font-medium">
                      Cài đặt
                    </th>
                    <th scope="col" className="h-[40px] w-[232px] px-3 font-medium">
                      Giá trị
                    </th>
                    <th scope="col" className="h-[40px] w-[88px] px-3 font-medium">
                      <span className="sr-only">Thao tác</span>
                    </th>
                  </tr>
                </thead>
                {groupByCategory(settingsQuery.data ?? []).map(([category, items]) => (
                  <tbody key={category} className="border-b border-line last:border-b-0">
                    <tr>
                      <th scope="rowgroup" colSpan={3} className="h-[40px] px-3 text-left font-semibold">
                        {category}
                      </th>
                    </tr>
                    {items.map((item) => {
                      const label = settingLabel(item);
                      const unit = SETTING_META[item.key]?.unit;
                      const isNumber = typeof item.value === 'number';
                      return (
                        <tr key={item.key} className="border-t border-line hover:bg-subtle transition-colors">
                          <td className="h-[46px] px-3">
                            <span title={item.key}>{label}</span>
                          </td>
                          <td className="h-[46px] px-3">
                            <div className="flex items-center gap-2">
                              <Input
                                aria-label={`Giá trị cho ${label}`}
                                className={isNumber ? 'w-[112px] text-right tabular-nums' : undefined}
                                value={draftValues[item.key] ?? String(item.value)}
                                onChange={(e) =>
                                  setDraftValues((prev) => ({ ...prev, [item.key]: e.target.value }))
                                }
                              />
                              {unit ? <span className="text-muted">{unit}</span> : null}
                            </div>
                          </td>
                          <td className="h-[46px] px-3 text-right">
                            {isChanged(item, draftValues[item.key]) ? (
                              <Button variant="primary" size="sm" onClick={() => handleRequestSave(item)}>
                                Lưu
                              </Button>
                            ) : null}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                ))}
              </table>
            </div>
          )
        ) : null}

        {/* Tab 2: Service Health & Background Job Logs */}
        {activeTab === 'health' ? (
          healthQuery.isLoading ? (
            <LoadingState message="Đang kiểm tra tình trạng các dịch vụ..." />
          ) : healthQuery.isError || !healthQuery.data ? (
            <ErrorState message={extractUserError(healthQuery.error).message} onRetry={() => void healthQuery.refetch()} />
          ) : (
            <div className="space-y-5">
              <div className="space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-[13px]">
                  <span className="font-semibold text-ink">Trạng thái dịch vụ lõi</span>
                  <span className="text-[12px] leading-4 text-muted tabular-nums">
                    Cập nhật: {formatDateTime(healthQuery.data.checkedAt, true)}
                  </span>
                </div>
                <DataTable columns={serviceColumns} data={healthQuery.data.services} getRowId={(svc) => svc.name} />
              </div>

              <div className="space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-[13px] font-semibold text-ink">
                    Lịch sử tác vụ nền
                  </span>
                  <Button variant="secondary" size="sm" onClick={() => setConfirmRetention(true)}>
                    <Trash2 className="h-4 w-4" aria-hidden="true" />
                    <span>Chạy dọn dẹp dữ liệu quá hạn</span>
                  </Button>
                </div>
                <DataTable
                  columns={jobColumns}
                  data={healthQuery.data.recentJobs}
                  getRowId={(job) => job.id}
                  emptyMessage="Chưa có lượt chạy tác vụ nền nào."
                />
              </div>
            </div>
          )
        ) : null}
      </div>

      {/* Confirm Setting Change */}
      <ConfirmActionDialog
        open={Boolean(confirmSave)}
        onClose={() => setConfirmSave(null)}
        title={confirmSave ? `Cập nhật "${settingLabel(confirmSave.item)}"` : ''}
        consequence={
          confirmSave
            ? `Giá trị sẽ thay đổi từ "${withUnit(confirmSave.item, confirmSave.item.value)}" sang "${withUnit(confirmSave.item, confirmSave.parsedValue)}" và được ghi vào nhật ký kiểm toán.`
            : ''
        }
        confirmLabel="Xác nhận lưu"
        tone="warning"
        loading={updateMutation.isPending}
        onConfirm={(reason) => {
          if (confirmSave) {
            updateMutation.mutate({ key: confirmSave.item.key, value: confirmSave.parsedValue, reason });
          }
        }}
      />

      {/* Confirm Manual Retention Purge */}
      <ConfirmActionDialog
        open={confirmRetention}
        onClose={() => setConfirmRetention(false)}
        title="Dọn dẹp dữ liệu quá hạn"
        consequence="Ảnh bằng chứng quá hạn lưu và khuôn mặt mẫu đã hết hạn hoặc bị thu hồi đồng ý sẽ bị xóa vĩnh viễn, không thể khôi phục."
        confirmLabel="Thực thi ngay"
        tone="danger"
        loading={retentionMutation.isPending}
        onConfirm={(reason) => retentionMutation.mutate(reason)}
      />
    </RoleShell>
  );
}

