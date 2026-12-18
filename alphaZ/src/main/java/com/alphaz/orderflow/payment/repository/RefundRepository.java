package com.alphaz.orderflow.payment.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.entity.Refund;

public interface RefundRepository extends JpaRepository<Refund, UUID>, JpaSpecificationExecutor<Refund> {

    Optional<Refund> findByPaymentIdAndStatus(UUID paymentId, ProcessingStatus status);
}
