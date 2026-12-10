package com.airline.ticket.order;

import com.airline.ticket.cache.RedisLockService;
import com.airline.ticket.common.ApiResponse;
import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.airline.ticket.config.RedisProperties;
import com.airline.ticket.ratelimit.RateLimit;
import com.airline.ticket.security.AuthUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private static final String ORDER_CREATE_LOCK_PREFIX = "ats:lock:order:create:";

    private final OrderService orderService;
    private final RedisLockService redisLockService;
    private final RedisProperties redisProperties;

    public OrderController(OrderService orderService,
                           RedisLockService redisLockService,
                           RedisProperties redisProperties) {
        this.orderService = orderService;
        this.redisLockService = redisLockService;
        this.redisProperties = redisProperties;
    }

    @PostMapping
    @RateLimit(scene = "order_create", keyType = RateLimit.KeyType.USER, windowSeconds = 10, maxRequests = 3)
    public ApiResponse<OrderService.OrderDetailVO> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody OrderService.CreateOrderReq req) {
        String lockKey = buildCreateLockKey(req);
        Optional<String> lockToken = redisLockService.tryLock(lockKey, redisProperties.getOrderLockSeconds(), true);
        if (lockToken.isEmpty()) {
            throw new BusinessException(429, "请勿重复提交订单，请稍后再试");
        }
        try {
            return ApiResponse.ok(orderService.create(req, idempotencyKey));
        } finally {
            redisLockService.unlock(lockKey, lockToken.get());
        }
    }

    private String buildCreateLockKey(OrderService.CreateOrderReq req) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String userKey = (auth != null && auth.getPrincipal() instanceof AuthUser authUser && authUser.getId() != null)
                ? String.valueOf(authUser.getId()) : "anon";
        String flightKey = req != null && req.flightId() != null ? String.valueOf(req.flightId()) : "0";
        String cabinKey = req != null && "BUSINESS".equalsIgnoreCase(req.cabinType()) ? "BUSINESS" : "ECONOMY";
        return ORDER_CREATE_LOCK_PREFIX + userKey + ":" + flightKey + ":" + cabinKey;
    }

    @GetMapping
    public ApiResponse<PageResult<OrderService.OrderDetailVO>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(orderService.myOrders(page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderService.OrderDetailVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(orderService.detail(id));
    }

    @PostMapping("/{id}/pay")
    public ApiResponse<OrderService.OrderDetailVO> pay(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ApiResponse.ok(orderService.pay(id, idempotencyKey));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<OrderService.OrderDetailVO> cancel(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ApiResponse.ok(orderService.cancel(id, idempotencyKey));
    }
}
