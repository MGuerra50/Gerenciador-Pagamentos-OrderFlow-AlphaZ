package com.alphaz.orderflow.payment.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.entity.Refund;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByPaymentIdAndStatus(UUID paymentId, ProcessingStatus status);
}
