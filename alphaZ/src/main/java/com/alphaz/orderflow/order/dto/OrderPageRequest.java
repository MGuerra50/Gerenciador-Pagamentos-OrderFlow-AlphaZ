package com.alphaz.orderflow.order.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import com.alphaz.orderflow.order.entity.OrderStatus;

public record OrderPageRequest(
        @Min(0) @Schema(defaultValue = "0", description = "Número da página, iniciando em zero.") Integer page,
        @Min(1) @Max(100) @Schema(defaultValue = "20") Integer size,
        OrderStatus status,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Schema(description = "Criação a partir deste instante, inclusivo; informe fuso/UTC.") Instant createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Schema(description = "Criação anterior a este instante, exclusivo; informe fuso/UTC.") Instant createdTo,
        @Schema(defaultValue = "CREATED_AT") OrderSort sort,
        @Schema(defaultValue = "DESC") Sort.Direction direction) {

    public OrderPageRequest {
        if (page == null) {
            page = 0;
        }
        if (size == null) {
            size = 20;
        }
        if (sort == null) { sort = OrderSort.CREATED_AT; }
        if (direction == null) { direction = Sort.Direction.DESC; }
    }

    public OrderPageRequest(Integer page, Integer size) {
        this(page, size, null, null, null, null, null);
    }

    @AssertTrue(message = "createdFrom deve ser anterior a createdTo.")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isDateRangeValid() {
        return createdFrom == null || createdTo == null || createdFrom.isBefore(createdTo);
    }
}
