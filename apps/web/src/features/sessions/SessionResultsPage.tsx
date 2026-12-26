import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { ArrowLeft, CheckCircle2, History, Wrench } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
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
  useToast,
} from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { sessionsApi, type ResultSummaryItem } from './sessions.api';

export function SessionResultsPage() {
  const { sessionId } = useParams<{ sessionId: string }>();
  const navigate = useNavigate();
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
      notify(`Đã tính lại điểm cho ${res.affectedResults} bài thi và lưu lịch sử điều chỉnh.`, 'success');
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
            <div className="text-[13px] font-medium text-ink">{row.original.fullName}</div>
            <div className="text-[11px] text-muted">
              {row.original.username} {row.original.studentCode ? `· ${row.original.studentCode}` : ''}
            </div>
          </div>
        ),
      },
      {
        accessorKey: 'submissionType',
        header: 'Hình thức nộp',
        cell: ({ row }) => (
          <span className="text-[13px]">
            {row.original.submissionType === 'AUTO_TIMEOUT' ? 'Tự động hết giờ' : 'Nộp thủ công'}
          </span>
        ),
      },
      {
        accessorKey: 'rawScore',
        header: 'Điểm gốc',
        cell: ({ row }) => <span className="tabular-nums text-[13px] text-muted">{row.original.rawScore}</span>,
      },
      {
        accessorKey: 'finalScore',
        header: 'Điểm cuối',
        cell: ({ row }) => (
          <span className="tabular-nums text-[13px] font-semibold text-ink">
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
            <span className="tabular-nums text-[12px] text-muted">v{row.original.currentRevisionNo}</span>
            {row.original.currentRevisionNo > 1 ? (
              <Button variant="ghost" size="sm" onClick={() => setRevisionsResultId(row.original.resultId)}>
                <History className="h-3.5 w-3.5" aria-hidden="true" />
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
      <RoleShell pageTitle="Kết quả ca thi">
        <LoadingState message="Đang tải bảng điểm..." />
      </RoleShell>
    );
  }

  if (resultsQuery.error || !resultsQuery.data) {
    return (
      <RoleShell pageTitle="Kết quả ca thi">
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
      pageActions={
        <div className="flex items-center gap-2">
          <Button variant="ghost" size="sm" onClick={() => navigate('/teacher/sessions')}>
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Danh sách ca</span>
          </Button>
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
        </div>
      }
    >
      {/* Compact 1-line summary bar */}
      <div className="mb-4 flex flex-wrap items-center gap-6 border border-line bg-page px-4 py-2.5 text-[13px]">
        <span className="font-medium text-ink">{data.sessionTitle}</span>
        <span className="tabular-nums text-muted">
          Tổng bài đã chấm: <strong className="text-ink">{data.totalResults}</strong>
        </span>
        <span className="tabular-nums text-muted">
          Đã công bố: <strong className="text-ink">{data.publishedCount}/{data.totalResults}</strong>
        </span>
        <span className="tabular-nums text-muted">
          Điểm trung bình: <strong className="text-ink">{data.averageScore}</strong>
        </span>
      </div>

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
        {revisionsQuery.isLoading ? (
          <div className="py-6 text-center text-[13px] text-muted">Đang tải lịch sử...</div>
        ) : (
          <div className="space-y-2">
            {(revisionsQuery.data ?? []).map((rev) => (
              <div key={rev.id} className="border border-line bg-page p-3 text-[13px] space-y-1">
                <div className="flex justify-between">
                  <span className="font-medium">Phiên bản v{rev.revisionNo}</span>
                  <span className="tabular-nums text-muted">{new Date(rev.createdAt).toLocaleString('vi-VN')}</span>
                </div>
                <div className="tabular-nums">
                  Điểm: <span className="text-muted">{rev.previousScore}</span> → <strong className="text-ink">{rev.newScore}</strong>
                </div>
                <div className="text-[12px] text-muted">Lý do: {rev.reason}</div>
              </div>
            ))}
          </div>
        )}
      </Drawer>
    </RoleShell>
  );
}

