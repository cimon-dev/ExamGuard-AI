import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { CheckCircle2, History, Wrench } from 'lucide-react';
import { useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  DataTable,
  Dialog,
  Drawer,
  ErrorState,
  FormField,
  Input,
  LoadingState,
  Select,
  StatusTag,
  SummaryStrip,
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { sessionsApi, type ResultSummaryItem } from './sessions.api';

const SUBMISSION_TYPE_LABELS: Record<string, string> = {
  AUTO_TIMEOUT: 'Tự động hết giờ',
  FORCE_SUBMIT: 'Giám thị thu bài',
};

export function SessionResultsPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const [publishOpen, setPublishOpen] = useState(false);
  const [recalcOpen, setRecalcOpen] = useState(false);
  const [revisionsResultId, setRevisionsResultId] = useState<string | null>(null);

  // Recalculate form
  const [sourceQuestionId, setSourceQuestionId] = useState('');
  const [adjustmentType, setAdjustmentType] = useState<'AWARD_ALL' | 'EXCLUDE_QUESTION' | 'MULTI_CORRECT'>('AWARD_ALL');
  const [acceptedOptionIds, setAcceptedOptionIds] = useState<string[]>([]);
  const [recalcReason, setRecalcReason] = useState('');

  const resultsQuery = useQuery({
    queryKey: ['session-results', sessionId],
    queryFn: () => sessionsApi.getResults(sessionId!),
    enabled: Boolean(sessionId),
  });

  const revisionsQuery = useQuery({
    queryKey: ['result-revisions', revisionsResultId],
    queryFn: () => sessionsApi.listRevisions(revisionsResultId!),
    enabled: Boolean(revisionsResultId),
  });

  const publishMutation = useMutation({
    mutationFn: (reason: string) => sessionsApi.publishResults(sessionId!, reason),
    onSuccess: (res) => {
      notify(`Đã công bố kết quả cho ${res.newlyPublished} bài thi.`, 'success');
      setPublishOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['session-results', sessionId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const recalcMutation = useMutation({
    mutationFn: () =>
      sessionsApi.recalculate(sessionId!, {
        sourceQuestionId,
        adjustmentType,
        acceptedSourceOptionIds: adjustmentType === 'MULTI_CORRECT' ? acceptedOptionIds : undefined,
        reason: recalcReason.trim(),
      }),
    onSuccess: (res) => {
      notify(
        res.affectedResults === 0
          ? 'Đã lưu điều chỉnh. Các bài nộp sau sẽ được chấm theo cách này.'
          : `Đã tính lại điểm cho ${res.affectedResults} bài thi và lưu lịch sử điều chỉnh.`,
        'success',
      );
      setRecalcOpen(false);
      setRecalcReason('');
      void queryClient.invalidateQueries({ queryKey: ['session-results', sessionId] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const selectedQuestion = useMemo(
    () => resultsQuery.data?.questions.find((q) => q.sourceQuestionId === sourceQuestionId) ?? null,
    [resultsQuery.data, sourceQuestionId],
  );

  const columns = useMemo<ColumnDef<ResultSummaryItem>[]>(
    () => [
      {
        accessorKey: 'fullName',
        header: 'Thí sinh',
        cell: ({ row }) => (
          <div>
            <div className="font-medium">{row.original.fullName}</div>
            <div className="text-[12px] leading-4 text-muted">
              {row.original.username} {row.original.studentCode ? `· ${row.original.studentCode}` : ''}
            </div>
          </div>
        ),
      },
      {
        accessorKey: 'submissionType',
        header: 'Hình thức nộp',
        cell: ({ row }) => (
          <span>
            {SUBMISSION_TYPE_LABELS[row.original.submissionType ?? ''] ?? 'Tự nộp'}
          </span>
        ),
      },
      {
        accessorKey: 'rawScore',
        header: 'Điểm gốc',
        meta: { align: 'right' },
        cell: ({ row }) => <span className="text-muted">{row.original.rawScore}</span>,
      },
      {
        accessorKey: 'finalScore',
        header: 'Điểm cuối',
        meta: { align: 'right', className: 'whitespace-nowrap' },
        cell: ({ row }) => (
          <span className="font-semibold">
            {row.original.finalScore} / {row.original.maxScore}
          </span>
        ),
      },
      {
        accessorKey: 'passed',
        header: 'Kết quả',
        cell: ({ row }) => (
          <StatusTag
            tone={row.original.passed ? 'success' : 'danger'}
            label={row.original.passed ? 'Đạt' : 'Chưa đạt'}
          />
        ),
      },
      {
        accessorKey: 'published',
        header: 'Công bố',
        cell: ({ row }) => (
          <StatusTag
            tone={row.original.published ? 'success' : 'warning'}
            label={row.original.published ? 'Đã công bố' : 'Chưa công bố'}
          />
        ),
      },
      {
        id: 'revisions',
        header: 'Điều chỉnh',
        cell: ({ row }) => (
          <div className="flex items-center gap-2">
            <span className="text-[12px] text-muted">v{row.original.currentRevisionNo}</span>
            {row.original.currentRevisionNo > 1 ? (
              <Button
                variant="ghost"
                size="row"
                aria-label="Lịch sử điều chỉnh"
                onClick={() => setRevisionsResultId(row.original.resultId)}
              >
                <History className="h-4 w-4" aria-hidden="true" />
              </Button>
            ) : null}
          </div>
        ),
      },
    ],
    [],
  );

  if (resultsQuery.isLoading) {
    return (
      <RoleShell pageTitle="Kết quả ca thi" back="/teacher/sessions">
        <LoadingState message="Đang tải bảng điểm..." />
      </RoleShell>
    );
  }

  if (resultsQuery.error || !resultsQuery.data) {
    return (
      <RoleShell pageTitle="Kết quả ca thi" back="/teacher/sessions">
        <ErrorState
          message={resultsQuery.error ? extractUserError(resultsQuery.error).message : 'Không tải được bảng điểm.'}
          onRetry={() => void resultsQuery.refetch()}
        />
      </RoleShell>
    );
  }

  const data = resultsQuery.data;

  return (
    <RoleShell
      pageTitle={`Kết quả — ${data.sessionCode}`}
      titleMeta={data.sessionTitle}
      back="/teacher/sessions"
      pageActions={
        <>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setSourceQuestionId(data.questions[0]?.sourceQuestionId ?? '');
              setAdjustmentType('AWARD_ALL');
              setAcceptedOptionIds([]);
              setRecalcReason('');
              setRecalcOpen(true);
            }}
          >
            <Wrench className="h-4 w-4" aria-hidden="true" />
            <span>Điều chỉnh câu lỗi</span>
          </Button>
          <Button variant="primary" size="sm" onClick={() => setPublishOpen(true)}>
            <CheckCircle2 className="h-4 w-4" aria-hidden="true" />
            <span>Công bố điểm</span>
          </Button>
        </>
      }
    >
      <SummaryStrip
        className="mb-4"
        items={[
          { label: 'Tổng bài đã chấm', value: data.totalResults },
          { label: 'Đã công bố', value: `${data.publishedCount}/${data.totalResults}` },
          { label: 'Điểm trung bình', value: data.averageScore },
        ]}
      />

      {/* Results Table */}
      <DataTable
        columns={columns}
        data={data.results}
        emptyMessage="Chưa có bài thi nào được nộp trong ca này."
      />

      {/* Publish Results Dialog */}
      <ConfirmActionDialog
        open={publishOpen}
        onClose={() => setPublishOpen(false)}
        title="Công bố kết quả cho thí sinh"
        consequence="Toàn bộ thí sinh đã nộp bài trong ca thi này sẽ thấy điểm số và chi tiết bài làm của mình."
        confirmLabel="Xác nhận công bố"
        tone="warning"
        loading={publishMutation.isPending}
        onConfirm={(reason) => publishMutation.mutate(reason)}
      />

      {/* Recalculate Faulty Question Dialog */}
      <Dialog
        open={recalcOpen}
        onClose={() => setRecalcOpen(false)}
        title="Điều chỉnh điểm do câu hỏi lỗi"
        maxWidthClass="max-w-xl"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setRecalcOpen(false)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              loading={recalcMutation.isPending}
              disabled={!sourceQuestionId || recalcReason.trim().length < 5}
              onClick={() => recalcMutation.mutate()}
            >
              Tính lại điểm toàn ca
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          <FormField label="Chọn câu hỏi cần điều chỉnh" htmlFor="rec-q" required>
            <Select id="rec-q" value={sourceQuestionId} onChange={(e) => setSourceQuestionId(e.target.value)}>
              {data.questions.map((q) => (
                <option key={q.sourceQuestionId} value={q.sourceQuestionId}>
                  Câu {q.displayOrder}: {q.contentSnapshot.slice(0, 70)}
                </option>
              ))}
            </Select>
          </FormField>

          <FormField label="Phương án xử lý" htmlFor="rec-type" required>
            <Select
              id="rec-type"
              value={adjustmentType}
              onChange={(e) => setAdjustmentType(e.target.value as 'AWARD_ALL' | 'EXCLUDE_QUESTION' | 'MULTI_CORRECT')}
            >
              <option value="AWARD_ALL">Cộng đủ điểm câu này cho toàn bộ thí sinh</option>
              <option value="EXCLUDE_QUESTION">Loại câu hỏi khỏi thang điểm (giảm tổng điểm tối đa)</option>
              <option value="MULTI_CORRECT">Chấp nhận nhiều phương án là đáp án đúng</option>
            </Select>
          </FormField>

          {adjustmentType === 'MULTI_CORRECT' && selectedQuestion ? (
            <div className="border border-line bg-subtle p-3 space-y-2">
              <div className="text-[12px] font-medium text-ink">Chọn các phương án được chấp nhận:</div>
              {selectedQuestion.options.map((opt) => {
                const checked = acceptedOptionIds.includes(opt.sourceOptionId);
                return (
                  <label key={opt.sourceOptionId} className="flex items-center gap-2 text-[13px] cursor-pointer">
                    <Checkbox
                      checked={checked}
                      onChange={() =>
                        setAcceptedOptionIds((prev) =>
                          checked ? prev.filter((id) => id !== opt.sourceOptionId) : [...prev, opt.sourceOptionId],
                        )
                      }
                    />
                    <span>{opt.labelSnapshot}</span>
                  </label>
                );
              })}
            </div>
          ) : null}

          <FormField label="Lý do điều chỉnh (lưu nhật ký kiểm toán)" htmlFor="rec-reason" required>
            <Input
              id="rec-reason"
              value={recalcReason}
              onChange={(e) => setRecalcReason(e.target.value)}
              placeholder="Tối thiểu 5 ký tự..."
            />
          </FormField>
        </div>
      </Dialog>

      {/* Revisions History Drawer */}
      <Drawer
        open={Boolean(revisionsResultId)}
        onClose={() => setRevisionsResultId(null)}
        title="Lịch sử điều chỉnh điểm"
      >
        {revisionsQuery.data ? (
          <div className="space-y-2">
            {revisionsQuery.data.map((rev) => (
              <div key={rev.id} className="border border-line bg-page p-3 text-[13px] space-y-1">
                <div className="flex justify-between">
                  <span className="font-medium">Phiên bản v{rev.revisionNo}</span>
                  <span className="tabular-nums text-muted">{formatDateTime(rev.createdAt)}</span>
                </div>
                <div className="tabular-nums">
                  Điểm: <span className="text-muted">{rev.previousScore}</span> → <strong className="text-ink">{rev.newScore}</strong>
                </div>
                <div className="text-[12px] text-muted">Lý do: {rev.reason}</div>
              </div>
            ))}
          </div>
        ) : revisionsQuery.isError ? (
          <ErrorState
            bare
            message={extractUserError(revisionsQuery.error).message}
            onRetry={() => void revisionsQuery.refetch()}
          />
        ) : (
          <LoadingState bare message="Đang tải lịch sử..." />
        )}
      </Drawer>
    </RoleShell>
  );
}

