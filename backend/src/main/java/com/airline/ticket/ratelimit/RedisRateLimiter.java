package com.airline.ticket.ratelimit;

import com.airline.ticket.config.RedisProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.UUID;

@Service
public class RedisRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    public static final String KEY_PREFIX = "ats:ratelimit:";

    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>(
            "local key = KEYS[1] " +
            "local now = tonumber(ARGV[1]) " +
            "local window = tonumber(ARGV[2]) " +
            "local limit = tonumber(ARGV[3]) " +
            "local member = ARGV[4] " +
            "redis.call('ZREMRANGEBYSCORE', key, 0, now - window) " +
            "local count = redis.call('ZCARD', key) " +
            "if count >= limit then " +
            "  return 0 " +
            "end " +
            "redis.call('ZADD', key, now, member) " +
            "redis.call('PEXPIRE', key, window + 5000) " +
            "return 1",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final RedisProperties properties;

    public RedisRateLimiter(StringRedisTemplate redisTemplate, RedisProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public boolean allow(String scene, String subject, long windowSeconds, int maxRequests) {
        if (!isEnabled() || windowSeconds <= 0 || maxRequests <= 0) {
            return true;
        }
        String key = KEY_PREFIX + scene + ":" + subject;
        long nowMillis = System.currentTimeMillis();
        long windowMillis = windowSeconds * 1000L;
        String member = nowMillis + "-" + UUID.randomUUID();
        try {
            Long allowed = redisTemplate.execute(
                    SLIDING_WINDOW_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(nowMillis),
                    String.valueOf(windowMillis),
                    String.valueOf(maxRequests),
                    member
            );
            return allowed == null || allowed == 1L;
        } catch (Exception ex) {
            log.warn("Redis rate limit failed for {}, fail-open: {}", key, ex.getMessage());
            return true;
        }
    }

    private boolean isEnabled() {
        return properties != null && properties.isEnabled() && redisTemplate != null;
    }
}
