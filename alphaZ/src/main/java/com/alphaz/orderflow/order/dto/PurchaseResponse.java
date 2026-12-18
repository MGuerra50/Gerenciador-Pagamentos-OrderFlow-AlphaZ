package com.alphaz.orderflow.order.dto;

import com.alphaz.orderflow.payment.api.PaymentReceipt;

public record PurchaseResponse(OrderResponse order, PaymentReceipt payment) {
}
