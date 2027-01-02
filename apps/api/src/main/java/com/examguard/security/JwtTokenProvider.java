package com.examguard.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    private final SecretKey signingKey;
    private final long accessTtlSeconds;
    private final long refreshTtlSeconds;

    public JwtTokenProvider(JwtProperties properties) {
        String raw = properties.secret() != null ? properties.secret() : "examguard-default-dev-jwt-secret-key-min-32-bytes";
        this.signingKey = Keys.hmacShaKeyFor(sha256(raw));
        this.accessTtlSeconds = properties.accessTtlSeconds() > 0 ? properties.accessTtlSeconds() : 900L;
        this.refreshTtlSeconds = properties.refreshTtlSeconds() > 0 ? properties.refreshTtlSeconds() : 604800L;
    }

    public String generateAccessToken(
            UUID userId,
            String username,
            Set<String> roles,
            Set<String> permissions,
            UUID tokenFamilyId,
            boolean mustChangePassword
    ) {
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(accessTtlSeconds);
        return Jwts.builder()
                .subject(userId.toString())
                .claim("username", username)
                .claim("roles", roles)
                .claim("perms", permissions)
                .claim("fid", tokenFamilyId.toString())
                .claim("mcp", mustChangePassword)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(signingKey)
                .compact();
    }

    public ExamGuardPrincipal parseAccessToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            UUID userId = UUID.fromString(claims.getSubject());
            String username = claims.get("username", String.class);
            UUID familyId = UUID.fromString(claims.get("fid", String.class));
            Set<String> roles = extractStringSet(claims.get("roles"));
            Set<String> perms = extractStringSet(claims.get("perms"));
            boolean mustChangePassword = Boolean.TRUE.equals(claims.get("mcp", Boolean.class));
            return new ExamGuardPrincipal(userId, username, roles, perms, familyId, mustChangePassword);
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }

    public long getRefreshTtlSeconds() {
        return refreshTtlSeconds;
    }

    public static String sha256Hex(String value) {
        byte[] digest = sha256(value);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Set<String> extractStringSet(Object raw) {
        Set<String> result = new HashSet<>();
        if (raw instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
        }
        return Set.copyOf(result);
    }
}

