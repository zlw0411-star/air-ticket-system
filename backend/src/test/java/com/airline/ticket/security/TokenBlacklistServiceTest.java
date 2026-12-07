package com.airline.ticket.security;

import com.airline.ticket.config.RedisProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TokenBlacklistServiceTest {
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private TokenBlacklistService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        RedisProperties props = new RedisProperties();
        props.setEnabled(true);
        service = new TokenBlacklistService(redisTemplate, new ObjectMapper(), props);
    }

    @Test
    void blacklistsTokenWithRemainingTtl() {
        service.blacklistToken("jti-123", 60_000L);
        verify(valueOps).set(TokenBlacklistService.KEY_BLACKLIST_PREFIX + "jti-123", "1", Duration.ofMillis(60_000L));

        when(redisTemplate.hasKey(TokenBlacklistService.KEY_BLACKLIST_PREFIX + "jti-123")).thenReturn(true);
        assertTrue(service.isBlacklisted("jti-123"));
    }

    @Test
    void revokesTokensIssuedBeforeCutoff() {
        long cutoff = System.currentTimeMillis();
        service.revokeAllUserTokens(42L, 3600_000L);
        verify(valueOps).set(eq(TokenBlacklistService.KEY_REVOKED_BEFORE_PREFIX + 42L), anyString(), any(Duration.class));
        verify(redisTemplate).delete(TokenBlacklistService.KEY_USER_CACHE_PREFIX + 42L);

        when(valueOps.get(TokenBlacklistService.KEY_REVOKED_BEFORE_PREFIX + 42L))
                .thenReturn(String.valueOf(cutoff));

        assertTrue(service.isRevokedBefore(42L, new Date(cutoff - 1000)));
        assertFalse(service.isRevokedBefore(42L, new Date(cutoff + 1000)));
    }
}
