package com.alphaz.orderflow.payment.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;

public record RefundQueryRequest(
        @Min(0) @Schema(defaultValue = "0") Integer page,
        @Min(1) @Max(100) @Schema(defaultValue = "20") Integer size,
        ProcessingStatus status,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Schema(description = "Criação inclusiva; instante com fuso/UTC.") Instant createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Schema(description = "Criação exclusiva; instante com fuso/UTC.") Instant createdTo,
        @Schema(defaultValue = "CREATED_AT") RefundSort sort,
        @Schema(defaultValue = "DESC") Sort.Direction direction) {

    public RefundQueryRequest {
        if (page == null) { page = 0; }
        if (size == null) { size = 20; }
        if (sort == null) { sort = RefundSort.CREATED_AT; }
        if (direction == null) { direction = Sort.Direction.DESC; }
    }

    @AssertTrue(message = "createdFrom deve ser anterior a createdTo.")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isDateRangeValid() {
        return createdFrom == null || createdTo == null || createdFrom.isBefore(createdTo);
    }
}
