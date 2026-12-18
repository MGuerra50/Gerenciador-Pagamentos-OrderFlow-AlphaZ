package com.alphaz.orderflow.order.dto;

import java.util.List;

import org.springframework.data.domain.Page;

import com.alphaz.orderflow.order.entity.PurchaseOrder;

public record OrderPageResponse(List<OrderSummaryResponse> items, int page, int size, long totalElements, int totalPages) {

    public static OrderPageResponse from(Page<PurchaseOrder> orders) {
        return new OrderPageResponse(orders.getContent().stream().map(OrderSummaryResponse::from).toList(),
                orders.getNumber(), orders.getSize(), orders.getTotalElements(), orders.getTotalPages());
    }
}
