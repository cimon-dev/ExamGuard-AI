import { http } from '@/lib/http';

export interface AuthUser {
  id: string;
  username: string;
  email: string;
  fullName: string;
  studentOrStaffCode: string | null;
  status: string;
  mustChangePassword: boolean;
  roles: string[];
  permissions: string[];
}

export interface TokenResponse {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  user: AuthUser;
}

export interface ActiveSessionItem {
  id: string;
  tokenFamilyId: string;
  ipAddress: string | null;
  userAgent: string | null;
  lastSeenAt: string;
  createdAt: string;
  current: boolean;
}

export interface LoginEventItem {
  id: string;
  success: boolean;
  failureReasonCode: string | null;
  ipAddress: string | null;
  userAgent: string | null;
  createdAt: string;
}

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export const authApi = {
  async login(payload: { username: string; password: string; deviceFingerprint?: string }): Promise<TokenResponse> {
    const res = await http.post<TokenResponse>('/auth/login', payload);
    return res.data;
  },
  async refresh(refreshToken: string): Promise<TokenResponse> {
    const res = await http.post<TokenResponse>('/auth/refresh', { refreshToken });
    return res.data;
  },
  async me(): Promise<AuthUser> {
    const res = await http.get<AuthUser>('/auth/me');
    return res.data;
  },
  async logout(): Promise<void> {
    await http.post('/auth/logout');
  },
  async changePassword(payload: { currentPassword: string; newPassword: string }): Promise<void> {
    await http.post('/auth/change-password', payload);
  },
  async listActiveSessions(): Promise<ActiveSessionItem[]> {
    const res = await http.get<ActiveSessionItem[]>('/auth/sessions');
    return res.data;
  },
  async revokeSession(sessionId: string): Promise<void> {
    await http.delete(`/auth/sessions/${sessionId}`);
  },
  async listLoginHistory(page = 0, size = 10): Promise<PageResponse<LoginEventItem>> {
    const res = await http.get<PageResponse<LoginEventItem>>('/auth/login-history', { params: { page, size } });
    return res.data;
  },
  async forgotPassword(email: string): Promise<void> {
    await http.post('/auth/forgot-password', { email });
  },
  async resetPassword(payload: { token: string; newPassword: string }): Promise<void> {
    await http.post('/auth/reset-password', payload);
  },
};

