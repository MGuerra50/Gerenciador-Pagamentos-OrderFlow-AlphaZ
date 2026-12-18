package com.alphaz.orderflow.inventory.repository;

import java.util.ArrayList;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import com.alphaz.orderflow.inventory.dto.ProductPageRequest;
import com.alphaz.orderflow.inventory.entity.Product;

public final class ProductSpecifications {

    private ProductSpecifications() { }

    public static Specification<Product> matching(ProductPageRequest request, Boolean active) {
        return (root, query, builder) -> {
            var predicates = new ArrayList<Predicate>();
            if (active != null) { predicates.add(builder.equal(root.get("active"), active)); }
            if (request.name() != null) {
                String escaped = request.name().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                predicates.add(builder.like(builder.lower(root.get("name")),
                        builder.lower(builder.literal("%" + escaped + "%")), '\\'));
            }
            if (request.minPrice() != null) { predicates.add(builder.greaterThanOrEqualTo(root.get("price"), request.minPrice())); }
            if (request.maxPrice() != null) { predicates.add(builder.lessThanOrEqualTo(root.get("price"), request.maxPrice())); }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
