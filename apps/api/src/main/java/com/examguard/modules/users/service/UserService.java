package com.examguard.modules.users.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.auth.service.AuthService;
import com.examguard.modules.roles.entity.PermissionEntity;
import com.examguard.modules.roles.entity.RoleEntity;
import com.examguard.modules.roles.entity.UserPermissionOverrideEntity;
import com.examguard.modules.roles.repository.PermissionRepository;
import com.examguard.modules.roles.repository.RoleRepository;
import com.examguard.modules.roles.repository.UserPermissionOverrideRepository;
import com.examguard.modules.users.dto.UserDtos.*;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.entity.UserProfileEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import org.apache.poi.ss.usermodel.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserPermissionOverrideRepository overrideRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final AuditService auditService;

    public UserService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            UserPermissionOverrideRepository overrideRepository,
            PasswordEncoder passwordEncoder,
            AuthService authService,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.overrideRepository = overrideRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(String query, String status, String roleCode, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        String qLike = (query != null && !query.isBlank()) ? "%" + query.trim().toLowerCase(Locale.ROOT) + "%" : null;
        String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
        String cleanRole = (roleCode != null && !roleCode.isBlank()) ? roleCode.trim() : null;

        Specification<UserEntity> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (qLike != null) {
                Join<Object, Object> profileJoin = root.join("profile", JoinType.LEFT);
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("username")), qLike),
                        cb.like(cb.lower(root.get("email")), qLike),
                        cb.like(cb.lower(profileJoin.get("fullName")), qLike),
                        cb.like(cb.lower(cb.coalesce(profileJoin.get("studentOrStaffCode"), "")), qLike)
                ));
            }
            if (cleanStatus != null) {
                predicates.add(cb.equal(root.get("status"), cleanStatus));
            }
            if (cleanRole != null) {
                Subquery<UUID> sub = cq.subquery(UUID.class);
                var subRoot = sub.from(UserEntity.class);
                var roleJoin = subRoot.join("roles");
                sub.select(subRoot.get("id"))
                        .where(cb.equal(subRoot.get("id"), root.get("id")), cb.equal(roleJoin.get("code"), cleanRole));
                predicates.add(cb.exists(sub));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return PageResponse.from(
                userRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"))),
                UserService::toResponse
        );
    }

    @Transactional(readOnly = true)
    public UserResponse getById(UUID id) {
        UserEntity user = userRepository.findWithSecurityById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found: " + id));
        return toResponse(user);
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Username already exists");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Email already exists");
        }
        String staffCode = trimToNull(request.studentOrStaffCode());
        if (staffCode != null && userRepository.existsByStudentOrStaffCodeIgnoreCase(staffCode)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Student/staff code already exists");
        }
        AuthService.validatePasswordPolicy(request.password());

        Set<RoleEntity> roles = resolveRoles(request.roleCodes());
        Instant now = Instant.now();

        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername(username);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setStatus("ACTIVE");
        user.setMustChangePassword(true);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        user.setRoles(roles);

        UserProfileEntity profile = new UserProfileEntity();
        profile.setUser(user);
        profile.setFullName(request.fullName().trim());
        profile.setStudentOrStaffCode(trimToNull(request.studentOrStaffCode()));
        profile.setPhone(trimToNull(request.phone()));
        profile.setLocale("vi");
        profile.setUpdatedAt(now);
        user.setProfile(profile);

        UserEntity saved = userRepository.save(user);
        UserResponse response = toResponse(saved);
        auditService.record("USER_CREATE", "USER", saved.getId().toString(), null, null, response);
        return response;
    }

    @Transactional
    public UserResponse update(UUID id, UpdateUserRequest request) {
        UserEntity user = userRepository.findWithSecurityById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        UserResponse before = toResponse(user);

        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (!user.getEmail().equalsIgnoreCase(email) && userRepository.existsByEmailIgnoreCase(email)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Email already exists");
        }
        String nextCode = trimToNull(request.studentOrStaffCode());
        String prevCode = user.getProfile().getStudentOrStaffCode();
        if (nextCode != null && !nextCode.equalsIgnoreCase(prevCode) && userRepository.existsByStudentOrStaffCodeIgnoreCase(nextCode)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Student/staff code already exists");
        }

        Instant now = Instant.now();
        user.setEmail(email);
        user.setUpdatedAt(now);
        UserProfileEntity profile = user.getProfile();
        profile.setFullName(request.fullName().trim());
        profile.setStudentOrStaffCode(trimToNull(request.studentOrStaffCode()));
        profile.setPhone(trimToNull(request.phone()));
        profile.setUpdatedAt(now);

        UserEntity saved = userRepository.save(user);
        UserResponse after = toResponse(saved);
        auditService.record("USER_UPDATE", "USER", saved.getId().toString(), null, before, after);
        return after;
    }

    @Transactional
    public UserResponse changeStatus(UUID id, ChangeUserStatusRequest request) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        String targetStatus = request.status().trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(targetStatus) && !"DISABLED".equals(targetStatus)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid user status");
        }
        if ("DISABLED".equals(targetStatus) && actor.userId().equals(id)) {
            throw new AppException(ErrorCode.CANNOT_DISABLE_SELF, "Admin cannot disable self");
        }

        UserEntity user = userRepository.findWithSecurityById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        UserResponse before = toResponse(user);

        Instant now = Instant.now();
        user.setStatus(targetStatus);
        if ("ACTIVE".equals(targetStatus)) {
            user.setFailedLoginCount(0);
            user.setLockedUntil(null);
        }
        user.setUpdatedAt(now);
        UserEntity saved = userRepository.save(user);

        if ("DISABLED".equals(targetStatus)) {
            authService.revokeAllSessionsForUser(saved.getId(), now);
        }

        UserResponse after = toResponse(saved);
        auditService.record(
                "DISABLED".equals(targetStatus) ? "USER_DISABLE" : "USER_ENABLE",
                "USER",
                saved.getId().toString(),
                request.reason().trim(),
                before,
                after
        );
        return after;
    }

    @Transactional
    public UserResponse updateRoles(UUID id, UpdateUserRolesRequest request) {
        UserEntity user = userRepository.findWithSecurityById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        UserResponse before = toResponse(user);

        Set<RoleEntity> newRoles = resolveRoles(request.roleCodes());
        user.setRoles(newRoles);
        user.setUpdatedAt(Instant.now());
        UserEntity saved = userRepository.save(user);
        UserResponse after = toResponse(saved);

        auditService.record("USER_ROLES_UPDATE", "USER", saved.getId().toString(), request.reason().trim(), before, after);
        return after;
    }

    @Transactional(readOnly = true)
    public List<PermissionOverrideResponse> listOverrides(UUID userId) {
        return overrideRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(o -> new PermissionOverrideResponse(
                        o.getId(),
                        o.getPermission().getCode(),
                        o.getEffect(),
                        o.getScopeType(),
                        o.getScopeId(),
                        o.getReason(),
                        o.getExpiresAt(),
                        o.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public PermissionOverrideResponse addOverride(UUID userId, CreatePermissionOverrideRequest request) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        if (!userRepository.existsById(userId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found");
        }
        String effect = request.effect().trim().toUpperCase(Locale.ROOT);
        if (!"GRANT".equals(effect) && !"DENY".equals(effect)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid override effect");
        }
        PermissionEntity perm = permissionRepository.findByCode(request.permissionCode().trim())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Permission not found"));

        UserPermissionOverrideEntity entity = new UserPermissionOverrideEntity();
        entity.setId(UUID.randomUUID());
        entity.setUserId(userId);
        entity.setPermission(perm);
        entity.setEffect(effect);
        entity.setScopeType(trimToNull(request.scopeType()));
        entity.setScopeId(request.scopeId());
        entity.setReason(request.reason().trim());
        entity.setGrantedBy(actor.userId());
        entity.setExpiresAt(request.expiresAt());
        entity.setCreatedAt(Instant.now());
        UserPermissionOverrideEntity saved = overrideRepository.save(entity);

        PermissionOverrideResponse resp = new PermissionOverrideResponse(
                saved.getId(), perm.getCode(), saved.getEffect(), saved.getScopeType(),
                saved.getScopeId(), saved.getReason(), saved.getExpiresAt(), saved.getCreatedAt()
        );
        auditService.record("USER_PERMISSION_OVERRIDE_ADD", "USER", userId.toString(), saved.getReason(), null, resp);
        return resp;
    }

    @Transactional
    public UserImportResult importFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Empty import file");
        }
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);
        List<String[]> rows = parseRows(file, name);

        List<UserImportRowError> errors = new ArrayList<>();
        int imported = 0;
        int total = 0;

        // Expected header: username,email,password,fullName,studentOrStaffCode,roleCode
        for (int i = 1; i < rows.size(); i++) {
            String[] cols = rows.get(i);
            if (isBlankRow(cols)) continue;
            total++;
            int rowNum = i + 1;

            String username = col(cols, 0);
            String email = col(cols, 1).toLowerCase(Locale.ROOT);
            String password = col(cols, 2);
            String fullName = col(cols, 3);
            String code = col(cols, 4);
            String roleCode = col(cols, 5).isEmpty() ? "STUDENT" : col(cols, 5).toUpperCase(Locale.ROOT);

            if (username.length() < 3) {
                errors.add(new UserImportRowError(rowNum, "username", "TOO_SHORT"));
                continue;
            }
            if (!email.contains("@")) {
                errors.add(new UserImportRowError(rowNum, "email", "INVALID_VALUE"));
                continue;
            }
            if (password.length() < 8) {
                errors.add(new UserImportRowError(rowNum, "password", "TOO_SHORT"));
                continue;
            }
            if (fullName.isEmpty()) {
                errors.add(new UserImportRowError(rowNum, "fullName", "REQUIRED"));
                continue;
            }
            if (userRepository.existsByUsernameIgnoreCase(username)) {
                errors.add(new UserImportRowError(rowNum, "username", "DUPLICATE"));
                continue;
            }
            if (userRepository.existsByEmailIgnoreCase(email)) {
                errors.add(new UserImportRowError(rowNum, "email", "DUPLICATE"));
                continue;
            }
            if (!code.isEmpty() && userRepository.existsByStudentOrStaffCodeIgnoreCase(code)) {
                errors.add(new UserImportRowError(rowNum, "studentOrStaffCode", "DUPLICATE"));
                continue;
            }
            Optional<RoleEntity> roleOpt = roleRepository.findByCode(roleCode);
            if (roleOpt.isEmpty()) {
                errors.add(new UserImportRowError(rowNum, "roleCode", "INVALID_VALUE"));
                continue;
            }

            Instant now = Instant.now();
            UserEntity user = new UserEntity();
            user.setId(UUID.randomUUID());
            user.setUsername(username);
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setStatus("ACTIVE");
            user.setMustChangePassword(true);
            user.setCreatedAt(now);
            user.setUpdatedAt(now);
            user.setRoles(Set.of(roleOpt.get()));

            UserProfileEntity profile = new UserProfileEntity();
            profile.setUser(user);
            profile.setFullName(fullName);
            profile.setStudentOrStaffCode(code.isEmpty() ? null : code);
            profile.setLocale("vi");
            profile.setUpdatedAt(now);
            user.setProfile(profile);
            userRepository.save(user);
            imported++;
        }

        UserImportResult result = new UserImportResult(total, imported, total - imported, errors);
        auditService.record("USER_IMPORT", "USER", "BULK", null, null,
                Map.of("totalRows", total, "importedCount", imported, "skippedCount", total - imported));
        return result;
    }

    private List<String[]> parseRows(MultipartFile file, String lowerFilename) {
        try {
            if (lowerFilename.endsWith(".xlsx")) {
                List<String[]> rows = new ArrayList<>();
                DataFormatter formatter = new DataFormatter();
                try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
                    Sheet sheet = wb.getSheetAt(0);
                    for (Row row : sheet) {
                        String[] vals = new String[6];
                        for (int c = 0; c < 6; c++) {
                            Cell cell = row.getCell(c);
                            vals[c] = cell != null ? formatter.formatCellValue(cell).trim() : "";
                        }
                        rows.add(vals);
                    }
                }
                return rows;
            }
            if (lowerFilename.endsWith(".csv")) {
                List<String[]> rows = new ArrayList<>();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("\uFEFF")) line = line.substring(1);
                        String[] parts = line.split(",", -1);
                        String[] vals = new String[6];
                        for (int c = 0; c < 6; c++) {
                            vals[c] = c < parts.length ? parts[c].trim().replaceAll("^\"|\"$", "") : "";
                        }
                        rows.add(vals);
                    }
                }
                return rows;
            }
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Only CSV and XLSX files are supported");
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Failed to parse import file", ex);
        }
    }

    private Set<RoleEntity> resolveRoles(Set<String> codes) {
        Set<String> upper = codes.stream().map(c -> c.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        List<RoleEntity> found = roleRepository.findByCodeIn(upper);
        if (found.size() != upper.size()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown role code requested");
        }
        return new HashSet<>(found);
    }

    private static String col(String[] cols, int idx) {
        return idx < cols.length && cols[idx] != null ? cols[idx].trim() : "";
    }

    private static boolean isBlankRow(String[] cols) {
        for (String c : cols) {
            if (c != null && !c.isBlank()) return false;
        }
        return true;
    }

    private static String trimToNull(String val) {
        if (val == null || val.isBlank()) return null;
        return val.trim();
    }

    public static UserResponse toResponse(UserEntity u) {
        Set<String> roles = u.getRoles().stream()
                .map(RoleEntity::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
        return new UserResponse(
                u.getId(),
                u.getUsername(),
                u.getEmail(),
                u.getProfile() != null ? u.getProfile().getFullName() : u.getUsername(),
                u.getProfile() != null ? u.getProfile().getStudentOrStaffCode() : null,
                u.getProfile() != null ? u.getProfile().getPhone() : null,
                u.getStatus(),
                u.isMustChangePassword(),
                roles,
                u.getCreatedAt(),
                u.getUpdatedAt()
        );
    }
}

