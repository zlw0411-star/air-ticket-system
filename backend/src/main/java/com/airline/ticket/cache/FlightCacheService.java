package com.airline.ticket.cache;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.config.RedisProperties;
import com.airline.ticket.flight.FlightVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Service
public class FlightCacheService {
    private static final Logger log = LoggerFactory.getLogger(FlightCacheService.class);

    public static final String KEY_DETAIL_PREFIX = "ats:flight:detail:";
    public static final String KEY_CITIES = "ats:flight:cities";
    public static final String KEY_SEARCH_VERSION = "ats:flight:search:ver";
    public static final String KEY_SEARCH_PREFIX = "ats:flight:search:v";
    public static final String NULL_SENTINEL = "__NULL__";
    private static final long NULL_TTL_SECONDS = 30L;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisProperties properties;
    private final Cache<Long, FlightVO> detailL1Cache;
    private final Cache<String, List<String>> citiesL1Cache;

    public FlightCacheService(StringRedisTemplate redisTemplate,
                              ObjectMapper objectMapper,
                              RedisProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        long l1Ttl = properties != null ? Math.max(5L, properties.getLocalCacheTtlSeconds()) : 20L;
        this.detailL1Cache = Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofSeconds(l1Ttl))
                .build();
        this.citiesL1Cache = Caffeine.newBuilder()
                .maximumSize(8)
                .expireAfterWrite(Duration.ofSeconds(l1Ttl * 3))
                .build();
    }

    public static FlightCacheService noop() {
        RedisProperties disabled = new RedisProperties();
        disabled.setEnabled(false);
        return new FlightCacheService(null, new ObjectMapper(), disabled);
    }

    public FlightVO getDetail(Long flightId, Supplier<FlightVO> loader) {
        if (!isEnabled() || flightId == null) {
            return loader.get();
        }
        FlightVO l1Hit = detailL1Cache.getIfPresent(flightId);
        if (l1Hit != null) {
            return l1Hit;
        }
        String key = KEY_DETAIL_PREFIX + flightId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (NULL_SENTINEL.equals(cached)) {
                throw new BusinessException("航班不存在");
            }
            if (StringUtils.hasText(cached)) {
                FlightVO vo = objectMapper.readValue(cached, FlightVO.class);
                detailL1Cache.put(flightId, vo);
                return vo;
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Redis read failed for {}, fallback to DB: {}", key, ex.getMessage());
            return loader.get();
        }

        try {
            FlightVO vo = loader.get();
            writeJson(key, vo, withJitter(properties.getFlightDetailTtlSeconds(), 30));
            if (vo != null) {
                detailL1Cache.put(flightId, vo);
            }
            return vo;
        } catch (BusinessException ex) {
            if ("航班不存在".equals(ex.getMessage())) {
                writeRaw(key, NULL_SENTINEL, NULL_TTL_SECONDS);
            }
            throw ex;
        }
    }

    public List<String> getCities(Supplier<List<String>> loader) {
        if (!isEnabled()) {
            return loader.get();
        }
        List<String> l1Hit = citiesL1Cache.getIfPresent(KEY_CITIES);
        if (l1Hit != null) {
            return l1Hit;
        }
        try {
            String cached = redisTemplate.opsForValue().get(KEY_CITIES);
            if (StringUtils.hasText(cached)) {
                List<String> cities = objectMapper.readValue(cached, new TypeReference<List<String>>() {});
                citiesL1Cache.put(KEY_CITIES, cities);
                return cities;
            }
        } catch (Exception ex) {
            log.warn("Redis read failed for {}, fallback to DB: {}", KEY_CITIES, ex.getMessage());
            return loader.get();
        }
        List<String> cities = loader.get();
        writeJson(KEY_CITIES, cities, withJitter(properties.getCitiesTtlSeconds(), 60));
        if (cities != null) {
            citiesL1Cache.put(KEY_CITIES, cities);
        }
        return cities;
    }

    public PageResult<FlightVO> getSearch(String departureCity,
                                          String arrivalCity,
                                          LocalDate date,
                                          int page,
                                          int size,
                                          Supplier<PageResult<FlightVO>> loader) {
        if (!isEnabled()) {
            return loader.get();
        }
        String key;
        try {
            String version = redisTemplate.opsForValue().get(KEY_SEARCH_VERSION);
            if (!StringUtils.hasText(version)) {
                version = "1";
            }
            key = buildSearchKey(version, departureCity, arrivalCity, date, page, size);
            String cached = redisTemplate.opsForValue().get(key);
            if (StringUtils.hasText(cached)) {
                return objectMapper.readValue(cached, new TypeReference<PageResult<FlightVO>>() {});
            }
        } catch (Exception ex) {
            log.warn("Redis search read failed, fallback to DB: {}", ex.getMessage());
            return loader.get();
        }

        PageResult<FlightVO> result = loader.get();
        writeJson(key, result, withJitter(properties.getFlightSearchTtlSeconds(), 15));
        return result;
    }

    public void evictFlightAfterCommit(Long flightId, boolean evictCities) {
        if (!isEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictFlightNow(flightId, evictCities);
                }
            });
        } else {
            evictFlightNow(flightId, evictCities);
        }
    }

    public void evictFlightNow(Long flightId, boolean evictCities) {
        if (!isEnabled()) {
            return;
        }
        if (flightId != null) {
            detailL1Cache.invalidate(flightId);
        }
        if (evictCities) {
            citiesL1Cache.invalidateAll();
        }
        try {
            if (flightId != null) {
                redisTemplate.delete(KEY_DETAIL_PREFIX + flightId);
            }
            redisTemplate.opsForValue().increment(KEY_SEARCH_VERSION);
            if (evictCities) {
                redisTemplate.delete(KEY_CITIES);
            }
        } catch (Exception ex) {
            log.warn("Redis eviction failed for flight {}: {}", flightId, ex.getMessage());
        }
    }

    private String buildSearchKey(String version,
                                  String departureCity,
                                  String arrivalCity,
                                  LocalDate date,
                                  int page,
                                  int size) {
        String dep = StringUtils.hasText(departureCity) ? departureCity.trim() : "*";
        String arr = StringUtils.hasText(arrivalCity) ? arrivalCity.trim() : "*";
        String d = date != null ? date.toString() : "*";
        return KEY_SEARCH_PREFIX + version + ":" + dep + ":" + arr + ":" + d + ":" + page + ":" + size;
    }

    private void writeJson(String key, Object value, long ttlSeconds) {
        try {
            String json = objectMapper.writeValueAsString(value);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(ttlSeconds));
        } catch (Exception ex) {
            log.warn("Redis write failed for {}: {}", key, ex.getMessage());
        }
    }

    private void writeRaw(String key, String value, long ttlSeconds) {
        try {
            redisTemplate.opsForValue().set(key, value, Duration.ofSeconds(ttlSeconds));
        } catch (Exception ex) {
            log.warn("Redis write failed for {}: {}", key, ex.getMessage());
        }
    }

    private long withJitter(long baseSeconds, int maxJitterSeconds) {
        long safeBase = Math.max(1L, baseSeconds);
        int jitter = maxJitterSeconds > 0 ? ThreadLocalRandom.current().nextInt(maxJitterSeconds + 1) : 0;
        return safeBase + jitter;
    }

    private boolean isEnabled() {
        return properties != null && properties.isEnabled() && redisTemplate != null;
    }
}
