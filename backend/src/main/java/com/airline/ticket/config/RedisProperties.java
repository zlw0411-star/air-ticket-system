package com.airline.ticket.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.redis")
public class RedisProperties {
    private boolean enabled = true;
    private long flightDetailTtlSeconds = 300;
    private long flightSearchTtlSeconds = 60;
    private long citiesTtlSeconds = 1800;
    private long userCacheTtlSeconds = 300;
    private long orderLockSeconds = 5;
    private long schedulerLockSeconds = 50;
    private long localCacheTtlSeconds = 20;
}
