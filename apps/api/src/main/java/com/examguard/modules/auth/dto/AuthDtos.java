package com.examguard.modules.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(
            @NotBlank String username,
            @NotBlank String password,
            String deviceFingerprint
    ) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 128) String newPassword
    ) {}

    public record ForgotPasswordRequest(@NotBlank @Email String email) {}

    public record ResetPasswordRequest(
            @NotBlank String token,
            @NotBlank @Size(min = 8, max = 128) String newPassword
    ) {}

    public record AuthUserView(
            UUID id,
            String username,
            String email,
            String fullName,
            String studentOrStaffCode,
            String status,
            boolean mustChangePassword,
            Set<String> roles,
            Set<String> permissions
    ) {}

    public record TokenResponse(
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            AuthUserView user
    ) {}

    public record ActiveSessionView(
            UUID id,
            UUID tokenFamilyId,
            String ipAddress,
            String userAgent,
            Instant lastSeenAt,
            Instant createdAt,
            boolean current
    ) {}

    public record LoginEventView(
            UUID id,
            boolean success,
            String failureReasonCode,
            String ipAddress,
            String userAgent,
            Instant createdAt
    ) {}
}

