package com.alphaz.orderflow.order.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

public record OrderLine(UUID productId, String productName, BigDecimal unitPrice, int quantity) {

    public OrderLine {
        if (productId == null || productName == null || productName.isBlank()
                || productName.strip().length() > 160 || unitPrice == null || quantity <= 0) {
            throw new IllegalArgumentException("Informe produto, nome, preço e quantidade válidos para o item.");
        }
        if (unitPrice.compareTo(new BigDecimal("0.01")) < 0
                || unitPrice.compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new IllegalArgumentException("Preço do item fora dos limites permitidos.");
        }
        productName = productName.strip();
        unitPrice = unitPrice.setScale(2, RoundingMode.UNNECESSARY);
    }
}
