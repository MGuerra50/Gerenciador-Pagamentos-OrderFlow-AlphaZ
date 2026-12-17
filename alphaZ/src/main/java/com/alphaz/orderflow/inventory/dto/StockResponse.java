package com.alphaz.orderflow.inventory.dto;

import java.util.UUID;

import com.alphaz.orderflow.inventory.entity.Product;

public record StockResponse(UUID productId, int availableQuantity, long version) {

    public static StockResponse from(Product product) {
        return new StockResponse(product.getId(), product.getAvailableQuantity(), product.getVersion());
    }
}
