package com.alphaz.orderflow.order.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.alphaz.orderflow.order.entity.OrderItem;

public record OrderItemResponse(int position, UUID productId, String productName, BigDecimal unitPrice,
        int quantity, BigDecimal subtotal) {

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getPosition(), item.getProductId(), item.getProductName(),
                item.getUnitPrice(), item.getQuantity(), item.getSubtotal());
    }
}
