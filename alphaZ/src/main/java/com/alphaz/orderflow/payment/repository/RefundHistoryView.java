package com.alphaz.orderflow.payment.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.alphaz.orderflow.payment.api.ProcessingStatus;

public interface RefundHistoryView {
    UUID getId();
    UUID getPaymentId();
    BigDecimal getAmount();
    ProcessingStatus getStatus();
    String getResultCode();
    Instant getCreatedAt();
    Instant getProcessedAt();
}
