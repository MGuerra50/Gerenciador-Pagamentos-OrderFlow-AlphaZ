package com.alphaz.orderflow.order.repository;

import java.util.ArrayList;
import java.util.UUID;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import com.alphaz.orderflow.order.dto.OrderPageRequest;
import com.alphaz.orderflow.order.entity.PurchaseOrder;

public final class OrderSpecifications {

    private OrderSpecifications() { }

    public static Specification<PurchaseOrder> matching(UUID customerId, OrderPageRequest request) {
        return (root, query, builder) -> {
            var predicates = new ArrayList<Predicate>();
            if (customerId != null) { predicates.add(builder.equal(root.get("customerId"), customerId)); }
            if (request.status() != null) { predicates.add(builder.equal(root.get("status"), request.status())); }
            if (request.createdFrom() != null) { predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), request.createdFrom())); }
            if (request.createdTo() != null) { predicates.add(builder.lessThan(root.get("createdAt"), request.createdTo())); }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
