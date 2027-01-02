import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnDef } from '@tanstack/react-table';
import { Plus, Users } from 'lucide-react';
import { RoleShell } from '@/app/layouts/RoleShell';
import {
  Button,
  ConfirmActionDialog,
  DataTable,
  Drawer,
  ErrorState,
  FormField,
  Input,
  LoadingState,
  Select,
  StatusTag,
  Tabs,
  useToast,
} from '@/components/ui';
import { usersApi } from '@/features/users/users.api';
import { extractUserError } from '@/lib/error-messages';
import { formatDate } from '@/lib/format';
import {
  orgApi,
  type AcademicTermItem,
  type ClassItem,
  type DepartmentItem,
  type OrganizationItem,
  type SubjectItem,
} from './org.api';

export function OrganizationPage() {
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<'orgs' | 'depts' | 'terms' | 'subjects' | 'classes'>('orgs');
  const [createOpen, setCreateOpen] = useState(false);
  const [archiveTarget, setArchiveTarget] = useState<{ kind: 'dept' | 'subject' | 'class'; id: string; label: string } | null>(null);
  const [rosterClass, setRosterClass] = useState<ClassItem | null>(null);

  // Form drafts
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [orgId, setOrgId] = useState('');
  const [deptId, setDeptId] = useState('');
  const [subjectId, setSubjectId] = useState('');
  const [termId, setTermId] = useState('');
  const [credits, setCredits] = useState('3');
  const [startDate, setStartDate] = useState('2026-09-01');
  const [endDate, setEndDate] = useState('2027-01-31');

  // Roster drawer selection
  const [pickTeacherId, setPickTeacherId] = useState('');
  const [pickStudentId, setPickStudentId] = useState('');

  const orgsQuery = useQuery({ queryKey: ['orgs'], queryFn: () => orgApi.listOrganizations() });
  const deptsQuery = useQuery({ queryKey: ['depts'], queryFn: () => orgApi.listDepartments() });
  const termsQuery = useQuery({ queryKey: ['terms'], queryFn: () => orgApi.listTerms() });
  const subjectsQuery = useQuery({ queryKey: ['subjects'], queryFn: () => orgApi.listSubjects() });
  const classesQuery = useQuery({ queryKey: ['classes'], queryFn: () => orgApi.listClasses() });

  const teachersLookup = useQuery({
    queryKey: ['lookup-teachers'],
    queryFn: () => usersApi.list({ role: 'TEACHER', status: 'ACTIVE', page: 0, size: 100 }),
    enabled: Boolean(rosterClass),
  });
  const studentsLookup = useQuery({
    queryKey: ['lookup-students'],
    queryFn: () => usersApi.list({ role: 'STUDENT', status: 'ACTIVE', page: 0, size: 100 }),
    enabled: Boolean(rosterClass),
  });
  const classTeachersQuery = useQuery({
    queryKey: ['class-teachers', rosterClass?.id],
    queryFn: () => orgApi.listClassTeachers(rosterClass!.id),
    enabled: Boolean(rosterClass),
  });
  const classStudentsQuery = useQuery({
    queryKey: ['class-students', rosterClass?.id],
    queryFn: () => orgApi.listClassStudents(rosterClass!.id),
    enabled: Boolean(rosterClass),
  });

  const resetForm = () => {
    setCode('');
    setName('');
  };

  const createMutation = useMutation({
    mutationFn: async () => {
      if (tab === 'orgs') return orgApi.createOrganization({ code, name });
      if (tab === 'depts') return orgApi.createDepartment({ organizationId: orgId || orgsQuery.data?.[0]?.id || '', code, name });
      if (tab === 'terms') {
        return orgApi.createTerm({
          organizationId: orgId || orgsQuery.data?.[0]?.id || '',
          code,
          name,
          startDate,
          endDate,
        });
      }
      if (tab === 'subjects') {
        return orgApi.createSubject({
          departmentId: deptId || deptsQuery.data?.[0]?.id || '',
          code,
          name,
          credits: Number(credits) || 3,
        });
      }
      return orgApi.createClass({
        departmentId: deptId || deptsQuery.data?.[0]?.id || '',
        subjectId: subjectId || subjectsQuery.data?.[0]?.id || '',
        academicTermId: termId || termsQuery.data?.[0]?.id || '',
        code,
        name,
      });
    },
    onSuccess: () => {
      notify('Đã tạo danh mục mới.', 'success');
      setCreateOpen(false);
      resetForm();
      void queryClient.invalidateQueries({ queryKey: [tab] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const archiveMutation = useMutation({
    mutationFn: async ({ kind, id, reason }: { kind: 'dept' | 'subject' | 'class'; id: string; reason: string }) => {
      if (kind === 'dept') return orgApi.archiveDepartment(id, reason);
      if (kind === 'subject') return orgApi.archiveSubject(id, reason);
      return orgApi.archiveClass(id, reason);
    },
    onSuccess: () => {
      notify('Đã chuyển sang trạng thái lưu trữ.', 'info');
      setArchiveTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['depts'] });
      void queryClient.invalidateQueries({ queryKey: ['subjects'] });
      void queryClient.invalidateQueries({ queryKey: ['classes'] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const assignTeacherMut = useMutation({
    mutationFn: () => orgApi.assignTeacher(rosterClass!.id, pickTeacherId),
    onSuccess: () => {
      setPickTeacherId('');
      notify('Đã phân công giảng viên.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['class-teachers', rosterClass?.id] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const enrollStudentMut = useMutation({
    mutationFn: () => orgApi.enrollStudents(rosterClass!.id, [pickStudentId]),
    onSuccess: () => {
      setPickStudentId('');
      notify('Đã thêm sinh viên vào lớp.', 'success');
      void queryClient.invalidateQueries({ queryKey: ['class-students', rosterClass?.id] });
    },
    onError: (err) => notify(extractUserError(err).message, 'danger'),
  });

  const renderStatus = (status: string) =>
    status === 'ACTIVE' ? <StatusTag label="Hoạt động" tone="success" /> : <StatusTag label="Lưu trữ" tone="neutral" />;

  const orgCols = useMemo<ColumnDef<OrganizationItem, unknown>[]>(
    () => [
      { accessorKey: 'code', header: 'Mã đơn vị' },
      { accessorKey: 'name', header: 'Tên đơn vị' },
      { accessorKey: 'status', header: 'Trạng thái', cell: ({ row }) => renderStatus(row.original.status) },
    ],
    [],
  );

  const deptCols = useMemo<ColumnDef<DepartmentItem, unknown>[]>(
    () => [
      { accessorKey: 'code', header: 'Mã khoa' },
      { accessorKey: 'name', header: 'Tên khoa' },
      { accessorKey: 'status', header: 'Trạng thái', cell: ({ row }) => renderStatus(row.original.status) },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) =>
          row.original.status === 'ACTIVE' ? (
            <Button size="row" variant="ghost" onClick={() => setArchiveTarget({ kind: 'dept', id: row.original.id, label: row.original.name })}>
              Lưu trữ
            </Button>
          ) : null,
      },
    ],
    [],
  );

  const termCols = useMemo<ColumnDef<AcademicTermItem, unknown>[]>(
    () => [
      { accessorKey: 'code', header: 'Mã học kỳ' },
      { accessorKey: 'name', header: 'Tên học kỳ' },
      { accessorKey: 'startDate', header: 'Bắt đầu', cell: ({ row }) => formatDate(row.original.startDate) },
      { accessorKey: 'endDate', header: 'Kết thúc', cell: ({ row }) => formatDate(row.original.endDate) },
      { accessorKey: 'status', header: 'Trạng thái', cell: ({ row }) => renderStatus(row.original.status) },
    ],
    [],
  );

  const subjectCols = useMemo<ColumnDef<SubjectItem, unknown>[]>(
    () => [
      { accessorKey: 'code', header: 'Mã môn' },
      { accessorKey: 'name', header: 'Tên môn học' },
      { accessorKey: 'credits', header: 'Số tín chỉ', meta: { align: 'right' } },
      { accessorKey: 'status', header: 'Trạng thái', cell: ({ row }) => renderStatus(row.original.status) },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) =>
          row.original.status === 'ACTIVE' ? (
            <Button size="row" variant="ghost" onClick={() => setArchiveTarget({ kind: 'subject', id: row.original.id, label: row.original.name })}>
              Lưu trữ
            </Button>
          ) : null,
      },
    ],
    [],
  );

  const classCols = useMemo<ColumnDef<ClassItem, unknown>[]>(
    () => [
      { accessorKey: 'code', header: 'Mã lớp' },
      { accessorKey: 'name', header: 'Tên lớp học phần' },
      { accessorKey: 'status', header: 'Trạng thái', cell: ({ row }) => renderStatus(row.original.status) },
      {
        id: 'actions',
        header: 'Thao tác',
        cell: ({ row }) => (
          <div className="flex items-center justify-end gap-1">
            <Button size="row" variant="ghost" onClick={() => setRosterClass(row.original)}>
              <Users className="h-4 w-4" aria-hidden="true" />
              <span>Giảng viên & SV</span>
            </Button>
            {row.original.status === 'ACTIVE' && (
              <Button size="row" variant="ghost" onClick={() => setArchiveTarget({ kind: 'class', id: row.original.id, label: row.original.name })}>
                Lưu trữ
              </Button>
            )}
          </div>
        ),
      },
    ],
    [],
  );

  return (
    <RoleShell
      pageTitle="Khoa / Học kỳ / Môn học / Lớp"
      pageActions={
        <Button
          variant="primary"
          size="sm"
          onClick={() => {
            resetForm();
            setCreateOpen(true);
          }}
        >
          <Plus className="h-4 w-4" aria-hidden="true" />
          <span>Thêm mới</span>
        </Button>
      }
    >
      <div className="flex flex-col gap-4">
        <Tabs
          activeId={tab}
          onChange={(id) => setTab(id as typeof tab)}
          items={[
            { id: 'orgs', label: 'Đơn vị', count: orgsQuery.data?.length },
            { id: 'depts', label: 'Khoa', count: deptsQuery.data?.length },
            { id: 'terms', label: 'Học kỳ', count: termsQuery.data?.length },
            { id: 'subjects', label: 'Môn học', count: subjectsQuery.data?.length },
            { id: 'classes', label: 'Lớp học', count: classesQuery.data?.length },
          ]}
        />

        {tab === 'orgs' && (
          <DataTable
            columns={orgCols}
            data={orgsQuery.data ?? []}
            loading={orgsQuery.isLoading}
            errorMessage={orgsQuery.error ? extractUserError(orgsQuery.error).message : null}
            onRetry={() => void orgsQuery.refetch()}
          />
        )}
        {tab === 'depts' && (
          <DataTable
            columns={deptCols}
            data={deptsQuery.data ?? []}
            loading={deptsQuery.isLoading}
            errorMessage={deptsQuery.error ? extractUserError(deptsQuery.error).message : null}
            onRetry={() => void deptsQuery.refetch()}
          />
        )}
        {tab === 'terms' && (
          <DataTable
            columns={termCols}
            data={termsQuery.data ?? []}
            loading={termsQuery.isLoading}
            errorMessage={termsQuery.error ? extractUserError(termsQuery.error).message : null}
            onRetry={() => void termsQuery.refetch()}
          />
        )}
        {tab === 'subjects' && (
          <DataTable
            columns={subjectCols}
            data={subjectsQuery.data ?? []}
            loading={subjectsQuery.isLoading}
            errorMessage={subjectsQuery.error ? extractUserError(subjectsQuery.error).message : null}
            onRetry={() => void subjectsQuery.refetch()}
          />
        )}
        {tab === 'classes' && (
          <DataTable
            columns={classCols}
            data={classesQuery.data ?? []}
            loading={classesQuery.isLoading}
            errorMessage={classesQuery.error ? extractUserError(classesQuery.error).message : null}
            onRetry={() => void classesQuery.refetch()}
          />
        )}
      </div>

      <Drawer
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Thêm danh mục mới"
        footer={
          <>
            <Button variant="secondary" onClick={() => setCreateOpen(false)}>
              Hủy
            </Button>
            <Button type="submit" form="org-create-form" variant="primary" loading={createMutation.isPending}>
              Lưu
            </Button>
          </>
        }
      >
        <form
          id="org-create-form"
          onSubmit={(e) => {
            e.preventDefault();
            createMutation.mutate();
          }}
          className="flex flex-col gap-3.5"
        >
          {(tab === 'depts' || tab === 'terms') && (
            <FormField label="Đơn vị" htmlFor="org-select" required>
              <Select
                id="org-select"
                value={orgId || orgsQuery.data?.[0]?.id || ''}
                onChange={(e) => setOrgId(e.target.value)}
                options={(orgsQuery.data ?? []).map((o) => ({ value: o.id, label: `${o.code} — ${o.name}` }))}
              />
            </FormField>
          )}
          {(tab === 'subjects' || tab === 'classes') && (
            <FormField label="Khoa" htmlFor="dept-select" required>
              <Select
                id="dept-select"
                value={deptId || deptsQuery.data?.[0]?.id || ''}
                onChange={(e) => setDeptId(e.target.value)}
                options={(deptsQuery.data ?? []).map((d) => ({ value: d.id, label: `${d.code} — ${d.name}` }))}
              />
            </FormField>
          )}
          {tab === 'classes' && (
            <>
              <FormField label="Môn học" htmlFor="subj-select" required>
                <Select
                  id="subj-select"
                  value={subjectId || subjectsQuery.data?.[0]?.id || ''}
                  onChange={(e) => setSubjectId(e.target.value)}
                  options={(subjectsQuery.data ?? []).map((s) => ({ value: s.id, label: `${s.code} — ${s.name}` }))}
                />
              </FormField>
              <FormField label="Học kỳ" htmlFor="term-select" required>
                <Select
                  id="term-select"
                  value={termId || termsQuery.data?.[0]?.id || ''}
                  onChange={(e) => setTermId(e.target.value)}
                  options={(termsQuery.data ?? []).map((t) => ({ value: t.id, label: `${t.code} — ${t.name}` }))}
                />
              </FormField>
            </>
          )}

          <FormField label="Mã" htmlFor="org-code" required>
            <Input id="org-code" value={code} onChange={(e) => setCode(e.target.value)} required />
          </FormField>
          <FormField label="Tên" htmlFor="org-name" required>
            <Input id="org-name" value={name} onChange={(e) => setName(e.target.value)} required />
          </FormField>

          {tab === 'subjects' && (
            <FormField label="Số tín chỉ" htmlFor="subj-credits" required>
              <Input id="subj-credits" type="number" min={1} value={credits} onChange={(e) => setCredits(e.target.value)} />
            </FormField>
          )}

          {tab === 'terms' && (
            <div className="grid grid-cols-2 gap-3">
              <FormField label="Ngày bắt đầu" htmlFor="term-start" required>
                <Input id="term-start" type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} />
              </FormField>
              <FormField label="Ngày kết thúc" htmlFor="term-end" required>
                <Input id="term-end" type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} />
              </FormField>
            </div>
          )}
        </form>
      </Drawer>

      <Drawer
        open={Boolean(rosterClass)}
        onClose={() => setRosterClass(null)}
        title={rosterClass ? `Phân công & Danh sách — ${rosterClass.code}` : ''}
        widthClass="max-w-[580px]"
      >
        {rosterClass && (
          <div className="flex flex-col gap-6">
            <section className="flex flex-col gap-2.5">
              <h3 className="text-[13px] leading-5 font-semibold">Giảng viên phụ trách</h3>
              <div className="flex items-center gap-2">
                <Select
                  aria-label="Chọn giảng viên"
                  value={pickTeacherId}
                  onChange={(e) => setPickTeacherId(e.target.value)}
                  placeholderOption="Chọn giảng viên..."
                  options={(teachersLookup.data?.items ?? []).map((u) => ({
                    value: u.id,
                    label: `${u.fullName} (${u.username})`,
                  }))}
                />
                <Button variant="primary" size="md" disabled={!pickTeacherId} onClick={() => assignTeacherMut.mutate()}>
                  Gán
                </Button>
              </div>
              <div className="border border-line text-[13px]">
                {classTeachersQuery.isPending ? (
                  <LoadingState bare />
                ) : classTeachersQuery.isError ? (
                  <ErrorState
                    bare
                    message={extractUserError(classTeachersQuery.error).message}
                    onRetry={() => void classTeachersQuery.refetch()}
                  />
                ) : classTeachersQuery.data.length === 0 ? (
                  <p className="px-3 py-2 text-muted">Chưa phân công giảng viên.</p>
                ) : (
                  <ul className="divide-y divide-line">
                    {classTeachersQuery.data.map((t) => (
                      <li key={t.id} className="px-3 py-2 flex items-center justify-between">
                        <span>{t.fullName} ({t.username})</span>
                        <Button
                          size="row"
                          variant="ghost"
                          onClick={() =>
                            void orgApi
                              .removeTeacher(rosterClass.id, t.teacherId)
                              .then(() => queryClient.invalidateQueries({ queryKey: ['class-teachers', rosterClass.id] }))
                              .catch((err) => notify(extractUserError(err).message, 'danger'))
                          }
                        >
                          Gỡ
                        </Button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </section>

            <section className="flex flex-col gap-2.5">
              <div className="flex items-center justify-between gap-2">
                <h3 className="text-[13px] leading-5 font-semibold">
                  Danh sách sinh viên{classStudentsQuery.data ? ` (${classStudentsQuery.data.length})` : ''}
                </h3>
                <div className="flex items-center gap-2">
                  <label className="inline-flex items-center h-[32px] px-3 border border-line-strong bg-page hover:bg-hover active:bg-line text-[13px] font-medium cursor-pointer transition-colors">
                    <span>Nhập CSV</span>
                    <input
                      type="file"
                      accept=".csv"
                      className="hidden"
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        if (!f) return;
                        void orgApi
                          .importStudentsCsv(rosterClass.id, f)
                          .then((res) => {
                            notify(`Đã thêm ${res.enrolledCount}/${res.totalRows} sinh viên.`, 'info');
                            void queryClient.invalidateQueries({ queryKey: ['class-students', rosterClass.id] });
                          })
                          .catch((err) => notify(extractUserError(err).message, 'danger'));
                        e.target.value = '';
                      }}
                    />
                  </label>
                  <Button
                    size="sm"
                    variant="secondary"
                    onClick={() => {
                      void orgApi
                        .exportStudentsCsv(rosterClass.id)
                        .then((blob) => {
                          const url = URL.createObjectURL(blob);
                          const a = document.createElement('a');
                          a.href = url;
                          a.download = `lop-${rosterClass.code}-sinhvien.csv`;
                          a.click();
                          URL.revokeObjectURL(url);
                        })
                        .catch((err) => notify(extractUserError(err).message, 'danger'));
                    }}
                  >
                    Xuất CSV
                  </Button>
                </div>
              </div>
              <div className="flex items-center gap-2">
                <Select
                  aria-label="Chọn sinh viên"
                  value={pickStudentId}
                  onChange={(e) => setPickStudentId(e.target.value)}
                  placeholderOption="Chọn sinh viên..."
                  options={(studentsLookup.data?.items ?? []).map((u) => ({
                    value: u.id,
                    label: `${u.fullName} (${u.studentOrStaffCode ?? u.username})`,
                  }))}
                />
                <Button variant="primary" size="md" disabled={!pickStudentId} onClick={() => enrollStudentMut.mutate()}>
                  Thêm
                </Button>
              </div>
              <div className="border border-line text-[13px] max-h-64 overflow-y-auto">
                {classStudentsQuery.isPending ? (
                  <LoadingState bare />
                ) : classStudentsQuery.isError ? (
                  <ErrorState
                    bare
                    message={extractUserError(classStudentsQuery.error).message}
                    onRetry={() => void classStudentsQuery.refetch()}
                  />
                ) : classStudentsQuery.data.length === 0 ? (
                  <p className="px-3 py-2 text-muted">Chưa có sinh viên trong lớp.</p>
                ) : (
                  <ul className="divide-y divide-line">
                    {classStudentsQuery.data.map((s) => (
                      <li key={s.studentId} className="px-3 py-2 flex items-center justify-between">
                        <span>{s.fullName} — {s.studentCode ?? s.username}</span>
                        <Button
                          size="row"
                          variant="ghost"
                          onClick={() =>
                            void orgApi
                              .removeStudent(rosterClass.id, s.studentId)
                              .then(() => queryClient.invalidateQueries({ queryKey: ['class-students', rosterClass.id] }))
                              .catch((err) => notify(extractUserError(err).message, 'danger'))
                          }
                        >
                          Gỡ
                        </Button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </section>
          </div>
        )}
      </Drawer>

      <ConfirmActionDialog
        open={Boolean(archiveTarget)}
        onClose={() => setArchiveTarget(null)}
        title="Lưu trữ danh mục"
        consequence={`Mục "${archiveTarget?.label ?? ''}" sẽ chuyển sang trạng thái lưu trữ (không xóa dữ liệu lịch sử).`}
        confirmLabel="Chuyển lưu trữ"
        tone="warning"
        loading={archiveMutation.isPending}
        onConfirm={(reason) => {
          if (archiveTarget) archiveMutation.mutate({ kind: archiveTarget.kind, id: archiveTarget.id, reason });
        }}
      />
    </RoleShell>
  );
}

