package com.alphaz.orderflow.payment.api;

import java.math.BigDecimal;
import java.util.UUID;

public record RefundCommand(UUID refundId, UUID paymentId, String originalReference, BigDecimal amount, String currency) {
}
