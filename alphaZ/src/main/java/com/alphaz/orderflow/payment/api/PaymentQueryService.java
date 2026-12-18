package com.alphaz.orderflow.payment.api;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.payment.repository.PaymentHistoryView;
import com.alphaz.orderflow.payment.repository.PaymentRepository;
import com.alphaz.orderflow.payment.repository.RefundHistoryView;
import com.alphaz.orderflow.payment.repository.RefundRepository;
import com.alphaz.orderflow.payment.repository.RefundSpecifications;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
public class PaymentQueryService {

    private final PaymentRepository payments;
    private final RefundRepository refunds;

    public PaymentQueryService(PaymentRepository payments, RefundRepository refunds) {
        this.payments = payments;
        this.refunds = refunds;
    }

    public PaymentReceipt findForOrder(UUID orderId) {
        return payments.findProjectedByOrderId(orderId).map(this::paymentReceipt)
                .orElseThrow(() -> new NotFoundException("Pagamento não encontrado."));
    }

    public RefundPageResponse listRefundsForOrder(UUID orderId, RefundQueryRequest request) {
        var pageable = PageRequest.of(request.page(), request.size(),
                Sort.by(request.direction(), request.sort().property(), "id"));
        var payment = payments.findProjectedByOrderId(orderId);
        if (payment.isEmpty()) {
            return refundPage(Page.empty(pageable));
        }
        var specification = RefundSpecifications.matching(payment.get().getId(), request);
        var page = refunds.findBy(specification, query -> query.as(RefundHistoryView.class).page(pageable));
        return refundPage(page);
    }

    private PaymentReceipt paymentReceipt(PaymentHistoryView payment) {
        return new PaymentReceipt(payment.getId(), payment.getOrderId(), payment.getAmount(), "BRL",
                payment.getStatus(), payment.getResultCode(), payment.getCreatedAt(), payment.getProcessedAt());
    }

    private RefundReceipt refundReceipt(RefundHistoryView refund) {
        return new RefundReceipt(refund.getId(), refund.getPaymentId(), refund.getAmount(), "BRL",
                refund.getStatus(), refund.getResultCode(), refund.getCreatedAt(), refund.getProcessedAt());
    }

    private RefundPageResponse refundPage(Page<RefundHistoryView> page) {
        return new RefundPageResponse(page.getContent().stream().map(this::refundReceipt).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
