package com.alphaz.orderflow.order.service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.inventory.api.InventoryService;
import com.alphaz.orderflow.inventory.api.StockQuantity;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseResponse;
import com.alphaz.orderflow.order.dto.PurchaseResult;
import com.alphaz.orderflow.order.repository.PurchaseRequestRepository;
import com.alphaz.orderflow.order.repository.StoredPurchase;
import com.alphaz.orderflow.payment.api.PaymentRequest;
import com.alphaz.orderflow.payment.api.PaymentService;
import com.alphaz.orderflow.shared.exception.ConflictException;

@Service
public class PurchaseService {

    private final PurchaseRequestRepository requests;
    private final InventoryService inventory;
    private final OrderLifecycleService lifecycle;
    private final OrderService orders;
    private final PaymentService payments;
    private final JsonMapper jsonMapper;

    public PurchaseService(PurchaseRequestRepository requests, InventoryService inventory,
            OrderLifecycleService lifecycle, OrderService orders, PaymentService payments, JsonMapper jsonMapper) {
        this.requests = requests;
        this.inventory = inventory;
        this.lifecycle = lifecycle;
        this.orders = orders;
        this.payments = payments;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PurchaseResult purchase(UUID customerId, UUID key, PurchaseRequest request) {
        String payload = canonicalPayload(request);
        var existing = requests.find(customerId, key);
        if (existing.isPresent()) {
            return replay(existing.get(), payload);
        }
        requests.limitLockWait();
        boolean claimed;
        try {
            claimed = requests.claim(customerId, key, payload);
        } catch (CannotAcquireLockException exception) {
            throw new ConflictException("Esta chave pode estar em processamento. Aguarde e reenvie a mesma chave e os mesmos itens.");
        }
        if (!claimed) {
            return replay(requests.find(customerId, key)
                    .orElseThrow(() -> new IllegalStateException("O registro concorrente da compra não foi encontrado.")), payload);
        }
        var stockItems = stockItems(request);
        var reserved = inventory.reserve(stockItems);
        var lines = reserved.stream().map(item ->
                new OrderLine(item.productId(), item.name(), item.unitPrice(), item.quantity())).toList();
        UUID orderId = lifecycle.createPending(customerId, lines);
        var payment = payments.charge(new PaymentRequest(orderId, orders.findMine(orderId, customerId).total()));
        switch (payment.status()) {
            case APPROVED -> lifecycle.confirm(orderId);
            case DECLINED -> {
                inventory.release(stockItems);
                lifecycle.cancel(orderId);
            }
            case PENDING -> throw new IllegalStateException("A compra exige uma decisão final do pagamento.");
        }
        String body = jsonMapper.writeValueAsString(new PurchaseResponse(orders.findMine(orderId, customerId), payment));
        requests.complete(customerId, key, orderId, body);
        return new PurchaseResult(orderId, body, false);
    }

    private PurchaseResult replay(StoredPurchase stored, String payload) {
        if (!stored.requestPayload().equals(payload)) {
            throw new ConflictException("A chave de idempotência já foi usada com outros itens ou quantidades.");
        }
        if (stored.orderId() == null || stored.responseBody() == null) {
            throw new ConflictException("A compra com esta chave ainda está em processamento.");
        }
        return new PurchaseResult(stored.orderId(), stored.responseBody(), true);
    }

    private String canonicalPayload(PurchaseRequest request) {
        return request.items().stream().sorted(Comparator.comparing(item -> item.productId().toString()))
                .map(item -> item.productId() + "=" + item.quantity())
                .collect(Collectors.joining(";", "purchase:v1;", ""));
    }

    private List<StockQuantity> stockItems(PurchaseRequest request) {
        return request.items().stream().sorted(Comparator.comparing(item -> item.productId().toString()))
                .map(item -> new StockQuantity(item.productId(), item.quantity())).toList();
    }
}
