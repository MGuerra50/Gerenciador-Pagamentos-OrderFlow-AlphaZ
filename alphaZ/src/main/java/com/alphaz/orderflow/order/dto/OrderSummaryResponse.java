package com.alphaz.orderflow.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.alphaz.orderflow.order.entity.OrderStatus;
import com.alphaz.orderflow.order.entity.PurchaseOrder;

public record OrderSummaryResponse(UUID id, UUID customerId, OrderStatus status, BigDecimal total, String currency,
        Instant createdAt, Instant updatedAt) {

    public static OrderSummaryResponse from(PurchaseOrder order) {
        return new OrderSummaryResponse(order.getId(), order.getCustomerId(), order.getStatus(), order.getTotal(),
                "BRL", order.getCreatedAt(), order.getUpdatedAt());
    }
}
