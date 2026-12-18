package com.alphaz.orderflow.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.alphaz.orderflow.order.entity.OrderStatus;
import com.alphaz.orderflow.order.entity.PurchaseOrder;

public record OrderResponse(UUID id, UUID customerId, OrderStatus status, BigDecimal total, String currency,
        Instant createdAt, Instant updatedAt, Instant confirmedAt, Instant canceledAt, List<OrderItemResponse> items) {

    public static OrderResponse from(PurchaseOrder order) {
        return new OrderResponse(order.getId(), order.getCustomerId(), order.getStatus(), order.getTotal(), "BRL",
                order.getCreatedAt(), order.getUpdatedAt(), order.getConfirmedAt(), order.getCanceledAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList());
    }
}
