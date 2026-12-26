import { http } from '@/lib/http';

export interface PermissionItem {
  id: string;
  code: string;
  module: string;
  description: string | null;
}

export interface RoleItem {
  id: string;
  code: string;
  name: string;
  description: string | null;
  system: boolean;
  permissionCodes: string[];
}

export const rolesApi = {
  async listRoles(): Promise<RoleItem[]> {
    const res = await http.get<RoleItem[]>('/roles');
    return res.data;
  },
  async listPermissions(): Promise<PermissionItem[]> {
    const res = await http.get<PermissionItem[]>('/permissions');
    return res.data;
  },
  async updateRolePermissions(roleId: string, permissionCodes: string[], reason: string): Promise<RoleItem> {
    const res = await http.put<RoleItem>(`/roles/${roleId}/permissions`, { permissionCodes, reason });
    return res.data;
  },
};

