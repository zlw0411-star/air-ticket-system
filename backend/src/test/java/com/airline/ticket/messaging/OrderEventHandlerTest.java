package com.airline.ticket.messaging;

import com.airline.ticket.order.OrderCreatedEvent;
import com.airline.ticket.order.OrderPaidEvent;
import com.airline.ticket.user.VipLevelService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderEventHandlerTest {

    @Mock private ObjectProvider<RabbitTemplate> rabbitProvider;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private VipLevelService vipLevelService;

    @Test
    void dispatchesDelayMessageWhenRabbitEnabled() {
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);
        OrderEventHandler handler = new OrderEventHandler(rabbitProvider, vipLevelService, true);

        handler.onOrderCreated(new OrderCreatedEvent(100L, "AT100", 2L, LocalDateTime.now().plusMinutes(15)));

        verify(rabbitTemplate).convertAndSend(
                RabbitOrderConfig.ORDER_DELAY_EXCHANGE,
                RabbitOrderConfig.ORDER_DELAY_ROUTING_KEY,
                100L);
    }

    @Test
    void skipsRabbitDispatchWhenDisabledAndEvaluatesVipOnPaid() {
        OrderEventHandler handler = new OrderEventHandler(rabbitProvider, vipLevelService, false);

        handler.onOrderCreated(new OrderCreatedEvent(100L, "AT100", 2L, LocalDateTime.now().plusMinutes(15)));
        verifyNoInteractions(rabbitProvider);

        handler.onOrderPaid(new OrderPaidEvent(100L, "AT100", 2L, new BigDecimal("2500.00"), new BigDecimal("5200.00")));
        verify(vipLevelService).evaluateAutoUpgrade(2L, new BigDecimal("5200.00"));
    }
}
