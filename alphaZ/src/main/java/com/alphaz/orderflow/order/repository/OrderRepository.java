package com.alphaz.orderflow.order.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.alphaz.orderflow.order.entity.PurchaseOrder;

public interface OrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    Page<PurchaseOrder> findAllByCustomerId(UUID customerId, Pageable pageable);

    @EntityGraph(attributePaths = "items")
    Optional<PurchaseOrder> findWithItemsByIdAndCustomerId(UUID id, UUID customerId);

    @EntityGraph(attributePaths = "items")
    Optional<PurchaseOrder> findWithItemsById(UUID id);
}
