package com.airline.ticket.order;

import java.math.BigDecimal;

public record OrderPaidEvent(Long orderId, String orderNo, Long userId, BigDecimal paidAmount, BigDecimal totalSpent) {
}
