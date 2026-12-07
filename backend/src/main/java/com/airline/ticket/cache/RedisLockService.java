package com.airline.ticket.cache;

import com.airline.ticket.config.RedisProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

@Service
public class RedisLockService {
    private static final Logger log = LoggerFactory.getLogger(RedisLockService.class);
    private static final String NOOP_TOKEN = "__NOOP__";

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then " +
            "  return redis.call('del', KEYS[1]) " +
            "else " +
            "  return 0 " +
            "end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final RedisProperties properties;

    public RedisLockService(StringRedisTemplate redisTemplate, RedisProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public Optional<String> tryLock(String key, long ttlSeconds, boolean failOpen) {
        if (!isEnabled()) {
            return Optional.of(NOOP_TOKEN);
        }
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(key, token, Duration.ofSeconds(Math.max(1L, ttlSeconds)));
            return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
        } catch (Exception ex) {
            log.warn("Redis lock acquire failed for {} (failOpen={}): {}", key, failOpen, ex.getMessage());
            return failOpen ? Optional.of(NOOP_TOKEN) : Optional.empty();
        }
    }

    public void unlock(String key, String token) {
        if (!isEnabled() || token == null || NOOP_TOKEN.equals(token)) {
            return;
        }
        try {
            redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(key), token);
        } catch (Exception ex) {
            log.warn("Redis lock release failed for {}: {}", key, ex.getMessage());
        }
    }

    private boolean isEnabled() {
        return properties != null && properties.isEnabled() && redisTemplate != null;
    }
}
