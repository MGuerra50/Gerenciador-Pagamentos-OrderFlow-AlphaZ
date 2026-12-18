package com.alphaz.orderflow.order.dto;

import java.util.UUID;

public record PurchaseResult(UUID orderId, String responseBody, boolean replayed) {
}
