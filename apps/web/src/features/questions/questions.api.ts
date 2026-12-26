import { http } from '@/lib/http';

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export interface QuestionCategoryItem {
  id: string;
  subjectId: string;
  parentId: string | null;
  code: string;
  name: string;
  status: string;
}

export interface QuestionOptionView {
  optionId: string;
  labelText: string;
  correct: boolean;
  sortOrder: number;
}

export interface QuestionAttachmentView {
  id: string;
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  createdAt: string;
}

export interface QuestionItem {
  id: string;
  subjectId: string;
  categoryId: string | null;
  questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
  difficulty: 'EASY' | 'MEDIUM' | 'HARD';
  currentVersionNo: number;
  currentVersionId: string | null;
  points: number;
  status: 'DRAFT' | 'ACTIVE' | 'ARCHIVED';
  ownerId: string;
  contentText: string;
  explanationText: string | null;
  options: QuestionOptionView[];
  tags: string[];
  attachments: QuestionAttachmentView[];
  createdAt: string;
  updatedAt: string;
}

export interface QuestionVersionItem {
  versionId: string;
  versionNo: number;
  contentText: string;
  explanationText: string | null;
  points: number;
  createdBy: string;
  createdAt: string;
  options: QuestionOptionView[];
  attachments: QuestionAttachmentView[];
}

export interface QuestionOptionInput {
  labelText: string;
  correct: boolean;
}

export interface CreateQuestionPayload {
  subjectId: string;
  categoryId?: string | null;
  questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
  difficulty: 'EASY' | 'MEDIUM' | 'HARD';
  points: number;
  contentText: string;
  explanationText?: string | null;
  options: QuestionOptionInput[];
  tags?: string[];
}

export interface UpdateQuestionPayload {
  categoryId?: string | null;
  questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
  difficulty: 'EASY' | 'MEDIUM' | 'HARD';
  points: number;
  contentText: string;
  explanationText?: string | null;
  options: QuestionOptionInput[];
  tags?: string[];
}

export interface QuestionImportResult {
  totalRows: number;
  importedCount: number;
  skippedCount: number;
  errors: { rowNumber: number; field: string; code: string }[];
}

export const questionsApi = {
  async listCategories(subjectId?: string): Promise<QuestionCategoryItem[]> {
    const res = await http.get<QuestionCategoryItem[]>('/question-categories', {
      params: subjectId ? { subjectId } : undefined,
    });
    return res.data;
  },
  async createCategory(payload: { subjectId: string; parentId?: string | null; code: string; name: string }): Promise<QuestionCategoryItem> {
    return (await http.post<QuestionCategoryItem>('/question-categories', payload)).data;
  },
  async search(params: {
    subjectId?: string;
    categoryId?: string;
    difficulty?: string;
    questionType?: string;
    status?: string;
    q?: string;
    tag?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<QuestionItem>> {
    return (await http.get<PageResponse<QuestionItem>>('/questions', { params })).data;
  },
  async getById(id: string): Promise<QuestionItem> {
    return (await http.get<QuestionItem>(`/questions/${id}`)).data;
  },
  async create(payload: CreateQuestionPayload): Promise<QuestionItem> {
    return (await http.post<QuestionItem>('/questions', payload)).data;
  },
  async update(id: string, payload: UpdateQuestionPayload): Promise<QuestionItem> {
    return (await http.put<QuestionItem>(`/questions/${id}`, payload)).data;
  },
  async listVersions(id: string): Promise<QuestionVersionItem[]> {
    return (await http.get<QuestionVersionItem[]>(`/questions/${id}/versions`)).data;
  },
  async clone(id: string): Promise<QuestionItem> {
    return (await http.post<QuestionItem>(`/questions/${id}/clone`)).data;
  },
  async archive(id: string, reason: string): Promise<QuestionItem> {
    return (await http.patch<QuestionItem>(`/questions/${id}/archive`, { reason })).data;
  },
  async uploadAttachment(id: string, file: File): Promise<QuestionAttachmentView> {
    const form = new FormData();
    form.append('file', file);
    return (
      await http.post<QuestionAttachmentView>(`/questions/${id}/attachments`, form, {
        headers: { 'Content-Type': 'multipart/form-data' },
      })
    ).data;
  },
  async fetchAttachmentBlobUrl(attachmentId: string): Promise<string> {
    const res = await http.get(`/questions/attachments/${attachmentId}/content`, { responseType: 'blob' });
    return URL.createObjectURL(res.data as Blob);
  },
  async importFile(subjectId: string, file: File, categoryId?: string): Promise<QuestionImportResult> {
    const form = new FormData();
    form.append('file', file);
    const params: Record<string, string> = { subjectId };
    if (categoryId) params.categoryId = categoryId;
    return (
      await http.post<QuestionImportResult>('/questions/import', form, {
        params,
        headers: { 'Content-Type': 'multipart/form-data' },
      })
    ).data;
  },
  async exportCsv(subjectId?: string): Promise<Blob> {
    const res = await http.get('/questions/export', {
      params: subjectId ? { subjectId } : undefined,
      responseType: 'blob',
    });
    return res.data as Blob;
  },
};
