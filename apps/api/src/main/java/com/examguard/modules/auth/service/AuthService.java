package com.examguard.modules.auth.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.auth.dto.AuthDtos.*;
import com.examguard.modules.auth.entity.ActiveSessionEntity;
import com.examguard.modules.auth.entity.LoginEventEntity;
import com.examguard.modules.auth.entity.RefreshTokenEntity;
import com.examguard.modules.auth.repository.ActiveSessionRepository;
import com.examguard.modules.auth.repository.LoginEventRepository;
import com.examguard.modules.auth.repository.RefreshTokenRepository;
import com.examguard.modules.roles.entity.PermissionEntity;
import com.examguard.modules.roles.entity.RoleEntity;
import com.examguard.modules.roles.entity.UserPermissionOverrideEntity;
import com.examguard.modules.roles.repository.UserPermissionOverrideRepository;
import com.examguard.modules.system.service.SystemSettingReader;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.JwtTokenProvider;
import com.examguard.security.RedisSecurityStore;
import com.examguard.security.SecurityUtils;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int DEFAULT_MAX_FAILED_LOGINS = 5;
    private static final int DEFAULT_LOCKOUT_MINUTES = 15;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final UserPermissionOverrideRepository overrideRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginEventRepository loginEventRepository;
    private final ActiveSessionRepository activeSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final RedisSecurityStore redisSecurityStore;
    private final AuditService auditService;
    private final SystemSettingReader settingsReader;
    private final EntityManager entityManager;
    private final JavaMailSender mailSender;

    @Value("${app.smtp.enabled:false}")
    private boolean smtpEnabled;

    @Value("${app.smtp.from:no-reply@examguard.local}")
    private String smtpFrom;

    @Value("${PUBLIC_BASE_URL:http://localhost}")
    private String publicBaseUrl;

    public AuthService(
            UserRepository userRepository,
            UserPermissionOverrideRepository overrideRepository,
            RefreshTokenRepository refreshTokenRepository,
            LoginEventRepository loginEventRepository,
            ActiveSessionRepository activeSessionRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            RedisSecurityStore redisSecurityStore,
            AuditService auditService,
            SystemSettingReader settingsReader,
            EntityManager entityManager,
            ObjectProvider<JavaMailSender> mailSenderProvider
    ) {
        this.userRepository = userRepository;
        this.overrideRepository = overrideRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginEventRepository = loginEventRepository;
        this.activeSessionRepository = activeSessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.redisSecurityStore = redisSecurityStore;
        this.auditService = auditService;
        this.settingsReader = settingsReader;
        this.entityManager = entityManager;
        this.mailSender = mailSenderProvider.getIfAvailable();
    }

    @Transactional(noRollbackFor = AppException.class)
    public TokenResponse login(LoginRequest request, String clientIp, String userAgent) {
        String identifier = request.username().trim();
        long rateCount = redisSecurityStore.incrementLoginRateCounter(
                (clientIp != null ? clientIp : "local") + ":" + identifier.toLowerCase(Locale.ROOT),
                Duration.ofMinutes(1)
        );
        if (rateCount > 20) {
            recordLoginEvent(null, identifier, false, ErrorCode.RATE_LIMITED.name(), clientIp, userAgent);
            throw new AppException(ErrorCode.RATE_LIMITED, "Login rate limit exceeded");
        }

        UserEntity user = userRepository.findWithSecurityByUsernameIgnoreCase(identifier)
                .or(() -> userRepository.findWithSecurityByEmailIgnoreCase(identifier))
                .orElse(null);

        if (user == null) {
            recordLoginEvent(null, identifier, false, ErrorCode.AUTH_INVALID_CREDENTIALS.name(), clientIp, userAgent);
            throw new AppException(ErrorCode.AUTH_INVALID_CREDENTIALS, "Unknown username");
        }

        Instant now = Instant.now();
        rejectClosedAccount(user, now, identifier, clientIp, userAgent);

        // Checking the password is slow, so the row is locked only afterwards. Counting on fresh data keeps
        // parallel guesses from slipping past the limit and parallel sign-ins from failing on each other.
        String checkedHash = user.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(request.password(), checkedHash);
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        rejectClosedAccount(user, now, identifier, clientIp, userAgent);
        passwordMatches &= checkedHash.equals(user.getPasswordHash()); // It may have been replaced meanwhile.

        if (!passwordMatches) {
            int maxFailedLogins = settingsReader.getInt("auth.max_failed_logins", DEFAULT_MAX_FAILED_LOGINS);
            int failures = user.getFailedLoginCount() + 1;
            user.setFailedLoginCount(failures);
            if (failures >= maxFailedLogins) {
                user.setLockedUntil(now.plus(Duration.ofMinutes(
                        settingsReader.getInt("auth.lockout_minutes", DEFAULT_LOCKOUT_MINUTES))));
                user.setStatus("LOCKED");
            }
            user.setUpdatedAt(now);
            userRepository.save(user);
            recordLoginEvent(user.getId(), identifier, false, ErrorCode.AUTH_INVALID_CREDENTIALS.name(), clientIp, userAgent);
            if (failures >= maxFailedLogins) {
                throw new AppException(ErrorCode.AUTH_ACCOUNT_LOCKED, "Account locked due to failed attempts");
            }
            throw new AppException(ErrorCode.AUTH_INVALID_CREDENTIALS, "Password mismatch");
        }

        // Successful login: reset lock/failure counters
        if (user.getFailedLoginCount() > 0 || user.getLockedUntil() != null || "LOCKED".equals(user.getStatus())) {
            user.setFailedLoginCount(0);
            user.setLockedUntil(null);
            if ("LOCKED".equals(user.getStatus())) {
                user.setStatus("ACTIVE");
            }
            user.setUpdatedAt(now);
            userRepository.save(user);
        }

        recordLoginEvent(user.getId(), identifier, true, null, clientIp, userAgent);

        UUID familyId = UUID.randomUUID();
        String rawRefresh = generateSecureToken();
        RefreshTokenEntity refreshEntity = new RefreshTokenEntity();
        refreshEntity.setId(UUID.randomUUID());
        refreshEntity.setUserId(user.getId());
        refreshEntity.setTokenFamilyId(familyId);
        refreshEntity.setTokenHash(JwtTokenProvider.sha256Hex(rawRefresh));
        refreshEntity.setDeviceInfo(truncate(request.deviceFingerprint(), 255));
        refreshEntity.setIpAddress(truncate(clientIp, 64));
        refreshEntity.setExpiresAt(now.plusSeconds(jwtTokenProvider.getRefreshTtlSeconds()));
        refreshEntity.setCreatedAt(now);
        refreshTokenRepository.save(refreshEntity);

        ActiveSessionEntity session = new ActiveSessionEntity();
        session.setId(UUID.randomUUID());
        session.setUserId(user.getId());
        session.setTokenFamilyId(familyId);
        session.setDeviceFingerprint(truncate(request.deviceFingerprint(), 255));
        session.setIpAddress(truncate(clientIp, 64));
        session.setUserAgent(truncate(userAgent, 500));
        session.setLastSeenAt(now);
        session.setCreatedAt(now);
        activeSessionRepository.save(session);

        AuthUserView userView = buildUserView(user);
        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(),
                user.getUsername(),
                userView.roles(),
                userView.permissions(),
                familyId,
                user.isMustChangePassword()
        );

        return new TokenResponse(accessToken, rawRefresh, jwtTokenProvider.getAccessTtlSeconds(), userView);
    }

    private void rejectClosedAccount(UserEntity user, Instant now, String identifier, String clientIp, String userAgent) {
        ErrorCode reason;
        if ("DISABLED".equals(user.getStatus())) {
            reason = ErrorCode.AUTH_ACCOUNT_DISABLED;
        } else if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            reason = ErrorCode.AUTH_ACCOUNT_LOCKED;
        } else {
            return;
        }
        recordLoginEvent(user.getId(), identifier, false, reason.name(), clientIp, userAgent);
        throw new AppException(reason, "Sign-in refused");
    }

    @Transactional(noRollbackFor = AppException.class)
    public TokenResponse refresh(RefreshRequest request, String clientIp) {
        Instant now = Instant.now();
        String tokenHash = JwtTokenProvider.sha256Hex(request.refreshToken().trim());
        RefreshTokenEntity current = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "Unknown refresh token"));

        // Reuse attack detection: revoked refresh token presented again -> revoke entire family!
        if (current.getRevokedAt() != null) {
            revokeFamilyInternal(current.getTokenFamilyId(), now);
            auditService.recordAs(
                    current.getUserId(),
                    "SECURITY",
                    "AUTH_REFRESH_REUSE_DETECTED",
                    "TOKEN_FAMILY",
                    current.getTokenFamilyId().toString(),
                    "Phiên đăng nhập bị dùng lại, đã thu hồi toàn bộ phiên liên quan",
                    null,
                    Map.of("revokedFamilyId", current.getTokenFamilyId().toString())
            );
            throw new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "Refresh token reuse detected");
        }

        if (current.getExpiresAt().isBefore(now) || redisSecurityStore.isTokenFamilyRevoked(current.getTokenFamilyId())) {
            throw new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "Refresh token expired or family revoked");
        }

        UserEntity user = userRepository.findWithSecurityById(current.getUserId())
                .orElseThrow(() -> new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "User not found"));
        if ("DISABLED".equals(user.getStatus())) {
            revokeFamilyInternal(current.getTokenFamilyId(), now);
            throw new AppException(ErrorCode.AUTH_ACCOUNT_DISABLED, "User disabled");
        }
        if ("LOCKED".equals(user.getStatus()) && user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new AppException(ErrorCode.AUTH_ACCOUNT_LOCKED, "User temporarily locked");
        }

        // Rotate refresh token
        String nextRaw = generateSecureToken();
        RefreshTokenEntity next = new RefreshTokenEntity();
        next.setId(UUID.randomUUID());
        next.setUserId(user.getId());
        next.setTokenFamilyId(current.getTokenFamilyId());
        next.setTokenHash(JwtTokenProvider.sha256Hex(nextRaw));
        next.setDeviceInfo(current.getDeviceInfo());
        next.setIpAddress(truncate(clientIp, 64));
        next.setExpiresAt(now.plusSeconds(jwtTokenProvider.getRefreshTtlSeconds()));
        next.setCreatedAt(now);
        refreshTokenRepository.save(next);

        current.setRevokedAt(now);
        current.setReplacedByTokenId(next.getId());
        refreshTokenRepository.save(current);

        activeSessionRepository.findByTokenFamilyId(current.getTokenFamilyId()).ifPresent(sess -> {
            sess.setLastSeenAt(now);
            activeSessionRepository.save(sess);
        });

        AuthUserView userView = buildUserView(user);
        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(),
                user.getUsername(),
                userView.roles(),
                userView.permissions(),
                current.getTokenFamilyId(),
                user.isMustChangePassword()
        );

        return new TokenResponse(accessToken, nextRaw, jwtTokenProvider.getAccessTtlSeconds(), userView);
    }

    @Transactional
    public void logout() {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        revokeFamilyInternal(principal.tokenFamilyId(), Instant.now());
    }

    @Transactional(readOnly = true)
    public AuthUserView me() {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        UserEntity user = userRepository.findWithSecurityById(principal.userId())
                .orElseThrow(() -> new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "User not found"));
        return buildUserView(user);
    }

    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        UserEntity user = userRepository.findWithSecurityById(principal.userId())
                .orElseThrow(() -> new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "User not found"));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new AppException(ErrorCode.AUTH_INVALID_CREDENTIALS, "Current password incorrect");
        }
        validatePasswordPolicy(request.newPassword());
        if (request.newPassword().equals(request.currentPassword())) {
            throw new AppException(ErrorCode.PASSWORD_UNCHANGED, "New password equals the current one");
        }

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        user.setUpdatedAt(now);
        userRepository.save(user);

        // Revoke all other active sessions for this user
        for (ActiveSessionEntity session : activeSessionRepository.findByUserIdAndRevokedAtIsNullOrderByLastSeenAtDesc(user.getId())) {
            if (!session.getTokenFamilyId().equals(principal.tokenFamilyId())) {
                revokeFamilyInternal(session.getTokenFamilyId(), now);
            }
        }

        auditService.record("AUTH_CHANGE_PASSWORD", "USER", user.getId().toString(), "Người dùng tự đổi mật khẩu", null, null);
    }

    @Transactional(readOnly = true)
    public List<ActiveSessionView> listMyActiveSessions() {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        return activeSessionRepository.findByUserIdAndRevokedAtIsNullOrderByLastSeenAtDesc(principal.userId()).stream()
                .map(s -> new ActiveSessionView(
                        s.getId(),
                        s.getTokenFamilyId(),
                        s.getIpAddress(),
                        s.getUserAgent(),
                        s.getLastSeenAt(),
                        s.getCreatedAt(),
                        s.getTokenFamilyId().equals(principal.tokenFamilyId())
                ))
                .toList();
    }

    @Transactional
    public void revokeMySession(UUID sessionId) {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        ActiveSessionEntity session = activeSessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Session not found"));
        if (!session.getUserId().equals(principal.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot revoke another user's session");
        }
        revokeFamilyInternal(session.getTokenFamilyId(), Instant.now());
    }

    @Transactional(readOnly = true)
    public PageResponse<LoginEventView> listMyLoginHistory(int page, int size) {
        ExamGuardPrincipal principal = SecurityUtils.requirePrincipal();
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.from(
                loginEventRepository.findByUserIdOrderByCreatedAtDesc(principal.userId(), PageRequest.of(Math.max(page, 0), safeSize)),
                e -> new LoginEventView(e.getId(), e.isSuccess(), e.getFailureReasonCode(), e.getIpAddress(), e.getUserAgent(), e.getCreatedAt())
        );
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        Optional<UserEntity> userOpt = userRepository.findWithSecurityByEmailIgnoreCase(request.email().trim());
        if (userOpt.isEmpty()) {
            // Silent success to prevent email enumeration
            return;
        }
        UserEntity user = userOpt.get();
        String rawToken = generateSecureToken();
        String tokenHash = JwtTokenProvider.sha256Hex(rawToken);
        redisSecurityStore.storePasswordResetToken(tokenHash, user.getId(), Duration.ofMinutes(30));

        if (smtpEnabled && mailSender != null) {
            try {
                SimpleMailMessage msg = new SimpleMailMessage();
                msg.setFrom(smtpFrom);
                msg.setTo(user.getEmail());
                msg.setSubject("[ExamGuard AI] Đặt lại mật khẩu tài khoản");
                msg.setText("Vui lòng sử dụng liên kết sau (có hiệu lực 30 phút) để đặt lại mật khẩu:\n"
                        + publicBaseUrl + "/reset-password?token=" + rawToken);
                mailSender.send(msg);
            } catch (Exception ex) {
                log.warn("Failed to send reset password email for userId={}: {}", user.getId(), ex.getMessage());
            }
        }
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        validatePasswordPolicy(request.newPassword());
        String tokenHash = JwtTokenProvider.sha256Hex(request.token().trim());
        UUID userId = redisSecurityStore.consumePasswordResetToken(tokenHash);
        if (userId == null) {
            throw new AppException(ErrorCode.INVALID_RESET_TOKEN, "Invalid or expired password reset token");
        }
        UserEntity user = userRepository.findWithSecurityById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        if ("LOCKED".equals(user.getStatus())) {
            user.setStatus("ACTIVE");
        }
        user.setMustChangePassword(false);
        user.setUpdatedAt(now);
        userRepository.save(user);

        revokeAllSessionsForUser(user.getId(), now);
        auditService.recordAs(user.getId(), "USER", "AUTH_RESET_PASSWORD", "USER", user.getId().toString(), "Đặt lại mật khẩu qua email", null, null);
    }

    @Transactional
    public void revokeAllSessionsForUser(UUID userId, Instant now) {
        List<ActiveSessionEntity> sessions = activeSessionRepository.findByUserIdAndRevokedAtIsNullOrderByLastSeenAtDesc(userId);
        for (ActiveSessionEntity s : sessions) {
            s.setRevokedAt(now);
            redisSecurityStore.revokeTokenFamily(s.getTokenFamilyId(), jwtTokenProvider.getAccessTtlSeconds());
        }
        activeSessionRepository.saveAll(sessions);
        refreshTokenRepository.revokeAllForUser(userId, now);
    }

    public AuthUserView buildUserView(UserEntity user) {
        Set<String> roleCodes = user.getRoles().stream()
                .map(RoleEntity::getCode)
                .collect(Collectors.toCollection(TreeSet::new));

        Set<String> effectivePerms = new TreeSet<>();
        for (RoleEntity role : user.getRoles()) {
            for (PermissionEntity perm : role.getPermissions()) {
                effectivePerms.add(perm.getCode());
            }
        }

        Instant now = Instant.now();
        List<UserPermissionOverrideEntity> overrides = overrideRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        for (UserPermissionOverrideEntity ov : overrides) {
            if (ov.getExpiresAt() != null && ov.getExpiresAt().isBefore(now)) {
                continue;
            }
            if ("GRANT".equals(ov.getEffect())) {
                effectivePerms.add(ov.getPermission().getCode());
            } else if ("DENY".equals(ov.getEffect())) {
                effectivePerms.remove(ov.getPermission().getCode());
            }
        }

        return new AuthUserView(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getProfile() != null ? user.getProfile().getFullName() : user.getUsername(),
                user.getProfile() != null ? user.getProfile().getStudentOrStaffCode() : null,
                user.getStatus(),
                user.isMustChangePassword(),
                Set.copyOf(roleCodes),
                Set.copyOf(effectivePerms)
        );
    }

    private void revokeFamilyInternal(UUID familyId, Instant now) {
        refreshTokenRepository.revokeFamily(familyId, now);
        activeSessionRepository.findByTokenFamilyId(familyId).ifPresent(sess -> {
            sess.setRevokedAt(now);
            activeSessionRepository.save(sess);
        });
        redisSecurityStore.revokeTokenFamily(familyId, jwtTokenProvider.getAccessTtlSeconds());
    }

    private void recordLoginEvent(UUID userId, String username, boolean success, String failureCode, String ip, String ua) {
        LoginEventEntity ev = new LoginEventEntity();
        ev.setId(UUID.randomUUID());
        ev.setUserId(userId);
        ev.setUsernameAttempted(truncate(username, 160));
        ev.setSuccess(success);
        ev.setFailureReasonCode(failureCode);
        ev.setIpAddress(truncate(ip, 64));
        ev.setUserAgent(truncate(ua, 500));
        ev.setCreatedAt(Instant.now());
        loginEventRepository.save(ev);
    }

    public static void validatePasswordPolicy(String password) {
        if (password == null || password.length() < 8) {
            throw new AppException(ErrorCode.PASSWORD_POLICY_FAILED, "Password shorter than 8 characters");
        }
    }

    private static String generateSecureToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}

