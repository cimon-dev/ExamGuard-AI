import type { PageResponse } from '@/features/questions/questions.api';
import { http } from '@/lib/http';

export type IncidentStatus =
  | 'OPEN'
  | 'ACKNOWLEDGED'
  | 'IN_PROGRESS'
  | 'WAITING_STUDENT'
  | 'WAITING_TEACHER'
  | 'WAITING_SYSTEM'
  | 'RESOLVED'
  | 'CLOSED'
  | 'REOPENED';

export type IncidentSeverity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';

export interface IncidentSummaryItem {
  id: string;
  sessionId: string;
  sessionCode: string | null;
  attemptId: string | null;
  studentId: string | null;
  studentName: string | null;
  incidentType: string;
  severity: IncidentSeverity;
  status: IncidentStatus;
  summary: string;
  currentAssigneeId: string | null;
  currentAssigneeName: string | null;
  openedAt: string;
  resolvedAt: string | null;
  closedAt: string | null;
  updatedAt: string;
}

export interface IncidentEventItem {
  id: string;
  eventType: string;
  note: string | null;
  evidenceAssetId: string | null;
  actorId: string | null;
  actorName: string;
  createdAt: string;
}

export interface IncidentAssignmentItem {
  id: string;
  assigneeId: string;
  assigneeName: string;
  assignedBy: string | null;
  assignedAt: string;
  unassignedAt: string | null;
}

export interface RecoveryActionItem {
  id: string;
  incidentId: string | null;
  attemptId: string;
  recoveryType: string;
  outcome: string;
  details: Record<string, unknown>;
  actorId: string;
  actorName: string;
  createdAt: string;
}

export interface IncidentDetailResponse {
  summary: IncidentSummaryItem;
  description: string | null;
  resolutionSummary: string | null;
  events: IncidentEventItem[];
  assignments: IncidentAssignmentItem[];
  recoveryActions: RecoveryActionItem[];
}

export const incidentsApi = {
  async search(params: {
    sessionId?: string;
    status?: string;
    severity?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<IncidentSummaryItem>> {
    return (await http.get<PageResponse<IncidentSummaryItem>>('/incidents', { params })).data;
  },
  async getDetail(id: string): Promise<IncidentDetailResponse> {
    return (await http.get<IncidentDetailResponse>(`/incidents/${id}`)).data;
  },
  async create(payload: {
    sessionId: string;
    attemptId?: string | null;
    studentId?: string | null;
    incidentType: string;
    severity: IncidentSeverity;
    summary: string;
    description?: string;
  }): Promise<IncidentDetailResponse> {
    return (await http.post<IncidentDetailResponse>('/incidents', payload)).data;
  },
  async assign(id: string, assigneeId: string, note?: string): Promise<IncidentDetailResponse> {
    return (await http.post<IncidentDetailResponse>(`/incidents/${id}/assign`, { assigneeId, note })).data;
  },
  async transition(id: string, targetStatus: IncidentStatus, note: string): Promise<IncidentDetailResponse> {
    return (await http.post<IncidentDetailResponse>(`/incidents/${id}/transition`, { targetStatus, note })).data;
  },
  async addNote(id: string, note: string): Promise<IncidentDetailResponse> {
    return (await http.post<IncidentDetailResponse>(`/incidents/${id}/notes`, { note })).data;
  },
};
