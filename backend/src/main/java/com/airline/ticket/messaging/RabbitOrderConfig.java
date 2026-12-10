package com.airline.ticket.messaging;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * RabbitMQ 延时死信队列配置：用于订单 15 分钟精准超时关单。
 * 仅在 app.rabbitmq.enabled=true 时声明队列与监听，未启用时自动降级到定时任务兜底。
 */
@Configuration
@ConditionalOnProperty(name = "app.rabbitmq.enabled", havingValue = "true")
public class RabbitOrderConfig {
    public static final String ORDER_DELAY_EXCHANGE = "ats.order.delay.exchange";
    public static final String ORDER_DELAY_QUEUE = "ats.order.delay.queue";
    public static final String ORDER_DELAY_ROUTING_KEY = "order.delay";

    public static final String ORDER_CANCEL_EXCHANGE = "ats.order.cancel.exchange";
    public static final String ORDER_CANCEL_QUEUE = "ats.order.cancel.queue";
    public static final String ORDER_CANCEL_ROUTING_KEY = "order.cancel";

    @Bean
    public DirectExchange orderDelayExchange() {
        return new DirectExchange(ORDER_DELAY_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange orderCancelExchange() {
        return new DirectExchange(ORDER_CANCEL_EXCHANGE, true, false);
    }

    @Bean
    public Queue orderDelayQueue(@Value("${app.order.pay-timeout-minutes:15}") int timeoutMinutes) {
        long ttlMillis = Math.max(1, timeoutMinutes) * 60_000L;
        return QueueBuilder.durable(ORDER_DELAY_QUEUE)
                .withArguments(Map.of(
                        "x-dead-letter-exchange", ORDER_CANCEL_EXCHANGE,
                        "x-dead-letter-routing-key", ORDER_CANCEL_ROUTING_KEY,
                        "x-message-ttl", ttlMillis
                ))
                .build();
    }

    @Bean
    public Queue orderCancelQueue() {
        return QueueBuilder.durable(ORDER_CANCEL_QUEUE).build();
    }

    @Bean
    public Binding orderDelayBinding(Queue orderDelayQueue, DirectExchange orderDelayExchange) {
        return BindingBuilder.bind(orderDelayQueue).to(orderDelayExchange).with(ORDER_DELAY_ROUTING_KEY);
    }

    @Bean
    public Binding orderCancelBinding(Queue orderCancelQueue, DirectExchange orderCancelExchange) {
        return BindingBuilder.bind(orderCancelQueue).to(orderCancelExchange).with(ORDER_CANCEL_ROUTING_KEY);
    }
}
