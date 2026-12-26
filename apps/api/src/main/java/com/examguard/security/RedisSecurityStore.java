package com.examguard.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Component
public class RedisSecurityStore {

    private static final Logger log = LoggerFactory.getLogger(RedisSecurityStore.class);
    private static final String REVOKED_FAMILY_PREFIX = "auth:revoked:family:";
    private static final String RESET_TOKEN_PREFIX = "auth:reset:";
    private static final String RATE_LIMIT_PREFIX = "auth:ratelimit:login:";

    private final StringRedisTemplate redis;

    public RedisSecurityStore(ObjectProvider<StringRedisTemplate> redisProvider) {
        this.redis = redisProvider.getIfAvailable();
    }

    public void revokeTokenFamily(UUID familyId, long ttlSeconds) {
        if (redis == null || familyId == null) return;
        try {
            redis.opsForValue().set(REVOKED_FAMILY_PREFIX + familyId, "1", Duration.ofSeconds(Math.max(60, ttlSeconds)));
        } catch (Exception ex) {
            log.warn("Redis revokeTokenFamily failed: {}", ex.getMessage());
        }
    }

    public boolean isTokenFamilyRevoked(UUID familyId) {
        if (redis == null || familyId == null) return false;
        try {
            return Boolean.TRUE.equals(redis.hasKey(REVOKED_FAMILY_PREFIX + familyId));
        } catch (Exception ex) {
            log.warn("Redis isTokenFamilyRevoked check failed: {}", ex.getMessage());
            return false;
        }
    }

    public long incrementLoginRateCounter(String key, Duration window) {
        if (redis == null) return 0L;
        try {
            String fullKey = RATE_LIMIT_PREFIX + key;
            Long count = redis.opsForValue().increment(fullKey);
            if (count != null && count == 1L) {
                redis.expire(fullKey, window);
            }
            return count != null ? count : 0L;
        } catch (Exception ex) {
            log.warn("Redis login rate limit failed: {}", ex.getMessage());
            return 0L;
        }
    }

    public void storePasswordResetToken(String tokenHash, UUID userId, Duration ttl) {
        if (redis == null) return;
        try {
            redis.opsForValue().set(RESET_TOKEN_PREFIX + tokenHash, userId.toString(), ttl);
        } catch (Exception ex) {
            log.warn("Redis storePasswordResetToken failed: {}", ex.getMessage());
        }
    }

    public UUID consumePasswordResetToken(String tokenHash) {
        if (redis == null) return null;
        try {
            String key = RESET_TOKEN_PREFIX + tokenHash;
            String val = redis.opsForValue().get(key);
            if (val == null) return null;
            redis.delete(key);
            return UUID.fromString(val);
        } catch (Exception ex) {
            log.warn("Redis consumePasswordResetToken failed: {}", ex.getMessage());
            return null;
        }
    }
}

