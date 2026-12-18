package com.alphaz.orderflow.payment.api;

import java.util.UUID;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.payment.entity.Payment;
import com.alphaz.orderflow.payment.entity.Refund;
import com.alphaz.orderflow.payment.repository.PaymentRepository;
import com.alphaz.orderflow.payment.repository.RefundRepository;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PaymentService {

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentProcessor processor;
    private final JdbcTemplate jdbc;

    public PaymentService(PaymentRepository payments, RefundRepository refunds, PaymentProcessor processor,
            JdbcTemplate jdbc) {
        this.payments = payments;
        this.refunds = refunds;
        this.processor = processor;
        this.jdbc = jdbc;
    }

    public PaymentReceipt charge(PaymentRequest request) {
        limitLockWait();
        var existing = payments.findByOrderId(request.orderId());
        if (existing.isPresent()) {
            return previousPayment(existing.get(), request);
        }
        Payment payment = new Payment(request);
        try {
            payments.saveAndFlush(payment);
        } catch (DataIntegrityViolationException exception) {
            if (isOrderConflict(exception)) {
                throw new ConflictException("Outro processamento já registrou o pagamento deste pedido. Consulte o resultado atual.");
            }
            throw exception;
        }
        payment.complete(processor.charge(new ChargeCommand(payment.getId(), payment.getOrderId(), payment.getAmount(), "BRL")));
        payments.flush();
        return paymentReceipt(payment);
    }

    public RefundReceipt refund(UUID paymentId) {
        limitLockWait();
        Payment payment = payments.findForUpdate(paymentId)
                .orElseThrow(() -> new NotFoundException("Pagamento não encontrado."));
        if (payment.getStatus() != ProcessingStatus.APPROVED) {
            throw new ConflictException("Somente um pagamento aprovado pode ser estornado.");
        }
        var approved = refunds.findByPaymentIdAndStatus(paymentId, ProcessingStatus.APPROVED);
        if (approved.isPresent()) {
            return refundReceipt(approved.get());
        }
        Refund refund = refunds.saveAndFlush(new Refund(payment));
        refund.complete(processor.refund(new RefundCommand(refund.getId(), paymentId,
                payment.getProcessorReference(), refund.getAmount(), "BRL")));
        refunds.flush();
        return refundReceipt(refund);
    }

    public RefundReceipt refundForOrder(UUID orderId) {
        Payment payment = payments.findByOrderId(orderId)
                .orElseThrow(() -> new ConflictException("O pedido não possui pagamento para estorno."));
        return refund(payment.getId());
    }

    public Optional<RefundReceipt> findApprovedRefundForOrder(UUID orderId) {
        return payments.findByOrderId(orderId)
                .flatMap(payment -> refunds.findByPaymentIdAndStatus(payment.getId(), ProcessingStatus.APPROVED))
                .map(this::refundReceipt);
    }

    private PaymentReceipt previousPayment(Payment payment, PaymentRequest request) {
        if (payment.getAmount().compareTo(request.amount()) != 0) {
            throw new ConflictException("O pedido já possui pagamento com outro valor.");
        }
        if (payment.getStatus() == ProcessingStatus.PENDING) {
            throw new ConflictException("O pagamento ainda está em processamento.");
        }
        return paymentReceipt(payment);
    }

    private PaymentReceipt paymentReceipt(Payment payment) {
        return new PaymentReceipt(payment.getId(), payment.getOrderId(), payment.getAmount(), "BRL",
                payment.getStatus(), payment.getResultCode(), payment.getCreatedAt(), payment.getProcessedAt());
    }

    private RefundReceipt refundReceipt(Refund refund) {
        return new RefundReceipt(refund.getId(), refund.getPaymentId(), refund.getAmount(), "BRL",
                refund.getStatus(), refund.getResultCode(), refund.getCreatedAt(), refund.getProcessedAt());
    }

    private void limitLockWait() {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
    }

    private boolean isOrderConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uk_payments_order".equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
