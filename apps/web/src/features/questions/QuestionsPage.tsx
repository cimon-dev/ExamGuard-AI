import { useEffect, useMemo, useState } from 'react';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Download, FolderPlus, History, Image as ImageIcon, Plus, Trash2, Upload } from 'lucide-react';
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
  InlineAlert,
  Input,
  LoadingState,
  Radio,
  Select,
  StatusTag,
  Textarea,
  useToast,
} from '@/components/ui';
import { orgApi } from '@/features/organization/org.api';
import { extractUserError, getFieldErrorMessage } from '@/lib/error-messages';
import { formatDateTime } from '@/lib/format';
import { DIFFICULTY_LABELS, labelOf } from '@/lib/labels';
import { AnswerOptions } from './AnswerOptions';
import {
  questionsApi,
  type QuestionAttachmentView,
  type QuestionImportResult,
  type QuestionItem,
  type QuestionOptionInput,
} from './questions.api';

const IMPORT_FIELD_LABELS: Record<string, string> = {
  contentText: 'Nội dung câu hỏi',
  questionType: 'Loại câu hỏi',
  difficulty: 'Độ khó',
  points: 'Điểm',
  options: 'Phương án trả lời',
  correctIndexes: 'Đáp án đúng',
};

const TYPE_LABELS: Record<QuestionItem['questionType'], string> = {
  SINGLE_CHOICE: 'Một đáp án',
  MULTIPLE_CHOICE: 'Nhiều đáp án',
  TRUE_FALSE: 'Đúng / Sai',
};

const STATUS_META: Record<QuestionItem['status'], { label: string; tone: 'success' | 'neutral' | 'warning' }> = {
  ACTIVE: { label: 'Đang dùng', tone: 'success' },
  DRAFT: { label: 'Nháp', tone: 'warning' },
  ARCHIVED: { label: 'Đã lưu trữ', tone: 'neutral' },
};

function AuthenticatedImage({ attachment }: { attachment: QuestionAttachmentView }) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [loadRound, setLoadRound] = useState(0);

  useEffect(() => {
    let active = true;
    let objectUrl: string | null = null;
    questionsApi.fetchAttachmentBlobUrl(attachment.id).then(
      (u) => {
        if (active) {
          objectUrl = u;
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
      if (objectUrl) URL.revokeObjectURL(objectUrl);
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
    <div className="inline-flex flex-col gap-1 border border-line bg-page p-1">
      <img
        src={url}
        alt={attachment.fileName}
        onError={() => setFailed(true)}
        className="max-h-32 max-w-[220px] object-contain"
      />
      <span className="text-[12px] leading-4 text-muted truncate max-w-[220px]">{attachment.fileName}</span>
    </div>
  );
}

export function QuestionsPage() {
  const { notify } = useToast();
  const queryClient = useQueryClient();

  // Filters & server pagination
  const [subjectFilter, setSubjectFilter] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [difficultyFilter, setDifficultyFilter] = useState('');
  const [typeFilter, setTypeFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('ACTIVE');
  const [searchText, setSearchText] = useState('');
  const [page, setPage] = useState(0);
  const pageSize = 15;

  // Drawers & dialogs
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingQuestion, setEditingQuestion] = useState<QuestionItem | null>(null);
  const [historyQuestion, setHistoryQuestion] = useState<QuestionItem | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<QuestionItem | null>(null);
  const [importOpen, setImportOpen] = useState(false);
  const [categoryDialogOpen, setCategoryDialogOpen] = useState(false);

  // Editor form state
  const [formSubjectId, setFormSubjectId] = useState('');
  const [formCategoryId, setFormCategoryId] = useState('');
  const [formType, setFormType] = useState<QuestionItem['questionType']>('SINGLE_CHOICE');
  const [formDifficulty, setFormDifficulty] = useState<QuestionItem['difficulty']>('MEDIUM');
  const [formPoints, setFormPoints] = useState('1');
  const [formContent, setFormContent] = useState('');
  const [formExplanation, setFormExplanation] = useState('');
  const [formTags, setFormTags] = useState('');
  const [formOptions, setFormOptions] = useState<QuestionOptionInput[]>([
    { labelText: '', correct: true },
    { labelText: '', correct: false },
    { labelText: '', correct: false },
    { labelText: '', correct: false },
  ]);
  const [pendingImageFile, setPendingImageFile] = useState<File | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  // Category dialog state
  const [catSubjectId, setCatSubjectId] = useState('');
  const [catCode, setCatCode] = useState('');
  const [catName, setCatName] = useState('');

  // Import dialog state
  const [importSubjectId, setImportSubjectId] = useState('');
  const [importFile, setImportFile] = useState<File | null>(null);
  const [importResult, setImportResult] = useState<QuestionImportResult | null>(null);

  const subjectsQuery = useQuery({
    queryKey: ['subjects'],
    queryFn: () => orgApi.listSubjects(),
  });

  const categoriesQuery = useQuery({
    queryKey: ['question-categories', subjectFilter],
    queryFn: () => questionsApi.listCategories(subjectFilter || undefined),
  });

  const formCategoriesQuery = useQuery({
    queryKey: ['question-categories', formSubjectId],
    queryFn: () => questionsApi.listCategories(formSubjectId || undefined),
    enabled: editorOpen && Boolean(formSubjectId),
  });

  const questionsQuery = useQuery({
    queryKey: ['questions', subjectFilter, categoryFilter, difficultyFilter, typeFilter, statusFilter, searchText, page],
    queryFn: () =>
      questionsApi.search({
        subjectId: subjectFilter || undefined,
        categoryId: categoryFilter || undefined,
        difficulty: difficultyFilter || undefined,
        questionType: typeFilter || undefined,
        status: statusFilter || undefined,
        q: searchText.trim() || undefined,
        page,
        size: pageSize,
      }),
    placeholderData: keepPreviousData,
  });

  const versionsQuery = useQuery({
    queryKey: ['question-versions', historyQuestion?.id],
    queryFn: () => questionsApi.listVersions(historyQuestion!.id),
    enabled: Boolean(historyQuestion),
  });

  const subjectNameById = useMemo(() => {
    const m = new Map<string, string>();
    for (const s of subjectsQuery.data ?? []) {
      m.set(s.id, `${s.code} — ${s.name}`);
    }
    return m;
  }, [subjectsQuery.data]);

  const categoryNameById = useMemo(() => {
    const m = new Map<string, string>();
    for (const c of categoriesQuery.data ?? []) {
      m.set(c.id, `${c.code} — ${c.name}`);
    }
    return m;
  }, [categoriesQuery.data]);

  const openCreateDrawer = () => {
    const defaultSubject = subjectFilter || subjectsQuery.data?.[0]?.id || '';
    setEditingQuestion(null);
    setFormSubjectId(defaultSubject);
    setFormCategoryId('');
    setFormType('SINGLE_CHOICE');
    setFormDifficulty('MEDIUM');
    setFormPoints('1');
    setFormContent('');
    setFormExplanation('');
    setFormTags('');
    setFormOptions([
      { labelText: '', correct: true },
      { labelText: '', correct: false },
      { labelText: '', correct: false },
      { labelText: '', correct: false },
    ]);
    setPendingImageFile(null);
    setFormError(null);
    setEditorOpen(true);
  };

  const openEditDrawer = (item: QuestionItem) => {
    setEditingQuestion(item);
    setFormSubjectId(item.subjectId);
    setFormCategoryId(item.categoryId ?? '');
    setFormType(item.questionType);
    setFormDifficulty(item.difficulty);
    setFormPoints(String(item.points));
    setFormContent(item.contentText);
    setFormExplanation(item.explanationText ?? '');
    setFormTags(item.tags.join(', '));
    setFormOptions(
      item.options.map((o) => ({
        labelText: o.labelText,
        correct: o.correct,
      })),
    );
    setPendingImageFile(null);
    setFormError(null);
    setEditorOpen(true);
  };

  const handleTypeChange = (nextType: QuestionItem['questionType']) => {
    setFormType(nextType);
    if (nextType === 'TRUE_FALSE') {
      setFormOptions([
        { labelText: 'Đúng', correct: true },
        { labelText: 'Sai', correct: false },
      ]);
    } else if (nextType === 'SINGLE_CHOICE') {
      setFormOptions((prev) => {
        const firstCorrect = prev.findIndex((o) => o.correct);
        const idx = firstCorrect >= 0 ? firstCorrect : 0;
        return prev.map((o, i) => ({ ...o, correct: i === idx }));
      });
    }
  };

  const toggleOptionCorrect = (index: number) => {
    if (formType === 'SINGLE_CHOICE' || formType === 'TRUE_FALSE') {
      setFormOptions((prev) => prev.map((o, i) => ({ ...o, correct: i === index })));
    } else {
      setFormOptions((prev) => prev.map((o, i) => (i === index ? { ...o, correct: !o.correct } : o)));
    }
  };

  const saveQuestionMutation = useMutation({
    mutationFn: async () => {
      const cleanedOptions = formOptions
        .map((o) => ({ labelText: o.labelText.trim(), correct: o.correct }))
        .filter((o) => o.labelText.length > 0);
      if (!formSubjectId) throw new Error('Vui lòng chọn môn học.');
      if (!formContent.trim()) throw new Error('Vui lòng nhập nội dung câu hỏi.');
      if (cleanedOptions.length < 2) throw new Error('Cần ít nhất 2 phương án trả lời.');
      const correctCount = cleanedOptions.filter((o) => o.correct).length;
      if ((formType === 'SINGLE_CHOICE' || formType === 'TRUE_FALSE') && correctCount !== 1) {
        throw new Error('Loại câu hỏi này phải có đúng 1 đáp án đúng.');
      }
      if (formType === 'MULTIPLE_CHOICE' && correctCount < 1) {
        throw new Error('Cần chọn ít nhất 1 đáp án đúng.');
      }
      const pts = Number(formPoints);
      if (!Number.isFinite(pts) || pts <= 0) {
        throw new Error('Điểm câu hỏi phải lớn hơn 0.');
      }
      const tags = formTags
        .split(',')
        .map((t) => t.trim())
        .filter(Boolean);

      let saved: QuestionItem;
      if (editingQuestion) {
        saved = await questionsApi.update(editingQuestion.id, {
          categoryId: formCategoryId || null,
          questionType: formType,
          difficulty: formDifficulty,
          points: pts,
          contentText: formContent.trim(),
          explanationText: formExplanation.trim() || null,
          options: cleanedOptions,
          tags,
        });
      } else {
        saved = await questionsApi.create({
          subjectId: formSubjectId,
          categoryId: formCategoryId || null,
          questionType: formType,
          difficulty: formDifficulty,
          points: pts,
          contentText: formContent.trim(),
          explanationText: formExplanation.trim() || null,
          options: cleanedOptions,
          tags,
        });
      }

      if (pendingImageFile) {
        try {
          await questionsApi.uploadAttachment(saved.id, pendingImageFile);
        } catch (err) {
          // The question exists now: trying again must edit it, not create a second one.
          setEditingQuestion(saved);
          void queryClient.invalidateQueries({ queryKey: ['questions'] });
          throw err;
        }
      }
      return saved;
    },
    onSuccess: () => {
      notify(editingQuestion ? 'Đã cập nhật câu hỏi (tạo phiên bản mới).' : 'Đã thêm câu hỏi mới.', 'success');
      setEditorOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['questions'] });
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
    mutationFn: (id: string) => questionsApi.clone(id),
    onSuccess: () => {
      notify('Đã nhân bản câu hỏi.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['questions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  // `mutate` giữ nguyên qua các lần vẽ; đưa cả cloneMutation vào deps thì bảng dựng lại mọi ô và mất tiêu điểm.
  const { mutate: cloneQuestion } = cloneMutation;

  const archiveMutation = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => questionsApi.archive(id, reason),
    onSuccess: () => {
      notify('Đã lưu trữ câu hỏi.', 'success');
      setArchiveTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['questions'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const createCategoryMutation = useMutation({
    mutationFn: () =>
      questionsApi.createCategory({
        subjectId: catSubjectId,
        code: catCode.trim(),
        name: catName.trim(),
      }),
    onSuccess: () => {
      notify('Đã tạo chuyên đề mới.', 'success');
      setCategoryDialogOpen(false);
      setCatCode('');
      setCatName('');
      void queryClient.invalidateQueries({ queryKey: ['question-categories'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const importMutation = useMutation({
    mutationFn: () => {
      if (!importSubjectId || !importFile) {
        throw new Error('Vui lòng chọn môn học và tệp CSV/Excel.');
      }
      return questionsApi.importFile(importSubjectId, importFile);
    },
    onSuccess: (res) => {
      setImportResult(res);
      notify(`Đã nhập ${res.importedCount}/${res.totalRows} câu hỏi.`, res.skippedCount > 0 ? 'warning' : 'success');
      void queryClient.invalidateQueries({ queryKey: ['questions'] });
    },
    onError: (err) => {
      const msg = err instanceof Error && !('isAxiosError' in err) ? err.message : extractUserError(err).message;
      notify(msg, 'danger');
    },
  });

  const handleExportCsv = async () => {
    try {
      const blob = await questionsApi.exportCsv(subjectFilter || undefined);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ngan-hang-cau-hoi.csv';
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      notify(extractUserError(err).message, 'danger');
    }
  };

  const downloadSampleCsv = () => {
    const sample = [
      'content,question_type,difficulty,points,opt_a,opt_b,opt_c,opt_d,correct_indexes,explanation,tags',
      '"Giao thức HTTPS sử dụng cổng mặc định nào?",SINGLE_CHOICE,EASY,1.0,80,443,22,25,2,"HTTPS dùng cổng 443","mang;bao-mat"',
      '"AES là thuật toán mã hóa đối xứng.",TRUE_FALSE,MEDIUM,1.0,Đúng,Sai,,,1,"AES dùng chung khóa bí mật","mat-ma"',
    ].join('\n');
    const blob = new Blob(['\uFEFF' + sample], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'mau-nhap-cau-hoi.csv';
    a.click();
    URL.revokeObjectURL(url);
  };

  const columns = useMemo<ColumnDef<QuestionItem>[]>(
    () => [
      {
        accessorKey: 'contentText',
        header: 'Nội dung câu hỏi',
        cell: ({ row }) => {
          const item = row.original;
          const categoryName = item.categoryId ? categoryNameById.get(item.categoryId) : undefined;
          return (
            <div className="min-w-[280px] max-w-[560px]">
              <div className="line-clamp-1" title={item.contentText}>
                {item.contentText}
              </div>
              <div className="mt-0.5 flex items-center gap-2 text-[12px] leading-4 text-muted">
                <span className="line-clamp-1 min-w-0">
                  {subjectNameById.get(item.subjectId) ?? '—'}
                  {categoryName ? ` · ${categoryName}` : ''}
                </span>
                {item.attachments.length > 0 ? (
                  <span className="inline-flex shrink-0 items-center gap-1">
                    <ImageIcon className="h-4 w-4" aria-hidden="true" />
                    {item.attachments.length} ảnh
                  </span>
                ) : null}
              </div>
            </div>
          );
        },
      },
      {
        accessorKey: 'questionType',
        header: 'Loại',
        cell: ({ row }) => <span className="text-[13px]">{TYPE_LABELS[row.original.questionType]}</span>,
      },
      {
        accessorKey: 'difficulty',
        header: 'Độ khó',
        cell: ({ row }) => <span className="text-[13px]">{labelOf(DIFFICULTY_LABELS, row.original.difficulty)}</span>,
      },
      {
        accessorKey: 'points',
        header: 'Điểm',
        meta: { align: 'right' },
      },
      {
        accessorKey: 'currentVersionNo',
        header: 'Phiên bản',
        cell: ({ row }) => <span className="text-muted">v{row.original.currentVersionNo}</span>,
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
              <Button variant="ghost" size="row" onClick={() => openEditDrawer(item)}>
                Sửa
              </Button>
              <Button variant="ghost" size="row" onClick={() => setHistoryQuestion(item)} aria-label="Xem lịch sử phiên bản">
                <History className="h-4 w-4" aria-hidden="true" />
              </Button>
              <Button variant="ghost" size="row" onClick={() => cloneQuestion(item.id)}>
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
    [subjectNameById, categoryNameById, cloneQuestion],
  );

  return (
    <RoleShell
      pageTitle="Ngân hàng câu hỏi"
      pageActions={
        <>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setCatSubjectId(subjectFilter || subjectsQuery.data?.[0]?.id || '');
              setCategoryDialogOpen(true);
            }}
          >
            <FolderPlus className="h-4 w-4" aria-hidden="true" />
            <span>Chuyên đề</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => void handleExportCsv()}>
            <Download className="h-4 w-4" aria-hidden="true" />
            <span>Xuất CSV</span>
          </Button>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setImportSubjectId(subjectFilter || subjectsQuery.data?.[0]?.id || '');
              setImportFile(null);
              setImportResult(null);
              setImportOpen(true);
            }}
          >
            <Upload className="h-4 w-4" aria-hidden="true" />
            <span>Nhập CSV/Excel</span>
          </Button>
          <Button variant="primary" size="sm" onClick={openCreateDrawer}>
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Thêm câu hỏi</span>
          </Button>
        </>
      }
    >
      <DataTable
        columns={columns}
        data={questionsQuery.data?.items ?? []}
        getRowId={(item) => item.id}
        loading={questionsQuery.isLoading}
        fetching={questionsQuery.isPlaceholderData}
        refreshing={questionsQuery.isFetching}
        errorMessage={questionsQuery.error ? extractUserError(questionsQuery.error).message : null}
        onRetry={() => void questionsQuery.refetch()}
        emptyMessage="Chưa có câu hỏi nào. Tạo câu hỏi mới hoặc nhập từ tệp CSV/Excel."
        searchValue={searchText}
        onSearchChange={(value) => {
          setSearchText(value);
          setPage(0);
        }}
        searchLabel="Tìm nội dung câu hỏi"
        searchPlaceholder="Tìm theo nội dung câu hỏi..."
        filterSlot={
          <>
            <Select
              value={subjectFilter}
              onChange={(e) => {
                setSubjectFilter(e.target.value);
                setCategoryFilter('');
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
              value={categoryFilter}
              onChange={(e) => {
                setCategoryFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Lọc theo chuyên đề"
              className="w-full sm:w-[152px] text-[13px]"
            >
              <option value="">Tất cả chuyên đề</option>
              {(categoriesQuery.data ?? []).map((c) => (
                <option key={c.id} value={c.id}>
                  {c.code} — {c.name}
                </option>
              ))}
            </Select>
            <Select
              value={difficultyFilter}
              onChange={(e) => {
                setDifficultyFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Lọc theo độ khó"
              className="w-full sm:w-[144px] text-[13px]"
            >
              <option value="">Mọi độ khó</option>
              <option value="EASY">Dễ</option>
              <option value="MEDIUM">Trung bình</option>
              <option value="HARD">Khó</option>
            </Select>
            <Select
              value={typeFilter}
              onChange={(e) => {
                setTypeFilter(e.target.value);
                setPage(0);
              }}
              aria-label="Lọc theo loại câu hỏi"
              className="w-full sm:w-[144px] text-[13px]"
            >
              <option value="">Mọi loại câu</option>
              <option value="SINGLE_CHOICE">Một đáp án</option>
              <option value="MULTIPLE_CHOICE">Nhiều đáp án</option>
              <option value="TRUE_FALSE">Đúng / Sai</option>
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
              <option value="ACTIVE">Đang dùng</option>
              <option value="ARCHIVED">Đã lưu trữ</option>
            </Select>
          </>
        }
        pagination={{
          page,
          size: pageSize,
          totalItems: questionsQuery.data?.totalItems ?? 0,
          totalPages: questionsQuery.data?.totalPages ?? 0,
          onPageChange: setPage,
        }}
      />

      {/* Create / Edit Question Drawer */}
      <Drawer
        open={editorOpen}
        // Closing during the save would let its result land in the next form that is opened.
        onClose={() => {
          if (!saveQuestionMutation.isPending) setEditorOpen(false);
        }}
        title={editingQuestion ? `Sửa câu hỏi (hiện tại v${editingQuestion.currentVersionNo})` : 'Thêm câu hỏi mới'}
        widthClass="max-w-2xl"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" disabled={saveQuestionMutation.isPending} onClick={() => setEditorOpen(false)}>
              Hủy
            </Button>
            <Button variant="primary" loading={saveQuestionMutation.isPending} onClick={() => saveQuestionMutation.mutate()}>
              {editingQuestion ? 'Lưu phiên bản mới' : 'Tạo câu hỏi'}
            </Button>
          </div>
        }
      >
        <div className="space-y-4">
          {formError ? <InlineAlert tone="danger" message={formError} /> : null}

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <FormField label="Môn học" htmlFor="q-subject" required>
              <Select
                id="q-subject"
                value={formSubjectId}
                disabled={Boolean(editingQuestion)}
                onChange={(e) => {
                  setFormSubjectId(e.target.value);
                  setFormCategoryId('');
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

            <FormField label="Chuyên đề" htmlFor="q-category">
              <Select id="q-category" value={formCategoryId} onChange={(e) => setFormCategoryId(e.target.value)}>
                <option value="">Không phân chuyên đề</option>
                {(formCategoriesQuery.data ?? []).map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.code} — {c.name}
                  </option>
                ))}
              </Select>
            </FormField>
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <FormField label="Loại câu hỏi" htmlFor="q-type" required>
              <Select
                id="q-type"
                value={formType}
                disabled={Boolean(editingQuestion)}
                onChange={(e) => handleTypeChange(e.target.value as QuestionItem['questionType'])}
              >
                <option value="SINGLE_CHOICE">Một đáp án</option>
                <option value="MULTIPLE_CHOICE">Nhiều đáp án</option>
                <option value="TRUE_FALSE">Đúng / Sai</option>
              </Select>
            </FormField>

            <FormField label="Độ khó" htmlFor="q-difficulty" required>
              <Select id="q-difficulty" value={formDifficulty} onChange={(e) => setFormDifficulty(e.target.value as QuestionItem['difficulty'])}>
                <option value="EASY">Dễ</option>
                <option value="MEDIUM">Trung bình</option>
                <option value="HARD">Khó</option>
              </Select>
            </FormField>

            <FormField label="Điểm mặc định" htmlFor="q-points" required>
              <Input id="q-points" type="number" step="0.25" min="0.25" value={formPoints} onChange={(e) => setFormPoints(e.target.value)} />
            </FormField>
          </div>

          <FormField label="Nội dung câu hỏi" htmlFor="q-content" required>
            <Textarea
              id="q-content"
              rows={3}
              value={formContent}
              onChange={(e) => setFormContent(e.target.value)}
              placeholder="Nhập nội dung câu hỏi..."
            />
          </FormField>

          <div className="space-y-2 border-t border-line pt-3">
            <div className="flex items-center justify-between">
              <div className="flex flex-wrap items-baseline gap-x-2">
                <span className="text-[13px] font-medium text-ink">Các phương án trả lời</span>
                <span className="text-[12px] text-muted">
                  {formType === 'MULTIPLE_CHOICE' ? 'Chọn các đáp án đúng' : 'Chọn 1 đáp án đúng'}
                </span>
              </div>
              {formType !== 'TRUE_FALSE' ? (
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => setFormOptions((prev) => [...prev, { labelText: '', correct: false }])}
                >
                  <Plus className="h-4 w-4" aria-hidden="true" />
                  <span>Thêm phương án</span>
                </Button>
              ) : null}
            </div>
            <div className="space-y-2">
              {formOptions.map((opt, idx) => (
                <div key={idx} className="flex items-center gap-2">
                  {formType === 'MULTIPLE_CHOICE' ? (
                    <Checkbox
                      checked={opt.correct}
                      onChange={() => toggleOptionCorrect(idx)}
                      aria-label={`Đáp án đúng cho phương án ${idx + 1}`}
                    />
                  ) : (
                    <Radio
                      name="q-correct-option"
                      checked={opt.correct}
                      onChange={() => toggleOptionCorrect(idx)}
                      aria-label={`Đáp án đúng cho phương án ${idx + 1}`}
                    />
                  )}
                  <span className="w-5 text-[12px] font-medium text-muted">{String.fromCharCode(65 + idx)}.</span>
                  <Input
                    value={opt.labelText}
                    onChange={(e) =>
                      setFormOptions((prev) => prev.map((o, i) => (i === idx ? { ...o, labelText: e.target.value } : o)))
                    }
                    placeholder={`Nội dung phương án ${String.fromCharCode(65 + idx)}`}
                    aria-label={`Nội dung phương án ${String.fromCharCode(65 + idx)}`}
                  />
                  {formType !== 'TRUE_FALSE' && formOptions.length > 2 ? (
                    <Button
                      variant="ghost"
                      size="sm"
                      onClick={() => setFormOptions((prev) => prev.filter((_, i) => i !== idx))}
                      aria-label="Xóa phương án"
                    >
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                    </Button>
                  ) : null}
                </div>
              ))}
            </div>
          </div>

          <FormField label="Giải thích đáp án (chỉ hiển thị cho giảng viên)" htmlFor="q-explanation">
            <Textarea
              id="q-explanation"
              rows={2}
              value={formExplanation}
              onChange={(e) => setFormExplanation(e.target.value)}
              placeholder="Tùy chọn..."
            />
          </FormField>

          <FormField label="Thẻ (phân cách bằng dấu phẩy)" htmlFor="q-tags">
            <Input id="q-tags" value={formTags} onChange={(e) => setFormTags(e.target.value)} placeholder="vd: chuong1, ly-thuyet" />
          </FormField>

          <div className="border-t border-line pt-3 space-y-2">
            <FormField label="Ảnh minh họa (PNG, JPEG, WebP — tối đa 5MB)" htmlFor="q-image">
              <input
                id="q-image"
                type="file"
                accept="image/png,image/jpeg,image/webp"
                className="block w-full text-[13px] text-ink file:mr-3 file:border file:border-line file:bg-subtle file:px-3 file:py-1.5 file:text-[13px] file:text-ink"
                onChange={(e) => setPendingImageFile(e.target.files?.[0] ?? null)}
              />
            </FormField>
            {editingQuestion && editingQuestion.attachments.length > 0 ? (
              <div className="flex flex-wrap gap-2">
                {editingQuestion.attachments.map((att) => (
                  <AuthenticatedImage key={att.id} attachment={att} />
                ))}
              </div>
            ) : null}
          </div>
        </div>
      </Drawer>

      {/* Version History Drawer */}
      <Drawer
        open={Boolean(historyQuestion)}
        onClose={() => setHistoryQuestion(null)}
        title={`Lịch sử phiên bản câu hỏi`}
        widthClass="max-w-xl"
      >
        {versionsQuery.data ? (
          <div className="space-y-3">
            {versionsQuery.data.map((v) => (
              <div key={v.versionId} className="border border-line bg-page p-3 space-y-2">
                <div className="flex items-center justify-between border-b border-line pb-2 text-[12px]">
                  <span className="font-semibold text-ink">Phiên bản v{v.versionNo}</span>
                  <span className="text-muted tabular-nums">
                    {v.points} điểm · {formatDateTime(v.createdAt)}
                  </span>
                </div>
                <p className="text-[13px] text-ink whitespace-pre-wrap">{v.contentText}</p>
                <AnswerOptions
                  options={v.options.map((o) => ({ id: o.optionId, text: o.labelText, correct: o.correct }))}
                />
                {v.attachments.length > 0 ? (
                  <div className="flex flex-wrap gap-2 pt-1">
                    {v.attachments.map((att) => (
                      <AuthenticatedImage key={att.id} attachment={att} />
                    ))}
                  </div>
                ) : null}
              </div>
            ))}
          </div>
        ) : versionsQuery.isError ? (
          <ErrorState
            bare
            message={extractUserError(versionsQuery.error).message}
            onRetry={() => void versionsQuery.refetch()}
          />
        ) : (
          <LoadingState bare message="Đang tải lịch sử..." />
        )}
      </Drawer>

      {/* Create Category Dialog */}
      <Dialog
        open={categoryDialogOpen}
        onClose={() => setCategoryDialogOpen(false)}
        title="Tạo chuyên đề câu hỏi"
        footer={
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setCategoryDialogOpen(false)}>
              Hủy
            </Button>
            <Button
              variant="primary"
              loading={createCategoryMutation.isPending}
              disabled={!catSubjectId || !catCode.trim() || !catName.trim()}
              onClick={() => createCategoryMutation.mutate()}
            >
              Tạo chuyên đề
            </Button>
          </div>
        }
      >
        <div className="space-y-3">
          <FormField label="Môn học" htmlFor="cat-subject" required>
            <Select id="cat-subject" value={catSubjectId} onChange={(e) => setCatSubjectId(e.target.value)}>
              <option value="">Chọn môn học</option>
              {(subjectsQuery.data ?? []).map((s) => (
                <option key={s.id} value={s.id}>
                  {s.code} — {s.name}
                </option>
              ))}
            </Select>
          </FormField>
          <FormField label="Mã chuyên đề" htmlFor="cat-code" required>
            <Input id="cat-code" value={catCode} onChange={(e) => setCatCode(e.target.value)} placeholder="VD: CH1" />
          </FormField>
          <FormField label="Tên chuyên đề" htmlFor="cat-name" required>
            <Input id="cat-name" value={catName} onChange={(e) => setCatName(e.target.value)} placeholder="VD: Chương 1 — Nhập môn" />
          </FormField>
        </div>
      </Dialog>

      {/* Import CSV / Excel Dialog */}
      <Dialog
        open={importOpen}
        onClose={() => setImportOpen(false)}
        title="Nhập câu hỏi từ CSV / Excel"
        footer={
          <div className="flex justify-between items-center w-full">
            <Button variant="ghost" size="sm" onClick={downloadSampleCsv}>
              Tải tệp mẫu CSV
            </Button>
            <div className="flex gap-2">
              <Button variant="secondary" onClick={() => setImportOpen(false)}>
                Đóng
              </Button>
              <Button
                variant="primary"
                loading={importMutation.isPending}
                disabled={!importSubjectId || !importFile}
                onClick={() => importMutation.mutate()}
              >
                Bắt đầu nhập
              </Button>
            </div>
          </div>
        }
      >
        <div className="space-y-3">
          <FormField label="Môn học" htmlFor="imp-subject" required>
            <Select id="imp-subject" value={importSubjectId} onChange={(e) => setImportSubjectId(e.target.value)}>
              <option value="">Chọn môn học</option>
              {(subjectsQuery.data ?? []).map((s) => (
                <option key={s.id} value={s.id}>
                  {s.code} — {s.name}
                </option>
              ))}
            </Select>
          </FormField>
          <FormField label="Chọn tệp (.csv hoặc .xlsx)" htmlFor="imp-file" required>
            <input
              id="imp-file"
              type="file"
              accept=".csv,.xlsx"
              className="block w-full text-[13px] text-ink file:mr-3 file:border file:border-line file:bg-subtle file:px-3 file:py-1.5 file:text-[13px] file:text-ink"
              onChange={(e) => setImportFile(e.target.files?.[0] ?? null)}
            />
          </FormField>
          {importResult ? (
            <div className="border border-line bg-subtle p-3 text-[13px] space-y-2">
              <div>
                Tổng dòng: <strong>{importResult.totalRows}</strong> · Thành công:{' '}
                <strong>{importResult.importedCount}</strong> · Bỏ qua:{' '}
                <strong className={importResult.skippedCount > 0 ? 'text-status-danger' : undefined}>
                  {importResult.skippedCount}
                </strong>
              </div>
              {importResult.errors.length > 0 ? (
                <div className="max-h-36 overflow-y-auto border-t border-line pt-2 text-[12px] text-status-danger space-y-1">
                  {importResult.errors.slice(0, 20).map((e, i) => (
                    <div key={i}>
                      Dòng {e.rowNumber}: {IMPORT_FIELD_LABELS[e.field] ?? 'Dữ liệu'} — {getFieldErrorMessage(e.code)}
                    </div>
                  ))}
                </div>
              ) : null}
            </div>
          ) : null}
        </div>
      </Dialog>

      {/* Archive Confirm Dialog */}
      <ConfirmActionDialog
        open={Boolean(archiveTarget)}
        onClose={() => setArchiveTarget(null)}
        title="Lưu trữ câu hỏi"
        consequence="Câu hỏi sẽ chuyển sang trạng thái Đã lưu trữ và không xuất hiện khi sinh đề mới. Các đề đã phát hành vẫn giữ nguyên bản chụp cũ."
        confirmLabel="Xác nhận lưu trữ"
        tone="danger"
        requireReason
        loading={archiveMutation.isPending}
        onConfirm={(reason) => {
          if (archiveTarget) {
            archiveMutation.mutate({ id: archiveTarget.id, reason });
          }
        }}
      />
    </RoleShell>
  );
}
