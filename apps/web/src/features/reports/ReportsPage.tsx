import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, RefreshCw } from 'lucide-react';
import { useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  EmptyState,
  ErrorState,
  LoadingState,
  Select,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { useAuthStore } from '@/features/auth/auth.store';
import { sessionsApi } from '@/features/sessions/sessions.api';
import { extractUserError } from '@/lib/error-messages';
import {
  reportsApi,
  type ReportExportFormat,
  type ReportExportType,
} from './reports.api';

function formatDuration(seconds: number): string {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${m} phút ${s} giây`;
}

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

  const handleRefresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['report-exam', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-proctoring', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-recovery', selectedSessionId] });
    void queryClient.invalidateQueries({ queryKey: ['report-exports'] });
  };

  return (
    <RoleShell
      pageTitle="Báo cáo & Thống kê"
      pageActions={
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="secondary" size="sm" onClick={handleRefresh}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Làm mới</span>
          </Button>
          {canExport && selectedSessionId ? (
            <>
              <Button
                variant="secondary"
                size="sm"
                loading={exportMutation.isPending}
                onClick={() => exportMutation.mutate({ reportType: currentExportType, format: 'CSV' })}
              >
                <Download className="h-3.5 w-3.5" aria-hidden="true" />
                <span>CSV</span>
              </Button>
              <Button
                variant="secondary"
                size="sm"
                loading={exportMutation.isPending}
                onClick={() => exportMutation.mutate({ reportType: currentExportType, format: 'XLSX' })}
              >
                <Download className="h-3.5 w-3.5" aria-hidden="true" />
                <span>XLSX</span>
              </Button>
              <Button
                variant="primary"
                size="sm"
                loading={exportMutation.isPending}
                onClick={() => exportMutation.mutate({ reportType: currentExportType, format: 'PDF' })}
              >
                <Download className="h-3.5 w-3.5" aria-hidden="true" />
                <span>PDF</span>
              </Button>
            </>
          ) : null}
        </div>
      }
    >
      <div className="space-y-4">
        {/* Block 1: Session Selector & Flat Navigation Tabs */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-line pb-3">
          <div className="w-80">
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
        </div>

        {/* Block 2: Tab Content */}
        {!selectedSessionId && activeTab !== 'exports' ? (
          <EmptyState message="Chọn một ca thi để xem báo cáo thống kê chi tiết." />
        ) : null}

        {/* Tab 1: Exam Analytics */}
        {activeTab === 'exam' && selectedSessionId ? (
          examReportQuery.isLoading ? (
            <LoadingState message="Đang tổng hợp thống kê kỳ thi..." />
          ) : examReportQuery.isError || !examReportQuery.data ? (
            <ErrorState message={extractUserError(examReportQuery.error).message} onRetry={handleRefresh} />
          ) : (
            <div className="space-y-5">
              {/* Single-line text summary strip (NR-03: no decorative KPI grid) */}
              <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-line pb-3 text-[13px] tabular-nums">
                <span>
                  Đăng ký: <strong>{examReportQuery.data.registeredCount}</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Dự thi: <strong>{examReportQuery.data.attendedCount}</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Đã nộp: <strong>{examReportQuery.data.submittedCount}</strong> (Tự nộp:{' '}
                  <strong>{examReportQuery.data.autoSubmittedCount}</strong>)
                </span>
                <span className="text-line">|</span>
                <span>
                  Hoàn thành: <strong>{examReportQuery.data.completionRate}%</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Điểm TB / Trung vị:{' '}
                  <strong>
                    {examReportQuery.data.meanScore} / {examReportQuery.data.medianScore}
                  </strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Đạt / Không đạt:{' '}
                  <strong className="text-status-success">{examReportQuery.data.passCount}</strong> /{' '}
                  <strong className="text-status-danger">{examReportQuery.data.failCount}</strong> (
                  {examReportQuery.data.passRate}%)
                </span>
                <span className="text-line">|</span>
                <span>
                  Thời gian TB: <strong>{formatDuration(examReportQuery.data.avgDurationSeconds)}</strong>
                </span>
              </div>

              {/* Score Distribution */}
              <div className="space-y-2">
                <div className="text-[13px] font-semibold text-ink">Phổ điểm (quy đổi thang 10)</div>
                <div className="border border-line divide-y divide-line">
                  {examReportQuery.data.scoreDistribution.map((b) => {
                    const maxBucket = Math.max(
                      1,
                      ...examReportQuery.data.scoreDistribution.map((item) => item.count),
                    );
                    const widthPct = Math.round((b.count / maxBucket) * 100);
                    return (
                      <div key={b.label} className="grid grid-cols-12 items-center px-3 py-2 text-[12px] gap-3">
                        <span className="col-span-2 font-mono text-ink">{b.label}</span>
                        <div className="col-span-8 bg-subtle h-4 border border-line">
                          <div className="h-full bg-primary" style={{ width: `${widthPct}%` }} />
                        </div>
                        <span className="col-span-2 text-right font-mono tabular-nums text-ink">{b.count} bài</span>
                      </div>
                    );
                  })}
                </div>
              </div>

              {/* Per-Question Difficulty & Option Selection */}
              <div className="space-y-2">
                <div className="text-[13px] font-semibold text-ink">
                  Phân tích độ khó & tỷ lệ chọn đáp án theo từng câu hỏi
                </div>
                <div className="border border-line overflow-x-auto">
                  <table className="w-full text-left border-collapse text-[12px]">
                    <thead>
                      <tr className="border-b border-line bg-subtle text-muted">
                        <th className="px-3 py-2 font-medium w-16">Câu</th>
                        <th className="px-3 py-2 font-medium">Nội dung</th>
                        <th className="px-3 py-2 font-medium w-28 text-right">Trả lời / Đúng</th>
                        <th className="px-3 py-2 font-medium w-24 text-right">Chỉ số độ khó</th>
                        <th className="px-3 py-2 font-medium">Phân bổ đáp án</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-line">
                      {examReportQuery.data.questionStats.map((q) => (
                        <tr key={q.examVersionQuestionId}>
                          <td className="px-3 py-2.5 font-medium tabular-nums">#{q.displayOrder}</td>
                          <td className="px-3 py-2.5 text-ink max-w-md">{q.content}</td>
                          <td className="px-3 py-2.5 text-right tabular-nums">
                            {q.answeredCount} / <strong>{q.correctCount}</strong>
                          </td>
                          <td className="px-3 py-2.5 text-right font-mono tabular-nums">{q.difficultyIndex}</td>
                          <td className="px-3 py-2.5">
                            <div className="flex flex-wrap gap-x-3 gap-y-1">
                              {q.optionStats.map((opt, idx) => (
                                <span
                                  key={opt.optionId}
                                  className={opt.correct ? 'font-semibold text-status-success' : 'text-muted'}
                                >
                                  {String.fromCharCode(65 + idx)}: {opt.selectedCount} ({opt.selectionRate}%)
                                </span>
                              ))}
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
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
              <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-line pb-3 text-[13px] tabular-nums">
                <span>
                  Lớp 1 — Sự kiện thô (Raw Events): <strong>{proctoringReportQuery.data.rawEventsTotal}</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Lớp 2 — Cảnh báo tổng hợp (Alerts):{' '}
                  <strong className="text-status-warning">{proctoringReportQuery.data.alertsTotal}</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Lớp 3 — Sự cố xác minh (Incidents):{' '}
                  <strong className="text-status-danger">{proctoringReportQuery.data.reviewedIncidentsTotal}</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Xác thực khuôn mặt/Liveness: <strong>{proctoringReportQuery.data.livenessSummary.totalChecks}</strong>{' '}
                  (Đạt: {proctoringReportQuery.data.livenessSummary.verifiedCount}, Duyệt tay:{' '}
                  {proctoringReportQuery.data.livenessSummary.manualReviewCount})
                </span>
              </div>

              <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
                <div className="border border-line">
                  <div className="border-b border-line bg-subtle px-3 py-2 text-[12px] font-semibold text-ink">
                    Lớp 1: Raw Events theo loại
                  </div>
                  <div className="divide-y divide-line text-[12px]">
                    {Object.entries(proctoringReportQuery.data.rawEventsByType).length === 0 ? (
                      <div className="px-3 py-3 text-muted">Không có sự kiện thô.</div>
                    ) : (
                      Object.entries(proctoringReportQuery.data.rawEventsByType).map(([k, v]) => (
                        <div key={k} className="flex justify-between px-3 py-2">
                          <span className="font-mono text-ink">{k}</span>
                          <strong className="tabular-nums">{v}</strong>
                        </div>
                      ))
                    )}
                  </div>
                </div>

                <div className="border border-line">
                  <div className="border-b border-line bg-subtle px-3 py-2 text-[12px] font-semibold text-ink">
                    Lớp 2: Proctoring Alerts theo loại
                  </div>
                  <div className="divide-y divide-line text-[12px]">
                    {Object.entries(proctoringReportQuery.data.alertsByType).length === 0 ? (
                      <div className="px-3 py-3 text-muted">Không có cảnh báo.</div>
                    ) : (
                      Object.entries(proctoringReportQuery.data.alertsByType).map(([k, v]) => (
                        <div key={k} className="flex justify-between px-3 py-2">
                          <span className="font-mono text-ink">{k}</span>
                          <strong className="tabular-nums">{v}</strong>
                        </div>
                      ))
                    )}
                  </div>
                </div>

                <div className="border border-line">
                  <div className="border-b border-line bg-subtle px-3 py-2 text-[12px] font-semibold text-ink">
                    Lớp 3: Reviewed Incidents theo trạng thái
                  </div>
                  <div className="divide-y divide-line text-[12px]">
                    {Object.entries(proctoringReportQuery.data.incidentsByStatus).length === 0 ? (
                      <div className="px-3 py-3 text-muted">Không có sự cố.</div>
                    ) : (
                      Object.entries(proctoringReportQuery.data.incidentsByStatus).map(([k, v]) => (
                        <div key={k} className="flex justify-between px-3 py-2">
                          <span className="font-mono text-ink">{k}</span>
                          <strong className="tabular-nums">{v}</strong>
                        </div>
                      ))
                    )}
                  </div>
                </div>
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
              <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-line pb-3 text-[13px] tabular-nums">
                <span>
                  Tổng sự cố: <strong>{recoveryReportQuery.data.totalIncidents}</strong> (Mở:{' '}
                  {recoveryReportQuery.data.openIncidents}, Đã xử lý:{' '}
                  {recoveryReportQuery.data.resolvedOrClosedIncidents})
                </span>
                <span className="text-line">|</span>
                <span>
                  MTTR trung bình: <strong>{recoveryReportQuery.data.mttrMinutes} phút</strong>
                </span>
                <span className="text-line">|</span>
                <span>
                  Khôi phục thành công:{' '}
                  <strong className="text-status-success">{recoveryReportQuery.data.recoverySuccessRate}%</strong> (
                  {recoveryReportQuery.data.successfulRecoveryActions}/{recoveryReportQuery.data.totalRecoveryActions})
                </span>
                <span className="text-line">|</span>
                <span>
                  Gia hạn: <strong>{recoveryReportQuery.data.extendCount}</strong> · Tiếp tục:{' '}
                  <strong>{recoveryReportQuery.data.resumeCount}</strong> · Đặt lại:{' '}
                  <strong>{recoveryReportQuery.data.resetCount}</strong> · Hủy lượt:{' '}
                  <strong>{recoveryReportQuery.data.voidCount}</strong>
                </span>
              </div>

              <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                <div className="border border-line">
                  <div className="border-b border-line bg-subtle px-3 py-2 text-[12px] font-semibold text-ink">
                    Sự cố theo phân loại
                  </div>
                  <div className="divide-y divide-line text-[12px]">
                    {Object.entries(recoveryReportQuery.data.incidentsByType).length === 0 ? (
                      <div className="px-3 py-3 text-muted">Chưa có dữ liệu.</div>
                    ) : (
                      Object.entries(recoveryReportQuery.data.incidentsByType).map(([k, v]) => (
                        <div key={k} className="flex justify-between px-3 py-2">
                          <span className="font-mono text-ink">{k}</span>
                          <strong className="tabular-nums">{v}</strong>
                        </div>
                      ))
                    )}
                  </div>
                </div>

                <div className="border border-line">
                  <div className="border-b border-line bg-subtle px-3 py-2 text-[12px] font-semibold text-ink">
                    Thao tác khôi phục theo loại
                  </div>
                  <div className="divide-y divide-line text-[12px]">
                    {Object.entries(recoveryReportQuery.data.recoveryByType).length === 0 ? (
                      <div className="px-3 py-3 text-muted">Chưa có thao tác khôi phục.</div>
                    ) : (
                      Object.entries(recoveryReportQuery.data.recoveryByType).map(([k, v]) => (
                        <div key={k} className="flex justify-between px-3 py-2">
                          <span className="font-mono text-ink">{k}</span>
                          <strong className="tabular-nums">{v}</strong>
                        </div>
                      ))
                    )}
                  </div>
                </div>
              </div>
            </div>
          )
        ) : null}

        {/* Tab 4: Export History */}
        {activeTab === 'exports' && canExport ? (
          exportsQuery.isLoading ? (
            <LoadingState message="Đang tải lịch sử xuất báo cáo..." />
          ) : (
            <div className="border border-line overflow-x-auto">
              <table className="w-full text-left border-collapse text-[12px]">
                <thead>
                  <tr className="border-b border-line bg-subtle text-muted">
                    <th className="px-3 py-2 font-medium">Loại báo cáo</th>
                    <th className="px-3 py-2 font-medium">Định dạng</th>
                    <th className="px-3 py-2 font-medium">Trạng thái</th>
                    <th className="px-3 py-2 font-medium">Thời điểm tạo</th>
                    <th className="px-3 py-2 font-medium text-right">Tải về</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-line">
                  {(exportsQuery.data ?? []).length === 0 ? (
                    <tr>
                      <td colSpan={5} className="px-3 py-6 text-center text-muted">
                        Chưa có tệp báo cáo nào được xuất.
                      </td>
                    </tr>
                  ) : (
                    (exportsQuery.data ?? []).map((item) => (
                      <tr key={item.id}>
                        <td className="px-3 py-2.5 font-mono text-ink">{item.reportType}</td>
                        <td className="px-3 py-2.5 font-medium">{item.format}</td>
                        <td className="px-3 py-2.5">
                          <StatusTag
                            tone={item.status === 'READY' ? 'success' : item.status === 'FAILED' ? 'danger' : 'warning'}
                            label={item.status === 'READY' ? 'Sẵn sàng' : item.status === 'FAILED' ? 'Thất bại' : 'Đang tạo'}
                          />
                        </td>
                        <td className="px-3 py-2.5 text-muted tabular-nums">
                          {new Date(item.createdAt).toLocaleString('vi-VN')}
                        </td>
                        <td className="px-3 py-2.5 text-right">
                          {item.status === 'READY' ? (
                            <Button
                              variant="ghost"
                              size="sm"
                              onClick={() => void reportsApi.downloadExport(item)}
                            >
                              <Download className="h-3.5 w-3.5" aria-hidden="true" />
                              <span>Tải xuống</span>
                            </Button>
                          ) : null}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          )
        ) : null}
      </div>
    </RoleShell>
  );
}

