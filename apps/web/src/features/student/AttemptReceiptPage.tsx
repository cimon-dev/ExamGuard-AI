import { useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, ErrorState, InlineAlert, LoadingState, StatusTag } from '@/components/ui';
import { attemptsApi } from '@/features/attempts/attempts.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';

const rowClass = 'grid grid-cols-1 gap-x-3 px-4 py-2.5 sm:grid-cols-[180px_minmax(0,1fr)] sm:items-center';

const RUNNING = ['IN_PROGRESS', 'INTERRUPTED', 'RECONNECTING'];
const ENDED_WITHOUT_RESULT = ['VOIDED', 'RESET', 'EXPIRED'];

export function AttemptReceiptPage() {
  const { attemptId } = useParams<{ attemptId: string }>();
  const navigate = useNavigate();

  const receiptQuery = useQuery({
    queryKey: ['attempt-receipt', attemptId],
    queryFn: () => attemptsApi.getReceipt(attemptId!),
    enabled: Boolean(attemptId),
    // Hết giờ thì máy chủ thu bài sau vài giây.
    refetchInterval: (query) => (query.state.data && RUNNING.includes(query.state.data.status) ? 3_000 : false),
  });

  if (receiptQuery.isLoading) {
    return (
      <RoleShell pageTitle="Biên nhận nộp bài">
        <LoadingState message="Đang tải biên nhận nộp bài..." />
      </RoleShell>
    );
  }

  if (receiptQuery.error || !receiptQuery.data) {
    return (
      <RoleShell pageTitle="Biên nhận nộp bài">
        <ErrorState
          message={receiptQuery.error ? extractUserError(receiptQuery.error).message : 'Không tải được biên nhận.'}
          onRetry={() => void receiptQuery.refetch()}
        />
      </RoleShell>
    );
  }

  const r = receiptQuery.data;
  const submitted = r.status === 'SUBMITTED' || r.status === 'AUTO_SUBMITTED';
  const ended = ENDED_WITHOUT_RESULT.includes(r.status);
  const statusLabel = submitted
    ? r.submissionType === 'AUTO_TIMEOUT'
      ? 'Tự động nộp khi hết giờ'
      : 'Đã nộp bài'
    : ended
      ? 'Lượt thi không còn hiệu lực'
      : 'Chưa nộp bài';

  return (
    <RoleShell
      pageTitle="Biên nhận nộp bài"
      pageActions={
        <Button variant="secondary" size="sm" onClick={() => navigate('/student/sessions')}>
          <ArrowLeft className="h-4 w-4" aria-hidden="true" />
          <span>Về danh sách ca thi</span>
        </Button>
      }
    >
      <div className="max-w-3xl space-y-4">
        <div className="border border-line bg-page">
          <div className="flex items-center justify-between gap-3 border-b border-line bg-subtle px-4 py-2.5">
            <span className="min-w-0 font-semibold text-ink">{r.sessionTitle}</span>
            <StatusTag tone={submitted ? 'success' : ended ? 'neutral' : 'warning'} label={statusLabel} />
          </div>
          <dl className="divide-y divide-line text-[13px]">
            {r.scorePublished && r.finalScore !== null ? (
              <div className={rowClass}>
                <dt className="text-muted">Điểm số</dt>
                <dd className="flex items-center gap-3 tabular-nums">
                  <strong className="text-[20px] leading-7 font-semibold text-ink">
                    {r.finalScore} / {r.maxScore}
                  </strong>
                  <StatusTag tone={r.passed ? 'success' : 'danger'} label={r.passed ? 'Đạt' : 'Chưa đạt'} />
                </dd>
              </div>
            ) : null}
            <div className={rowClass}>
              <dt className="text-muted">Mã biên nhận lượt thi</dt>
              <dd className="tabular-nums break-all text-ink">{r.attemptId}</dd>
            </div>
            <div className={rowClass}>
              <dt className="text-muted">Thời điểm nộp</dt>
              <dd className="tabular-nums text-ink">{formatDateTime(r.submittedAt, true)}</dd>
            </div>
            <div className={rowClass}>
              <dt className="text-muted">Số câu đã trả lời</dt>
              <dd className="tabular-nums text-ink">
                {r.answeredCount} / {r.totalQuestions}
              </dd>
            </div>
          </dl>
        </div>

        {ended ? null : !submitted ? (
          // Bài được mở lại thì thí sinh làm tiếp; nếu đã hết giờ, trang làm bài đưa về lại đây.
          <Button variant="primary" onClick={() => navigate(`/student/attempts/${r.attemptId}`)}>
            Tiếp tục làm bài
          </Button>
        ) : !r.scorePublished ? (
          <InlineAlert
            tone="info"
            message="Bài làm của bạn đã được lưu an toàn trên máy chủ. Điểm số sẽ hiển thị sau khi giảng viên công bố."
          />
        ) : r.details.length > 0 ? (
          <div className="border border-line bg-page relative overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-subtle text-[12px] text-muted">
                <tr>
                  <th className="px-3 py-2 font-medium w-16">Câu</th>
                  <th className="px-3 py-2 font-medium">Nội dung</th>
                  <th className="px-3 py-2 font-medium w-28">Kết quả</th>
                  <th className="px-3 py-2 text-right font-medium w-24">Điểm</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {r.details.map((d) => (
                  <tr key={d.examVersionQuestionId}>
                    <td className="px-3 py-2 tabular-nums font-medium">{d.displayOrder}</td>
                    <td className="px-3 py-2">
                      <div className="text-ink">{d.content}</div>
                      {d.gradingNote ? <div className="text-[12px] leading-4 text-muted">{d.gradingNote}</div> : null}
                    </td>
                    <td className="px-3 py-2">
                      <StatusTag tone={d.correct ? 'success' : 'danger'} label={d.correct ? 'Đúng' : 'Sai'} />
                    </td>
                    <td className="px-3 py-2 text-right whitespace-nowrap tabular-nums">
                      {d.earnedPoints} / {d.maxPoints}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : null}
      </div>
    </RoleShell>
  );
}

