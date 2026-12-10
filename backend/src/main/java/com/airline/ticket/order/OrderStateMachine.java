package com.airline.ticket.order;

import com.airline.ticket.common.BusinessException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 显式订单状态机（借鉴 java-ee 订单状态流转集中校验）。
 */
public enum OrderStateMachine {
    PENDING_PAYMENT,
    PAID,
    CANCELLED,
    REFUNDED;

    private static final Map<OrderStateMachine, Set<OrderStateMachine>> ALLOWED = Map.of(
            PENDING_PAYMENT, EnumSet.of(PAID, CANCELLED),
            PAID, EnumSet.of(REFUNDED),
            CANCELLED, EnumSet.noneOf(OrderStateMachine.class),
            REFUNDED, EnumSet.noneOf(OrderStateMachine.class)
    );

    public static OrderStateMachine parse(String status) {
        if (status == null) {
            throw new BusinessException("订单状态无效");
        }
        try {
            return OrderStateMachine.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("未知订单状态: " + status);
        }
    }

    public boolean canTransitionTo(OrderStateMachine target) {
        return ALLOWED.getOrDefault(this, Set.of()).contains(target);
    }

    public static void requireTransition(String currentStatus, OrderStateMachine target, String errorMessage) {
        OrderStateMachine current = parse(currentStatus);
        if (!current.canTransitionTo(target)) {
            throw new BusinessException(errorMessage);
        }
    }
}
