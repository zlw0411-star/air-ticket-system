package com.airline.ticket.order;

import com.airline.ticket.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderStateMachineTest {

    @Test
    void orderStateMachineAllowsValidTransitionsAndBlocksInvalid() {
        assertTrue(OrderStateMachine.PENDING_PAYMENT.canTransitionTo(OrderStateMachine.PAID));
        assertTrue(OrderStateMachine.PENDING_PAYMENT.canTransitionTo(OrderStateMachine.CANCELLED));
        assertTrue(OrderStateMachine.PAID.canTransitionTo(OrderStateMachine.REFUNDED));

        assertFalse(OrderStateMachine.PAID.canTransitionTo(OrderStateMachine.CANCELLED));
        assertFalse(OrderStateMachine.CANCELLED.canTransitionTo(OrderStateMachine.PAID));
        assertFalse(OrderStateMachine.REFUNDED.canTransitionTo(OrderStateMachine.PAID));

        assertThrows(BusinessException.class, () ->
                OrderStateMachine.requireTransition("CANCELLED", OrderStateMachine.PAID, "已取消不可支付"));
    }

    @Test
    void ticketStateMachineAllowsValidTransitionsAndBlocksInvalid() {
        assertTrue(TicketStateMachine.PENDING.canTransitionTo(TicketStateMachine.ISSUED));
        assertTrue(TicketStateMachine.ISSUED.canTransitionTo(TicketStateMachine.RESCHEDULED));
        assertTrue(TicketStateMachine.ISSUED.canTransitionTo(TicketStateMachine.REFUNDED));
        assertTrue(TicketStateMachine.RESCHEDULED.canTransitionTo(TicketStateMachine.REFUNDED));

        assertFalse(TicketStateMachine.PENDING.canTransitionTo(TicketStateMachine.REFUNDED));
        assertFalse(TicketStateMachine.REFUNDED.canTransitionTo(TicketStateMachine.RESCHEDULED));

        assertThrows(BusinessException.class, () ->
                TicketStateMachine.requireTransition("REFUNDED", TicketStateMachine.REFUNDED, "不可重复退票"));
    }
}
