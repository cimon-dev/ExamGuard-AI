import { useEffect, useState, type ReactNode } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Check, Download, RefreshCw } from 'lucide-react';
import { useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  DataTable,
  EmptyState,
  ErrorState,
  LoadingState,
  Select,
  StatusTag,
  SummaryStrip,
  Tabs,
  useToast,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { sessionsApi } from '@/features/sessions/sessions.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import {
  EXPORT_STATUS_LABELS,
  INCIDENT_STATUS_LABELS,
  INTERVENTION_LABELS,
  PROCTORING_ALERT_LABELS,
  PROCTORING_EVENT_LABELS,
  REPORT_TYPE_LABELS,
  incidentTypeLabel,
  labelOf,
} from '@/lib/labels';
import {
  reportsApi,
  type QuestionAnalyticsItem,
  type ReportExportFormat,
  type ReportExportType,
  type ReportExportView,
  type ScoreBucket,
} from './reports.api';

const EXPORT_FORMATS: readonly ReportExportFormat[] = ['CSV', 'XLSX', 'PDF'];

function formatDuration(seconds: number): string {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${m} phút ${s} giây`;
}

function withDetail(value: string | number, detail: string): ReactNode {
  return (
    <>
      <span className={value === 0 ? 'font-normal text-muted' : undefined}>{value}</span>{' '}
      <span className="font-normal text-muted">({detail})</span>
    </>
  );
}

/** Nhiều mã có thể chung một nhãn ("Camera bị ngắt", "Khác") nên cộng dồn để không lặp dòng. */
function countByLabel(counts: Record<string, number>, labelFor: (code: string) => string): [string, number][] {
  const totals = new Map<string, number>();
  for (const [code, count] of Object.entries(counts)) {
    const label = labelFor(code);
    totals.set(label, (totals.get(label) ?? 0) + count);
  }
  return [...totals];
}

interface CountListProps {
  title: string;
  counts: Record<string, number>;
  labelFor: (code: string) => string;
  emptyMessage: string;
}

function CountList({ title, counts, labelFor, emptyMessage }: CountListProps) {
  const rows = countByLabel(counts, labelFor);
  return (
    <div className="border border-line text-[13px]">
      <div className="border-b border-line bg-subtle px-3 py-2 font-semibold text-ink">{title}</div>
      {rows.length === 0 ? (
        <p className="px-3 py-2 text-muted">{emptyMessage}</p>
      ) : (
        <dl className="divide-y divide-line">
          {rows.map(([label, count]) => (
            <div key={label} className="flex items-baseline justify-between gap-3 px-3 py-2">
              <dt className="text-ink">{label}</dt>
              <dd className="font-semibold text-ink tabular-nums">{count}</dd>
            </div>
          ))}
        </dl>
      )}
    </div>
  );
}

function ScoreDistribution({ buckets }: { buckets: ScoreBucket[] }) {
  const maxCount = Math.max(1, ...buckets.map((bucket) => bucket.count));
  return (
    <div className="max-w-[720px] text-[13px] text-ink tabular-nums">
      {buckets.map((bucket) => (
        <div key={bucket.label} className="grid grid-cols-[88px_minmax(0,1fr)_56px] items-center gap-3 h-7">
          <span>{bucket.label}</span>
          <div className="h-2 bg-hover">
            <div className="h-2 bg-primary" style={{ width: `${Math.round((bucket.count / maxCount) * 100)}%` }} />
          </div>
          <span className="text-right whitespace-nowrap">{bucket.count} bài</span>
        </div>
      ))}
    </div>
  );
}

function DownloadExportButton({ item }: { item: ReportExportView }) {
  const { notify } = useToast();
  return (
    <Button
      variant="ghost"
      size="row"
      onClick={() =>
        void reportsApi.downloadExport(item).catch((err) => notify(extractUserError(err).message, 'danger'))
      }
    >
      <Download className="h-4 w-4" aria-hidden="true" />
      <span>Tải xuống</span>
    </Button>
  );
}

const questionColumns: ColumnDef<QuestionAnalyticsItem, unknown>[] = [
  {
    id: 'order',
    header: 'Câu',
    meta: { className: 'w-16' },
    cell: ({ row }) => <span className="font-medium">#{row.original.displayOrder}</span>,
  },
  {
    id: 'content',
    header: 'Nội dung',
    meta: { className: 'min-w-[240px]' },
    cell: ({ row }) => <div className="max-w-[560px] py-2">{row.original.content}</div>,
  },
  {
    id: 'answered',
    header: 'Trả lời / Đúng',
    meta: { align: 'right', className: 'w-28 whitespace-nowrap' },
    cell: ({ row }) => (
      <>
        {row.original.answeredCount} / <span className="font-semibold">{row.original.correctCount}</span>
      </>
    ),
  },
  {
    id: 'difficulty',
    header: 'Chỉ số độ khó',
    meta: { align: 'right', className: 'w-28' },
    cell: ({ row }) => row.original.difficultyIndex,
  },
  {
    id: 'options',
    header: 'Phân bổ đáp án',
    cell: ({ row }) => (
      <div className="flex flex-wrap gap-x-4 gap-y-1 py-2">
        {row.original.optionStats.map((opt, idx) => (
          <span
            key={opt.optionId}
            className={
              opt.correct
                ? 'inline-flex items-center gap-1 whitespace-nowrap font-medium text-ink'
                : 'whitespace-nowrap text-muted'
            }
          >
            {String.fromCharCode(65 + idx)}: {opt.selectedCount} ({opt.selectionRate}%)
            {opt.correct ? (
              <>
                <Check className="h-4 w-4 shrink-0 text-status-success" aria-hidden="true" />
                <span className="sr-only">Đáp án đúng</span>
              </>
            ) : null}
          </span>
        ))}
      </div>
    ),
  },
];

const exportColumns: ColumnDef<ReportExportView, unknown>[] = [
  {
    id: 'reportType',
    header: 'Loại báo cáo',
    cell: ({ row }) => labelOf(REPORT_TYPE_LABELS, row.original.reportType),
  },
  {
    id: 'format',
    header: 'Định dạng',
    cell: ({ row }) => row.original.format,
  },
  {
    id: 'status',
    header: 'Trạng thái',
    cell: ({ row }) => (
      <StatusTag
        tone={row.original.status === 'READY' ? 'success' : row.original.status === 'FAILED' ? 'danger' : 'warning'}
        label={labelOf(EXPORT_STATUS_LABELS, row.original.status)}
      />
    ),
  },
  {
    id: 'createdAt',
    header: 'Thời điểm tạo',
    cell: ({ row }) => <span className="text-muted">{formatDateTime(row.original.createdAt)}</span>,
  },
  {
    id: 'actions',
    header: 'Tải về',
    cell: ({ row }) =>
      row.original.status === 'READY' ? (
        <div className="flex items-center justify-end gap-1">
          <DownloadExportButton item={row.original} />
        </div>
      ) : null,
  },
];

export function ReportsPage() {
  const { sessionId: routeSessionId } = useParams<{ sessionId?: string }>();
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const canExport = Boolean(user?.permissions.includes('RESULT_EXPORT') || user?.permissions.includes('AUDIT_READ'));

  const [selectedSessionId, setSelectedSessionId] = useState(routeSessionId ?? '');
  const [activeTab, setActiveTab] = useState('exam');

  const sessionsQuery = useQuery({
    queryKey: ['report-sessions-list'],
    queryFn: () => sessionsApi.search({ page: 0, size: 50 }),
  });

  useEffect(() => {
    if (!selectedSessionId && sessionsQuery.data?.items.length) {
      setSelectedSessionId(sessionsQuery.data.items[0]!.id);
    }
  }, [selectedSessionId, sessionsQuery.data]);

  const examReportQuery = useQuery({
    queryKey: ['report-exam', selectedSessionId],
    queryFn: () => reportsApi.getExamReport(selectedSessionId),
    enabled: Boolean(selectedSessionId) && activeTab === 'exam',
  });

  const proctoringReportQuery = useQuery({
    queryKey: ['report-proctoring', selectedSessionId],
    queryFn: () => reportsApi.getProctoringReport(selectedSessionId),
    enabled: Boolean(selectedSessionId) && activeTab === 'proctoring',
  });

  const recoveryReportQuery = useQuery({
    queryKey: ['report-recovery', selectedSessionId],
    queryFn: () => reportsApi.getRecoveryReport(selectedSessionId),
    enabled: Boolean(selectedSessionId) && activeTab === 'recovery',
  });

  const exportsQuery = useQuery({
    queryKey: ['report-exports'],
    queryFn: () => reportsApi.listExports(),
    enabled: canExport && activeTab === 'exports',
  });

  const exportMutation = useMutation({
    mutationFn: ({ reportType, format }: { reportType: ReportExportType; format: ReportExportFormat }) =>
      reportsApi.createExport({
        reportType,
        format,
        sessionId: reportType === 'AUDIT_EXPORT' ? undefined : selectedSessionId,
      }),
    onSuccess: async (created) => {
      notify(`Đã tạo báo cáo ${created.format}. Đang tải tệp xuống...`, 'success');
      void queryClient.invalidateQueries({ queryKey: ['report-exports'] });
      try {
        await reportsApi.downloadExport(created);
      } catch (err) {
        notify(extractUserError(err).message, 'danger');
      }
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const currentExportType: ReportExportType =
    activeTab === 'proctoring'
      ? 'PROCTORING_SUMMARY'
      : activeTab === 'recovery'
        ? 'RECOVERY_REPORT'
        : 'EXAM_RESULTS';

  const exportingFormat = exportMutation.isPending ? exportMutation.variables.format : null;

  const handleRefresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['report-sessions-list'] });
    void queryClient.invalidateQueries({ queryKey: ['report-exam', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-proctoring', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-recovery', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-exports'] });
  };

  return (
    <RoleShell
      pageTitle="Báo cáo & Thống kê"
      pageActions={
        <>
          <Button variant="secondary" size="sm" onClick={handleRefresh}>
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
          {canExport && selectedSessionId
            ? EXPORT_FORMATS.map((format) => (
                <Button
                  key={format}
                  variant="secondary"
                  size="sm"
                  loading={exportingFormat === format}
                  disabled={exportMutation.isPending}
                  onClick={() => exportMutation.mutate({ reportType: currentExportType, format })}
                >
                  {exportingFormat === format ? null : <Download className="h-4 w-4" aria-hidden="true" />}
                  <span>{format}</span>
                </Button>
              ))
            : null}
        </>
      }
    >
      <div className="space-y-4">
        <div className="w-full sm:w-[360px]">
          <Select
            aria-label="Chọn ca thi cần xem báo cáo"
            value={selectedSessionId}
            onChange={(e) => setSelectedSessionId(e.target.value)}
          >
            <option value="">Chọn ca thi...</option>
            {(sessionsQuery.data?.items ?? []).map((s) => (
              <option key={s.id} value={s.id}>
                {s.code} — {s.title}
              </option>
            ))}
          </Select>
        </div>

        <Tabs
          activeId={activeTab}
          onChange={setActiveTab}
          items={[
            { id: 'exam', label: 'Kết quả kỳ thi' },
            { id: 'proctoring', label: 'Giám sát (3 lớp)' },
            { id: 'recovery', label: 'Sự cố & Khôi phục' },
            ...(canExport ? [{ id: 'exports', label: 'Lịch sử xuất tệp' }] : []),
          ]}
        />

        {!selectedSessionId && activeTab !== 'exports' ? (
          sessionsQuery.isError ? (
            <ErrorState
              message={extractUserError(sessionsQuery.error).message}
              onRetry={() => void sessionsQuery.refetch()}
            />
          ) : sessionsQuery.data?.items.length === 0 ? (
            <EmptyState message="Chưa có ca thi nào." />
          ) : (
            <LoadingState />
          )
        ) : null}

        {/* Tab 1: Exam Analytics */}
        {activeTab === 'exam' && selectedSessionId ? (
          examReportQuery.isLoading ? (
            <LoadingState message="Đang tổng hợp thống kê kỳ thi..." />
          ) : examReportQuery.isError || !examReportQuery.data ? (
            <ErrorState message={extractUserError(examReportQuery.error).message} onRetry={handleRefresh} />
          ) : (
            <div className="space-y-5">
              <SummaryStrip
                items={[
                  { label: 'Đăng ký', value: examReportQuery.data.registeredCount },
                  { label: 'Dự thi', value: examReportQuery.data.attendedCount },
                  {
                    label: 'Đã nộp',
                    value: withDetail(
                      examReportQuery.data.submittedCount,
                      `Tự động nộp: ${examReportQuery.data.autoSubmittedCount}`,
                    ),
                  },
                  { label: 'Hoàn thành', value: `${examReportQuery.data.completionRate}%` },
                  {
                    label: 'Điểm TB / Trung vị',
                    value: `${examReportQuery.data.meanScore} / ${examReportQuery.data.medianScore}`,
                  },
                  {
                    label: 'Đạt / Không đạt',
                    value: withDetail(
                      `${examReportQuery.data.passCount} / ${examReportQuery.data.failCount}`,
                      `${examReportQuery.data.passRate}%`,
                    ),
                  },
                  { label: 'Thời gian TB', value: formatDuration(examReportQuery.data.avgDurationSeconds) },
                ]}
              />

              <div className="space-y-2">
                <div className="text-[13px] font-semibold text-ink">Phổ điểm (quy đổi thang 10)</div>
                <ScoreDistribution buckets={examReportQuery.data.scoreDistribution} />
              </div>

              <div className="space-y-2">
                <div className="text-[13px] font-semibold text-ink">
                  Phân tích độ khó & tỷ lệ chọn đáp án theo từng câu hỏi
                </div>
                <DataTable
                  columns={questionColumns}
                  data={examReportQuery.data.questionStats}
                  getRowId={(q) => q.examVersionQuestionId}
                  emptyMessage="Chưa có dữ liệu."
                />
              </div>
            </div>
          )
        ) : null}

        {/* Tab 2: 3-Layer Proctoring Analytics */}
        {activeTab === 'proctoring' && selectedSessionId ? (
          proctoringReportQuery.isLoading ? (
            <LoadingState message="Đang tổng hợp dữ liệu giám sát 3 lớp..." />
          ) : proctoringReportQuery.isError || !proctoringReportQuery.data ? (
            <ErrorState message={extractUserError(proctoringReportQuery.error).message} onRetry={handleRefresh} />
          ) : (
            <div className="space-y-5">
              <SummaryStrip
                items={[
                  { label: 'Sự kiện ghi nhận', value: proctoringReportQuery.data.rawEventsTotal },
                  { label: 'Cảnh báo', value: proctoringReportQuery.data.alertsTotal },
                  { label: 'Sự cố đã xác minh', value: proctoringReportQuery.data.reviewedIncidentsTotal },
                  {
                    label: 'Xác thực khuôn mặt',
                    value: withDetail(
                      proctoringReportQuery.data.livenessSummary.totalChecks,
                      `Đạt: ${proctoringReportQuery.data.livenessSummary.verifiedCount}, Duyệt tay: ${proctoringReportQuery.data.livenessSummary.manualReviewCount}`,
                    ),
                  },
                ]}
              />

              <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
                <CountList
                  title="Lớp 1: Sự kiện ghi nhận"
                  counts={proctoringReportQuery.data.rawEventsByType}
                  labelFor={(code) => labelOf(PROCTORING_EVENT_LABELS, code)}
                  emptyMessage="Không có sự kiện thô."
                />
                <CountList
                  title="Lớp 2: Cảnh báo"
                  counts={proctoringReportQuery.data.alertsByType}
                  labelFor={(code) => labelOf(PROCTORING_ALERT_LABELS, code)}
                  emptyMessage="Không có cảnh báo."
                />
                <CountList
                  title="Lớp 3: Sự cố đã xác minh"
                  counts={proctoringReportQuery.data.incidentsByStatus}
                  labelFor={(code) => labelOf(INCIDENT_STATUS_LABELS, code)}
                  emptyMessage="Không có sự cố."
                />
              </div>
            </div>
          )
        ) : null}

        {/* Tab 3: Recovery & Incident Analytics */}
        {activeTab === 'recovery' && selectedSessionId ? (
          recoveryReportQuery.isLoading ? (
            <LoadingState message="Đang tổng hợp báo cáo sự cố & khôi phục..." />
          ) : recoveryReportQuery.isError || !recoveryReportQuery.data ? (
            <ErrorState message={extractUserError(recoveryReportQuery.error).message} onRetry={handleRefresh} />
          ) : (
            <div className="space-y-5">
              <SummaryStrip
                items={[
                  {
                    label: 'Tổng sự cố',
                    value: withDetail(
                      recoveryReportQuery.data.totalIncidents,
                      `Mở: ${recoveryReportQuery.data.openIncidents}, Đã xử lý: ${recoveryReportQuery.data.resolvedOrClosedIncidents}`,
                    ),
                  },
                  { label: 'Thời gian xử lý trung bình', value: `${recoveryReportQuery.data.mttrMinutes} phút` },
                  {
                    label: 'Khôi phục thành công',
                    value: withDetail(
                      `${recoveryReportQuery.data.recoverySuccessRate}%`,
                      `${recoveryReportQuery.data.successfulRecoveryActions}/${recoveryReportQuery.data.totalRecoveryActions}`,
                    ),
                  },
                  { label: 'Gia hạn', value: recoveryReportQuery.data.extendCount },
                  { label: 'Tiếp tục', value: recoveryReportQuery.data.resumeCount },
                  { label: 'Đặt lại', value: recoveryReportQuery.data.resetCount },
                  { label: 'Hủy lượt', value: recoveryReportQuery.data.voidCount },
                ]}
              />

              <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                <CountList
                  title="Sự cố theo phân loại"
                  counts={recoveryReportQuery.data.incidentsByType}
                  labelFor={incidentTypeLabel}
                  emptyMessage="Chưa có dữ liệu."
                />
                <CountList
                  title="Thao tác khôi phục theo loại"
                  counts={recoveryReportQuery.data.recoveryByType}
                  labelFor={(code) => labelOf(INTERVENTION_LABELS, code)}
                  emptyMessage="Chưa có thao tác khôi phục."
                />
              </div>
            </div>
          )
        ) : null}

        {/* Tab 4: Export History */}
        {activeTab === 'exports' && canExport ? (
          <DataTable
            columns={exportColumns}
            data={exportsQuery.data ?? []}
            getRowId={(item) => item.id}
            loading={exportsQuery.isLoading}
            errorMessage={exportsQuery.isError ? extractUserError(exportsQuery.error).message : null}
            onRetry={() => void exportsQuery.refetch()}
            emptyMessage="Chưa có tệp báo cáo nào được xuất."
          />
        ) : null}
      </div>
    </RoleShell>
  );
}

