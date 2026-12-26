import { useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import { Button, ErrorState, InlineAlert, LoadingState, StatusTag } from '@/components/ui';
import { attemptsApi } from '@/features/attempts/attempts.api';
import { extractUserError } from '@/lib/error-messages';

export function AttemptReceiptPage() {
  const { attemptId } = useParams<{ attemptId: string }>();
  const navigate = useNavigate();

  const receiptQuery = useQuery({
    queryKey: ['attempt-receipt', attemptId],
    queryFn: () => attemptsApi.getReceipt(attemptId!),
    enabled: Boolean(attemptId),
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
          <div className="flex items-center justify-between border-b border-line bg-subtle px-4 py-2.5">
            <span className="text-[14px] font-semibold text-ink">{r.sessionTitle}</span>
            <StatusTag tone="success" label={r.submissionType === 'AUTO_TIMEOUT' ? 'Tự động nộp khi hết giờ' : 'Đã nộp bài'} />
          </div>
          <dl className="divide-y divide-line text-[13px]">
            <div className="flex justify-between px-4 py-2.5">
              <dt className="text-muted">Mã biên nhận lượt thi</dt>
              <dd className="font-mono text-ink">{r.attemptId}</dd>
            </div>
            <div className="flex justify-between px-4 py-2.5">
              <dt className="text-muted">Thời điểm nộp</dt>
              <dd className="tabular-nums text-ink">{r.submittedAt ? new Date(r.submittedAt).toLocaleString('vi-VN') : '—'}</dd>
            </div>
            <div className="flex justify-between px-4 py-2.5">
              <dt className="text-muted">Số câu đã trả lời</dt>
              <dd className="tabular-nums text-ink">
                {r.answeredCount} / {r.totalQuestions}
              </dd>
            </div>
            {r.scorePublished && r.finalScore !== null ? (
              <div className="flex justify-between px-4 py-2.5">
                <dt className="text-muted">Điểm số</dt>
                <dd className="flex items-center gap-3 tabular-nums">
                  <strong className="text-[15px] text-ink">
                    {r.finalScore} / {r.maxScore}
                  </strong>
                  <StatusTag tone={r.passed ? 'success' : 'danger'} label={r.passed ? 'Đạt' : 'Chưa đạt'} />
                </dd>
              </div>
            ) : null}
          </dl>
        </div>

        {!r.scorePublished ? (
          <InlineAlert
            tone="info"
            message="Bài làm của bạn đã được lưu an toàn trên máy chủ. Điểm số sẽ hiển thị sau khi giảng viên công bố."
          />
        ) : r.details.length > 0 ? (
          <div className="border border-line bg-page overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-subtle text-[12px] text-muted">
                <tr>
                  <th className="px-3 py-2 font-medium w-16">Câu</th>
                  <th className="px-3 py-2 font-medium">Nội dung</th>
                  <th className="px-3 py-2 font-medium w-28">Kết quả</th>
                  <th className="px-3 py-2 font-medium w-24">Điểm</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {r.details.map((d) => (
                  <tr key={d.examVersionQuestionId}>
                    <td className="px-3 py-2 tabular-nums font-medium">{d.displayOrder}</td>
                    <td className="px-3 py-2">
                      <div className="text-ink">{d.content}</div>
                      {d.gradingNote ? <div className="text-[11px] text-muted">{d.gradingNote}</div> : null}
                    </td>
                    <td className="px-3 py-2">
                      <StatusTag tone={d.correct ? 'success' : 'danger'} label={d.correct ? 'Đúng' : 'Sai'} />
                    </td>
                    <td className="px-3 py-2 tabular-nums">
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

