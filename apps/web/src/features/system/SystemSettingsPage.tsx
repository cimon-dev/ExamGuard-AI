import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RefreshCw, Trash2 } from 'lucide-react';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  ErrorState,
  Input,
  LoadingState,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { systemApi, type SystemSettingItem } from './system.api';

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
    if (typeof item.value === 'number' && Number.isNaN(parsed)) {
      notify('Giá trị cấu hình phải là số hợp lệ.', 'warning');
      return;
    }
    setConfirmSave({ item, parsedValue: parsed });
  };

  return (
    <RoleShell
      pageTitle="Cấu hình hệ thống"
      pageActions={
        <div className="flex items-center gap-2">
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              void settingsQuery.refetch();
              void healthQuery.refetch();
            }}
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => setConfirmRetention(true)}>
            <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Chạy dọn dẹp dữ liệu quá hạn</span>
          </Button>
        </div>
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
            <div className="border border-line overflow-x-auto">
              <table className="w-full text-left border-collapse text-[13px]">
                <thead>
                  <tr className="border-b border-line bg-subtle text-[12px] text-muted">
                    <th className="px-3 py-2.5 font-medium w-28">Nhóm</th>
                    <th className="px-3 py-2.5 font-medium w-56">Khóa cấu hình</th>
                    <th className="px-3 py-2.5 font-medium">Mô tả</th>
                    <th className="px-3 py-2.5 font-medium w-44">Giá trị</th>
                    <th className="px-3 py-2.5 font-medium w-24 text-right">Lưu</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-line">
                  {(settingsQuery.data ?? []).map((item) => {
                    const currentDraft = draftValues[item.key] ?? String(item.value);
                    const dirty = currentDraft !== String(item.value);
                    return (
                      <tr key={item.key}>
                        <td className="px-3 py-2.5">
                          <StatusTag tone="neutral" label={item.category} />
                        </td>
                        <td className="px-3 py-2.5 font-mono text-[12px] text-ink">{item.key}</td>
                        <td className="px-3 py-2.5 text-[12px] text-muted">{item.description ?? '—'}</td>
                        <td className="px-3 py-2.5">
                          <Input
                            aria-label={`Giá trị cho ${item.key}`}
                            value={currentDraft}
                            onChange={(e) =>
                              setDraftValues((prev) => ({ ...prev, [item.key]: e.target.value }))
                            }
                          />
                        </td>
                        <td className="px-3 py-2.5 text-right">
                          <Button
                            variant={dirty ? 'primary' : 'secondary'}
                            size="sm"
                            disabled={!dirty}
                            onClick={() => handleRequestSave(item)}
                          >
                            Lưu
                          </Button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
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
                <div className="flex items-center justify-between text-[13px]">
                  <span className="font-semibold text-ink">Trạng thái dịch vụ lõi</span>
                  <span className="text-[12px] text-muted tabular-nums">
                    Cập nhật: {new Date(healthQuery.data.checkedAt).toLocaleString('vi-VN')}
                  </span>
                </div>
                <div className="border border-line overflow-x-auto">
                  <table className="w-full text-left border-collapse text-[13px]">
                    <thead>
                      <tr className="border-b border-line bg-subtle text-[12px] text-muted">
                        <th className="px-3 py-2 font-medium">Thành phần</th>
                        <th className="px-3 py-2 font-medium w-32">Trạng thái</th>
                        <th className="px-3 py-2 font-medium w-28 text-right">Độ trễ</th>
                        <th className="px-3 py-2 font-medium">Chi tiết</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-line">
                      {healthQuery.data.services.map((svc) => (
                        <tr key={svc.name}>
                          <td className="px-3 py-2.5 font-medium text-ink">{svc.name}</td>
                          <td className="px-3 py-2.5">
                            <StatusTag
                              tone={svc.status === 'UP' ? 'success' : svc.status === 'DEGRADED' ? 'warning' : 'danger'}
                              label={svc.status === 'UP' ? 'Hoạt động' : svc.status === 'DEGRADED' ? 'Suy giảm' : 'Gián đoạn'}
                            />
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono text-[12px] tabular-nums">
                            {svc.latencyMs} ms
                          </td>
                          <td className="px-3 py-2.5 text-[12px] text-muted">{svc.detail}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>

              <div className="space-y-2">
                <div className="text-[13px] font-semibold text-ink">Lịch sử tác vụ nền (Retention & Auto-submit)</div>
                <div className="border border-line overflow-x-auto">
                  <table className="w-full text-left border-collapse text-[12px]">
                    <thead>
                      <tr className="border-b border-line bg-subtle text-muted">
                        <th className="px-3 py-2 font-medium">Tên tác vụ</th>
                        <th className="px-3 py-2 font-medium w-28">Trạng thái</th>
                        <th className="px-3 py-2 font-medium w-24 text-right">Đã xử lý</th>
                        <th className="px-3 py-2 font-medium">Bắt đầu</th>
                        <th className="px-3 py-2 font-medium">Kết thúc</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-line">
                      {healthQuery.data.recentJobs.length === 0 ? (
                        <tr>
                          <td colSpan={5} className="px-3 py-5 text-center text-muted">
                            Chưa có lượt chạy tác vụ nền nào.
                          </td>
                        </tr>
                      ) : (
                        healthQuery.data.recentJobs.map((j) => (
                          <tr key={j.id}>
                            <td className="px-3 py-2 font-mono text-ink">{j.jobName}</td>
                            <td className="px-3 py-2">
                              <StatusTag
                                tone={j.status === 'SUCCESS' ? 'success' : j.status === 'FAILED' ? 'danger' : 'warning'}
                                label={j.status}
                              />
                            </td>
                            <td className="px-3 py-2 text-right tabular-nums">{j.processedCount}</td>
                            <td className="px-3 py-2 text-muted tabular-nums">
                              {new Date(j.startedAt).toLocaleString('vi-VN')}
                            </td>
                            <td className="px-3 py-2 text-muted tabular-nums">
                              {j.finishedAt ? new Date(j.finishedAt).toLocaleString('vi-VN') : '—'}
                            </td>
                          </tr>
                        ))
                      )}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>
          )
        ) : null}
      </div>

      {/* Confirm Setting Change */}
      <ConfirmActionDialog
        open={Boolean(confirmSave)}
        onClose={() => setConfirmSave(null)}
        title={`Cập nhật ${confirmSave?.item.key ?? ''}`}
        consequence={`Giá trị sẽ thay đổi từ "${confirmSave?.item.value ?? ''}" sang "${confirmSave?.parsedValue ?? ''}" và được ghi vào nhật ký kiểm toán.`}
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
        title="Chạy dọn dẹp dữ liệu quá hạn (Luật BVDLCN 2025)"
        consequence="Hệ thống sẽ xóa vĩnh viễn các ảnh bằng chứng quá thời hạn lưu trữ trên MinIO và xóa vector sinh trắc học đã hết hạn hoặc bị thu hồi đồng ý."
        confirmLabel="Thực thi ngay"
        tone="danger"
        loading={retentionMutation.isPending}
        onConfirm={(reason) => retentionMutation.mutate(reason)}
      />
    </RoleShell>
  );
}

