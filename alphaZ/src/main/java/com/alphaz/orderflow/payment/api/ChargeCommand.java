package com.alphaz.orderflow.payment.api;

import java.math.BigDecimal;
import java.util.UUID;

public record ChargeCommand(UUID paymentId, UUID orderId, BigDecimal amount, String currency) {
}
