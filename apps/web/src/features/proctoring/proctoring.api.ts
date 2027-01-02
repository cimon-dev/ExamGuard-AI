import { Client, type IMessage } from '@stomp/stompjs';
import { http } from '@/lib/http';
import { refreshConnectToken } from '@/lib/stomp';

export type SeverityLevel = 'INFO' | 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type AlertStatus = 'OPEN' | 'ACKNOWLEDGED' | 'FALSE_POSITIVE' | 'CONFIRMED_REVIEW';
export type ReviewDecision = 'FALSE_POSITIVE' | 'NORMAL' | 'NEEDS_FOLLOWUP' | 'ESCALATE_INCIDENT';

export interface BrowserEventPayload {
  eventType: string;
  clientTimestamp: string;
  durationMs?: number;
  sequenceNo: number;
  metadata?: Record<string, unknown>;
}

export interface BrowserEventsBatchResponse {
  attemptId: string;
  acceptedCount: number;
  deduplicatedCount: number;
  alertsTriggered: number;
  currentRiskScore: number;
  serverNow: string;
}

export interface AiFrameResponse {
  attemptId: string;
  status: 'OK' | 'NO_FACE' | 'MULTIPLE_FACES' | 'OBSTRUCTED' | 'UNREADABLE_FRAME' | 'SERVICE_UNAVAILABLE';
  faceCount: number;
  identityMatched: boolean | null;
  confirmationRequired: boolean;
  alertCreated: boolean;
  currentRiskScore: number;
  latencyMs: number;
  serverNow: string;
}

export interface ProctorSessionItem {
  sessionId: string;
  code: string;
  title: string;
  examTitle: string;
  status: string;
  startsAt: string;
  endsAt: string;
  studentCount: number;
  activeAttemptCount: number;
  openAlertCount: number;
}

export interface MonitoredStudentItem {
  studentId: string;
  username: string;
  fullName: string;
  studentCode: string | null;
  assignedVariantCode: string;
  attemptId: string | null;
  attemptStatus: string;
  startedAt: string | null;
  deadlineAt: string | null;
  lastHeartbeatAt: string | null;
  riskScore: number;
  openAlertCount: number;
  latestSignalType: string | null;
  latestSignalAt: string | null;
}

export interface AlertView {
  id: string;
  attemptId: string;
  alertType: string;
  severity: SeverityLevel;
  signalCount: number;
  riskContribution: number;
  explanation: Record<string, unknown>;
  status: AlertStatus;
  firstSeenAt: string;
  lastSeenAt: string;
  evidenceAssetId: string | null;
}

export interface EventView {
  id: string;
  source: 'BROWSER' | 'AI_CONTINUOUS' | 'SYSTEM';
  eventType: string;
  severity: SeverityLevel;
  clientTimestamp: string | null;
  serverTimestamp: string;
  durationMs: number | null;
  sequenceNo: number | null;
  metadata: Record<string, unknown>;
  evidenceAssetId: string | null;
}

export interface ReviewView {
  id: string;
  alertId: string | null;
  reviewerId: string;
  reviewerName: string;
  decision: ReviewDecision;
  note: string;
  createdAt: string;
}

export interface SessionMonitorResponse {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  sessionStatus: string;
  inProgressCount: number;
  submittedCount: number;
  requiresReviewCount: number;
  openAlertCount: number;
  students: MonitoredStudentItem[];
  recentAlerts: AlertView[];
}

export interface AttemptTimelineResponse {
  attemptId: string;
  sessionId: string;
  studentId: string;
  studentName: string;
  studentCode: string | null;
  attemptStatus: string;
  riskScore: number;
  alerts: AlertView[];
  events: EventView[];
  reviews: ReviewView[];
}

export interface RealtimeAlertMessage {
  type: 'ALERT_UPSERT' | 'ALERT_REVIEWED';
  sessionId: string;
  attemptId: string;
  studentId: string;
  studentName: string;
  riskScore: number;
  alert: AlertView;
  timestamp: string;
}

export interface RealtimeStudentStatusMessage {
  sessionId: string;
  attemptId: string;
  studentId: string;
  attemptStatus: string;
  riskScore: number;
  openAlertCount: number;
  latestSignalType: string | null;
  timestamp: string;
}

export const proctoringApi = {
  async sendEventsBatch(attemptId: string, events: BrowserEventPayload[]): Promise<BrowserEventsBatchResponse> {
    return (await http.post<BrowserEventsBatchResponse>(`/proctoring/attempts/${attemptId}/events/batch`, { events })).data;
  },
  async sendAiFrame(attemptId: string, imageBase64: string, triggerReason?: string): Promise<AiFrameResponse> {
    return (
      await http.post<AiFrameResponse>(`/proctoring/attempts/${attemptId}/ai-frame`, {
        imageBase64,
        triggerReason,
      })
    ).data;
  },
  async listMonitorableSessions(): Promise<ProctorSessionItem[]> {
    return (await http.get<ProctorSessionItem[]>('/proctoring/sessions')).data;
  },
  async getSessionMonitor(sessionId: string): Promise<SessionMonitorResponse> {
    return (await http.get<SessionMonitorResponse>(`/proctoring/sessions/${sessionId}/monitor`)).data;
  },
  async getAttemptTimeline(attemptId: string): Promise<AttemptTimelineResponse> {
    return (await http.get<AttemptTimelineResponse>(`/proctoring/attempts/${attemptId}/timeline`)).data;
  },
  async reviewAlert(alertId: string, decision: ReviewDecision, note: string): Promise<AlertView> {
    return (await http.post<AlertView>(`/proctoring/alerts/${alertId}/review`, { decision, note })).data;
  },
  async getEvidenceAccessUrl(evidenceId: string): Promise<{ evidenceId: string; url: string; expiresAt: string; mimeType: string }> {
    return (await http.get(`/evidence/${evidenceId}/access-url`)).data;
  },
};

export function createSessionStompClient(params: {
  accessToken: string;
  sessionId: string;
  onConnected: () => void;
  onDisconnected: () => void;
  onAlert: (msg: RealtimeAlertMessage) => void;
  onStudentStatus: (msg: RealtimeStudentStatusMessage) => void;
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
      client.subscribe(`/topic/sessions/${params.sessionId}/alerts`, (frame: IMessage) => {
        try {
          params.onAlert(JSON.parse(frame.body) as RealtimeAlertMessage);
        } catch {
          // Ignore malformed frame
        }
      });
      client.subscribe(`/topic/sessions/${params.sessionId}/student-status`, (frame: IMessage) => {
        try {
          params.onStudentStatus(JSON.parse(frame.body) as RealtimeStudentStatusMessage);
        } catch {
          // Ignore malformed frame
        }
      });
    },
    onWebSocketClose: () => {
      params.onDisconnected();
    },
    onStompError: () => {
      params.onDisconnected();
    },
  });

  client.activate();
  return client;
}
