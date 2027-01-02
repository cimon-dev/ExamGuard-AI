import { http } from '@/lib/http';
import type { PageResponse } from '@/features/questions/questions.api';

export type SessionStatus = 'DRAFT' | 'SCHEDULED' | 'READY' | 'LIVE' | 'PAUSED' | 'CLOSED' | 'CANCELLED' | 'ARCHIVED';

export interface SessionSummaryItem {
  id: string;
  classId: string | null;
  examVersionId: string;
  examTitle: string;
  examVersionNo: number;
  code: string;
  title: string;
  checkinOpenAt: string;
  startsAt: string;
  endsAt: string;
  durationMinutes: number;
  gracePeriodSeconds: number;
  maxAttempts: number;
  status: SessionStatus;
  activePolicyVersionNo: number;
  studentCount: number;
  createdBy: string;
  createdAt: string;
}

export interface SessionStudentItem {
  studentId: string;
  username: string;
  fullName: string;
  studentCode: string | null;
  accessStatus: 'ALLOWED' | 'LOCKED' | 'REMOVED' | 'RETAKE_GRANTED';
  assignedVariantCode: string;
  assignedAt: string;
  latestAttemptId: string | null;
  latestAttemptStatus: string | null;
}

export interface SessionProctorItem {
  userId: string;
  username: string;
  fullName: string;
  roleType: 'TEACHER' | 'PROCTOR';
  canExtendTime: boolean;
  canPauseResume: boolean;
}

export interface SessionDetail {
  summary: SessionSummaryItem;
  students: SessionStudentItem[];
  proctors: SessionProctorItem[];
  policyVersions: {
    versionNo: number;
    policySnapshot: Record<string, unknown>;
    changeReason: string | null;
    changedBy: string;
    createdAt: string;
  }[];
}

export interface StudentSessionCardItem {
  sessionId: string;
  code: string;
  title: string;
  examTitle: string;
  checkinOpenAt: string;
  startsAt: string;
  endsAt: string;
  durationMinutes: number;
  sessionStatus: SessionStatus;
  accessStatus: SessionStudentItem['accessStatus'];
  assignedVariantCode: string;
  requireFaceVerification: boolean;
  requireLiveness: boolean;
  latestAttemptId: string | null;
  latestAttemptStatus: string | null;
  latestSubmittedAt: string | null;
  /** Lượt đã nộp gần nhất, kể cả khi thí sinh đã vào thêm lượt khác. */
  latestSubmittedAttemptId: string | null;
  /** Còn lượt đang làm dở hoặc còn được vào thi. */
  attemptAvailable: boolean;
}

export interface SessionQuestionRef {
  sourceQuestionId: string;
  displayOrder: number;
  contentSnapshot: string;
  points: number;
  options: { sourceOptionId: string; labelSnapshot: string; correct: boolean }[];
}

export interface ResultSummaryItem {
  resultId: string;
  attemptId: string;
  studentId: string;
  username: string;
  fullName: string;
  studentCode: string | null;
  attemptStatus: string;
  submissionType: string | null;
  submittedAt: string | null;
  rawScore: number;
  finalScore: number;
  maxScore: number;
  passed: boolean;
  published: boolean;
  publishedAt: string | null;
  currentRevisionNo: number;
}

export interface SessionResultsResponse {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  totalResults: number;
  publishedCount: number;
  averageScore: number;
  questions: SessionQuestionRef[];
  results: ResultSummaryItem[];
}

export interface ResultRevisionItem {
  id: string;
  revisionNo: number;
  previousScore: number;
  newScore: number;
  adjustmentType: string;
  reason: string;
  /** null = re-graded by the server after an automatic submission */
  changedBy: string | null;
  createdAt: string;
}

export const sessionsApi = {
  async search(params: { status?: string; q?: string; page?: number; size?: number }): Promise<PageResponse<SessionSummaryItem>> {
    return (await http.get<PageResponse<SessionSummaryItem>>('/sessions', { params })).data;
  },
  async getDetail(id: string): Promise<SessionDetail> {
    return (await http.get<SessionDetail>(`/sessions/${id}`)).data;
  },
  async create(payload: {
    classId?: string | null;
    examVersionId: string;
    code: string;
    title: string;
    checkinOpenAt: string;
    startsAt: string;
    endsAt: string;
    durationMinutes: number;
    gracePeriodSeconds?: number;
    maxAttempts?: number;
    policyId?: string | null;
    studentIds?: string[];
  }): Promise<SessionDetail> {
    return (await http.post<SessionDetail>('/sessions', payload)).data;
  },
  async assignStudents(sessionId: string, payload: { classId?: string | null; studentIds?: string[] }): Promise<SessionDetail> {
    return (await http.post<SessionDetail>(`/sessions/${sessionId}/students`, payload)).data;
  },
  async removeStudent(sessionId: string, studentId: string): Promise<void> {
    await http.delete(`/sessions/${sessionId}/students/${studentId}`);
  },
  async assignProctor(
    sessionId: string,
    payload: { userId: string; roleType: 'TEACHER' | 'PROCTOR'; canExtendTime: boolean; canPauseResume: boolean },
  ): Promise<SessionDetail> {
    return (await http.post<SessionDetail>(`/sessions/${sessionId}/proctors`, payload)).data;
  },
  async transition(sessionId: string, targetStatus: SessionStatus, reason?: string): Promise<SessionSummaryItem> {
    return (await http.post<SessionSummaryItem>(`/sessions/${sessionId}/transition`, { targetStatus, reason })).data;
  },
  async listMyStudentSessions(): Promise<StudentSessionCardItem[]> {
    return (await http.get<StudentSessionCardItem[]>('/student/sessions')).data;
  },
  async getResults(sessionId: string): Promise<SessionResultsResponse> {
    return (await http.get<SessionResultsResponse>(`/sessions/${sessionId}/results`)).data;
  },
  async publishResults(sessionId: string, reason?: string): Promise<{ sessionId: string; newlyPublished: number }> {
    return (await http.post<{ sessionId: string; newlyPublished: number }>(`/sessions/${sessionId}/results/publish`, { reason })).data;
  },
  async recalculate(
    sessionId: string,
    payload: {
      sourceQuestionId: string;
      adjustmentType: 'EXCLUDE_QUESTION' | 'AWARD_ALL' | 'MULTI_CORRECT';
      acceptedSourceOptionIds?: string[];
      reason: string;
    },
  ): Promise<{ sessionId: string; affectedResults: number; adjustmentType: string }> {
    return (
      await http.post<{ sessionId: string; affectedResults: number; adjustmentType: string }>(
        `/sessions/${sessionId}/results/recalculate`,
        payload,
      )
    ).data;
  },
  async listRevisions(resultId: string): Promise<ResultRevisionItem[]> {
    return (await http.get<ResultRevisionItem[]>(`/results/${resultId}/revisions`)).data;
  },
};

