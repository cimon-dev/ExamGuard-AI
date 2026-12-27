import { http } from '@/lib/http';

export interface ScoreBucket {
  label: string;
  count: number;
}

export interface OptionSelectionStat {
  optionId: string;
  label: string;
  correct: boolean;
  selectedCount: number;
  selectionRate: number;
}

export interface QuestionAnalyticsItem {
  examVersionQuestionId: string;
  displayOrder: number;
  content: string;
  maxPoints: number;
  answeredCount: number;
  correctCount: number;
  difficultyIndex: number;
  optionStats: OptionSelectionStat[];
}

export interface ExamAnalyticsReport {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  sessionStatus: string;
  registeredCount: number;
  attendedCount: number;
  submittedCount: number;
  autoSubmittedCount: number;
  completionRate: number;
  meanScore: number;
  medianScore: number;
  minScore: number;
  maxScore: number;
  passCount: number;
  failCount: number;
  passRate: number;
  avgDurationSeconds: number;
  scoreDistribution: ScoreBucket[];
  questionStats: QuestionAnalyticsItem[];
}

export interface ProctoringAnalyticsReport {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  rawEventsTotal: number;
  rawEventsBySource: Record<string, number>;
  rawEventsByType: Record<string, number>;
  alertsTotal: number;
  alertsByType: Record<string, number>;
  alertsBySeverity: Record<string, number>;
  alertsByStatus: Record<string, number>;
  reviewedIncidentsTotal: number;
  incidentsByStatus: Record<string, number>;
  incidentsByType: Record<string, number>;
  livenessSummary: {
    totalChecks: number;
    verifiedCount: number;
    retryOrMismatchCount: number;
    manualReviewCount: number;
    serviceUnavailableCount: number;
  };
}

export interface RecoveryAnalyticsReport {
  sessionId: string;
  sessionCode: string;
  sessionTitle: string;
  totalIncidents: number;
  openIncidents: number;
  resolvedOrClosedIncidents: number;
  incidentsByType: Record<string, number>;
  totalRecoveryActions: number;
  successfulRecoveryActions: number;
  recoverySuccessRate: number;
  recoveryByType: Record<string, number>;
  mttrMinutes: number;
  resumeCount: number;
  resetCount: number;
  voidCount: number;
  extendCount: number;
}

export type ReportExportType = 'EXAM_RESULTS' | 'PROCTORING_SUMMARY' | 'RECOVERY_REPORT' | 'AUDIT_EXPORT';
export type ReportExportFormat = 'CSV' | 'XLSX' | 'PDF';

export interface ReportExportView {
  id: string;
  reportType: ReportExportType;
  format: ReportExportFormat;
  status: 'PENDING' | 'READY' | 'FAILED';
  createdAt: string;
  completedAt: string | null;
  downloadUrl: string;
}

export const reportsApi = {
  async getExamReport(sessionId: string): Promise<ExamAnalyticsReport> {
    return (await http.get<ExamAnalyticsReport>(`/reports/sessions/${sessionId}/exam`)).data;
  },
  async getProctoringReport(sessionId: string): Promise<ProctoringAnalyticsReport> {
    return (await http.get<ProctoringAnalyticsReport>(`/reports/sessions/${sessionId}/proctoring`)).data;
  },
  async getRecoveryReport(sessionId: string): Promise<RecoveryAnalyticsReport> {
    return (await http.get<RecoveryAnalyticsReport>(`/reports/sessions/${sessionId}/recovery`)).data;
  },
  async listExports(): Promise<ReportExportView[]> {
    return (await http.get<ReportExportView[]>('/reports/exports')).data;
  },
  async createExport(payload: {
    reportType: ReportExportType;
    format: ReportExportFormat;
    sessionId?: string;
  }): Promise<ReportExportView> {
    return (await http.post<ReportExportView>('/reports/exports', payload)).data;
  },
  async downloadExport(exportItem: ReportExportView): Promise<void> {
    const res = await http.get<Blob>(`/reports/exports/${exportItem.id}/download`, {
      responseType: 'blob',
    });
    const ext = exportItem.format.toLowerCase();
    const url = URL.createObjectURL(res.data);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${exportItem.reportType.toLowerCase()}-${exportItem.id.slice(0, 8)}.${ext}`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },
};

