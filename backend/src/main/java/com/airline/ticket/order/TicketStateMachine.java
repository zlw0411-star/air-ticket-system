package com.airline.ticket.order;

import com.airline.ticket.common.BusinessException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 显式机票状态机。
 */
public enum TicketStateMachine {
    PENDING,
    ISSUED,
    RESCHEDULED,
    REFUNDED,
    CANCELLED;

    private static final Map<TicketStateMachine, Set<TicketStateMachine>> ALLOWED = Map.of(
            PENDING, EnumSet.of(ISSUED, CANCELLED),
            ISSUED, EnumSet.of(RESCHEDULED, REFUNDED),
            RESCHEDULED, EnumSet.of(RESCHEDULED, REFUNDED),
            REFUNDED, EnumSet.noneOf(TicketStateMachine.class),
            CANCELLED, EnumSet.noneOf(TicketStateMachine.class)
    );

    public static TicketStateMachine parse(String status) {
        if (status == null) {
            throw new BusinessException("机票状态无效");
        }
        try {
            return TicketStateMachine.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("未知机票状态: " + status);
        }
    }

    public boolean canTransitionTo(TicketStateMachine target) {
        return ALLOWED.getOrDefault(this, Set.of()).contains(target);
    }

    public static void requireTransition(String currentStatus, TicketStateMachine target, String errorMessage) {
        TicketStateMachine current = parse(currentStatus);
        if (!current.canTransitionTo(target)) {
            throw new BusinessException(errorMessage);
        }
    }
}
