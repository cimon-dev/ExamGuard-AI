import { Client } from '@stomp/stompjs';
import type { IncidentSummaryItem, RecoveryActionItem } from '@/features/incidents/incidents.api';
import { http } from '@/lib/http';
import { refreshConnectToken } from '@/lib/stomp';

export interface ControlCounters {
  totalStudents: number;
  notStarted: number;
  authenticating: number;
  ready: number;
  inProgress: number;
  interrupted: number;
  reconnecting: number;
  paused: number;
  requiresReview: number;
  submitted: number;
  autoSubmitted: number;
  openAlerts: number;
  openIncidents: number;
}

export interface ControlStudentRow {
  studentId: string;
  username: string;
  fullName: string;
  studentCode: string | null;
  accessStatus: string;
  assignedVariantCode: string | null;
  attemptId: string | null;
  attemptNo: number | null;
  attemptStatus: string;
  remainingSeconds: number;
  connectionState: 'ONLINE' | 'STALE' | 'OFFLINE';
  riskScore: number;
  openAlertCount: number;
  openIncidentCount: number;
  lastHeartbeatAt: string | null;
  deadlineAt: string | null;
  reverifyRequestedAt: string | null;
}

export interface SessionControlDashboardResponse {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  sessionStatus: string;
  examVersionId: string;
  /** The actor may decide the outcome of attempts; an assigned proctor may not. */
  canManage: boolean;
  canExtendTime: boolean;
  canPauseResume: boolean;
  counters: ControlCounters;
  students: ControlStudentRow[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export interface AnswerInspectionItem {
  examVersionQuestionId: string;
  displayOrder: number;
  content: string;
  selectedLabels: string[];
  answerVersion: number;
  savedAt: string | null;
}

export interface SnapshotItem {
  id: string;
  snapshotType: string;
  answerCount: number;
  timerSnapshot: Record<string, unknown>;
  createdAt: string;
}

export interface ExtensionItem {
  id: string;
  scope: string;
  addedMinutes: number;
  oldDeadlineAt: string | null;
  newDeadlineAt: string | null;
  reason: string;
  actorName: string;
  createdAt: string;
}

export interface InterventionItem {
  id: string;
  actionType: string;
  reason: string;
  beforeState: Record<string, unknown> | null;
  afterState: Record<string, unknown> | null;
  actorName: string;
  incidentId: string | null;
  createdAt: string;
}

export interface AttemptControlDetailResponse {
  attemptId: string;
  sessionId: string;
  studentId: string;
  studentName: string;
  studentCode: string | null;
  attemptNo: number;
  previousAttemptId: string | null;
  status: string;
  startedAt: string | null;
  deadlineAt: string | null;
  remainingSeconds: number;
  extendedSeconds: number;
  accumulatedPauseSeconds: number;
  riskScore: number;
  reverifyRequestedAt: string | null;
  answers: AnswerInspectionItem[];
  snapshots: SnapshotItem[];
  extensions: ExtensionItem[];
  interventions: InterventionItem[];
  incidents: IncidentSummaryItem[];
  recoveryActions: RecoveryActionItem[];
}

export interface StudentControlCommandMessage {
  command:
    | 'TIMER_UPDATED'
    | 'ATTEMPT_PAUSED'
    | 'ATTEMPT_RESUMED'
    | 'FORCE_SUBMITTED'
    | 'ATTEMPT_RESET'
    | 'ATTEMPT_VOIDED'
    | 'ATTEMPT_RESHUFFLED'
    | 'FORCE_REVERIFY'
    | 'REVERIFY_CLOSED'
    | 'ANSWERS_RESTORED'
    | 'TEACHER_MESSAGE'
    | 'ACCESS_LOCKED'
    | 'ACCESS_UNLOCKED';
  attemptId: string;
  status: string;
  deadlineAt: string | null;
  remainingSeconds: number | null;
  message: string | null;
  newAttemptId: string | null;
  serverNow: string;
}

export const controlApi = {
  async getSessionControl(
    sessionId: string,
    params: { status?: string; q?: string; page?: number; size?: number },
  ): Promise<SessionControlDashboardResponse> {
    return (await http.get<SessionControlDashboardResponse>(`/sessions/${sessionId}/control`, { params })).data;
  },
  async getAttemptDetail(attemptId: string): Promise<AttemptControlDetailResponse> {
    return (await http.get<AttemptControlDetailResponse>(`/attempts/${attemptId}/control-detail`)).data;
  },
  async extendAttemptTime(attemptId: string, minutes: number, reason: string, incidentId?: string): Promise<ExtensionItem> {
    return (await http.post<ExtensionItem>(`/attempts/${attemptId}/extend-time`, { minutes, reason, incidentId })).data;
  },
  async extendSessionTime(
    sessionId: string,
    minutes: number,
    scope: 'SESSION' | 'GROUP',
    reason: string,
    attemptIds?: string[],
  ): Promise<{ sessionId: string; affectedAttempts: number; addedMinutes: number }> {
    return (
      await http.post(`/sessions/${sessionId}/extend-time`, {
        minutes,
        scope,
        attemptIds,
        reason,
      })
    ).data;
  },
  async pauseAttempt(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/pause`, { reason, incidentId });
  },
  async resumeAttempt(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/resume`, { reason, incidentId });
  },
  async forceSubmitAttempt(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/force-submit`, { reason, incidentId });
  },
  async restoreSnapshot(attemptId: string, snapshotId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/restore-snapshot`, { snapshotId, reason, incidentId });
  },
  async resetAttempt(
    attemptId: string,
    voidOldAttempt: boolean,
    reason: string,
    incidentId?: string,
  ): Promise<{ oldAttemptId: string; newAttemptId: string; newAttemptNo: number }> {
    return (await http.post(`/attempts/${attemptId}/reset`, { voidOldAttempt, reason, incidentId })).data;
  },
  async voidAttempt(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/void`, { reason, incidentId });
  },
  async reopenAttempt(attemptId: string, extraMinutes: number, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/reopen`, { extraMinutes, reason, incidentId });
  },
  async grantRetake(sessionId: string, studentId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/sessions/${sessionId}/students/${studentId}/retake`, { reason, incidentId });
  },
  async reshuffleAttempt(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/reshuffle`, { reason, incidentId });
  },
  async reissueExam(
    attemptId: string,
    targetExamVersionId: string,
    reason: string,
    incidentId?: string,
  ): Promise<{ oldAttemptId: string; newAttemptId: string; newAttemptNo: number }> {
    return (await http.post(`/attempts/${attemptId}/reissue-exam`, { targetExamVersionId, reason, incidentId })).data;
  },
  async requestReverification(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/request-reverification`, { reason, incidentId });
  },
  async confirmIdentity(attemptId: string, reason: string, incidentId?: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/confirm-identity`, { reason, incidentId });
  },
  async sendMessage(attemptId: string, message: string, reason: string): Promise<void> {
    await http.post(`/attempts/${attemptId}/message`, { message, reason });
  },
  async setStudentAccess(sessionId: string, studentId: string, action: 'LOCK' | 'UNLOCK', reason: string): Promise<void> {
    await http.post(`/sessions/${sessionId}/students/${studentId}/access`, { action, reason });
  },
};

export function createControlSessionStompClient(params: {
  accessToken: string;
  sessionId: string;
  onConnected: () => void;
  onDisconnected: () => void;
  onUpdate: () => void;
}): Client {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const brokerURL = `${protocol}//${window.location.host}/ws`;

  const client = new Client({
    brokerURL,
    connectHeaders: {
      Authorization: `Bearer ${params.accessToken}`,
    },
    beforeConnect: refreshConnectToken,
    reconnectDelay: 4000,
    heartbeatIncoming: 15000,
    heartbeatOutgoing: 15000,
    onConnect: () => {
      params.onConnected();
      client.subscribe(`/topic/sessions/${params.sessionId}/student-status`, () => params.onUpdate());
      client.subscribe(`/topic/sessions/${params.sessionId}/alerts`, () => params.onUpdate());
      client.subscribe(`/topic/sessions/${params.sessionId}/incidents`, () => params.onUpdate());
    },
    onDisconnect: () => params.onDisconnected(),
    onWebSocketClose: () => params.onDisconnected(),
  });
  return client;
}

export function createAttemptControlStompClient(params: {
  accessToken: string;
  attemptId: string;
  onCommand: (cmd: StudentControlCommandMessage) => void;
}): Client {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const brokerURL = `${protocol}//${window.location.host}/ws`;

  const client = new Client({
    brokerURL,
    connectHeaders: {
      Authorization: `Bearer ${params.accessToken}`,
    },
    beforeConnect: refreshConnectToken,
    reconnectDelay: 3000,
    heartbeatIncoming: 15000,
    heartbeatOutgoing: 15000,
    onConnect: () => {
      client.subscribe(`/topic/attempts/${params.attemptId}/control`, (frame) => {
        try {
          params.onCommand(JSON.parse(frame.body) as StudentControlCommandMessage);
        } catch {
          // Ignore malformed frame
        }
      });
    },
  });
  return client;
}

