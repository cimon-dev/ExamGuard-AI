import { http } from '@/lib/http';
import type { PageResponse, QuestionAttachmentView } from '@/features/questions/questions.api';

export interface ExamPolicyItem {
  id: string;
  name: string;
  allowBackNavigation: boolean;
  allowReviewBeforeSubmit: boolean;
  requireFaceVerification: boolean;
  requireLiveness: boolean;
  enableContinuousAi: boolean;
  aiCheckIntervalSeconds: number;
  enableBrowserMonitoring: boolean;
  requireFullscreen: boolean;
  allowReconnectResume: boolean;
  maxReconnectGraceSeconds: number;
  autoSubmitOnTimeout: boolean;
  resultReleaseMode: 'IMMEDIATE' | 'AFTER_SESSION_CLOSE' | 'MANUAL_PUBLISH';
  captureEvidenceOnAlert: boolean;
  createdAt: string;
}

export interface BlueprintRule {
  categoryId?: string | null;
  difficulty?: 'EASY' | 'MEDIUM' | 'HARD' | '' | null;
  count: number;
  pointsEach?: number | null;
}

export interface ExamTemplateItem {
  id: string;
  subjectId: string;
  name: string;
  rules: BlueprintRule[];
  defaultDurationMinutes: number;
  status: string;
  createdAt: string;
}

export interface ExamSummaryItem {
  id: string;
  subjectId: string;
  code: string;
  title: string;
  description: string | null;
  currentVersionNo: number;
  currentVersionStatus: 'DRAFT' | 'PUBLISHED' | 'SUPERSEDED';
  publishedVersionId: string | null;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  durationMinutes: number;
  totalPoints: number;
  passingScore: number;
  variantCount: number;
  questionCount: number;
  policyId: string | null;
  ownerId: string;
  createdAt: string;
  updatedAt: string;
}

export interface ExamVersionSummary {
  id: string;
  versionNo: number;
  titleSnapshot: string;
  durationMinutes: number;
  totalPoints: number;
  passingScore: number;
  shuffleQuestions: boolean;
  shuffleOptions: boolean;
  variantCount: number;
  policyId: string | null;
  status: 'DRAFT' | 'PUBLISHED' | 'SUPERSEDED';
  publishedAt: string | null;
  createdAt: string;
}

export interface ExamOptionView {
  id: string;
  sourceOptionId: string;
  labelSnapshot: string;
  correct: boolean;
  displayOrder: number;
}

export interface ExamQuestionView {
  id: string;
  sourceQuestionId: string;
  sourceQuestionVersionId: string;
  contentSnapshot: string;
  explanationSnapshot: string | null;
  questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
  points: number;
  displayOrder: number;
  variantCode: string;
  options: ExamOptionView[];
  attachments: QuestionAttachmentView[];
}

export interface ExamDetail {
  id: string;
  subjectId: string;
  code: string;
  title: string;
  description: string | null;
  currentVersionNo: number;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  ownerId: string;
  activeVersion: ExamVersionSummary;
  policy: ExamPolicyItem | null;
  variants: string[];
  questions: ExamQuestionView[];
  versions: ExamVersionSummary[];
  createdAt: string;
  updatedAt: string;
}

export interface VersionCompareResult {
  examId: string;
  fromVersionNo: number;
  toVersionNo: number;
  metadataDiffs: { field: string; fromValue: string; toValue: string }[];
  questionDiffs: {
    sourceQuestionId: string;
    changeType: 'ADDED' | 'REMOVED' | 'MODIFIED' | 'UNCHANGED';
    fromContent: string | null;
    toContent: string | null;
    fromPoints: number | null;
    toPoints: number | null;
    summary: string;
  }[];
}

export interface StudentExamPreview {
  examId: string;
  code: string;
  title: string;
  versionNo: number;
  variantCode: string;
  durationMinutes: number;
  totalPoints: number;
  questions: {
    questionItemId: string;
    content: string;
    questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
    points: number;
    displayOrder: number;
    options: { optionId: string; label: string; displayOrder: number }[];
    attachments: QuestionAttachmentView[];
  }[];
}

export interface CreateExamPayload {
  subjectId: string;
  code: string;
  title: string;
  description?: string;
  durationMinutes: number;
  passingScore: number;
  shuffleQuestions: boolean;
  shuffleOptions: boolean;
  variantCount: number;
  policyId?: string | null;
  templateId?: string | null;
  questionItems?: { questionId: string; points?: number }[];
  blueprintRules?: BlueprintRule[];
}

export interface UpdateExamPayload {
  title: string;
  description?: string;
  durationMinutes: number;
  passingScore: number;
  shuffleQuestions: boolean;
  shuffleOptions: boolean;
  variantCount: number;
  policyId?: string | null;
  questionItems?: { questionId: string; points?: number }[];
  blueprintRules?: BlueprintRule[];
}

export const examsApi = {
  async listPolicies(): Promise<ExamPolicyItem[]> {
    return (await http.get<ExamPolicyItem[]>('/exam-policies')).data;
  },
  async createPolicy(payload: Omit<ExamPolicyItem, 'id' | 'createdAt'>): Promise<ExamPolicyItem> {
    return (await http.post<ExamPolicyItem>('/exam-policies', payload)).data;
  },
  async listTemplates(subjectId?: string): Promise<ExamTemplateItem[]> {
    return (
      await http.get<ExamTemplateItem[]>('/exam-templates', {
        params: subjectId ? { subjectId } : undefined,
      })
    ).data;
  },
  async createTemplate(payload: {
    subjectId: string;
    name: string;
    rules: BlueprintRule[];
    defaultDurationMinutes: number;
  }): Promise<ExamTemplateItem> {
    return (await http.post<ExamTemplateItem>('/exam-templates', payload)).data;
  },
  async search(params: {
    subjectId?: string;
    status?: string;
    q?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<ExamSummaryItem>> {
    return (await http.get<PageResponse<ExamSummaryItem>>('/exams', { params })).data;
  },
  async getDetail(id: string, versionNo?: number, variantCode?: string): Promise<ExamDetail> {
    return (
      await http.get<ExamDetail>(`/exams/${id}`, {
        params: { versionNo, variantCode },
      })
    ).data;
  },
  async create(payload: CreateExamPayload): Promise<ExamDetail> {
    return (await http.post<ExamDetail>('/exams', payload)).data;
  },
  async update(id: string, payload: UpdateExamPayload): Promise<ExamDetail> {
    return (await http.put<ExamDetail>(`/exams/${id}`, payload)).data;
  },
  async publish(id: string, reason?: string): Promise<ExamDetail> {
    return (await http.post<ExamDetail>(`/exams/${id}/publish`, { reason })).data;
  },
  async createNewVersion(id: string, payload: { refreshFromQuestionBank: boolean; reason?: string }): Promise<ExamDetail> {
    return (await http.post<ExamDetail>(`/exams/${id}/versions`, payload)).data;
  },
  async compareVersions(id: string, fromVersion: number, toVersion: number): Promise<VersionCompareResult> {
    return (
      await http.get<VersionCompareResult>(`/exams/${id}/versions/compare`, {
        params: { fromVersion, toVersion },
      })
    ).data;
  },
  async studentPreview(id: string, versionNo?: number, variantCode?: string): Promise<StudentExamPreview> {
    return (
      await http.get<StudentExamPreview>(`/exams/${id}/preview/student`, {
        params: { versionNo, variantCode },
      })
    ).data;
  },
  async clone(id: string, payload?: { newCode?: string; newTitle?: string }): Promise<ExamDetail> {
    return (await http.post<ExamDetail>(`/exams/${id}/clone`, payload ?? {})).data;
  },
  async archive(id: string, reason: string): Promise<ExamSummaryItem> {
    return (await http.patch<ExamSummaryItem>(`/exams/${id}/archive`, { reason })).data;
  },
};

