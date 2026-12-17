package com.alphaz.orderflow.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ProductPageRequest(
        @Min(value = 0, message = "A página deve ser maior ou igual a zero.")
        @Schema(defaultValue = "0", description = "Número da página, iniciando em zero.") Integer page,

        @Min(value = 1, message = "O tamanho da página deve ser de pelo menos 1.")
        @Max(value = 100, message = "O tamanho da página deve ser de no máximo 100.")
        @Schema(defaultValue = "20") Integer size) {

    public ProductPageRequest {
        if (page == null) {
            page = 0;
        }
        if (size == null) {
            size = 20;
        }
    }
}
