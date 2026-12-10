package com.airline.ticket.messaging;

import com.airline.ticket.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rabbitmq.enabled", havingValue = "true")
public class OrderDelayConsumer {
    private static final Logger log = LoggerFactory.getLogger(OrderDelayConsumer.class);

    private final OrderService orderService;

    public OrderDelayConsumer(OrderService orderService) {
        this.orderService = orderService;
    }

    @RabbitListener(queues = RabbitOrderConfig.ORDER_CANCEL_QUEUE)
    public void onOrderTimeout(Long orderId) {
        if (orderId == null) {
            return;
        }
        boolean cancelled = orderService.cancelOrderIfPending(orderId, "RabbitMQ 延时队列超时自动取消");
        if (cancelled) {
            log.info("Order {} auto-cancelled by RabbitMQ delay queue", orderId);
        }
    }
}
