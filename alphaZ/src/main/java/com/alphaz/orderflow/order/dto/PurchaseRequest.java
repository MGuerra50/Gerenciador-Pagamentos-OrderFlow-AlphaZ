package com.alphaz.orderflow.order.dto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.alphaz.orderflow.order.validation.UniqueProducts;

public record PurchaseRequest(@NotEmpty @Size(max = 100) @UniqueProducts
        List<@NotNull @Valid PurchaseItemRequest> items) {

    public PurchaseRequest {
        if (items != null) {
            items = Collections.unmodifiableList(new ArrayList<>(items));
        }
    }
}
