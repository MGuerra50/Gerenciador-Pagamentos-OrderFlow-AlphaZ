package com.alphaz.orderflow.inventory.service;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.dto.StockAdjustmentRequest;
import com.alphaz.orderflow.inventory.dto.StockResponse;
import com.alphaz.orderflow.inventory.repository.ProductRepository;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
public class StockService {

    private final ProductRepository productRepository;
    private final ProductLockService productLocks;

    public StockService(ProductRepository productRepository, ProductLockService productLocks) {
        this.productRepository = productRepository;
        this.productLocks = productLocks;
    }

    @Transactional(readOnly = true)
    public StockResponse find(UUID productId) {
        return productRepository.findById(productId).map(StockResponse::from)
                .orElseThrow(() -> new NotFoundException("Produto não encontrado."));
    }

    @Transactional
    public StockResponse add(UUID productId, StockAdditionRequest request) {
        var product = productLocks.lockAll(List.of(productId)).getFirst();
        product.addStock(request.quantity());
        productRepository.flush();
        return StockResponse.from(product);
    }

    @Transactional
    public StockResponse adjust(UUID productId, StockAdjustmentRequest request) {
        var product = productLocks.lockAll(List.of(productId)).getFirst();
        if (product.getVersion() != request.expectedVersion()) {
            throw new ConflictException("O produto mudou desde a consulta. Consulte o saldo e a versão atuais.");
        }
        product.adjustStock(request.quantity());
        productRepository.flush();
        return StockResponse.from(product);
    }
}
