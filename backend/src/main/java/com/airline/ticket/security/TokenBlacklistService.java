package com.airline.ticket.security;

import com.airline.ticket.config.RedisProperties;
import com.airline.ticket.user.SysUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Date;

@Service
public class TokenBlacklistService {
    private static final Logger log = LoggerFactory.getLogger(TokenBlacklistService.class);

    public static final String KEY_BLACKLIST_PREFIX = "ats:auth:blacklist:";
    public static final String KEY_REVOKED_BEFORE_PREFIX = "ats:auth:revoked-before:";
    public static final String KEY_USER_CACHE_PREFIX = "ats:auth:user:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisProperties properties;

    public TokenBlacklistService(StringRedisTemplate redisTemplate,
                                 ObjectMapper objectMapper,
                                 RedisProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void blacklistToken(String jti, long remainingMillis) {
        if (!isEnabled() || !StringUtils.hasText(jti) || remainingMillis <= 0) {
            return;
        }
        try {
            redisTemplate.opsForValue()
                    .set(KEY_BLACKLIST_PREFIX + jti, "1", Duration.ofMillis(remainingMillis));
        } catch (Exception ex) {
            log.warn("Redis blacklist write failed for jti {}: {}", jti, ex.getMessage());
        }
    }

    public boolean isBlacklisted(String jti) {
        if (!isEnabled() || !StringUtils.hasText(jti)) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(KEY_BLACKLIST_PREFIX + jti));
        } catch (Exception ex) {
            log.warn("Redis blacklist check failed for jti {}: {}", jti, ex.getMessage());
            return false;
        }
    }

    public void revokeAllUserTokens(Long userId, long jwtExpireMillis) {
        if (!isEnabled() || userId == null) {
            return;
        }
        try {
            long ttlMillis = Math.max(60_000L, jwtExpireMillis);
            redisTemplate.opsForValue().set(
                    KEY_REVOKED_BEFORE_PREFIX + userId,
                    String.valueOf(System.currentTimeMillis()),
                    Duration.ofMillis(ttlMillis)
            );
            redisTemplate.delete(KEY_USER_CACHE_PREFIX + userId);
        } catch (Exception ex) {
            log.warn("Redis revokeAllUserTokens failed for user {}: {}", userId, ex.getMessage());
        }
    }

    public boolean isRevokedBefore(Long userId, Date issuedAt) {
        if (!isEnabled() || userId == null || issuedAt == null) {
            return false;
        }
        try {
            String raw = redisTemplate.opsForValue().get(KEY_REVOKED_BEFORE_PREFIX + userId);
            if (!StringUtils.hasText(raw)) {
                return false;
            }
            long revokedBefore = Long.parseLong(raw);
            return issuedAt.getTime() < revokedBefore;
        } catch (Exception ex) {
            log.warn("Redis revoked-before check failed for user {}: {}", userId, ex.getMessage());
            return false;
        }
    }

    public SysUser getCachedUser(Long userId) {
        if (!isEnabled() || userId == null) {
            return null;
        }
        try {
            String json = redisTemplate.opsForValue().get(KEY_USER_CACHE_PREFIX + userId);
            if (!StringUtils.hasText(json)) {
                return null;
            }
            return objectMapper.readValue(json, SysUser.class);
        } catch (Exception ex) {
            log.warn("Redis user cache read failed for user {}: {}", userId, ex.getMessage());
            return null;
        }
    }

    public void cacheUser(SysUser user) {
        if (!isEnabled() || user == null || user.getId() == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(user);
            long ttl = Math.max(10L, properties.getUserCacheTtlSeconds());
            redisTemplate.opsForValue().set(KEY_USER_CACHE_PREFIX + user.getId(), json, Duration.ofSeconds(ttl));
        } catch (Exception ex) {
            log.warn("Redis user cache write failed for user {}: {}", user.getId(), ex.getMessage());
        }
    }

    public void evictUserCache(Long userId) {
        if (!isEnabled() || userId == null) {
            return;
        }
        try {
            redisTemplate.delete(KEY_USER_CACHE_PREFIX + userId);
        } catch (Exception ex) {
            log.warn("Redis user cache evict failed for user {}: {}", userId, ex.getMessage());
        }
    }

    private boolean isEnabled() {
        return properties != null && properties.isEnabled() && redisTemplate != null;
    }
}
