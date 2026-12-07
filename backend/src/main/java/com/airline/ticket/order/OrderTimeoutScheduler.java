package com.airline.ticket.order;

import com.airline.ticket.cache.RedisLockService;
import com.airline.ticket.config.RedisProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class OrderTimeoutScheduler {
    public static final String SCHEDULER_LOCK_KEY = "ats:lock:scheduler:order-timeout";

    private final OrderService orderService;
    private final RedisLockService redisLockService;
    private final RedisProperties redisProperties;

    public OrderTimeoutScheduler(OrderService orderService,
                                 RedisLockService redisLockService,
                                 RedisProperties redisProperties) {
        this.orderService = orderService;
        this.redisLockService = redisLockService;
        this.redisProperties = redisProperties;
    }

    @Scheduled(fixedDelay = 60000)
    public void cancelExpired() {
        Optional<String> lockToken = redisLockService.tryLock(
                SCHEDULER_LOCK_KEY,
                redisProperties.getSchedulerLockSeconds(),
                false
        );
        if (lockToken.isEmpty()) {
            return;
        }
        try {
            orderService.cancelExpiredOrders();
        } finally {
            redisLockService.unlock(SCHEDULER_LOCK_KEY, lockToken.get());
        }
    }
}
