package com.examguard.security;

import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces JWT authentication on STOMP CONNECT headers (NEVER query string)
 * and strict RBAC + Session/Attempt scope checks on STOMP SUBSCRIBE (Master Spec v2 §11).
 */
@Component
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(WebSocketAuthChannelInterceptor.class);

    private static final Pattern SESSION_TOPIC_PATTERN =
            Pattern.compile("^/topic/sessions/([0-9a-fA-F-]{36})/(overview|student-status|alerts|incidents)$");
    private static final Pattern ATTEMPT_USER_QUEUE_PATTERN =
            Pattern.compile("^/user/queue/attempt/([0-9a-fA-F-]{36})/(control|timer|recovery)$");
    private static final Pattern ATTEMPT_TOPIC_PATTERN =
            Pattern.compile("^/topic/attempts/([0-9a-fA-F-]{36})/(control|timer|recovery)$");
    private static final Pattern USER_NOTIF_TOPIC_PATTERN =
            Pattern.compile("^/topic/users/([0-9a-fA-F-]{36})/notifications$");

    private final JwtTokenProvider tokenProvider;
    private final RedisSecurityStore redisSecurityStore;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamAttemptRepository attemptRepository;

    public WebSocketAuthChannelInterceptor(
            JwtTokenProvider tokenProvider,
            RedisSecurityStore redisSecurityStore,
            ExamSessionProctorRepository sessionProctorRepository,
            ExamSessionRepository sessionRepository,
            ExamAttemptRepository attemptRepository
    ) {
        this.tokenProvider = tokenProvider;
        this.redisSecurityStore = redisSecurityStore;
        this.sessionProctorRepository = sessionProctorRepository;
        this.sessionRepository = sessionRepository;
        this.attemptRepository = attemptRepository;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            handleConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            handleSubscribe(accessor);
        } else if (StompCommand.SEND.equals(command)) {
            // Clients only listen. A message sent straight to a broker topic would reach others as if the server wrote it.
            throw new AccessDeniedException("STOMP SEND is not supported");
        }
        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader == null) {
            authHeader = accessor.getFirstNativeHeader("authorization");
        }
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new AccessDeniedException("Missing Bearer token in STOMP CONNECT header");
        }
        String token = authHeader.substring(7).trim();
        ExamGuardPrincipal principal = tokenProvider.parseAccessToken(token);
        if (principal == null || redisSecurityStore.isTokenFamilyRevoked(principal.tokenFamilyId())) {
            throw new AccessDeniedException("Invalid or revoked access token");
        }

        if (principal.mustChangePassword()) {
            throw new AccessDeniedException("Password must be changed first");
        }

        List<GrantedAuthority> authorities = new ArrayList<>();
        for (String role : principal.roles()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        for (String perm : principal.permissions()) {
            authorities.add(new SimpleGrantedAuthority(perm));
        }

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, authorities);
        accessor.setUser(authentication);
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        ExamGuardPrincipal principal = extractPrincipal(accessor.getUser());
        if (principal == null) {
            throw new AccessDeniedException("Unauthenticated STOMP subscription");
        }

        String dest = accessor.getDestination();
        if (dest == null || dest.isBlank()) {
            throw new AccessDeniedException("Missing STOMP subscription destination");
        }

        if ("/user/queue/notifications".equals(dest)) {
            return;
        }

        Matcher sessionMatcher = SESSION_TOPIC_PATTERN.matcher(dest);
        if (sessionMatcher.matches()) {
            UUID sessionId = UUID.fromString(sessionMatcher.group(1));
            if (canMonitorSession(principal, sessionId)) {
                return;
            }
            log.warn("Denied WS SUBSCRIBE [userId={}, dest={}]", principal.userId(), dest);
            throw new AccessDeniedException("Insufficient permission or session scope for topic subscription");
        }

        Matcher attemptMatcher = ATTEMPT_USER_QUEUE_PATTERN.matcher(dest);
        if (!attemptMatcher.matches()) {
            attemptMatcher = ATTEMPT_TOPIC_PATTERN.matcher(dest);
        }
        if (attemptMatcher.matches()) {
            UUID attemptId = UUID.fromString(attemptMatcher.group(1));
            if (principal.hasRole("ADMIN")) {
                return;
            }
            boolean isOwner = attemptRepository.findById(attemptId)
                    .map(a -> a.getStudentId().equals(principal.userId()))
                    .orElse(false);
            if (isOwner) {
                return;
            }
            log.warn("Denied WS attempt queue SUBSCRIBE [userId={}, dest={}]", principal.userId(), dest);
            throw new AccessDeniedException("Cannot subscribe to another student's attempt queue");
        }

        Matcher userNotifMatcher = USER_NOTIF_TOPIC_PATTERN.matcher(dest);
        if (userNotifMatcher.matches()) {
            UUID targetUserId = UUID.fromString(userNotifMatcher.group(1));
            if (principal.userId().equals(targetUserId)) {
                return;
            }
            log.warn("Denied WS user notification SUBSCRIBE [userId={}, dest={}]", principal.userId(), dest);
            throw new AccessDeniedException("Cannot subscribe to another user's notifications");
        }

        log.warn("Denied unknown WS SUBSCRIBE destination [userId={}, dest={}]", principal.userId(), dest);
        throw new AccessDeniedException("Unsupported WebSocket destination");
    }

    private boolean canMonitorSession(ExamGuardPrincipal principal, UUID sessionId) {
        if (principal.hasRole("ADMIN")) {
            return true;
        }
        boolean hasMonitorPerm = principal.hasPermission("PROCTORING_READ") || principal.hasPermission("ATTEMPT_READ");
        if (!hasMonitorPerm) {
            return false;
        }
        if (sessionProctorRepository.existsBySessionIdAndUserId(sessionId, principal.userId())) {
            return true;
        }
        return sessionRepository.findById(sessionId)
                .map(s -> s.getCreatedBy().equals(principal.userId()))
                .orElse(false);
    }

    private static ExamGuardPrincipal extractPrincipal(Principal user) {
        if (user instanceof UsernamePasswordAuthenticationToken token
                && token.getPrincipal() instanceof ExamGuardPrincipal egp) {
            return egp;
        }
        return null;
    }
}

