package com.examguard.modules.organization.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.organization.dto.OrganizationDtos.*;
import com.examguard.modules.organization.entity.*;
import com.examguard.modules.organization.repository.*;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final DepartmentRepository departmentRepository;
    private final AcademicTermRepository academicTermRepository;
    private final SubjectRepository subjectRepository;
    private final ClassRepository classRepository;
    private final ClassStudentRepository classStudentRepository;
    private final TeacherAssignmentRepository teacherAssignmentRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            DepartmentRepository departmentRepository,
            AcademicTermRepository academicTermRepository,
            SubjectRepository subjectRepository,
            ClassRepository classRepository,
            ClassStudentRepository classStudentRepository,
            TeacherAssignmentRepository teacherAssignmentRepository,
            UserRepository userRepository,
            AuditService auditService
    ) {
        this.organizationRepository = organizationRepository;
        this.departmentRepository = departmentRepository;
        this.academicTermRepository = academicTermRepository;
        this.subjectRepository = subjectRepository;
        this.classRepository = classRepository;
        this.classStudentRepository = classStudentRepository;
        this.teacherAssignmentRepository = teacherAssignmentRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    // --- Organizations ---
    @Transactional(readOnly = true)
    public List<OrganizationResponse> listOrganizations() {
        return organizationRepository.findAllByOrderByCodeAsc().stream()
                .map(o -> new OrganizationResponse(o.getId(), o.getCode(), o.getName(), o.getStatus(), o.getCreatedAt()))
                .toList();
    }

    @Transactional
    public OrganizationResponse createOrganization(OrganizationRequest req) {
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (organizationRepository.existsByCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Organization code exists");
        }
        Instant now = Instant.now();
        OrganizationEntity e = new OrganizationEntity();
        e.setId(UUID.randomUUID());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setStatus("ACTIVE");
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        OrganizationEntity saved = organizationRepository.save(e);
        OrganizationResponse resp = new OrganizationResponse(saved.getId(), saved.getCode(), saved.getName(), saved.getStatus(), saved.getCreatedAt());
        auditService.record("ORG_CREATE", "ORGANIZATION", saved.getId().toString(), null, null, resp);
        return resp;
    }

    // --- Departments ---
    @Transactional(readOnly = true)
    public List<DepartmentResponse> listDepartments() {
        return departmentRepository.findAllByOrderByCodeAsc().stream()
                .map(d -> new DepartmentResponse(d.getId(), d.getOrganizationId(), d.getCode(), d.getName(), d.getStatus(), d.getCreatedAt()))
                .toList();
    }

    @Transactional
    public DepartmentResponse createDepartment(DepartmentRequest req) {
        if (!organizationRepository.existsById(req.organizationId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Organization not found");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (departmentRepository.existsByOrganizationIdAndCodeIgnoreCase(req.organizationId(), code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Department code exists");
        }
        Instant now = Instant.now();
        DepartmentEntity e = new DepartmentEntity();
        e.setId(UUID.randomUUID());
        e.setOrganizationId(req.organizationId());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setStatus("ACTIVE");
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        DepartmentEntity saved = departmentRepository.save(e);
        DepartmentResponse resp = new DepartmentResponse(saved.getId(), saved.getOrganizationId(), saved.getCode(), saved.getName(), saved.getStatus(), saved.getCreatedAt());
        auditService.record("DEPT_CREATE", "DEPARTMENT", saved.getId().toString(), null, null, resp);
        return resp;
    }

    @Transactional
    public DepartmentResponse archiveDepartment(UUID id, ArchiveRequest req) {
        DepartmentEntity e = departmentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Department not found"));
        String prev = e.getStatus();
        e.setStatus("ARCHIVED");
        e.setUpdatedAt(Instant.now());
        DepartmentEntity saved = departmentRepository.save(e);
        DepartmentResponse resp = new DepartmentResponse(saved.getId(), saved.getOrganizationId(), saved.getCode(), saved.getName(), saved.getStatus(), saved.getCreatedAt());
        auditService.record("DEPT_ARCHIVE", "DEPARTMENT", id.toString(), req.reason().trim(), Map.of("status", prev), Map.of("status", "ARCHIVED"));
        return resp;
    }

    // --- Academic Terms ---
    @Transactional(readOnly = true)
    public List<AcademicTermResponse> listTerms() {
        return academicTermRepository.findAllByOrderByStartDateDesc().stream()
                .map(t -> new AcademicTermResponse(t.getId(), t.getOrganizationId(), t.getCode(), t.getName(), t.getStartDate(), t.getEndDate(), t.getStatus()))
                .toList();
    }

    @Transactional
    public AcademicTermResponse createTerm(AcademicTermRequest req) {
        if (!organizationRepository.existsById(req.organizationId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Organization not found");
        }
        if (req.endDate().isBefore(req.startDate())) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Term endDate before startDate");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (academicTermRepository.existsByOrganizationIdAndCodeIgnoreCase(req.organizationId(), code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Term code exists");
        }
        Instant now = Instant.now();
        AcademicTermEntity e = new AcademicTermEntity();
        e.setId(UUID.randomUUID());
        e.setOrganizationId(req.organizationId());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setStartDate(req.startDate());
        e.setEndDate(req.endDate());
        e.setStatus("ACTIVE");
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        AcademicTermEntity saved = academicTermRepository.save(e);
        AcademicTermResponse resp = new AcademicTermResponse(saved.getId(), saved.getOrganizationId(), saved.getCode(), saved.getName(), saved.getStartDate(), saved.getEndDate(), saved.getStatus());
        auditService.record("TERM_CREATE", "ACADEMIC_TERM", saved.getId().toString(), null, null, resp);
        return resp;
    }

    // --- Subjects ---
    @Transactional(readOnly = true)
    public List<SubjectResponse> listSubjects() {
        return subjectRepository.findAllByOrderByCodeAsc().stream()
                .map(s -> new SubjectResponse(s.getId(), s.getDepartmentId(), s.getCode(), s.getName(), s.getCredits(), s.getStatus()))
                .toList();
    }

    @Transactional
    public SubjectResponse createSubject(SubjectRequest req) {
        if (!departmentRepository.existsById(req.departmentId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Department not found");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (subjectRepository.existsByCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Subject code exists");
        }
        Instant now = Instant.now();
        SubjectEntity e = new SubjectEntity();
        e.setId(UUID.randomUUID());
        e.setDepartmentId(req.departmentId());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setCredits(req.credits());
        e.setStatus("ACTIVE");
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        SubjectEntity saved = subjectRepository.save(e);
        SubjectResponse resp = new SubjectResponse(saved.getId(), saved.getDepartmentId(), saved.getCode(), saved.getName(), saved.getCredits(), saved.getStatus());
        auditService.record("SUBJECT_CREATE", "SUBJECT", saved.getId().toString(), null, null, resp);
        return resp;
    }

    @Transactional
    public SubjectResponse archiveSubject(UUID id, ArchiveRequest req) {
        SubjectEntity e = subjectRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found"));
        String prev = e.getStatus();
        e.setStatus("ARCHIVED");
        e.setUpdatedAt(Instant.now());
        SubjectEntity saved = subjectRepository.save(e);
        SubjectResponse resp = new SubjectResponse(saved.getId(), saved.getDepartmentId(), saved.getCode(), saved.getName(), saved.getCredits(), saved.getStatus());
        auditService.record("SUBJECT_ARCHIVE", "SUBJECT", id.toString(), req.reason().trim(), Map.of("status", prev), Map.of("status", "ARCHIVED"));
        return resp;
    }

    // --- Classes ---
    @Transactional(readOnly = true)
    public List<ClassResponse> listClasses() {
        return classRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(c -> new ClassResponse(c.getId(), c.getDepartmentId(), c.getSubjectId(), c.getAcademicTermId(), c.getCode(), c.getName(), c.getStatus(), c.getCreatedAt()))
                .toList();
    }

    @Transactional
    public ClassResponse createClass(ClassRequest req) {
        if (!departmentRepository.existsById(req.departmentId())
                || !subjectRepository.existsById(req.subjectId())
                || !academicTermRepository.existsById(req.academicTermId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Department, Subject, or Term not found");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (classRepository.existsByCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Class code exists");
        }
        Instant now = Instant.now();
        ClassEntity e = new ClassEntity();
        e.setId(UUID.randomUUID());
        e.setDepartmentId(req.departmentId());
        e.setSubjectId(req.subjectId());
        e.setAcademicTermId(req.academicTermId());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setStatus("ACTIVE");
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        ClassEntity saved = classRepository.save(e);
        ClassResponse resp = new ClassResponse(saved.getId(), saved.getDepartmentId(), saved.getSubjectId(), saved.getAcademicTermId(), saved.getCode(), saved.getName(), saved.getStatus(), saved.getCreatedAt());
        auditService.record("CLASS_CREATE", "CLASS", saved.getId().toString(), null, null, resp);
        return resp;
    }

    @Transactional
    public ClassResponse archiveClass(UUID id, ArchiveRequest req) {
        ClassEntity e = classRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Class not found"));
        String prev = e.getStatus();
        e.setStatus("ARCHIVED");
        e.setUpdatedAt(Instant.now());
        ClassEntity saved = classRepository.save(e);
        ClassResponse resp = new ClassResponse(saved.getId(), saved.getDepartmentId(), saved.getSubjectId(), saved.getAcademicTermId(), saved.getCode(), saved.getName(), saved.getStatus(), saved.getCreatedAt());
        auditService.record("CLASS_ARCHIVE", "CLASS", id.toString(), req.reason().trim(), Map.of("status", prev), Map.of("status", "ARCHIVED"));
        return resp;
    }

    // --- Teacher Assignments ---
    @Transactional(readOnly = true)
    public List<TeacherAssignmentResponse> listClassTeachers(UUID classId) {
        return teacherAssignmentRepository.findByClassIdAndStatusOrderByAssignedAtAsc(classId, "ACTIVE").stream()
                .map(ta -> {
                    UserEntity u = userRepository.findWithSecurityById(ta.getTeacherId()).orElse(null);
                    return new TeacherAssignmentResponse(
                            ta.getId(), ta.getClassId(), ta.getTeacherId(),
                            u != null ? u.getUsername() : "",
                            u != null && u.getProfile() != null ? u.getProfile().getFullName() : "",
                            ta.getRoleInClass(), ta.getAssignedAt()
                    );
                })
                .toList();
    }

    @Transactional
    public TeacherAssignmentResponse assignTeacher(UUID classId, AssignTeacherRequest req) {
        if (!classRepository.existsById(classId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Class not found");
        }
        UserEntity teacher = userRepository.findWithSecurityById(req.teacherId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Teacher not found"));

        Instant now = Instant.now();
        TeacherAssignmentEntity entity = teacherAssignmentRepository.findByClassIdAndTeacherId(classId, req.teacherId())
                .orElseGet(() -> {
                    TeacherAssignmentEntity n = new TeacherAssignmentEntity();
                    n.setId(UUID.randomUUID());
                    n.setClassId(classId);
                    n.setTeacherId(req.teacherId());
                    return n;
                });
        entity.setRoleInClass(req.roleInClass() != null && !req.roleInClass().isBlank() ? req.roleInClass().trim() : "LEAD_TEACHER");
        entity.setStatus("ACTIVE");
        entity.setAssignedAt(now);
        TeacherAssignmentEntity saved = teacherAssignmentRepository.save(entity);

        auditService.record("CLASS_TEACHER_ASSIGN", "CLASS", classId.toString(), null, null,
                Map.of("teacherId", teacher.getId().toString(), "roleInClass", saved.getRoleInClass()));
        return new TeacherAssignmentResponse(
                saved.getId(), classId, teacher.getId(), teacher.getUsername(),
                teacher.getProfile() != null ? teacher.getProfile().getFullName() : teacher.getUsername(),
                saved.getRoleInClass(), saved.getAssignedAt()
        );
    }

    @Transactional
    public void unassignTeacher(UUID classId, UUID teacherId) {
        TeacherAssignmentEntity entity = teacherAssignmentRepository.findByClassIdAndTeacherId(classId, teacherId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Assignment not found"));
        entity.setStatus("INACTIVE");
        teacherAssignmentRepository.save(entity);
        auditService.record("CLASS_TEACHER_REMOVE", "CLASS", classId.toString(), null,
                Map.of("teacherId", teacherId.toString(), "status", "ACTIVE"),
                Map.of("teacherId", teacherId.toString(), "status", "INACTIVE"));
    }

    // --- Class Students ---
    @Transactional(readOnly = true)
    public List<ClassStudentResponse> listClassStudents(UUID classId) {
        return classStudentRepository.findByIdClassIdAndStatusOrderByEnrolledAtAsc(classId, "ACTIVE").stream()
                .map(cs -> {
                    UserEntity u = userRepository.findWithSecurityById(cs.getId().getStudentId()).orElse(null);
                    return new ClassStudentResponse(
                            cs.getId().getStudentId(),
                            u != null ? u.getUsername() : "",
                            u != null && u.getProfile() != null ? u.getProfile().getFullName() : "",
                            u != null && u.getProfile() != null ? u.getProfile().getStudentOrStaffCode() : null,
                            u != null ? u.getEmail() : "",
                            cs.getEnrolledAt()
                    );
                })
                .toList();
    }

    @Transactional
    public int enrollStudents(UUID classId, EnrollStudentsRequest req) {
        if (!classRepository.existsById(classId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Class not found");
        }
        Instant now = Instant.now();
        int count = 0;
        for (UUID studentId : req.studentIds()) {
            if (!userRepository.existsById(studentId)) continue;
            ClassStudentId id = new ClassStudentId(classId, studentId);
            ClassStudentEntity e = classStudentRepository.findById(id).orElseGet(() -> {
                ClassStudentEntity n = new ClassStudentEntity();
                n.setId(id);
                return n;
            });
            e.setStatus("ACTIVE");
            e.setEnrolledAt(now);
            classStudentRepository.save(e);
            count++;
        }
        auditService.record("CLASS_STUDENTS_ENROLL", "CLASS", classId.toString(), null, null, Map.of("enrolledCount", count));
        return count;
    }

    @Transactional
    public void removeStudent(UUID classId, UUID studentId) {
        ClassStudentEntity e = classStudentRepository.findById(new ClassStudentId(classId, studentId))
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));
        e.setStatus("REMOVED");
        classStudentRepository.save(e);
        auditService.record("CLASS_STUDENT_REMOVE", "CLASS", classId.toString(), null,
                Map.of("studentId", studentId.toString(), "status", "ACTIVE"),
                Map.of("studentId", studentId.toString(), "status", "REMOVED"));
    }

    @Transactional
    public RosterImportResult importStudentsCsv(UUID classId, MultipartFile file) {
        if (!classRepository.existsById(classId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Class not found");
        }
        if (file == null || file.isEmpty()) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Empty CSV file");
        }
        int total = 0;
        int enrolled = 0;
        List<String> missing = new ArrayList<>();
        Instant now = Instant.now();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            boolean header = true;
            while ((line = reader.readLine()) != null) {
                if (header) {
                    header = false;
                    continue;
                }
                String username = line.split(",")[0].trim().replaceAll("^\"|\"$", "");
                if (username.isEmpty()) continue;
                total++;
                Optional<UserEntity> uOpt = userRepository.findWithSecurityByUsernameIgnoreCase(username);
                if (uOpt.isEmpty()) {
                    missing.add(username);
                    continue;
                }
                ClassStudentId id = new ClassStudentId(classId, uOpt.get().getId());
                ClassStudentEntity e = classStudentRepository.findById(id).orElseGet(() -> {
                    ClassStudentEntity n = new ClassStudentEntity();
                    n.setId(id);
                    return n;
                });
                e.setStatus("ACTIVE");
                e.setEnrolledAt(now);
                classStudentRepository.save(e);
                enrolled++;
            }
        } catch (Exception ex) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Failed to parse student roster CSV", ex);
        }

        auditService.record("CLASS_STUDENTS_IMPORT", "CLASS", classId.toString(), null, null,
                Map.of("totalRows", total, "enrolledCount", enrolled, "missingCount", missing.size()));
        return new RosterImportResult(total, enrolled, total - enrolled, missing);
    }

    @Transactional(readOnly = true)
    public String exportStudentsCsv(UUID classId) {
        List<ClassStudentResponse> students = listClassStudents(classId);
        StringBuilder sb = new StringBuilder("username,fullName,studentCode,email,enrolledAt\n");
        for (ClassStudentResponse s : students) {
            sb.append(csvEscape(s.username())).append(',')
                    .append(csvEscape(s.fullName())).append(',')
                    .append(csvEscape(s.studentCode() != null ? s.studentCode() : "")).append(',')
                    .append(csvEscape(s.email())).append(',')
                    .append(s.enrolledAt()).append('\n');
        }
        return sb.toString();
    }

    private static String csvEscape(String val) {
        if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }
}

