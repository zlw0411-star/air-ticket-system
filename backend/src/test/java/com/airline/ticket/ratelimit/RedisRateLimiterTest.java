package com.airline.ticket.ratelimit;

import com.airline.ticket.config.RedisProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RedisRateLimiterTest {
    private StringRedisTemplate redisTemplate;
    private RedisRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        RedisProperties props = new RedisProperties();
        props.setEnabled(true);
        rateLimiter = new RedisRateLimiter(redisTemplate, props);
    }

    @Test
    void allowsAndBlocksBasedOnLuaResult() {
        when(redisTemplate.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of("ats:ratelimit:login:ip:1.2.3.4")),
                any(), any(), any(), any())).thenReturn(1L, 0L);

        assertTrue(rateLimiter.allow("login", "ip:1.2.3.4", 60, 10));
        assertFalse(rateLimiter.allow("login", "ip:1.2.3.4", 60, 10));
    }

    @Test
    void failsOpenWhenRedisThrows() {
        when(redisTemplate.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertTrue(rateLimiter.allow("order_create", "u:1", 10, 3));
    }
}
