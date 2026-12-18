package com.alphaz.orderflow.payment.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundReceipt(UUID id, UUID paymentId, BigDecimal amount, String currency, ProcessingStatus status,
        String resultCode, Instant createdAt, Instant processedAt) {
}
