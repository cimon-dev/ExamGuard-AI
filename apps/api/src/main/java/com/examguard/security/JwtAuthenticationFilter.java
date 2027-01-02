package com.examguard.security;

import com.examguard.common.error.ApiErrorResponse;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.web.TraceIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** Own account only: profile, password, sign-in sessions. */
    private static final String AUTH_PATH = "/api/v1/auth/";

    private final JwtTokenProvider tokenProvider;
    private final RedisSecurityStore redisSecurityStore;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(
            JwtTokenProvider tokenProvider,
            RedisSecurityStore redisSecurityStore,
            ObjectMapper objectMapper
    ) {
        this.tokenProvider = tokenProvider;
        this.redisSecurityStore = redisSecurityStore;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            ExamGuardPrincipal principal = tokenProvider.parseAccessToken(token);
            if (principal != null && !redisSecurityStore.isTokenFamilyRevoked(principal.tokenFamilyId())) {
                if (principal.mustChangePassword() && !request.getRequestURI().startsWith(AUTH_PATH)) {
                    rejectUntilPasswordChanged(response);
                    return;
                }
                List<GrantedAuthority> authorities = new ArrayList<>();
                for (String role : principal.roles()) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
                }
                for (String perm : principal.permissions()) {
                    authorities.add(new SimpleGrantedAuthority(perm));
                }
                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(principal, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        filterChain.doFilter(request, response);
    }

    /** Someone else chose this password; nothing opens before its owner replaces it. */
    private void rejectUntilPasswordChanged(HttpServletResponse response) throws IOException {
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);
        response.setStatus(ErrorCode.PASSWORD_CHANGE_REQUIRED.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), new ApiErrorResponse(
                ErrorCode.PASSWORD_CHANGE_REQUIRED.name(), traceId != null ? traceId : "unknown", Instant.now(), null));
    }
}

