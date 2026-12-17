package com.alphaz.orderflow.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record StockAdjustmentRequest(@NotNull @PositiveOrZero Integer quantity,
        @NotNull @PositiveOrZero Long expectedVersion) {
}
