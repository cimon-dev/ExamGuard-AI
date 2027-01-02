import { useMemo, useState } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Plus, Shield, Trash2 } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  Checkbox,
  ConfirmActionDialog,
  DataTable,
  Dialog,
  Drawer,
  EmptyState,
  ErrorState,
  FormField,
  InlineAlert,
  Input,
  LoadingState,
  Select,
  StatusTag,
  Switch,
  useToast,
} from '@/components/ui';
import { orgApi } from '@/features/organization/org.api';
import { questionsApi } from '@/features/questions/questions.api';
import { cn } from '@/lib/cn';
import { extractUserError } from '@/lib/error-messages';
import { DIFFICULTY_LABELS, labelOf } from '@/lib/labels';
import { examsApi, type BlueprintRule, type ExamSummaryItem } from './exams.api';

const STATUS_META: Record<ExamSummaryItem['status'], { label: string; tone: 'success' | 'warning' | 'neutral' }> = {
  DRAFT: { label: 'Nháp', tone: 'warning' },
  PUBLISHED: { label: 'Đã phát hành', tone: 'success' },
  ARCHIVED: { label: 'Đã lưu trữ', tone: 'neutral' },
};

export function ExamsPage() {
  const navigate = useNavigate();
  const { notify } = useToast();
  const queryClient = useQueryClient();

  // Filter & pagination
  const [subjectFilter, setSubjectFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [searchText, setSearchText] = useState('');
  const [page, setPage] = useState(0);
  const pageSize = 15;

  // Create Exam Drawer state
  const [createOpen, setCreateOpen] = useState(false);
  const [mode, setMode] = useState<'BLUEPRINT' | 'MANUAL'>('BLUEPRINT');
  const [subjectId, setSubjectId] = useState('');
  const [code, setCode] = useState('');
  const [title, setTitle] = useState('');
  const [durationMinutes, setDurationMinutes] = useState('45');
  const [passingScore, setPassingScore] = useState('5');
  const [variantCount, setVariantCount] = useState('2');
  const [policyId, setPolicyId] = useState('');
  const [shuffleQuestions, setShuffleQuestions] = useState(true);
  const [shuffleOptions, setShuffleOptions] = useState(true);
  const [blueprintRules, setBlueprintRules] = useState<BlueprintRule[]>([
    { categoryId: '', difficulty: 'EASY', count: 2, pointsEach: 1 },
  ]);
  const [selectedQuestionIds, setSelectedQuestionIds] = useState<string[]>([]);
  const [formError, setFormError] = useState<string | null>(null);

  // Policy dialog state
  const [policyOpen, setPolicyOpen] = useState(false);
  const [polName, setPolName] = useState('');
  const [polFace, setPolFace] = useState(true);
  const [polLiveness, setPolLiveness] = useState(true);
  const [polContinuousAi, setPolContinuousAi] = useState(true);
  const [polInterval, setPolInterval] = useState('45');
  const [polFullscreen, setPolFullscreen] = useState(true);
  const [polReleaseMode, setPolReleaseMode] = useState<'IMMEDIATE' | 'AFTER_SESSION_CLOSE' | 'MANUAL_PUBLISH'>('MANUAL_PUBLISH');

  const [archiveTarget, setArchiveTarget] = useState<ExamSummaryItem | null>(null);

  const subjectsQuery = useQuery({
    queryKey: ['subjects'],
    queryFn: () => orgApi.listSubjects(),
  });

  const policiesQuery = useQuery({
    queryKey: ['exam-policies'],
    queryFn: () => examsApi.listPolicies(),
  });

  const categoriesQuery = useQuery({
    queryKey: ['question-categories', subjectId],
    queryFn: () => questionsApi.listCategories(subjectId || undefined),
    enabled: createOpen && Boolean(subjectId),
  });

  const manualQuestionsQuery = useQuery({
    queryKey: ['questions-for-exam', subjectId],
    queryFn: () => questionsApi.search({ subjectId, status: 'ACTIVE', page: 0, size: 100 }),
    enabled: createOpen && mode === 'MANUAL' && Boolean(subjectId),
  });

  const examsQuery = useQuery({
    queryKey: ['exams', subjectFilter, statusFilter, searchText, page],
    queryFn: () =>
      examsApi.search({
        subjectId: subjectFilter || undefined,
        status: statusFilter || undefined,
        q: searchText.trim() || undefined,
        page,
        size: pageSize,
      }),
    placeholderData: keepPreviousData,
  });

  const subjectNameById = useMemo(() => {
    const m = new Map<string, string>();
    for (const s of subjectsQuery.data ?? []) {
      m.set(s.id, `${s.code} — ${s.name}`);
    }
    return m;
  }, [subjectsQuery.data]);

  const openCreateDrawer = () => {
    setSubjectId(subjectFilter || subjectsQuery.data?.[0]?.id || '');
    setPolicyId(policiesQuery.data?.[0]?.id || '');
    setCode('');
    setTitle('');
    setDurationMinutes('45');
    setPassingScore('5');
    setVariantCount('2');
    setShuffleQuestions(true);
    setShuffleOptions(true);
    setMode('BLUEPRINT');
    setBlueprintRules([{ categoryId: '', difficulty: '', count: 2, pointsEach: 1 }]);
    setSelectedQuestionIds([]);
    setFormError(null);
    setCreateOpen(true);
  };

  const createExamMutation = useMutation({
    mutationFn: async () => {
      if (!subjectId) throw new Error('Vui lòng chọn môn học.');
      if (!code.trim()) throw new Error('Vui lòng nhập mã đề thi.');
      if (!title.trim()) throw new Error('Vui lòng nhập tiêu đề đề thi.');
      const dur = Number(durationMinutes);
      const pass = Number(passingScore);
      const variants = Number(variantCount);
      if (!Number.isFinite(dur) || dur < 5) throw new Error('Thời lượng tối thiểu 5 phút.');
      if (!Number.isFinite(variants) || variants < 1 || variants > 20) throw new Error('Số mã đề từ 1 đến 20.');

      if (mode === 'MANUAL') {
        if (selectedQuestionIds.length === 0) throw new Error('Vui lòng chọn ít nhất 1 câu hỏi.');
        return examsApi.create({
          subjectId,
          code: code.trim(),
          title: title.trim(),
          durationMinutes: dur,
          passingScore: Number.isFinite(pass) ? pass : 5,
          shuffleQuestions,
          shuffleOptions,
          variantCount: variants,
          policyId: policyId || null,
          questionItems: selectedQuestionIds.map((qId) => ({ questionId: qId })),
        });
      }

      const cleanedRules: BlueprintRule[] = blueprintRules
        .filter((r) => r.count > 0)
        .map((r) => ({
          categoryId: r.categoryId || null,
          difficulty: r.difficulty || null,
          count: r.count,
          pointsEach: r.pointsEach && r.pointsEach > 0 ? r.pointsEach : 1,
        }));
      if (cleanedRules.length === 0) throw new Error('Vui lòng khai báo ít nhất 1 dòng trong khung đề.');

      return examsApi.create({
        subjectId,
        code: code.trim(),
        title: title.trim(),
        durationMinutes: dur,
        passingScore: Number.isFinite(pass) ? pass : 5,
        shuffleQuestions,
        shuffleOptions,
        variantCount: variants,
        policyId: policyId || null,
        blueprintRules: cleanedRules,
      });
    },
    onSuccess: (created) => {
      notify('Đã tạo đề thi nháp.', 'success');
      setCreateOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
      navigate(`/teacher/exams/${created.id}`);
    },
    onError: (err) => {
      if (err instanceof Error && !('isAxiosError' in err)) {
        setFormError(err.message);
      } else {
        setFormError(extractUserError(err).message);
      }
    },
  });

  const cloneMutation = useMutation({
    mutationFn: (id: string) => examsApi.clone(id),
    onSuccess: () => {
      notify('Đã nhân bản đề thi.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  // `mutate` giữ nguyên qua các lần vẽ; đưa cả cloneMutation vào deps thì bảng dựng lại mọi ô và mất tiêu điểm.
  const { mutate: cloneExam } = cloneMutation;

  const archiveMutation = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => examsApi.archive(id, reason),
    onSuccess: () => {
      notify('Đã lưu trữ đề thi.', 'success');
      setArchiveTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['exams'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const createPolicyMutation = useMutation({
    mutationFn: () =>
      examsApi.createPolicy({
        name: polName.trim(),
        allowBackNavigation: true,
        allowReviewBeforeSubmit: true,
        requireFaceVerification: polFace,
        requireLiveness: polLiveness,
        enableContinuousAi: polContinuousAi,
        aiCheckIntervalSeconds: Math.max(10, Number(polInterval) || 45),
        enableBrowserMonitoring: true,
        requireFullscreen: polFullscreen,
        allowReconnectResume: true,
        maxReconnectGraceSeconds: 300,
        autoSubmitOnTimeout: true,
        resultReleaseMode: polReleaseMode,
        captureEvidenceOnAlert: true,
      }),
    onSuccess: () => {
      notify('Đã tạo chính sách thi mới.', 'success');
      setPolicyOpen(false);
      setPolName('');
      void queryClient.invalidateQueries({ queryKey: ['exam-policies'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const columns = useMemo<ColumnDef<ExamSummaryItem>[]>(
    () => [
      {
        accessorKey: 'code',
        header: 'Mã đề',
        cell: ({ row }) => (
          <button
            type="button"
            className="whitespace-nowrap font-medium text-primary hover:underline"
            onClick={() => navigate(`/teacher/exams/${row.original.id}`)}
          >
            {row.original.code}
          </button>
        ),
      },
      {
        accessorKey: 'title',
        header: 'Tiêu đề đề thi',
        cell: ({ row }) => (
          <div>
            <div className="font-medium">{row.original.title}</div>
            <div className="text-[12px] leading-4 text-muted">{subjectNameById.get(row.original.subjectId) ?? '—'}</div>
          </div>
        ),
      },
      {
        id: 'questions',
        header: 'Câu / Điểm',
        meta: { align: 'right', className: 'whitespace-nowrap' },
        cell: ({ row }) => (
          <span>
            {row.original.questionCount} câu · {row.original.totalPoints} đ
          </span>
        ),
      },
      {
        accessorKey: 'durationMinutes',
        header: 'Thời lượng',
        meta: { align: 'right', className: 'whitespace-nowrap' },
        cell: ({ row }) => <span>{row.original.durationMinutes} phút</span>,
      },
      {
        accessorKey: 'currentVersionNo',
        header: 'Phiên bản',
        cell: ({ row }) => (
          <span className="text-muted">
            v{row.original.currentVersionNo} ({row.original.variantCount} mã)
          </span>
        ),
      },
      {
        accessorKey: 'status',
        header: 'Trạng thái',
        cell: ({ row }) => {
          const meta = STATUS_META[row.original.status];
          return <StatusTag tone={meta.tone} label={meta.label} />;
        },
      },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => {
          const item = row.original;
          return (
            <div className="flex items-center justify-end gap-1">
              <Button variant="ghost" size="row" onClick={() => navigate(`/teacher/exams/${item.id}`)}>
                Mở
              </Button>
              <Button variant="ghost" size="row" onClick={() => cloneExam(item.id)}>
                Nhân bản
              </Button>
              {item.status !== 'ARCHIVED' ? (
                <Button variant="ghost" size="row" onClick={() => setArchiveTarget(item)}>
                  Lưu trữ
                </Button>
              ) : null}
            </div>
          );
        },
      },
    ],
    [navigate, subjectNameById, cloneExam],
  );

  return (
    <RoleShell
      pageTitle="Đề thi"
      pageActions={
        <>
          <Button variant="secondary" size="sm" onClick={() => setPolicyOpen(true)}>
            <Shield className="h-4 w-4" aria-hidden="true" />
            <span>Chính sách thi</span>
          </Button>
          <Button variant="primary" size="sm" onClick={openCreateDrawer}>
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Tạo đề thi</span>
          </Button>
        </>
      }
    >
      <DataTable
        columns={columns}
        data={examsQuery.data?.items ?? []}
        getRowId={(item) => item.id}
        loading={examsQuery.isLoading}
        fetching={examsQuery.isPlaceholderData}
        refreshing={examsQuery.isFetching}
        errorMessage={examsQuery.error ? extractUserError(examsQuery.error).message : null}
        onRetry={() => void examsQuery.refetch()}
        emptyMessage="Chưa có đề thi nào. Bấm Tạo đề thi để dựng đề thủ công hoặc sinh theo khung đề."
        searchValue={searchText}
        onSearchChange={(value) => {
          setSearchText(value);
          setPage(0);
        }}
        searchLabel="Tìm đề thi"
        searchPlaceholder="Tìm theo mã hoặc tiêu đề đề thi..."
        filterSlot={
          <>
            <Select
              value={subjectFilter}
              onChange={(e) => {
                setSubjectFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Lọc theo môn học"
              className="w-full sm:w-[144px] text-[13px]"
            >
              <option value="">Tất cả môn học</option>
              {(subjectsQuery.data ?? []).map((s) => (
                <option key={s.id} value={s.id}>
                  {s.code} — {s.name}
                </option>
              ))}
            </Select>
            <Select
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Lọc theo trạng thái"
              className="w-full sm:w-[144px] text-[13px]"
            >
              <option value="">Mọi trạng thái</option>
              <option value="DRAFT">Nháp</option>
              <option value="PUBLISHED">Đã phát hành</option>
              <option value="ARCHIVED">Đã lưu trữ</option>
            </Select>
          </>
        }
        pagination={{
          page,
          size: pageSize,
          totalItems: examsQuery.data?.totalItems ?? 0,
          totalPages: examsQuery.data?.totalPages ?? 0,
          onPageChange: setPage,
        }}
      />

      {/* Create Exam Drawer */}
      <Drawer
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Tạo đề thi mới"
        widthClass="max-w-2xl"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setCreateOpen(false)}>
              Hủy
            </Button>
            <Button variant="primary" loading={createExamMutation.isPending} onClick={() => createExamMutation.mutate()}>
              Tạo đề nháp
            </Button>
          </div>
        }
      >
        <div className="space-y-4">
          {formError ? <InlineAlert tone="danger" message={formError} /> : null}

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <FormField label="Môn học" htmlFor="ex-subject" required>
              <Select
                id="ex-subject"
                value={subjectId}
                onChange={(e) => {
                  setSubjectId(e.target.value);
                  setSelectedQuestionIds([]);
                  setBlueprintRules((prev) => prev.map((rule) => ({ ...rule, categoryId: '' })));
                }}
              >
                <option value="">Chọn môn học</option>
                {(subjectsQuery.data ?? []).map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.code} — {s.name}
                  </option>
                ))}
              </Select>
            </FormField>

            <FormField label="Mã đề thi" htmlFor="ex-code" required>
              <Input id="ex-code" value={code} onChange={(e) => setCode(e.target.value)} placeholder="VD: GK-ATTT-2026" />
            </FormField>
          </div>

          <FormField label="Tiêu đề đề thi" htmlFor="ex-title" required>
            <Input id="ex-title" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="VD: Kiểm tra giữa kỳ An toàn thông tin" />
          </FormField>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <FormField label="Thời lượng (phút)" htmlFor="ex-duration" required>
              <Input id="ex-duration" type="number" min="5" max="360" value={durationMinutes} onChange={(e) => setDurationMinutes(e.target.value)} />
            </FormField>
            <FormField label="Điểm đạt" htmlFor="ex-passing">
              <Input id="ex-passing" type="number" step="0.5" min="0" value={passingScore} onChange={(e) => setPassingScore(e.target.value)} />
            </FormField>
            <FormField label="Số mã đề (1–20)" htmlFor="ex-variants" required>
              <Input id="ex-variants" type="number" min="1" max="20" value={variantCount} onChange={(e) => setVariantCount(e.target.value)} />
            </FormField>
          </div>

          <FormField label="Chính sách thi & giám sát" htmlFor="ex-policy">
            <Select id="ex-policy" value={policyId} onChange={(e) => setPolicyId(e.target.value)}>
              {(policiesQuery.data ?? []).map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </Select>
          </FormField>

          <div className="flex flex-wrap gap-6 border-y border-line py-2.5">
            <Switch checked={shuffleQuestions} onChange={setShuffleQuestions} label="Trộn thứ tự câu hỏi giữa các mã đề" />
            <Switch checked={shuffleOptions} onChange={setShuffleOptions} label="Trộn thứ tự đáp án" />
          </div>

          {/* Selection Mode */}
          <div className="space-y-3">
            <div className="flex border border-line">
              <button
                type="button"
                aria-pressed={mode === 'BLUEPRINT'}
                onClick={() => setMode('BLUEPRINT')}
                className={cn(
                  'flex-1 px-3 py-2 text-[13px] transition-colors',
                  mode === 'BLUEPRINT' ? 'bg-hover font-medium text-primary' : 'text-ink hover:bg-subtle',
                )}
              >
                Sinh theo khung đề (Blueprint)
              </button>
              <button
                type="button"
                aria-pressed={mode === 'MANUAL'}
                onClick={() => setMode('MANUAL')}
                className={cn(
                  'flex-1 px-3 py-2 text-[13px] border-l border-line transition-colors',
                  mode === 'MANUAL' ? 'bg-hover font-medium text-primary' : 'text-ink hover:bg-subtle',
                )}
              >
                Chọn câu hỏi thủ công
              </button>
            </div>

            {mode === 'BLUEPRINT' ? (
              <div className="space-y-2">
                {blueprintRules.map((rule, idx) => (
                  <div key={idx} className="grid grid-cols-12 gap-2 items-center border border-line bg-subtle p-2">
                    <div className="col-span-4">
                      <Select
                        value={rule.categoryId ?? ''}
                        onChange={(e) =>
                          setBlueprintRules((prev) =>
                            prev.map((r, i) => (i === idx ? { ...r, categoryId: e.target.value || null } : r)),
                          )
                        }
                        aria-label="Chuyên đề"
                      >
                        <option value="">Mọi chuyên đề</option>
                        {(categoriesQuery.data ?? []).map((c) => (
                          <option key={c.id} value={c.id}>
                            {c.code} — {c.name}
                          </option>
                        ))}
                      </Select>
                    </div>
                    <div className="col-span-3">
                      <Select
                        value={rule.difficulty ?? ''}
                        onChange={(e) =>
                          setBlueprintRules((prev) =>
                            prev.map((r, i) =>
                              i === idx ? { ...r, difficulty: (e.target.value || '') as BlueprintRule['difficulty'] } : r,
                            ),
                          )
                        }
                        aria-label="Độ khó"
                      >
                        <option value="">Mọi độ khó</option>
                        <option value="EASY">Dễ</option>
                        <option value="MEDIUM">Trung bình</option>
                        <option value="HARD">Khó</option>
                      </Select>
                    </div>
                    <div className="col-span-2">
                      <Input
                        type="number"
                        min="1"
                        max="200"
                        value={rule.count}
                        onChange={(e) =>
                          setBlueprintRules((prev) =>
                            prev.map((r, i) => (i === idx ? { ...r, count: Math.max(1, Number(e.target.value) || 1) } : r)),
                          )
                        }
                        aria-label="Số câu"
                        placeholder="Số câu"
                      />
                    </div>
                    <div className="col-span-2">
                      <Input
                        type="number"
                        step="0.25"
                        min="0.25"
                        value={rule.pointsEach ?? 1}
                        onChange={(e) =>
                          setBlueprintRules((prev) =>
                            prev.map((r, i) => (i === idx ? { ...r, pointsEach: Number(e.target.value) || 1 } : r)),
                          )
                        }
                        aria-label="Điểm mỗi câu"
                        placeholder="Điểm"
                      />
                    </div>
                    <div className="col-span-1 flex justify-end">
                      {blueprintRules.length > 1 ? (
                        <Button
                          variant="ghost"
                          size="sm"
                          onClick={() => setBlueprintRules((prev) => prev.filter((_, i) => i !== idx))}
                          aria-label="Xóa dòng"
                        >
                          <Trash2 className="h-4 w-4" aria-hidden="true" />
                        </Button>
                      ) : null}
                    </div>
                  </div>
                ))}
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() =>
                    setBlueprintRules((prev) => [...prev, { categoryId: '', difficulty: 'MEDIUM', count: 1, pointsEach: 1 }])
                  }
                >
                  <Plus className="h-4 w-4" aria-hidden="true" />
                  <span>Thêm tiêu chí</span>
                </Button>
              </div>
            ) : (
              <div className="max-h-60 overflow-y-auto border border-line divide-y divide-line">
                {!subjectId ? (
                  <EmptyState bare message="Chọn môn học để xem câu hỏi." />
                ) : manualQuestionsQuery.isError && !manualQuestionsQuery.data ? (
                  <ErrorState
                    bare
                    message={extractUserError(manualQuestionsQuery.error).message}
                    onRetry={() => void manualQuestionsQuery.refetch()}
                  />
                ) : !manualQuestionsQuery.data ? (
                  <LoadingState bare message="Đang tải câu hỏi..." />
                ) : manualQuestionsQuery.data.items.length === 0 ? (
                  <EmptyState bare message="Chưa có câu hỏi đang dùng cho môn học này." />
                ) : (
                  manualQuestionsQuery.data.items.map((q) => {
                    const checked = selectedQuestionIds.includes(q.id);
                    return (
                      <label key={q.id} className="flex items-start gap-2.5 p-2.5 hover:bg-subtle cursor-pointer">
                        <Checkbox
                          className="mt-0.5"
                          checked={checked}
                          onChange={() =>
                            setSelectedQuestionIds((prev) =>
                              checked ? prev.filter((id) => id !== q.id) : [...prev, q.id],
                            )
                          }
                        />
                        <div className="text-[13px] text-ink flex-1">
                          <div>{q.contentText}</div>
                          <div className="text-[12px] leading-4 text-muted">
                            {labelOf(DIFFICULTY_LABELS, q.difficulty)} · {q.points} điểm
                          </div>
                        </div>
                      </label>
                    );
                  })
                )}
              </div>
            )}
          </div>
        </div>
      </Drawer>

      {/* Create Policy Dialog */}
      <Dialog
        open={policyOpen}
        onClose={() => setPolicyOpen(false)}
        title="Tạo chính sách thi mới"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setPolicyOpen(false)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              loading={createPolicyMutation.isPending}
              disabled={!polName.trim()}
              onClick={() => createPolicyMutation.mutate()}
            >
              Lưu chính sách
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          <FormField label="Tên chính sách" htmlFor="pol-name" required>
            <Input id="pol-name" value={polName} onChange={(e) => setPolName(e.target.value)} placeholder="VD: Thi cuối kỳ giám sát nghiêm ngặt" />
          </FormField>
          <div className="space-y-2 border-y border-line py-2.5">
            <Switch checked={polFace} onChange={setPolFace} label="Bắt buộc xác thực khuôn mặt trước khi vào thi" />
            <Switch checked={polLiveness} onChange={setPolLiveness} label="Bắt buộc kiểm tra người thật" />
            <Switch checked={polContinuousAi} onChange={setPolContinuousAi} label="Giám sát AI định kỳ trong lúc làm bài" />
            <Switch checked={polFullscreen} onChange={setPolFullscreen} label="Yêu cầu toàn màn hình khi thi" />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <FormField label="Chu kỳ kiểm tra AI (giây)" htmlFor="pol-interval">
              <Input id="pol-interval" type="number" min="10" max="300" value={polInterval} onChange={(e) => setPolInterval(e.target.value)} />
            </FormField>
            <FormField label="Công bố kết quả" htmlFor="pol-release">
              <Select
                id="pol-release"
                value={polReleaseMode}
                onChange={(e) => setPolReleaseMode(e.target.value as 'IMMEDIATE' | 'AFTER_SESSION_CLOSE' | 'MANUAL_PUBLISH')}
              >
                <option value="MANUAL_PUBLISH">Giảng viên công bố thủ công</option>
                <option value="AFTER_SESSION_CLOSE">Sau khi đóng ca thi</option>
                <option value="IMMEDIATE">Ngay sau khi nộp bài</option>
              </Select>
            </FormField>
          </div>
        </div>
      </Dialog>

      {/* Archive Confirm Dialog */}
      <ConfirmActionDialog
        open={Boolean(archiveTarget)}
        onClose={() => setArchiveTarget(null)}
        title="Lưu trữ đề thi"
        consequence="Đề thi sẽ chuyển sang trạng thái Đã lưu trữ. Các ca thi và kết quả cũ vẫn được bảo toàn."
        confirmLabel="Xác nhận lưu trữ"
        tone="danger"
        requireReason
        loading={archiveMutation.isPending}
        onConfirm={(reason) => {
          if (archiveTarget) archiveMutation.mutate({ id: archiveTarget.id, reason });
        }}
      />
    </RoleShell>
  );
}
