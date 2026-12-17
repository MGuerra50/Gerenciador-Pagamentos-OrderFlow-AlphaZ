package com.alphaz.orderflow.inventory.api;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.inventory.entity.Product;
import com.alphaz.orderflow.inventory.service.ProductLockService;
import com.alphaz.orderflow.shared.exception.ConflictException;

@Service
public class InventoryService {

    private final ProductLockService productLocks;

    public InventoryService(ProductLockService productLocks) {
        this.productLocks = productLocks;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReservedProduct> reserve(List<StockQuantity> items) {
        var products = lockProducts(items);
        for (var item : items) {
            Product product = products.get(item.productId());
            if (!product.isActive()) {
                throw new ConflictException("O produto " + item.productId() + " está desativado.");
            }
            if (product.getAvailableQuantity() < item.quantity()) {
                throw new ConflictException("Estoque insuficiente para o produto " + item.productId() + ".");
            }
        }
        return items.stream().map(item -> {
            Product product = products.get(item.productId());
            product.removeStock(item.quantity());
            return new ReservedProduct(product.getId(), product.getName(), product.getPrice(), item.quantity());
        }).toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void release(List<StockQuantity> items) {
        var products = lockProducts(items);
        items.forEach(item -> products.get(item.productId()).addStock(item.quantity()));
    }

    private Map<UUID, Product> lockProducts(List<StockQuantity> items) {
        if (items == null || items.isEmpty() || items.size() > 100 || items.stream().anyMatch(item -> item == null)) {
            throw new IllegalArgumentException("Informe de 1 a 100 itens de estoque.");
        }
        var ids = items.stream().map(StockQuantity::productId).toList();
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("Um produto não pode aparecer mais de uma vez na operação.");
        }
        return productLocks.lockAll(ids).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
    }
}
