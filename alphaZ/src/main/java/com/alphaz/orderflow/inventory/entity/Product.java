package com.alphaz.orderflow.inventory.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.alphaz.orderflow.shared.exception.ConflictException;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected Product() {
    }

    public Product(String name, String description, BigDecimal price) {
        updateDetails(name, description, price);
        active = true;
        createdAt = updatedAt;
    }

    public void updateDetails(String name, String description, BigDecimal price) {
        this.name = name;
        this.description = description;
        this.price = price.setScale(2, RoundingMode.UNNECESSARY);
        updatedAt = Instant.now();
    }

    public void deactivate() {
        if (active) {
            active = false;
            updatedAt = Instant.now();
        }
    }

    public void addStock(int quantity) {
        requirePositive(quantity);
        if ((long) availableQuantity + quantity > Integer.MAX_VALUE) {
            throw new ConflictException("O saldo ultrapassaria o limite de unidades por produto.");
        }
        availableQuantity += quantity;
        updatedAt = Instant.now();
    }

    public void removeStock(int quantity) {
        requirePositive(quantity);
        if (availableQuantity < quantity) {
            throw new ConflictException("Estoque insuficiente para o produto " + id + ".");
        }
        availableQuantity -= quantity;
        updatedAt = Instant.now();
    }

    public void adjustStock(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("O saldo não pode ser negativo.");
        }
        if (availableQuantity != quantity) {
            availableQuantity = quantity;
            updatedAt = Instant.now();
        }
    }

    private void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("A quantidade deve ser positiva.");
        }
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public long getVersion() {
        return version;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
