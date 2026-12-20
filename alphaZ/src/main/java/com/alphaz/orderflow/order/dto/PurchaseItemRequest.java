package com.alphaz.orderflow.order.dto;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PurchaseItemRequest(
        @NotNull @Schema(description = "ID de produto existente no catálogo; substitua o exemplo pelo ID criado", example = "fc7f265d-0c07-4fc5-8e5c-1ee794a90a03") UUID productId,
        @NotNull @Positive @Schema(example = "2", description = "Quantidade inteira positiva") Integer quantity) {
}
