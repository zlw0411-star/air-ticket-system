package com.airline.ticket.admin;

import com.airline.ticket.ai.AiProperties;
import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.config.RedisProperties;
import com.airline.ticket.order.OperationLog;
import com.airline.ticket.order.OperationLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 实时系统可观测性与操作审计接口：
 * 将 Java 21 虚拟线程、Redis 两级缓存、RabbitMQ、Resilience4j 熔断器与审计日志实时可视化到管理后台。
 */
@RestController
@RequestMapping("/api/admin")
public class ObservabilityController {
    private final RedisProperties redisProperties;
    private final AiProperties aiProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectProvider<CircuitBreakerRegistry> cbRegistryProvider;
    private final OperationLogMapper operationLogMapper;
    private final boolean virtualThreadsEnabled;
    private final boolean rabbitEnabled;

    public ObservabilityController(RedisProperties redisProperties,
                                   AiProperties aiProperties,
                                   ObjectProvider<StringRedisTemplate> redisTemplateProvider,
                                   ObjectProvider<CircuitBreakerRegistry> cbRegistryProvider,
                                   OperationLogMapper operationLogMapper,
                                   @Value("${spring.threads.virtual.enabled:false}") boolean virtualThreadsEnabled,
                                   @Value("${app.rabbitmq.enabled:false}") boolean rabbitEnabled) {
        this.redisProperties = redisProperties;
        this.aiProperties = aiProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.cbRegistryProvider = cbRegistryProvider;
        this.operationLogMapper = operationLogMapper;
        this.virtualThreadsEnabled = virtualThreadsEnabled;
        this.rabbitEnabled = rabbitEnabled;
    }

    @GetMapping("/observability")
    public ApiResponse<Map<String, Object>> snapshot() {
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long maxMb = rt.maxMemory() / (1024 * 1024);
        long uptimeSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000;

        String redisStatus = checkRedis();
        Map<String, Object> cbInfo = checkCircuitBreaker();

        List<OperationLog> logs = operationLogMapper.selectList(
                new LambdaQueryWrapper<OperationLog>()
                        .orderByDesc(OperationLog::getId)
                        .last("LIMIT 20"));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("javaVersion", System.getProperty("java.version"));
        data.put("virtualThreadsEnabled", virtualThreadsEnabled);
        data.put("currentRequestVirtualThread", Thread.currentThread().isVirtual());
        data.put("heapUsedMb", usedMb);
        data.put("heapMaxMb", maxMb);
        data.put("uptimeSeconds", uptimeSec);
        data.put("cacheMode", "Caffeine L1 + Redis L2 (" + redisStatus + ")");
        data.put("redisStatus", redisStatus);
        data.put("rabbitMqMode", rabbitEnabled ? "ENABLED (DLX Delay Queue)" : "GRACEFUL_FALLBACK (Scheduler)");
        data.put("aiMode", aiProperties.hasExternalLlm() ? "LLM_ENHANCED (" + aiProperties.getModel() + ")" : "LOCAL_TOOL_ROUTER");
        data.put("circuitBreaker", cbInfo);
        data.put("auditLogs", logs);
        return ApiResponse.ok(data);
    }

    private String checkRedis() {
        if (!redisProperties.isEnabled()) {
            return "DISABLED";
        }
        StringRedisTemplate tpl = redisTemplateProvider.getIfAvailable();
        if (tpl == null || tpl.getConnectionFactory() == null) {
            return "UNAVAILABLE";
        }
        try (RedisConnection conn = tpl.getConnectionFactory().getConnection()) {
            String pong = conn.ping();
            return "PONG".equalsIgnoreCase(pong) ? "UP" : "DEGRADED";
        } catch (Exception ex) {
            return "FALLBACK_DB";
        }
    }

    private Map<String, Object> checkCircuitBreaker() {
        CircuitBreakerRegistry registry = cbRegistryProvider.getIfAvailable();
        if (registry == null) {
            return Map.of("name", "aiAssistant", "state", "CLOSED", "failureRate", 0);
        }
        CircuitBreaker cb = registry.circuitBreaker("aiAssistant");
        return Map.of(
                "name", cb.getName(),
                "state", cb.getState().name(),
                "failureRate", Math.max(0f, cb.getMetrics().getFailureRate()),
                "bufferedCalls", cb.getMetrics().getNumberOfBufferedCalls()
        );
    }
}
