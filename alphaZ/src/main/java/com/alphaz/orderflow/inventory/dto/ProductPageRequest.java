package com.alphaz.orderflow.inventory.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.data.domain.Sort;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record ProductPageRequest(
        @Min(value = 0, message = "A página deve ser maior ou igual a zero.")
        @Schema(defaultValue = "0", description = "Número da página, iniciando em zero.") Integer page,

        @Min(value = 1, message = "O tamanho da página deve ser de pelo menos 1.")
        @Max(value = 100, message = "O tamanho da página deve ser de no máximo 100.")
        @Schema(defaultValue = "20") Integer size,
        @Size(max = 160) String name,
        @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal minPrice,
        @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal maxPrice,
        @Schema(defaultValue = "NAME") ProductSort sort,
        @Schema(defaultValue = "ASC") Sort.Direction direction) {

    public ProductPageRequest {
        if (page == null) {
            page = 0;
        }
        if (size == null) {
            size = 20;
        }
        if (name != null) {
            name = name.strip();
            if (name.isEmpty()) { name = null; }
        }
        if (sort == null) { sort = ProductSort.NAME; }
        if (direction == null) { direction = Sort.Direction.ASC; }
    }

    @AssertTrue(message = "O preço mínimo não pode superar o preço máximo.")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isPriceRangeValid() {
        return minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0;
    }
}
