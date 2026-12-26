package com.examguard.security;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static Optional<ExamGuardPrincipal> currentPrincipalOptional() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof ExamGuardPrincipal principal) {
            return Optional.of(principal);
        }
        return Optional.empty();
    }

    public static ExamGuardPrincipal requirePrincipal() {
        return currentPrincipalOptional()
                .orElseThrow(() -> new AppException(ErrorCode.AUTH_SESSION_EXPIRED, "No authenticated principal"));
    }
}

