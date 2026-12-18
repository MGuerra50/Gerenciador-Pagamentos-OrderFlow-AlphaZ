package com.alphaz.orderflow.payment.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

public record PaymentRequest(UUID orderId, BigDecimal amount) {

    public PaymentRequest {
        if (orderId == null || amount == null || amount.compareTo(new BigDecimal("0.01")) < 0
                || amount.compareTo(new BigDecimal("9999999999999999999999.99")) > 0) {
            throw new IllegalArgumentException("Informe pedido e valor válidos para o pagamento.");
        }
        amount = amount.setScale(2, RoundingMode.UNNECESSARY);
    }
}
