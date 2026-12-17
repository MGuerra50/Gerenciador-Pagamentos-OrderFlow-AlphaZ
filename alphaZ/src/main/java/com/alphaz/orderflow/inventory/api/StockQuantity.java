package com.alphaz.orderflow.inventory.api;

import java.util.UUID;

public record StockQuantity(UUID productId, int quantity) {

    public StockQuantity {
        if (productId == null || quantity <= 0) {
            throw new IllegalArgumentException("Informe produto e quantidade positiva.");
        }
    }
}
