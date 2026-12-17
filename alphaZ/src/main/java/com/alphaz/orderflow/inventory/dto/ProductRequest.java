package com.alphaz.orderflow.inventory.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProductRequest(
        @NotBlank(message = "Informe o nome do produto.")
        @Size(max = 160, message = "O nome deve ter no máximo 160 caracteres.")
        @Schema(example = "Mouse") String name,

        @Size(max = 2000, message = "A descrição deve ter no máximo 2000 caracteres.")
        @Schema(example = "Mouse sem fio") String description,

        @NotNull(message = "Informe o preço.")
        @DecimalMin(value = "0.01", message = "O preço deve ser de pelo menos R$ 0,01.")
        @Digits(integer = 10, fraction = 2, message = "O preço deve ter até 10 dígitos inteiros e 2 casas decimais.")
        @Schema(example = "99.90", description = "Preço em BRL. Mais de duas casas decimais são rejeitadas.")
        BigDecimal price) {

    public ProductRequest {
        if (name != null) {
            name = name.strip();
        }
        if (description != null) {
            description = description.strip();
            if (description.isEmpty()) {
                description = null;
            }
        }
    }
}
