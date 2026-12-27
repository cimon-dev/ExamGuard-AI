import { http } from '@/lib/http';

export interface SystemSettingItem {
  key: string;
  value: string | number | boolean;
  category: string;
  description: string | null;
  updatedBy: string | null;
  updatedAt: string;
}

export interface ServiceComponentHealth {
  name: string;
  status: 'UP' | 'DOWN' | 'DEGRADED';
  latencyMs: number;
  detail: string;
}

export interface BackgroundJobLogItem {
  id: string;
  jobName: string;
  startedAt: string;
  finishedAt: string | null;
  status: 'RUNNING' | 'SUCCESS' | 'FAILED';
  processedCount: number;
  summary: Record<string, unknown> | null;
  errorCode: string | null;
}

export interface SystemHealthOverview {
  overallStatus: string;
  checkedAt: string;
  services: ServiceComponentHealth[];
  recentJobs: BackgroundJobLogItem[];
}

export const systemApi = {
  async listSettings(): Promise<SystemSettingItem[]> {
    return (await http.get<SystemSettingItem[]>('/admin/settings')).data;
  },
  async updateSetting(key: string, value: string | number | boolean, reason: string): Promise<SystemSettingItem> {
    return (await http.put<SystemSettingItem>(`/admin/settings/${encodeURIComponent(key)}`, { value, reason })).data;
  },
  async getHealth(): Promise<SystemHealthOverview> {
    return (await http.get<SystemHealthOverview>('/admin/health')).data;
  },
  async runRetentionNow(reason: string): Promise<{ evidencePurged: number; faceProfilesPurged: number; completedAt: string }> {
    return (await http.post('/admin/retention/run', { reason })).data;
  },
};

