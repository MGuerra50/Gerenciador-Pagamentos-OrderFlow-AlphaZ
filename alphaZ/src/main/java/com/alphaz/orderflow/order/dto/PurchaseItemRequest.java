package com.alphaz.orderflow.order.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PurchaseItemRequest(@NotNull UUID productId, @NotNull @Positive Integer quantity) {
}
