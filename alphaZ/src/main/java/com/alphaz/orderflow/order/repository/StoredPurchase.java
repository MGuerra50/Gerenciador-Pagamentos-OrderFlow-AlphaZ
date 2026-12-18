package com.alphaz.orderflow.order.repository;

import java.util.UUID;

public record StoredPurchase(String requestPayload, UUID orderId, String responseBody) {
}
