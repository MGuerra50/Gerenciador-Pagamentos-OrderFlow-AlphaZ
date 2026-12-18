package com.alphaz.orderflow.payment.api;

import java.util.List;

public record RefundPageResponse(List<RefundReceipt> items, int page, int size, long totalElements, int totalPages) {
}
