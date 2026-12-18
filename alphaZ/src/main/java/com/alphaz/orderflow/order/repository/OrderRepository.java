package com.alphaz.orderflow.order.repository;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.alphaz.orderflow.order.entity.PurchaseOrder;

public interface OrderRepository extends JpaRepository<PurchaseOrder, UUID>, JpaSpecificationExecutor<PurchaseOrder> {

    boolean existsByIdAndCustomerId(UUID id, UUID customerId);

    @EntityGraph(attributePaths = "items")
    Optional<PurchaseOrder> findWithItemsByIdAndCustomerId(UUID id, UUID customerId);

    @EntityGraph(attributePaths = "items")
    Optional<PurchaseOrder> findWithItemsById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select purchase from PurchaseOrder purchase where purchase.id = :id and purchase.customerId = :customerId")
    Optional<PurchaseOrder> findForUpdateByIdAndCustomerId(@Param("id") UUID id, @Param("customerId") UUID customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select purchase from PurchaseOrder purchase where purchase.id = :id")
    Optional<PurchaseOrder> findForUpdate(@Param("id") UUID id);
}
