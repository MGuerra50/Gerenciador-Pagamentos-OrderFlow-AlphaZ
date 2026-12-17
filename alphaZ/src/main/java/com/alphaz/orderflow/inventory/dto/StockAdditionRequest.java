package com.alphaz.orderflow.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record StockAdditionRequest(@NotNull @Positive Integer quantity) {
}
