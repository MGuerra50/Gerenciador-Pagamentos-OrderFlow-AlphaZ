package com.alphaz.orderflow.order.service;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.inventory.api.InventoryService;
import com.alphaz.orderflow.inventory.api.StockQuantity;
import com.alphaz.orderflow.order.dto.CancellationResponse;
import com.alphaz.orderflow.order.dto.OrderResponse;
import com.alphaz.orderflow.order.entity.OrderStatus;
import com.alphaz.orderflow.order.entity.PurchaseOrder;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.payment.api.PaymentService;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class CancellationService {

    private final OrderRepository orders;
    private final PaymentService payments;
    private final InventoryService inventory;
    private final JdbcTemplate jdbc;

    public CancellationService(OrderRepository orders, PaymentService payments, InventoryService inventory,
            JdbcTemplate jdbc) {
        this.orders = orders;
        this.payments = payments;
        this.inventory = inventory;
        this.jdbc = jdbc;
    }

    public CancellationResponse cancelMine(UUID orderId, UUID customerId) {
        limitLockWait();
        PurchaseOrder order = orders.findForUpdateByIdAndCustomerId(orderId, customerId)
                .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
        return cancelLockedOrder(order);
    }

    public CancellationResponse cancelForAdministration(UUID orderId) {
        limitLockWait();
        PurchaseOrder order = orders.findForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
        return cancelLockedOrder(order);
    }

    private CancellationResponse cancelLockedOrder(PurchaseOrder order) {
        if (order.getStatus() == OrderStatus.CANCELED) {
            return new CancellationResponse(OrderResponse.from(order),
                    payments.findApprovedRefundForOrder(order.getId()).orElse(null));
        }
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            throw new ConflictException("Somente um pedido confirmado pode solicitar cancelamento.");
        }
        var refund = payments.refundForOrder(order.getId());
        switch (refund.status()) {
            case APPROVED -> {
                inventory.release(stockItems(order));
                order.cancel();
            }
            case DECLINED -> { }
            case PENDING -> throw new IllegalStateException("O cancelamento exige uma decisão final do estorno.");
        }
        orders.flush();
        return new CancellationResponse(OrderResponse.from(order), refund);
    }

    private List<StockQuantity> stockItems(PurchaseOrder order) {
        return order.getItems().stream().map(item -> new StockQuantity(item.getProductId(), item.getQuantity())).toList();
    }

    private void limitLockWait() {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
    }
}
