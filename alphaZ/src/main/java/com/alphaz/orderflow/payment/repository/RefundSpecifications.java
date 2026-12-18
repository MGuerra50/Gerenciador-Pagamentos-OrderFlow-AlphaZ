package com.alphaz.orderflow.payment.repository;

import java.util.ArrayList;
import java.util.UUID;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import com.alphaz.orderflow.payment.api.RefundQueryRequest;
import com.alphaz.orderflow.payment.entity.Refund;

public final class RefundSpecifications {

    private RefundSpecifications() { }

    public static Specification<Refund> matching(UUID paymentId, RefundQueryRequest request) {
        return (root, query, builder) -> {
            var predicates = new ArrayList<Predicate>();
            predicates.add(builder.equal(root.get("paymentId"), paymentId));
            if (request.status() != null) { predicates.add(builder.equal(root.get("status"), request.status())); }
            if (request.createdFrom() != null) { predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), request.createdFrom())); }
            if (request.createdTo() != null) { predicates.add(builder.lessThan(root.get("createdAt"), request.createdTo())); }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
