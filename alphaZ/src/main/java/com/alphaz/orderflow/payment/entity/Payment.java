package com.alphaz.orderflow.payment.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.alphaz.orderflow.payment.api.PaymentRequest;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.shared.exception.ConflictException;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(nullable = false, precision = 24, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ProcessingStatus status;

    @Column(name = "processor_reference", length = 100)
    private String processorReference;

    @Column(name = "result_code", length = 80)
    private String resultCode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected Payment() {
    }

    public Payment(PaymentRequest request) {
        orderId = request.orderId();
        amount = request.amount();
        status = ProcessingStatus.PENDING;
        createdAt = Instant.now();
    }

    public void complete(ProcessingResult result) {
        Objects.requireNonNull(result, "O processador não retornou um resultado.");
        if (status != ProcessingStatus.PENDING) {
            throw new ConflictException("O pagamento já foi processado.");
        }
        status = result.status();
        processorReference = result.reference();
        resultCode = result.code();
        processedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public ProcessingStatus getStatus() {
        return status;
    }

    public String getProcessorReference() {
        return processorReference;
    }

    public String getResultCode() {
        return resultCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

}
