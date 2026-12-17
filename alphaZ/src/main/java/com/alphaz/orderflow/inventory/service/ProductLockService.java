package com.alphaz.orderflow.inventory.service;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.inventory.entity.Product;
import com.alphaz.orderflow.inventory.repository.ProductRepository;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
public class ProductLockService {

    private final ProductRepository productRepository;
    private final EntityManager entityManager;

    public ProductLockService(ProductRepository productRepository, EntityManager entityManager) {
        this.productRepository = productRepository;
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Product> lockAll(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(id -> id == null)) {
            throw new IllegalArgumentException("Informe de 1 a 100 produtos para bloqueio.");
        }
        entityManager.createNativeQuery("select set_config('lock_timeout', '5s', true)").getSingleResult();
        productRepository.flush();
        return ids.stream().distinct().sorted(Comparator.comparing(UUID::toString)).map(id -> {
            Product product = productRepository.findForUpdate(id)
                    .orElseThrow(() -> new NotFoundException("Produto não encontrado."));
            return product;
        }).toList();
    }
}
