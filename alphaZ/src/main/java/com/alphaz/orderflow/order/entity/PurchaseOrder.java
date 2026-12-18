package com.alphaz.orderflow.order.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.shared.exception.ConflictException;

@Entity
@Table(name = "orders")
public class PurchaseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OrderStatus status;

    @Column(nullable = false, precision = 24, scale = 2, updatable = false)
    private BigDecimal total;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    @Version
    @Column(nullable = false)
    private long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
    @OrderBy("position ASC")
    private List<OrderItem> items = new ArrayList<>();

    protected PurchaseOrder() {
    }

    public PurchaseOrder(UUID customerId, List<OrderLine> lines) {
        if (customerId == null || lines == null || lines.isEmpty() || lines.size() > 100
                || lines.stream().anyMatch(line -> line == null)) {
            throw new IllegalArgumentException("Informe cliente e de 1 a 100 itens válidos para o pedido.");
        }
        var productIds = lines.stream().map(OrderLine::productId).toList();
        if (new HashSet<>(productIds).size() != productIds.size()) {
            throw new IllegalArgumentException("Um produto não pode aparecer mais de uma vez no pedido.");
        }
        this.customerId = customerId;
        for (int position = 0; position < lines.size(); position++) {
            items.add(new OrderItem(this, position, lines.get(position)));
        }
        total = items.stream().map(OrderItem::getSubtotal).reduce(new BigDecimal("0.00"), BigDecimal::add);
        status = OrderStatus.PENDING;
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    public void confirm() {
        if (status != OrderStatus.PENDING) {
            throw new ConflictException("Somente um pedido pendente pode ser confirmado.");
        }
        status = OrderStatus.CONFIRMED;
        confirmedAt = Instant.now();
        updatedAt = confirmedAt;
    }

    public void cancel() {
        if (status == OrderStatus.CANCELED) {
            throw new ConflictException("O pedido já está cancelado.");
        }
        status = OrderStatus.CANCELED;
        canceledAt = Instant.now();
        updatedAt = canceledAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Instant getCanceledAt() {
        return canceledAt;
    }

    public List<OrderItem> getItems() {
        return List.copyOf(items);
    }
}
