import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Eye, GitBranch, Lock, Pencil } from 'lucide-react';
import { useParams } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  Dialog,
  Drawer,
  ErrorState,
  FormField,
  InlineAlert,
  Input,
  LoadingState,
  Select,
  StatusTag,
  SummaryStrip,
  Switch,
  Tabs,
  useToast,
} from '@/components/ui';
import { AnswerOptions } from '@/features/questions/AnswerOptions';
import { questionsApi, type QuestionAttachmentView } from '@/features/questions/questions.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { labelOf } from '@/lib/labels';
import { examsApi } from './exams.api';

const VER_STATUS_META: Record<'DRAFT' | 'PUBLISHED' | 'SUPERSEDED', { label: string; tone: 'warning' | 'success' | 'neutral' }> = {
  DRAFT: { label: 'Nháp', tone: 'warning' },
  PUBLISHED: { label: 'Đã phát hành', tone: 'success' },
  SUPERSEDED: { label: 'Phiên bản cũ', tone: 'neutral' },
};

const RELEASE_MODE_LABELS: Record<string, string> = {
  IMMEDIATE: 'Ngay sau khi nộp bài',
  AFTER_SESSION_CLOSE: 'Sau khi đóng ca thi',
  MANUAL_PUBLISH: 'Giảng viên công bố thủ công',
};

const DIFF_TYPE_META: Record<string, { label: string; tone: 'success' | 'danger' | 'warning' | 'neutral' }> = {
  ADDED: { label: 'Thêm mới', tone: 'success' },
  REMOVED: { label: 'Đã xóa', tone: 'danger' },
  MODIFIED: { label: 'Đã sửa', tone: 'warning' },
  UNCHANGED: { label: 'Không đổi', tone: 'neutral' },
};

const META_FIELD_LABELS: Record<string, string> = {
  titleSnapshot: 'Tiêu đề đề thi',
  durationMinutes: 'Thời lượng (phút)',
  totalPoints: 'Tổng điểm',
  passingScore: 'Điểm đạt',
  variantCount: 'Số mã đề',
  shuffleQuestions: 'Trộn câu hỏi',
  shuffleOptions: 'Trộn đáp án',
  policyId: 'Chính sách thi',
};

/** Backend trả giá trị cấu hình dạng thô (true/false, UUID); đổi sang chữ người dùng đọc được. */
function metaValueText(field: string, value: string, policyNames: ReadonlyMap<string, string>): string {
  if (field === 'policyId') return value === 'null' ? '—' : (policyNames.get(value) ?? 'Chính sách khác');
  if (field === 'shuffleQuestions' || field === 'shuffleOptions') return value === 'true' ? 'Có' : 'Không';
  return value;
}

function AuthAttachmentThumb({ attachment }: { attachment: QuestionAttachmentView }) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [loadRound, setLoadRound] = useState(0);

  useEffect(() => {
    let active = true;
    let objUrl: string | null = null;
    questionsApi.fetchAttachmentBlobUrl(attachment.id).then(
      (u) => {
        if (active) {
          objUrl = u;
          setUrl(u);
        } else {
          URL.revokeObjectURL(u);
        }
      },
      () => {
        if (active) setFailed(true);
      },
    );
    return () => {
      active = false;
      if (objUrl) URL.revokeObjectURL(objUrl);
    };
  }, [attachment.id, loadRound]);

  const reload = () => {
    setFailed(false);
    setUrl(null);
    setLoadRound((n) => n + 1);
  };

  if (failed) {
    return (
      <InlineAlert
        tone="warning"
        message="Không tải được hình ảnh của câu hỏi."
        className="w-full max-w-md"
        action={
          <Button size="row" onClick={reload}>
            Tải lại
          </Button>
        }
      />
    );
  }
  if (!url) {
    return (
      <div className="w-full max-w-xs">
        <LoadingState message="Đang tải hình ảnh..." />
      </div>
    );
  }
  return (
    <img
      src={url}
      alt={attachment.fileName}
      onError={() => setFailed(true)}
      className="max-h-36 max-w-xs border border-line object-contain"
    />
  );
}

export function ExamDetailPage() {
  const { id } = useParams<{ id: string }>();
  const { notify } = useToast();
  const queryClient = useQueryClient();

  const [tab, setTab] = useState<'questions' | 'policy' | 'versions'>('questions');
  const [selectedVersionNo, setSelectedVersionNo] = useState<number | undefined>(undefined);
  const [selectedVariant, setSelectedVariant] = useState('M01');

  // Dialogs & Drawers
  const [publishOpen, setPublishOpen] = useState(false);
  const [newVersionOpen, setNewVersionOpen] = useState(false);
  const [refreshFromBank, setRefreshFromBank] = useState(true);
  const [newVersionReason, setNewVersionReason] = useState('');
  const [studentPreviewOpen, setStudentPreviewOpen] = useState(false);
  const [editDraftOpen, setEditDraftOpen] = useState(false);

  // Edit draft form
  const [editTitle, setEditTitle] = useState('');
  const [editDuration, setEditDuration] = useState('45');
  const [editPassing, setEditPassing] = useState('5');
  const [editVariants, setEditVariants] = useState('1');
  const [editPolicyId, setEditPolicyId] = useState('');
  const [editShuffleQ, setEditShuffleQ] = useState(true);
  const [editShuffleO, setEditShuffleO] = useState(true);

  // Compare versions state
  const [compareFrom, setCompareFrom] = useState<number>(1);
  const [compareTo, setCompareTo] = useState<number>(2);

  const detailQuery = useQuery({
    queryKey: ['exam-detail', id, selectedVersionNo, selectedVariant],
    queryFn: () => examsApi.getDetail(id!, selectedVersionNo, selectedVariant),
    enabled: Boolean(id),
  });

  const policiesQuery = useQuery({
    queryKey: ['exam-policies'],
    queryFn: () => examsApi.listPolicies(),
    enabled: editDraftOpen || tab === 'versions',
  });

  const studentPreviewQuery = useQuery({
    queryKey: ['exam-student-preview', id, detailQuery.data?.activeVersion.versionNo, selectedVariant],
    queryFn: () => examsApi.studentPreview(id!, detailQuery.data?.activeVersion.versionNo, selectedVariant),
    enabled: studentPreviewOpen && Boolean(id) && Boolean(detailQuery.data),
  });

  const hasMultipleVersions = (detailQuery.data?.versions.length ?? 0) >= 2;
  const compareQuery = useQuery({
    queryKey: ['exam-compare', id, compareFrom, compareTo],
    queryFn: () => examsApi.compareVersions(id!, compareFrom, compareTo),
    enabled: tab === 'versions' && hasMultipleVersions && compareFrom !== compareTo,
  });

  const versions = detailQuery.data?.versions;
  useEffect(() => {
    if (versions && versions.length >= 2) {
      const latest = versions[0]!.versionNo;
      const prev = versions[1]!.versionNo;
      setCompareFrom(prev);
      setCompareTo(latest);
    }
  }, [versions]);

  const publishMutation = useMutation({
    mutationFn: (reason: string) => examsApi.publish(id!, reason),
    onSuccess: (updated) => {
      notify(`Đã phát hành phiên bản v${updated.activeVersion.versionNo}.`, 'success');
      setPublishOpen(false);
      setSelectedVersionNo(updated.activeVersion.versionNo);
      void queryClient.invalidateQueries({ queryKey: ['exam-detail', id] });
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const newVersionMutation = useMutation({
    mutationFn: () =>
      examsApi.createNewVersion(id!, {
        refreshFromQuestionBank: refreshFromBank,
        reason: newVersionReason.trim() || undefined,
      }),
    onSuccess: (updated) => {
      notify(`Đã tạo phiên bản nháp v${updated.activeVersion.versionNo}.`, 'success');
      setNewVersionOpen(false);
      setNewVersionReason('');
      setSelectedVersionNo(updated.activeVersion.versionNo);
      setSelectedVariant('M01');
      void queryClient.invalidateQueries({ queryKey: ['exam-detail', id] });
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const updateDraftMutation = useMutation({
    mutationFn: () =>
      examsApi.update(id!, {
        title: editTitle.trim(),
        durationMinutes: Math.max(5, Number(editDuration) || 45),
        passingScore: Number(editPassing) || 0,
        variantCount: Math.min(20, Math.max(1, Number(editVariants) || 1)),
        policyId: editPolicyId || null,
        shuffleQuestions: editShuffleQ,
        shuffleOptions: editShuffleO,
      }),
    onSuccess: () => {
      notify('Đã cập nhật cấu hình đề nháp.', 'success');
      setEditDraftOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['exam-detail', id] });
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const openEditDraft = () => {
    if (!detailQuery.data) return;
    const d = detailQuery.data;
    setEditTitle(d.title);
    setEditDuration(String(d.activeVersion.durationMinutes));
    setEditPassing(String(d.activeVersion.passingScore));
    setEditVariants(String(d.activeVersion.variantCount));
    setEditPolicyId(d.activeVersion.policyId ?? '');
    setEditShuffleQ(d.activeVersion.shuffleQuestions);
    setEditShuffleO(d.activeVersion.shuffleOptions);
    setEditDraftOpen(true);
  };

  if (detailQuery.isLoading) {
    return (
      <RoleShell pageTitle="Chi tiết đề thi" back="/teacher/exams">
        <LoadingState message="Đang tải thông tin đề thi..." />
      </RoleShell>
    );
  }

  if (detailQuery.error || !detailQuery.data) {
    return (
      <RoleShell pageTitle="Chi tiết đề thi" back="/teacher/exams">
        <ErrorState
          message={detailQuery.error ? extractUserError(detailQuery.error).message : 'Không tìm thấy đề thi.'}
          onRetry={() => void detailQuery.refetch()}
        />
      </RoleShell>
    );
  }

  const exam = detailQuery.data;
  const activeVer = exam.activeVersion;
  const verMeta = VER_STATUS_META[activeVer.status];
  const latestVer = exam.versions[0];
  const canCreateNewVersion = latestVer && latestVer.status !== 'DRAFT';
  const isDraftActive = activeVer.status === 'DRAFT' && activeVer.versionNo === exam.currentVersionNo;
  const policyNames = new Map((policiesQuery.data ?? []).map((p) => [p.id, p.name]));
  if (exam.policy) policyNames.set(exam.policy.id, exam.policy.name);

  return (
    <RoleShell
      pageTitle={`${exam.code} — ${exam.title}`}
      back="/teacher/exams"
      pageActions={
        <>
          <Button variant="secondary" size="sm" onClick={() => setStudentPreviewOpen(true)}>
            <Eye className="h-4 w-4" aria-hidden="true" />
            <span>Xem trước thí sinh</span>
          </Button>
          {isDraftActive ? (
            <>
              <Button variant="secondary" size="sm" onClick={openEditDraft}>
                <Pencil className="h-4 w-4" aria-hidden="true" />
                <span>Sửa cấu hình</span>
              </Button>
              <Button variant="primary" size="sm" onClick={() => setPublishOpen(true)}>
                <Lock className="h-4 w-4" aria-hidden="true" />
                <span>Phát hành v{activeVer.versionNo}</span>
              </Button>
            </>
          ) : null}
          {canCreateNewVersion ? (
            <Button variant="primary" size="sm" onClick={() => setNewVersionOpen(true)}>
              <GitBranch className="h-4 w-4" aria-hidden="true" />
              <span>Tạo phiên bản mới</span>
            </Button>
          ) : null}
        </>
      }
    >
      <SummaryStrip
        className="mb-2"
        items={[
          { label: 'Trạng thái', value: <StatusTag tone={verMeta.tone} label={verMeta.label} className="font-normal" /> },
          { label: 'Câu hỏi', value: exam.questions.length },
          { label: 'Tổng điểm', value: activeVer.totalPoints },
          { label: 'Thời lượng', value: `${activeVer.durationMinutes} phút` },
          { label: 'Điểm đạt', value: activeVer.passingScore },
          ...(activeVer.publishedAt ? [{ label: 'Phát hành', value: formatDateTime(activeVer.publishedAt) }] : []),
        ]}
        end={
          <>
            <Select
              value={String(activeVer.versionNo)}
              onChange={(e) => {
                setSelectedVersionNo(Number(e.target.value));
                setSelectedVariant('M01');
              }}
              aria-label="Chọn phiên bản đề"
              className="w-60"
            >
              {exam.versions.map((v) => (
                <option key={v.id} value={v.versionNo}>
                  Phiên bản v{v.versionNo} ({VER_STATUS_META[v.status].label})
                </option>
              ))}
            </Select>
            <Select
              value={selectedVariant}
              onChange={(e) => setSelectedVariant(e.target.value)}
              aria-label="Chọn mã đề"
              className="w-28"
            >
              {exam.variants.map((code) => (
                <option key={code} value={code}>
                  Mã {code}
                </option>
              ))}
            </Select>
          </>
        }
      />

      {/* Main Content Tabs */}
      <Tabs
        activeId={tab}
        onChange={(v) => setTab(v as 'questions' | 'policy' | 'versions')}
        items={[
          { id: 'questions', label: 'Câu hỏi', count: exam.questions.length },
          { id: 'policy', label: 'Chính sách thi' },
          { id: 'versions', label: 'Phiên bản & So sánh', count: exam.versions.length },
        ]}
      />

      <div className="mt-4">
        {tab === 'questions' ? (
          <div className="divide-y divide-line border border-line bg-page">
            {exam.questions.length === 0 ? (
              <div className="p-6 text-center text-[13px] text-muted">Đề thi chưa có câu hỏi nào.</div>
            ) : (
              exam.questions.map((q) => (
                <div key={q.id} className="grid grid-cols-[64px_minmax(0,1fr)_auto] gap-x-3 p-4">
                  <span className="text-[13px] text-muted tabular-nums">Câu {q.displayOrder}</span>
                  <div className="max-w-[80ch] space-y-2">
                    <p className="text-[14px] font-medium text-ink">{q.contentSnapshot}</p>
                    {q.attachments.length > 0 ? (
                      <div className="flex flex-wrap gap-2 py-1">
                        {q.attachments.map((att) => (
                          <AuthAttachmentThumb key={att.id} attachment={att} />
                        ))}
                      </div>
                    ) : null}
                    <AnswerOptions
                      options={q.options.map((opt) => ({ id: opt.id, text: opt.labelSnapshot, correct: opt.correct }))}
                    />
                    {q.explanationSnapshot ? (
                      <p className="text-[12px] leading-4 text-muted">Giải thích: {q.explanationSnapshot}</p>
                    ) : null}
                  </div>
                  <span className="whitespace-nowrap text-[12px] text-muted tabular-nums">{q.points} điểm</span>
                </div>
              ))
            )}
          </div>
        ) : null}

        {tab === 'policy' ? (
          exam.policy ? (
            <div className="border border-line bg-page">
              <div className="border-b border-line bg-subtle px-4 py-2.5 text-[13px] font-medium text-ink">
                {exam.policy.name}
              </div>
              <dl className="grid grid-cols-1 divide-y divide-line text-[13px] sm:grid-cols-2 sm:divide-y-0">
                {[
                  ['Xác thực khuôn mặt trước thi', exam.policy.requireFaceVerification ? 'Bắt buộc' : 'Tắt'],
                  ['Kiểm tra người thật', exam.policy.requireLiveness ? 'Bắt buộc' : 'Tắt'],
                  ['Giám sát AI định kỳ', exam.policy.enableContinuousAi ? `Bật (${exam.policy.aiCheckIntervalSeconds}s/lần)` : 'Tắt'],
                  ['Giám sát trình duyệt', exam.policy.enableBrowserMonitoring ? 'Bật' : 'Tắt'],
                  ['Bắt buộc toàn màn hình', exam.policy.requireFullscreen ? 'Có' : 'Không'],
                  ['Cho phép quay lại câu trước', exam.policy.allowBackNavigation ? 'Có' : 'Không'],
                  ['Khôi phục khi mất mạng', exam.policy.allowReconnectResume ? `Cho phép (tối đa ${exam.policy.maxReconnectGraceSeconds}s)` : 'Không'],
                  ['Tự nộp khi hết giờ', exam.policy.autoSubmitOnTimeout ? 'Có' : 'Không'],
                  ['Chế độ công bố điểm', labelOf(RELEASE_MODE_LABELS, exam.policy.resultReleaseMode)],
                  ['Chụp ảnh bằng chứng khi cảnh báo', exam.policy.captureEvidenceOnAlert ? 'Bật' : 'Tắt'],
                ].map(([label, val]) => (
                  <div key={label} className="flex items-center justify-between border-b border-line px-4 py-2.5 sm:odd:border-r">
                    <dt className="text-muted">{label}</dt>
                    <dd className="font-medium text-ink">{val}</dd>
                  </div>
                ))}
              </dl>
            </div>
          ) : (
            <InlineAlert tone="info" message="Chưa gắn chính sách thi cho phiên bản này." />
          )
        ) : null}

        {tab === 'versions' ? (
          <div className="space-y-4">
            {/* Version List */}
            <div className="border border-line bg-page relative overflow-x-auto">
              <table className="w-full text-left text-[13px]">
                <thead className="border-b border-line bg-subtle text-[12px] text-muted">
                  <tr>
                    <th className="px-4 py-2 font-medium">Phiên bản</th>
                    <th className="px-4 py-2 font-medium">Trạng thái</th>
                    <th className="px-4 py-2 text-right font-medium">Thời lượng</th>
                    <th className="px-4 py-2 text-right font-medium">Tổng điểm</th>
                    <th className="px-4 py-2 text-right font-medium">Số mã đề</th>
                    <th className="px-4 py-2 font-medium">Thời điểm phát hành</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-line">
                  {exam.versions.map((v) => (
                    <tr key={v.id} className="hover:bg-subtle">
                      <td className="px-4 py-2.5 font-medium tabular-nums">v{v.versionNo}</td>
                      <td className="px-4 py-2.5">
                        <StatusTag tone={VER_STATUS_META[v.status].tone} label={VER_STATUS_META[v.status].label} />
                      </td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{v.durationMinutes} phút</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{v.totalPoints}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{v.variantCount}</td>
                      <td className="px-4 py-2.5 text-muted tabular-nums">{formatDateTime(v.publishedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {/* Version Comparison */}
            {hasMultipleVersions ? (
              <div className="border border-line bg-page p-4 space-y-3">
                <div className="flex flex-wrap items-center gap-3 border-b border-line pb-3">
                  <span className="text-[13px] font-medium text-ink">So sánh phiên bản:</span>
                  <Select
                    value={String(compareFrom)}
                    onChange={(e) => setCompareFrom(Number(e.target.value))}
                    className="w-28"
                    aria-label="Phiên bản gốc"
                  >
                    {exam.versions.map((v) => (
                      <option key={v.id} value={v.versionNo}>
                        v{v.versionNo}
                      </option>
                    ))}
                  </Select>
                  <span className="text-[13px] text-muted">với</span>
                  <Select
                    value={String(compareTo)}
                    onChange={(e) => setCompareTo(Number(e.target.value))}
                    className="w-28"
                    aria-label="Phiên bản đích"
                  >
                    {exam.versions.map((v) => (
                      <option key={v.id} value={v.versionNo}>
                        v{v.versionNo}
                      </option>
                    ))}
                  </Select>
                </div>

                {compareFrom === compareTo ? (
                  <div className="text-[13px] text-muted">Chọn hai phiên bản khác nhau để so sánh.</div>
                ) : compareQuery.data && !policiesQuery.isLoading ? (
                  <div className="space-y-4">
                    {compareQuery.data.metadataDiffs.length > 0 ? (
                      <div>
                        <div className="mb-1.5 text-[12px] font-medium text-muted">Thay đổi cấu hình</div>
                        <table className="w-full border border-line text-[13px]">
                          <thead className="bg-subtle text-[12px] text-muted">
                            <tr>
                              <th className="border-b border-line px-3 py-1.5 text-left font-medium">Thuộc tính</th>
                              <th className="border-b border-line px-3 py-1.5 text-left font-medium">v{compareFrom}</th>
                              <th className="border-b border-line px-3 py-1.5 text-left font-medium">v{compareTo}</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-line">
                            {compareQuery.data.metadataDiffs.map((m) => (
                              <tr key={m.field}>
                                <td className="px-3 py-1.5 font-medium">{labelOf(META_FIELD_LABELS, m.field)}</td>
                                <td className="px-3 py-1.5 text-muted">{metaValueText(m.field, m.fromValue, policyNames)}</td>
                                <td className="px-3 py-1.5 text-ink">{metaValueText(m.field, m.toValue, policyNames)}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    ) : null}

                    <div>
                      <div className="mb-1.5 text-[12px] font-medium text-muted">Đối chiếu danh sách câu hỏi</div>
                      <table className="w-full border border-line text-[13px]">
                        <thead className="bg-subtle text-[12px] text-muted">
                          <tr>
                            <th className="border-b border-line px-3 py-1.5 text-left font-medium w-28">Trạng thái</th>
                            <th className="border-b border-line px-3 py-1.5 text-left font-medium">Bản v{compareFrom}</th>
                            <th className="border-b border-line px-3 py-1.5 text-left font-medium">Bản v{compareTo}</th>
                            <th className="border-b border-line px-3 py-1.5 text-left font-medium w-44">Chi tiết</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-line">
                          {compareQuery.data.questionDiffs.map((qd) => {
                            const meta = DIFF_TYPE_META[qd.changeType] ?? DIFF_TYPE_META.UNCHANGED!;
                            return (
                              <tr key={qd.sourceQuestionId}>
                                <td className="px-3 py-2 align-top">
                                  <StatusTag tone={meta.tone} label={meta.label} />
                                </td>
                                <td className="px-3 py-2 align-top text-muted">{qd.fromContent ?? '—'}</td>
                                <td className="px-3 py-2 align-top text-ink">{qd.toContent ?? '—'}</td>
                                <td className="px-3 py-2 align-top text-[12px] text-muted">{qd.summary}</td>
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>
                    </div>
                  </div>
                ) : compareQuery.isError ? (
                  <ErrorState
                    bare
                    message={extractUserError(compareQuery.error).message}
                    onRetry={() => void compareQuery.refetch()}
                  />
                ) : (
                  <div className="text-[13px] text-muted">Đang đối chiếu phiên bản...</div>
                )}
              </div>
            ) : (
              <InlineAlert tone="info" message="Đề thi hiện chỉ có 1 phiên bản. Tạo phiên bản mới để so sánh thay đổi." />
            )}
          </div>
        ) : null}
      </div>

      {/* Publish Confirm Dialog */}
      <ConfirmActionDialog
        open={publishOpen}
        onClose={() => setPublishOpen(false)}
        title={`Phát hành phiên bản v${activeVer.versionNo}`}
        consequence={`Hệ thống sẽ sinh và đóng băng ${activeVer.variantCount} mã đề (M01..M${String(activeVer.variantCount).padStart(2, '0')}). Sau khi phát hành, nội dung và đáp án của phiên bản này không thể chỉnh sửa trực tiếp.`}
        confirmLabel="Xác nhận phát hành"
        tone="warning"
        loading={publishMutation.isPending}
        onConfirm={(reason) => publishMutation.mutate(reason)}
      />

      {/* New Version Dialog */}
      <Dialog
        open={newVersionOpen}
        onClose={() => setNewVersionOpen(false)}
        title={`Tạo phiên bản v${exam.currentVersionNo + 1}`}
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setNewVersionOpen(false)}>
              Hủy
            </Button>
            <Button variant="primary" loading={newVersionMutation.isPending} onClick={() => newVersionMutation.mutate()}>
              Tạo phiên bản nháp
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          <p className="text-[13px] text-muted">
            Phiên bản cũ v{exam.currentVersionNo} vẫn được giữ nguyên bất biến. Phiên bản mới sẽ ở trạng thái Nháp để bạn chỉnh sửa.
          </p>
          <label className="flex items-start gap-2.5 cursor-pointer text-[13px] text-ink">
            <Checkbox className="mt-0.5" checked={refreshFromBank} onChange={(e) => setRefreshFromBank(e.target.checked)} />
            <span>Đồng bộ nội dung & đáp án mới nhất từ ngân hàng câu hỏi cho các câu hiện có</span>
          </label>
          <FormField label="Lý do tạo phiên bản mới" htmlFor="nv-reason">
            <Input
              id="nv-reason"
              value={newVersionReason}
              onChange={(e) => setNewVersionReason(e.target.value)}
              placeholder="VD: Cập nhật lại câu hỏi số 3 theo đề cương mới"
            />
          </FormField>
        </div>
      </Dialog>

      {/* Edit Draft Settings Drawer */}
      <Drawer
        open={editDraftOpen}
        onClose={() => setEditDraftOpen(false)}
        title={`Sửa cấu hình đề nháp v${activeVer.versionNo}`}
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setEditDraftOpen(false)}>
              Hủy
            </Button>
            <Button variant="primary" loading={updateDraftMutation.isPending} onClick={() => updateDraftMutation.mutate()}>
              Lưu thay đổi
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          <FormField label="Tiêu đề đề thi" htmlFor="ed-title" required>
            <Input id="ed-title" value={editTitle} onChange={(e) => setEditTitle(e.target.value)} />
          </FormField>
          <div className="grid grid-cols-3 gap-2">
            <FormField label="Thời lượng (phút)" htmlFor="ed-duration">
              <Input id="ed-duration" type="number" min="5" max="360" value={editDuration} onChange={(e) => setEditDuration(e.target.value)} />
            </FormField>
            <FormField label="Điểm đạt" htmlFor="ed-passing">
              <Input id="ed-passing" type="number" step="0.5" min="0" value={editPassing} onChange={(e) => setEditPassing(e.target.value)} />
            </FormField>
            <FormField label="Số mã đề" htmlFor="ed-variants">
              <Input id="ed-variants" type="number" min="1" max="20" value={editVariants} onChange={(e) => setEditVariants(e.target.value)} />
            </FormField>
          </div>
          <FormField label="Chính sách thi" htmlFor="ed-policy">
            <Select id="ed-policy" value={editPolicyId} onChange={(e) => setEditPolicyId(e.target.value)}>
              {(policiesQuery.data ?? []).map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </Select>
          </FormField>
          <div className="space-y-2 border-t border-line pt-3">
            <Switch checked={editShuffleQ} onChange={setEditShuffleQ} label="Trộn câu hỏi giữa các mã đề" />
            <Switch checked={editShuffleO} onChange={setEditShuffleO} label="Trộn thứ tự đáp án" />
          </div>
        </div>
      </Drawer>

      {/* Student-Safe Preview Dialog */}
      <Dialog
        open={studentPreviewOpen}
        onClose={() => setStudentPreviewOpen(false)}
        title={`Xem trước góc nhìn thí sinh — Mã ${selectedVariant}`}
        maxWidthClass="max-w-3xl"
        footer={
          <div className="flex justify-end">
            <Button variant="secondary" onClick={() => setStudentPreviewOpen(false)}>
              Đóng
            </Button>
          </div>
        }
      >
        {studentPreviewQuery.data ? (
          <div className="max-h-[65vh] overflow-y-auto space-y-4 pr-1">
            <div className="flex items-center justify-between border border-line bg-subtle px-3 py-2 text-[13px]">
              <span className="font-medium text-ink">{studentPreviewQuery.data.title}</span>
              <span className="tabular-nums text-muted">
                {studentPreviewQuery.data.durationMinutes} phút · {studentPreviewQuery.data.totalPoints} điểm
              </span>
            </div>
            <div className="divide-y divide-line border border-line">
              {studentPreviewQuery.data.questions.map((q) => (
                <div key={q.questionItemId} className="p-3.5 space-y-2">
                  <div className="flex justify-between gap-3 text-[14px] text-ink">
                    <span>
                      <strong>Câu {q.displayOrder}.</strong> {q.content}
                    </span>
                    <span className="shrink-0 text-[12px] text-muted tabular-nums">({q.points} đ)</span>
                  </div>
                  {q.attachments.length > 0 ? (
                    <div className="flex flex-wrap gap-2">
                      {q.attachments.map((att) => (
                        <AuthAttachmentThumb key={att.id} attachment={att} />
                      ))}
                    </div>
                  ) : null}
                  <div className="space-y-1.5 pl-2">
                    {q.options.map((o, i) => (
                      <div key={o.optionId} className="flex items-center gap-2 text-[13px] text-ink">
                        <span className="inline-flex h-5 w-5 items-center justify-center border border-line text-[12px] leading-4 text-muted">
                          {String.fromCharCode(65 + i)}
                        </span>
                        <span>{o.label}</span>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          </div>
        ) : studentPreviewQuery.isError ? (
          <ErrorState
            bare
            message={extractUserError(studentPreviewQuery.error).message}
            onRetry={() => void studentPreviewQuery.refetch()}
          />
        ) : (
          <LoadingState bare message="Đang tải bản xem trước..." />
        )}
      </Dialog>
    </RoleShell>
  );
}
