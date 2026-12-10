package com.airline.ticket.messaging;

import com.airline.ticket.order.OrderCreatedEvent;
import com.airline.ticket.order.OrderPaidEvent;
import com.airline.ticket.user.VipLevelService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 模块间领域事件处理器：
 * 1. 下单提交后投递 RabbitMQ 延时关单消息（失败或未启用时自动降级到定时任务兜底）
 * 2. 支付提交后异步评估常旅客 VIP 等级自动晋级
 */
@Component
public class OrderEventHandler {
    private static final Logger log = LoggerFactory.getLogger(OrderEventHandler.class);

    private final ObjectProvider<RabbitTemplate> rabbitTemplateProvider;
    private final VipLevelService vipLevelService;
    private final boolean rabbitEnabled;

    public OrderEventHandler(ObjectProvider<RabbitTemplate> rabbitTemplateProvider,
                             VipLevelService vipLevelService,
                             @Value("${app.rabbitmq.enabled:false}") boolean rabbitEnabled) {
        this.rabbitTemplateProvider = rabbitTemplateProvider;
        this.vipLevelService = vipLevelService;
        this.rabbitEnabled = rabbitEnabled;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderCreated(OrderCreatedEvent event) {
        if (!rabbitEnabled) {
            return;
        }
        RabbitTemplate template = rabbitTemplateProvider.getIfAvailable();
        if (template == null) {
            return;
        }
        try {
            template.convertAndSend(
                    RabbitOrderConfig.ORDER_DELAY_EXCHANGE,
                    RabbitOrderConfig.ORDER_DELAY_ROUTING_KEY,
                    event.orderId());
            log.info("Dispatched delayed timeout message for order {}", event.orderNo());
        } catch (Exception ex) {
            log.warn("RabbitMQ dispatch failed for order {}, fallback to scheduler: {}", event.orderNo(), ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderPaid(OrderPaidEvent event) {
        try {
            vipLevelService.evaluateAutoUpgrade(event.userId(), event.totalSpent());
        } catch (Exception ex) {
            log.warn("VIP auto-upgrade check failed for user {}: {}", event.userId(), ex.getMessage());
        }
    }
}
