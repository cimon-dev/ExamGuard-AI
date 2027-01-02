import { http } from '@/lib/http';
import type { QuestionAttachmentView } from '@/features/questions/questions.api';

export interface AttemptState {
  attemptId: string;
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  attemptNo: number;
  status: string;
  requireFaceVerification: boolean;
  allowBackNavigation: boolean;
  allowReviewBeforeSubmit: boolean;
  enableBrowserMonitoring: boolean;
  requireFullscreen: boolean;
  enableContinuousAi: boolean;
  aiCheckIntervalSeconds: number;
  serverNow: string;
  startedAt: string | null;
  deadlineAt: string | null;
  remainingSeconds: number;
  duplicateDeviceDetected: boolean;
  sessionStartsAt: string;
  reverifyRequestedAt: string | null;
  reverifyReason: string | null;
}

export interface WorkspaceOption {
  optionId: string;
  label: string;
  displayOrder: number;
}

export interface WorkspaceQuestion {
  examVersionQuestionId: string;
  displayOrder: number;
  content: string;
  questionType: 'SINGLE_CHOICE' | 'MULTIPLE_CHOICE' | 'TRUE_FALSE';
  points: number;
  markedForReview: boolean;
  options: WorkspaceOption[];
  attachments: QuestionAttachmentView[];
}

export interface SavedAnswer {
  examVersionQuestionId: string;
  selectedOptionIds: string[];
  answerVersion: number;
  savedAt: string;
}

export interface AttemptWorkspace {
  attempt: AttemptState;
  questions: WorkspaceQuestion[];
  savedAnswers: Record<string, SavedAnswer>;
}

export interface PendingAnswerOp {
  examVersionQuestionId: string;
  selectedOptionIds: string[];
  idempotencyKey: string;
  clientSequence: number;
  expectedAnswerVersion?: number;
}

export interface StudentAttemptReceipt {
  attemptId: string;
  sessionId: string;
  sessionTitle: string;
  status: string;
  submissionType: string | null;
  startedAt: string | null;
  submittedAt: string | null;
  answeredCount: number;
  totalQuestions: number;
  scorePublished: boolean;
  finalScore: number | null;
  maxScore: number | null;
  passed: boolean | null;
  publishedAt: string | null;
  details: {
    examVersionQuestionId: string;
    displayOrder: number;
    content: string;
    selectedOptionIds: string[];
    correct: boolean;
    earnedPoints: number;
    maxPoints: number;
    gradingNote: string | null;
  }[];
}

function getDeviceFingerprint(): string {
  const key = 'examguard_device_fp';
  try {
    let existing = localStorage.getItem(key);
    if (!existing) {
      existing = `web-${crypto.randomUUID()}`;
      localStorage.setItem(key, existing);
    }
    return existing;
  } catch {
    return 'web-ephemeral';
  }
}

const QUEUE_PREFIX = 'examguard_pending_ops_';
const MAX_PENDING_OPS = 200;

export const pendingAnswerQueue = {
  load(attemptId: string): PendingAnswerOp[] {
    try {
      const raw = localStorage.getItem(QUEUE_PREFIX + attemptId);
      if (!raw) return [];
      const parsed = JSON.parse(raw) as PendingAnswerOp[];
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  },
  enqueue(attemptId: string, op: PendingAnswerOp): PendingAnswerOp[] {
    const current = this.load(attemptId);
    // Keep latest selection per question in the pending queue while preserving order
    const filtered = current.filter((item) => item.examVersionQuestionId !== op.examVersionQuestionId);
    // The replaced operation may have reached the server without us knowing, so the version we expected
    // is no longer certain. Sending it would make the server reject the student's own newest choice.
    const latest = filtered.length < current.length ? { ...op, expectedAnswerVersion: undefined } : op;
    const next = [...filtered, latest].slice(-MAX_PENDING_OPS);
    try {
      localStorage.setItem(QUEUE_PREFIX + attemptId, JSON.stringify(next));
    } catch {
      // Ignore quota errors
    }
    return next;
  },
  removeKeys(attemptId: string, keys: Set<string>): PendingAnswerOp[] {
    const remaining = this.load(attemptId).filter((op) => !keys.has(op.idempotencyKey));
    try {
      if (remaining.length === 0) {
        localStorage.removeItem(QUEUE_PREFIX + attemptId);
      } else {
        localStorage.setItem(QUEUE_PREFIX + attemptId, JSON.stringify(remaining));
      }
    } catch {
      // Ignore
    }
    return remaining;
  },
  clear(attemptId: string): void {
    try {
      localStorage.removeItem(QUEUE_PREFIX + attemptId);
    } catch {
      // Ignore
    }
  },
};

export const attemptsApi = {
  async enterSession(sessionId: string): Promise<AttemptState> {
    return (
      await http.post<AttemptState>(`/sessions/${sessionId}/attempts/enter`, {
        deviceFingerprint: getDeviceFingerprint(),
        browserFamily: navigator.userAgent.slice(0, 60),
      })
    ).data;
  },
  async verifyReady(attemptId: string): Promise<AttemptState> {
    return (await http.post<AttemptState>(`/attempts/${attemptId}/verify-ready`)).data;
  },
  async start(attemptId: string): Promise<AttemptWorkspace> {
    return (
      await http.post<AttemptWorkspace>(`/attempts/${attemptId}/start`, {
        deviceFingerprint: getDeviceFingerprint(),
        browserFamily: navigator.userAgent.slice(0, 60),
      })
    ).data;
  },
  async getWorkspace(attemptId: string): Promise<AttemptWorkspace> {
    return (await http.get<AttemptWorkspace>(`/attempts/${attemptId}/workspace`)).data;
  },
  async heartbeat(attemptId: string): Promise<{
    attemptId: string;
    status: string;
    serverNow: string;
    deadlineAt: string | null;
    remainingSeconds: number;
    reverifyRequestedAt: string | null;
    reverifyReason: string | null;
  }> {
    return (await http.post(`/attempts/${attemptId}/heartbeat`)).data;
  },
  async saveAnswer(attemptId: string, op: PendingAnswerOp): Promise<{
    examVersionQuestionId: string;
    selectedOptionIds: string[];
    answerVersion: number;
    savedAt: string;
    deduplicated: boolean;
    serverNow: string;
  }> {
    return (await http.put(`/attempts/${attemptId}/answers`, op)).data;
  },
  async syncPending(attemptId: string, operations: PendingAnswerOp[]): Promise<{
    serverNow: string;
    remainingSeconds: number;
    attemptStatus: string;
    results: {
      idempotencyKey: string;
      examVersionQuestionId: string;
      outcome: 'SAVED' | 'DEDUPLICATED' | 'CONFLICT';
      answerVersion: number;
      savedAt: string;
    }[];
  }> {
    return (await http.post(`/attempts/${attemptId}/answers/sync`, { operations })).data;
  },
  async markForReview(attemptId: string, examVersionQuestionId: string, markedForReview: boolean): Promise<void> {
    await http.patch(`/attempts/${attemptId}/questions/${examVersionQuestionId}/mark`, { markedForReview });
  },
  async reconnect(attemptId: string): Promise<AttemptWorkspace> {
    return (
      await http.post<AttemptWorkspace>(`/attempts/${attemptId}/reconnect`, {
        deviceFingerprint: getDeviceFingerprint(),
        browserFamily: navigator.userAgent.slice(0, 60),
      })
    ).data;
  },
  async submit(attemptId: string, idempotencyKey?: string): Promise<StudentAttemptReceipt> {
    return (await http.post<StudentAttemptReceipt>(`/attempts/${attemptId}/submit`, { idempotencyKey })).data;
  },
  async getReceipt(attemptId: string): Promise<StudentAttemptReceipt> {
    return (await http.get<StudentAttemptReceipt>(`/attempts/${attemptId}/receipt`)).data;
  },
};

