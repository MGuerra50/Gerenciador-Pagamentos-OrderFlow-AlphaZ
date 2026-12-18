package com.alphaz.orderflow.order.dto;

import com.alphaz.orderflow.payment.api.RefundReceipt;

public record CancellationResponse(OrderResponse order, RefundReceipt refund) {
}
