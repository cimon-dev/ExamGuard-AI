import { http } from '@/lib/http';

export interface OrganizationItem { id: string; code: string; name: string; status: string; createdAt: string; }
export interface DepartmentItem { id: string; organizationId: string; code: string; name: string; status: string; createdAt: string; }
export interface AcademicTermItem { id: string; organizationId: string; code: string; name: string; startDate: string; endDate: string; status: string; }
export interface SubjectItem { id: string; departmentId: string; code: string; name: string; credits: number; status: string; }
export interface ClassItem { id: string; departmentId: string; subjectId: string; academicTermId: string; code: string; name: string; status: string; createdAt: string; }
export interface ClassTeacherItem { id: string; classId: string; teacherId: string; username: string; fullName: string; roleInClass: string; assignedAt: string; }
export interface ClassStudentItem { studentId: string; username: string; fullName: string; studentCode: string | null; email: string; enrolledAt: string; }

export const orgApi = {
  async listOrganizations(): Promise<OrganizationItem[]> {
    return (await http.get<OrganizationItem[]>('/organizations')).data;
  },
  async createOrganization(payload: { code: string; name: string }): Promise<OrganizationItem> {
    return (await http.post<OrganizationItem>('/organizations', payload)).data;
  },
  async listDepartments(): Promise<DepartmentItem[]> {
    return (await http.get<DepartmentItem[]>('/departments')).data;
  },
  async createDepartment(payload: { organizationId: string; code: string; name: string }): Promise<DepartmentItem> {
    return (await http.post<DepartmentItem>('/departments', payload)).data;
  },
  async archiveDepartment(id: string, reason: string): Promise<DepartmentItem> {
    return (await http.patch<DepartmentItem>(`/departments/${id}/archive`, { reason })).data;
  },
  async listTerms(): Promise<AcademicTermItem[]> {
    return (await http.get<AcademicTermItem[]>('/academic-terms')).data;
  },
  async createTerm(payload: { organizationId: string; code: string; name: string; startDate: string; endDate: string }): Promise<AcademicTermItem> {
    return (await http.post<AcademicTermItem>('/academic-terms', payload)).data;
  },
  async listSubjects(): Promise<SubjectItem[]> {
    return (await http.get<SubjectItem[]>('/subjects')).data;
  },
  async createSubject(payload: { departmentId: string; code: string; name: string; credits: number }): Promise<SubjectItem> {
    return (await http.post<SubjectItem>('/subjects', payload)).data;
  },
  async archiveSubject(id: string, reason: string): Promise<SubjectItem> {
    return (await http.patch<SubjectItem>(`/subjects/${id}/archive`, { reason })).data;
  },
  async listClasses(): Promise<ClassItem[]> {
    return (await http.get<ClassItem[]>('/classes')).data;
  },
  async createClass(payload: { departmentId: string; subjectId: string; academicTermId: string; code: string; name: string }): Promise<ClassItem> {
    return (await http.post<ClassItem>('/classes', payload)).data;
  },
  async archiveClass(id: string, reason: string): Promise<ClassItem> {
    return (await http.patch<ClassItem>(`/classes/${id}/archive`, { reason })).data;
  },
  async listClassTeachers(classId: string): Promise<ClassTeacherItem[]> {
    return (await http.get<ClassTeacherItem[]>(`/classes/${classId}/teachers`)).data;
  },
  async assignTeacher(classId: string, teacherId: string): Promise<ClassTeacherItem> {
    return (await http.post<ClassTeacherItem>(`/classes/${classId}/teachers`, { teacherId, roleInClass: 'LEAD_TEACHER' })).data;
  },
  async removeTeacher(classId: string, teacherId: string): Promise<void> {
    await http.delete(`/classes/${classId}/teachers/${teacherId}`);
  },
  async listClassStudents(classId: string): Promise<ClassStudentItem[]> {
    return (await http.get<ClassStudentItem[]>(`/classes/${classId}/students`)).data;
  },
  async enrollStudents(classId: string, studentIds: string[]): Promise<void> {
    await http.post(`/classes/${classId}/students`, { studentIds });
  },
  async removeStudent(classId: string, studentId: string): Promise<void> {
    await http.delete(`/classes/${classId}/students/${studentId}`);
  },
  async importStudentsCsv(classId: string, file: File): Promise<{ totalRows: number; enrolledCount: number; skippedCount: number; missingUsernames: string[] }> {
    const form = new FormData();
    form.append('file', file);
    const res = await http.post(`/classes/${classId}/students/import`, form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return res.data;
  },
  async exportStudentsCsv(classId: string): Promise<Blob> {
    const res = await http.get(`/classes/${classId}/students/export`, { responseType: 'blob' });
    return res.data as Blob;
  },
};

