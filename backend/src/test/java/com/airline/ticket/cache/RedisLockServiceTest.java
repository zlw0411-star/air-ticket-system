package com.airline.ticket.cache;

import com.airline.ticket.config.RedisProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RedisLockServiceTest {
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private RedisLockService lockService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        RedisProperties props = new RedisProperties();
        props.setEnabled(true);
        lockService = new RedisLockService(redisTemplate, props);
    }

    @Test
    void acquiresAndUnlocksWithMatchingToken() {
        when(valueOps.setIfAbsent(eq("ats:lock:test"), anyString(), eq(Duration.ofSeconds(5))))
                .thenReturn(true);

        Optional<String> token = lockService.tryLock("ats:lock:test", 5, true);
        assertTrue(token.isPresent());

        lockService.unlock("ats:lock:test", token.get());
        verify(redisTemplate).execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of("ats:lock:test")), eq(token.get()));
    }

    @Test
    void returnsEmptyWhenLockAlreadyHeld() {
        when(valueOps.setIfAbsent(eq("ats:lock:busy"), anyString(), any(Duration.class)))
                .thenReturn(false);

        Optional<String> token = lockService.tryLock("ats:lock:busy", 5, true);
        assertTrue(token.isEmpty());
    }

    @Test
    void respectsFailOpenPolicyWhenRedisFails() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertTrue(lockService.tryLock("ats:lock:order", 5, true).isPresent());
        assertTrue(lockService.tryLock("ats:lock:sched", 50, false).isEmpty());
    }
}
