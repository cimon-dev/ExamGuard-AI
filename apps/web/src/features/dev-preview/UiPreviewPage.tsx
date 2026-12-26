import { useMemo, useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import type { ColumnDef, SortingState } from '@tanstack/react-table';
import { AxiosError, AxiosHeaders } from 'axios';
import { Eye, Layers, ShieldAlert, Table2 } from 'lucide-react';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { AppShell, type NavItem } from '@/app/layouts/AppShell';
import { ExamShell, type SaveSyncState } from '@/app/layouts/ExamShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  DataTable,
  Drawer,
  EmptyState,
  ErrorState,
  FormField,
  InlineAlert,
  Input,
  LoadingState,
  OfflineBanner,
  PermissionDeniedState,
  Select,
  StatusTag,
  Switch,
  Tabs,
  Textarea,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';

interface SampleRow {
  id: string;
  studentCode: string;
  fullName: string;
  status: 'IN_PROGRESS' | 'INTERRUPTED' | 'SUBMITTED' | 'REQUIRES_REVIEW';
  remainingMinutes: number;
  alerts: number;
}

const INITIAL_ROWS: SampleRow[] = Array.from({ length: 14 }, (_, idx) => {
  const statuses: SampleRow['status'][] = ['IN_PROGRESS', 'IN_PROGRESS', 'INTERRUPTED', 'REQUIRES_REVIEW', 'SUBMITTED'];
  return {
    id: `attempt-${idx + 1}`,
    studentCode: `2311060${String(101 + idx)}`,
    fullName: `Thí sinh mẫu ${idx + 1}`,
    status: statuses[idx % statuses.length] ?? 'IN_PROGRESS',
    remainingMinutes: Math.max(0, 45 - idx * 2),
    alerts: idx % 3 === 0 ? 2 : 0,
  };
});

const sessionFormSchema = z.object({
  title: z.string().trim().min(5, 'Tên ca thi cần tối thiểu 5 ký tự.'),
  durationMinutes: z.coerce
    .number({ invalid_type_error: 'Thời lượng phải là số.' })
    .min(10, 'Thời lượng tối thiểu 10 phút.')
    .max(240, 'Thời lượng tối đa 240 phút.'),
  policy: z.string().min(1, 'Vui lòng chọn chính sách giám sát.'),
  note: z.string().max(200, 'Ghi chú tối đa 200 ký tự.').optional(),
  requireLiveness: z.boolean(),
});

type SessionFormValues = z.infer<typeof sessionFormSchema>;

const navItems: NavItem[] = [
  { to: '/', label: 'Trạng thái hệ thống', icon: <Layers className="h-4 w-4" aria-hidden="true" /> },
  { to: '/dev/ui-preview', label: 'Kiểm duyệt giao diện', icon: <Table2 className="h-4 w-4" aria-hidden="true" /> },
];

export function UiPreviewPage() {
  const { notify } = useToast();
  const [activeTab, setActiveTab] = useState('table');

  // Table state
  const [rows, setRows] = useState<SampleRow[]>(INITIAL_ROWS);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [sorting, setSorting] = useState<SortingState>([]);
  const [page, setPage] = useState(0);
  const pageSize = 6;

  // Drawer & Confirm Dialog state
  const [selectedRow, setSelectedRow] = useState<SampleRow | null>(null);
  const [confirmTarget, setConfirmTarget] = useState<SampleRow | null>(null);

  // Error simulator state
  const [simulatedError, setSimulatedError] = useState<string | null>(null);

  // ExamShell preview state
  const [examSaveState, setExamSaveState] = useState<SaveSyncState>('saved');

  const {
    register,
    handleSubmit,
    watch,
    setValue,
    formState: { errors },
  } = useForm<SessionFormValues>({
    resolver: zodResolver(sessionFormSchema),
    defaultValues: {
      title: '',
      durationMinutes: 60,
      policy: '',
      note: '',
      requireLiveness: true,
    },
  });

  const filteredRows = useMemo(() => {
    const q = search.trim().toLowerCase();
    let list = rows.filter((r) => {
      const matchQuery = !q || r.studentCode.toLowerCase().includes(q) || r.fullName.toLowerCase().includes(q);
      const matchStatus = !statusFilter || r.status === statusFilter;
      return matchQuery && matchStatus;
    });
    const sortRule = sorting[0];
    if (sortRule) {
      list = [...list].sort((a, b) => {
        const key = sortRule.id as keyof SampleRow;
        const av = a[key];
        const bv = b[key];
        const cmp = typeof av === 'number' && typeof bv === 'number' ? av - bv : String(av).localeCompare(String(bv));
        return sortRule.desc ? -cmp : cmp;
      });
    }
    return list;
  }, [rows, search, statusFilter, sorting]);

  const pagedRows = useMemo(() => {
    const start = page * pageSize;
    return filteredRows.slice(start, start + pageSize);
  }, [filteredRows, page]);

  const columns = useMemo<ColumnDef<SampleRow, unknown>[]>(
    () => [
      { accessorKey: 'studentCode', header: 'Mã thí sinh' },
      { accessorKey: 'fullName', header: 'Họ và tên' },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const s = row.original.status;
          if (s === 'IN_PROGRESS') return <StatusTag label="Đang làm bài" tone="info" />;
          if (s === 'INTERRUPTED') return <StatusTag label="Gián đoạn" tone="warning" />;
          if (s === 'REQUIRES_REVIEW') return <StatusTag label="Cần xem xét" tone="danger" />;
          return <StatusTag label="Đã nộp" tone="success" />;
        },
      },
      {
        accessorKey: 'remainingMinutes',
        header: 'Còn lại',
        cell: ({ row }) => <span className="tabular-nums">{row.original.remainingMinutes} phút</span>,
      },
      {
        accessorKey: 'alerts',
        header: 'Cảnh báo',
        cell: ({ row }) => <span className="tabular-nums">{row.original.alerts}</span>,
      },
      {
        id: 'actions',
        header: 'Thao tác',
        enableSorting: false,
        cell: ({ row }) => (
          <div className="flex items-center gap-2">
            <Button variant="ghost" size="sm" onClick={() => setSelectedRow(row.original)}>
              <Eye className="h-4 w-4" aria-hidden="true" />
              <span>Chi tiết</span>
            </Button>
            <Button variant="secondary" size="sm" onClick={() => setConfirmTarget(row.original)}>
              Hủy lượt thi
            </Button>
          </div>
        ),
      },
    ],
    [],
  );

  const simulateHttpFailure = (kind: '500' | '403' | '401' | '503' | 'offline') => {
    let rawError: unknown;
    if (kind === 'offline') {
      rawError = new AxiosError('Network Error', 'ERR_NETWORK');
    } else {
      const status = Number(kind);
      const code =
        kind === '500'
          ? 'INTERNAL_ERROR'
          : kind === '403'
            ? 'ACCESS_DENIED'
            : kind === '401'
              ? 'AUTH_SESSION_EXPIRED'
              : 'AI_SERVICE_UNAVAILABLE';
      rawError = new AxiosError(
        `Request failed with status code ${status}`,
        'ERR_BAD_RESPONSE',
        undefined,
        undefined,
        {
          status,
          statusText: 'Internal Server Error',
          headers: new AxiosHeaders(),
          config: { headers: new AxiosHeaders() },
          data: { code, traceId: 'demo-trace-001' },
        },
      );
    }
    const mapped = extractUserError(rawError);
    setSimulatedError(mapped.message);
    notify(mapped.message, kind === '503' ? 'warning' : 'danger');
  };

  if (activeTab === 'exam-shell') {
    return (
      <ExamShell
        examTitle="Kiểm tra giữa kỳ — Công nghệ phần mềm"
        formattedTimeRemaining="42:18"
        saveState={examSaveState}
        savedAtLabel="02:45:10"
        submitAction={
          <div className="flex items-center gap-2">
            <Button variant="secondary" size="sm" onClick={() => setActiveTab('table')}>
              Thoát xem thử
            </Button>
            <Button variant="primary" size="sm" onClick={() => notify('Đã xác nhận luồng nộp bài.', 'success')}>
              Nộp bài
            </Button>
          </div>
        }
      >
        <div className="max-w-5xl mx-auto grid grid-cols-1 lg:grid-cols-[1fr_240px] gap-5">
          <section className="border border-line p-5 bg-page flex flex-col gap-4">
            <div className="flex items-center justify-between border-b border-line pb-3">
              <span className="font-semibold text-[15px]">Câu 1 / 40</span>
              <div className="flex items-center gap-2">
                <Button size="sm" variant="secondary" onClick={() => setExamSaveState('saved')}>
                  Giả lập Đã lưu
                </Button>
                <Button size="sm" variant="secondary" onClick={() => setExamSaveState('pending')}>
                  Giả lập Chờ đồng bộ
                </Button>
                <Button size="sm" variant="secondary" onClick={() => setExamSaveState('offline')}>
                  Giả lập Mất mạng
                </Button>
              </div>
            </div>
            <p className="text-[15px] text-ink">
              Nguyên tắc nào bảo đảm thời gian làm bài không bị thay đổi khi thí sinh chỉnh đồng hồ trên máy cá nhân?
            </p>
            <div className="flex flex-col gap-2">
              {['Đồng hồ tính tại máy chủ (Server-authoritative)', 'Lưu thời gian vào LocalStorage', 'Đếm ngược chỉ bằng setInterval trên trình duyệt', 'Không cần kiểm tra thời hạn khi nộp'].map(
                (opt, i) => (
                  <label
                    key={opt}
                    className="border border-line px-3 py-2.5 flex items-center gap-3 hover:bg-subtle cursor-pointer"
                  >
                    <input type="radio" name="q1" defaultChecked={i === 0} className="accent-primary" />
                    <span>{opt}</span>
                  </label>
                ),
              )}
            </div>
          </section>

          <aside className="border border-line p-4 bg-subtle flex flex-col gap-3 h-fit">
            <span className="text-[13px] font-semibold">Danh sách câu hỏi</span>
            <div className="grid grid-cols-5 gap-1.5">
              {Array.from({ length: 15 }, (_, idx) => (
                <button
                  key={idx}
                  type="button"
                  className={
                    idx === 0
                      ? 'h-[32px] border border-primary bg-primary text-white text-[13px] tabular-nums'
                      : 'h-[32px] border border-line bg-page text-ink text-[13px] tabular-nums hover:bg-hover'
                  }
                >
                  {idx + 1}
                </button>
              ))}
            </div>
          </aside>
        </div>
      </ExamShell>
    );
  }

  return (
    <AppShell
      navItems={navItems}
      pageTitle="Kiểm duyệt giao diện tối giản"
      pageActions={
        <Button
          variant="primary"
          size="sm"
          onClick={() => {
            setRows((prev) =>
              prev.map((r, i) => (i === 0 ? { ...r, remainingMinutes: Math.max(0, r.remainingMinutes - 1) } : r)),
            );
            notify('Đã cập nhật dữ liệu realtime mà không mất vị trí cuộn.', 'info');
          }}
        >
          Mô phỏng cập nhật realtime
        </Button>
      }
    >
      <div className="flex flex-col gap-4">
        <Tabs
          activeId={activeTab}
          onChange={setActiveTab}
          items={[
            { id: 'table', label: 'Bảng dữ liệu', count: filteredRows.length },
            { id: 'form', label: 'Biểu mẫu' },
            { id: 'states', label: 'Trạng thái & Ánh xạ lỗi' },
            { id: 'exam-shell', label: 'Không gian làm bài (ExamShell)' },
          ]}
        />

        {activeTab === 'table' && (
          <DataTable
            columns={columns}
            data={pagedRows}
            getRowId={(r) => r.id}
            searchValue={search}
            onSearchChange={(val) => {
              setSearch(val);
              setPage(0);
            }}
            searchPlaceholder="Tìm theo mã hoặc họ tên..."
            filterSlot={
              <Select
                aria-label="Lọc trạng thái"
                value={statusFilter}
                onChange={(e) => {
                  setStatusFilter(e.target.value);
                  setPage(0);
                }}
                className="w-[180px] h-[36px]"
                placeholderOption="Tất cả trạng thái"
                options={[
                  { value: 'IN_PROGRESS', label: 'Đang làm bài' },
                  { value: 'INTERRUPTED', label: 'Gián đoạn' },
                  { value: 'REQUIRES_REVIEW', label: 'Cần xem xét' },
                  { value: 'SUBMITTED', label: 'Đã nộp' },
                ]}
              />
            }
            sorting={sorting}
            onSortingChange={setSorting}
            maxHeightClass="max-h-[360px]"
            pagination={{
              page,
              size: pageSize,
              totalItems: filteredRows.length,
              totalPages: Math.ceil(filteredRows.length / pageSize),
              onPageChange: setPage,
            }}
          />
        )}

        {activeTab === 'form' && (
          <form
            noValidate
            onSubmit={handleSubmit((values) => {
              notify(`Đã lưu ca thi "${values.title}" (${values.durationMinutes} phút).`, 'success');
            })}
            className="max-w-xl border border-line p-5 bg-page flex flex-col gap-4"
          >
            <FormField label="Tên ca thi" htmlFor="session-title" required error={errors.title?.message}>
              <Input
                id="session-title"
                placeholder="Ví dụ: Thi cuối kỳ CNPM — Ca 1"
                hasError={Boolean(errors.title)}
                {...register('title')}
              />
            </FormField>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <FormField
                label="Thời lượng (phút)"
                htmlFor="session-duration"
                required
                error={errors.durationMinutes?.message}
              >
                <Input
                  id="session-duration"
                  type="number"
                  hasError={Boolean(errors.durationMinutes)}
                  {...register('durationMinutes')}
                />
              </FormField>

              <FormField label="Chính sách giám sát" htmlFor="session-policy" required error={errors.policy?.message}>
                <Select
                  id="session-policy"
                  placeholderOption="Chọn chính sách"
                  hasError={Boolean(errors.policy)}
                  options={[
                    { value: 'STRICT', label: 'Xác thực khuôn mặt + Liveness + Trình duyệt' },
                    { value: 'STANDARD', label: 'Xác thực trước thi + Trình duyệt' },
                  ]}
                  {...register('policy')}
                />
              </FormField>
            </div>

            <FormField label="Ghi chú nội bộ" htmlFor="session-note" error={errors.note?.message}>
              <Textarea id="session-note" placeholder="Ghi chú ngắn cho giám thị..." {...register('note')} />
            </FormField>

            <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
              <Switch
                id="require-liveness"
                checked={watch('requireLiveness')}
                onChange={(checked) => setValue('requireLiveness', checked)}
                label="Bật kiểm tra người thật (Liveness)"
              />
              <Checkbox id="confirm-snapshot" label="Khóa phiên bản đề thi hiện tại" defaultChecked />
            </div>

            <div className="flex items-center justify-end gap-2 border-t border-line pt-4">
              <Button type="submit" variant="primary">
                Lưu cấu hình ca thi
              </Button>
            </div>
          </form>
        )}

        {activeTab === 'states' && (
          <div className="flex flex-col gap-4">
            <section className="border border-line p-4 flex flex-col gap-3">
              <div className="flex items-center gap-2 text-[14px] font-semibold">
                <ShieldAlert className="h-4 w-4 text-primary" aria-hidden="true" />
                <span>Kiểm thử ánh xạ lỗi người dùng (NR-05 — cấm báo lỗi dev)</span>
              </div>
              <div className="flex flex-wrap gap-2">
                <Button size="sm" variant="secondary" onClick={() => simulateHttpFailure('500')}>
                  Giả lập HTTP 500
                </Button>
                <Button size="sm" variant="secondary" onClick={() => simulateHttpFailure('offline')}>
                  Giả lập Mất mạng
                </Button>
                <Button size="sm" variant="secondary" onClick={() => simulateHttpFailure('403')}>
                  Giả lập Mất quyền (403)
                </Button>
                <Button size="sm" variant="secondary" onClick={() => simulateHttpFailure('401')}>
                  Giả lập Hết phiên (401)
                </Button>
                <Button size="sm" variant="secondary" onClick={() => simulateHttpFailure('503')}>
                  Giả lập AI gián đoạn (503)
                </Button>
              </div>
              {simulatedError && <InlineAlert tone="danger" message={simulatedError} />}
            </section>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <LoadingState />
              <EmptyState message="Chưa có thí sinh nào trong ca thi này." />
              <ErrorState
                message="Không tải được danh sách ca thi. Vui lòng thử lại."
                onRetry={() => notify('Đã gửi yêu cầu tải lại.', 'info')}
              />
              <PermissionDeniedState />
            </div>

            <OfflineBanner />
          </div>
        )}
      </div>

      <Drawer
        open={Boolean(selectedRow)}
        onClose={() => setSelectedRow(null)}
        title={selectedRow ? `Chi tiết thí sinh — ${selectedRow.studentCode}` : ''}
      >
        {selectedRow && (
          <dl className="grid grid-cols-2 gap-y-3 text-[14px]">
            <dt className="text-muted">Họ và tên</dt>
            <dd className="font-medium">{selectedRow.fullName}</dd>
            <dt className="text-muted">Mã thí sinh</dt>
            <dd className="tabular-nums">{selectedRow.studentCode}</dd>
            <dt className="text-muted">Thời gian còn lại</dt>
            <dd className="tabular-nums">{selectedRow.remainingMinutes} phút</dd>
            <dt className="text-muted">Số cảnh báo</dt>
            <dd className="tabular-nums">{selectedRow.alerts}</dd>
          </dl>
        )}
      </Drawer>

      <ConfirmActionDialog
        open={Boolean(confirmTarget)}
        onClose={() => setConfirmTarget(null)}
        title="Hủy hiệu lực lượt thi"
        consequence={
          confirmTarget
            ? `Lượt thi của ${confirmTarget.fullName} (${confirmTarget.studentCode}) sẽ chuyển sang trạng thái đã hủy. Dữ liệu lịch sử vẫn được lưu để kiểm toán.`
            : ''
        }
        confirmLabel="Xác nhận hủy"
        onConfirm={(reason) => {
          notify(`Đã ghi nhận thao tác kèm lý do: "${reason}"`, 'warning');
          setConfirmTarget(null);
        }}
      />
    </AppShell>
  );
}

