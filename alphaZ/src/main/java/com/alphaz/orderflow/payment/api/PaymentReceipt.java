package com.alphaz.orderflow.payment.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentReceipt(UUID id, UUID orderId, BigDecimal amount, String currency, ProcessingStatus status,
        String resultCode, Instant createdAt, Instant processedAt) {
}
