package com.alphaz.orderflow.order.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.payment.api.PaymentQueryService;
import com.alphaz.orderflow.payment.api.PaymentReceipt;
import com.alphaz.orderflow.payment.api.RefundPageResponse;
import com.alphaz.orderflow.payment.api.RefundQueryRequest;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(readOnly = true)
public class OrderFinancialService {

    private final OrderRepository orders;
    private final PaymentQueryService financial;

    public OrderFinancialService(OrderRepository orders, PaymentQueryService financial) {
        this.orders = orders;
        this.financial = financial;
    }

    public PaymentReceipt findPaymentMine(UUID orderId, UUID customerId) {
        requireMine(orderId, customerId);
        return financial.findForOrder(orderId);
    }

    public RefundPageResponse listRefundsMine(UUID orderId, UUID customerId, RefundQueryRequest request) {
        requireMine(orderId, customerId);
        return financial.listRefundsForOrder(orderId, request);
    }

    public PaymentReceipt findPaymentForAdministration(UUID orderId) {
        requireExisting(orderId);
        return financial.findForOrder(orderId);
    }

    public RefundPageResponse listRefundsForAdministration(UUID orderId, RefundQueryRequest request) {
        requireExisting(orderId);
        return financial.listRefundsForOrder(orderId, request);
    }

    private void requireMine(UUID orderId, UUID customerId) {
        if (!orders.existsByIdAndCustomerId(orderId, customerId)) {
            throw new NotFoundException("Pedido não encontrado.");
        }
    }

    private void requireExisting(UUID orderId) {
        if (!orders.existsById(orderId)) {
            throw new NotFoundException("Pedido não encontrado.");
        }
    }
}
