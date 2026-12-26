import type { PageResponse } from '@/features/auth/auth.api';
import { http } from '@/lib/http';

export interface UserItem {
  id: string;
  username: string;
  email: string;
  fullName: string;
  studentOrStaffCode: string | null;
  phone: string | null;
  status: string;
  mustChangePassword: boolean;
  roles: string[];
  createdAt: string;
  updatedAt: string;
}

export interface CreateUserPayload {
  username: string;
  email: string;
  password: string;
  fullName: string;
  studentOrStaffCode?: string;
  phone?: string;
  roleCodes: string[];
}

export interface UpdateUserPayload {
  email: string;
  fullName: string;
  studentOrStaffCode?: string;
  phone?: string;
}

export interface UserImportResult {
  totalRows: number;
  importedCount: number;
  skippedCount: number;
  errors: Array<{ rowNumber: number; field: string; code: string }>;
}

export const usersApi = {
  async list(params: { q?: string; status?: string; role?: string; page: number; size: number }): Promise<PageResponse<UserItem>> {
    const res = await http.get<PageResponse<UserItem>>('/users', { params });
    return res.data;
  },
  async create(payload: CreateUserPayload): Promise<UserItem> {
    const res = await http.post<UserItem>('/users', payload);
    return res.data;
  },
  async update(id: string, payload: UpdateUserPayload): Promise<UserItem> {
    const res = await http.put<UserItem>(`/users/${id}`, payload);
    return res.data;
  },
  async changeStatus(id: string, status: 'ACTIVE' | 'DISABLED', reason: string): Promise<UserItem> {
    const res = await http.patch<UserItem>(`/users/${id}/status`, { status, reason });
    return res.data;
  },
  async updateRoles(id: string, roleCodes: string[], reason: string): Promise<UserItem> {
    const res = await http.put<UserItem>(`/users/${id}/roles`, { roleCodes, reason });
    return res.data;
  },
  async importFile(file: File): Promise<UserImportResult> {
    const form = new FormData();
    form.append('file', file);
    const res = await http.post<UserImportResult>('/users/import', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return res.data;
  },
};

