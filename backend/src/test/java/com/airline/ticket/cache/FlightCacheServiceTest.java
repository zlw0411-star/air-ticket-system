package com.airline.ticket.cache;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.config.RedisProperties;
import com.airline.ticket.flight.FlightVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FlightCacheServiceTest {
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private ObjectMapper objectMapper;
    private FlightCacheService cacheService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        objectMapper = new ObjectMapper();
        RedisProperties props = new RedisProperties();
        props.setEnabled(true);
        props.setFlightDetailTtlSeconds(300);
        cacheService = new FlightCacheService(redisTemplate, objectMapper, props);
    }

    @Test
    void returnsCachedDetailWithoutCallingLoader() throws Exception {
        FlightVO vo = new FlightVO();
        vo.setId(10L);
        vo.setFlightNo("CA1234");
        when(valueOps.get(FlightCacheService.KEY_DETAIL_PREFIX + 10L))
                .thenReturn(objectMapper.writeValueAsString(vo));

        AtomicInteger loaderCalls = new AtomicInteger();
        FlightVO result = cacheService.getDetail(10L, () -> {
            loaderCalls.incrementAndGet();
            return new FlightVO();
        });

        assertEquals("CA1234", result.getFlightNo());
        assertEquals(0, loaderCalls.get());

        // Second read should hit L1 Caffeine cache without touching Redis again
        FlightVO l1Result = cacheService.getDetail(10L, () -> new FlightVO());
        assertEquals("CA1234", l1Result.getFlightNo());
        verify(valueOps, times(1)).get(FlightCacheService.KEY_DETAIL_PREFIX + 10L);
    }

    @Test
    void cachesNullSentinelToPreventPenetration() {
        when(valueOps.get(FlightCacheService.KEY_DETAIL_PREFIX + 99L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> cacheService.getDetail(99L, () -> {
            throw new BusinessException("航班不存在");
        }));

        verify(valueOps).set(eq(FlightCacheService.KEY_DETAIL_PREFIX + 99L),
                eq(FlightCacheService.NULL_SENTINEL), any(Duration.class));

        when(valueOps.get(FlightCacheService.KEY_DETAIL_PREFIX + 99L))
                .thenReturn(FlightCacheService.NULL_SENTINEL);
        AtomicInteger loaderCalls = new AtomicInteger();
        assertThrows(BusinessException.class, () -> cacheService.getDetail(99L, () -> {
            loaderCalls.incrementAndGet();
            return new FlightVO();
        }));
        assertEquals(0, loaderCalls.get());
    }

    @Test
    void fallsBackToLoaderWhenRedisIsUnavailable() {
        when(valueOps.get(FlightCacheService.KEY_DETAIL_PREFIX + 5L))
                .thenThrow(new RedisConnectionFailureException("connection refused"));

        FlightVO expected = new FlightVO();
        expected.setId(5L);
        expected.setFlightNo("MU5678");

        FlightVO actual = cacheService.getDetail(5L, () -> expected);
        assertEquals("MU5678", actual.getFlightNo());
    }

    @Test
    void evictFlightNowDeletesDetailBumpsSearchVersionAndOptionalCities() {
        cacheService.evictFlightNow(7L, true);

        verify(redisTemplate).delete(FlightCacheService.KEY_DETAIL_PREFIX + 7L);
        verify(valueOps).increment(FlightCacheService.KEY_SEARCH_VERSION);
        verify(redisTemplate).delete(FlightCacheService.KEY_CITIES);
    }
}
