package com.alphaz.orderflow.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record OrderPageRequest(
        @Min(0) @Schema(defaultValue = "0", description = "Número da página, iniciando em zero.") Integer page,
        @Min(1) @Max(100) @Schema(defaultValue = "20") Integer size) {

    public OrderPageRequest {
        if (page == null) {
            page = 0;
        }
        if (size == null) {
            size = 20;
        }
    }
}
