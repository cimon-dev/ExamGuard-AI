import type { PageResponse } from '@/features/auth/auth.api';
import { http } from '@/lib/http';

export interface AuditLogItem {
  id: string;
  actorId: string | null;
  actorRole: string | null;
  actionCode: string;
  entityType: string;
  entityId: string | null;
  reason: string | null;
  beforeJson: string | null;
  afterJson: string | null;
  ipAddress: string | null;
  traceId: string | null;
  createdAt: string;
}

export const auditApi = {
  async list(params: { actionCode?: string; entityType?: string; page: number; size: number }): Promise<PageResponse<AuditLogItem>> {
    const res = await http.get<PageResponse<AuditLogItem>>('/audit-logs', { params });
    return res.data;
  },
};

