package com.alphaz.orderflow.inventory.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.alphaz.orderflow.inventory.entity.Product;

public record ProductResponse(UUID id, String name, String description, BigDecimal price, String currency,
        boolean active, Instant createdAt, Instant updatedAt) {

    public static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getName(), product.getDescription(), product.getPrice(),
                "BRL", product.isActive(), product.getCreatedAt(), product.getUpdatedAt());
    }
}
