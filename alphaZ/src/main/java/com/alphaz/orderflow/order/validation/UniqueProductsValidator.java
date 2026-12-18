package com.alphaz.orderflow.order.validation;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import com.alphaz.orderflow.order.dto.PurchaseItemRequest;

public class UniqueProductsValidator implements ConstraintValidator<UniqueProducts, List<PurchaseItemRequest>> {

    @Override
    public boolean isValid(List<PurchaseItemRequest> items, ConstraintValidatorContext context) {
        if (items == null) {
            return true;
        }
        var ids = new HashSet<UUID>();
        for (var item : items) {
            if (item != null && item.productId() != null && !ids.add(item.productId())) {
                return false;
            }
        }
        return true;
    }
}
