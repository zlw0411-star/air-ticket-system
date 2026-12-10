package com.airline.ticket.order;

import java.time.LocalDateTime;

public record OrderCreatedEvent(Long orderId, String orderNo, Long userId, LocalDateTime payDeadline) {
}
