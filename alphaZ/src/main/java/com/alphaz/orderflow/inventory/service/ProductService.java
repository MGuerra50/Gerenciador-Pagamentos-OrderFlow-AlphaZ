package com.alphaz.orderflow.inventory.service;

import java.util.UUID;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.inventory.dto.ProductPageRequest;
import com.alphaz.orderflow.inventory.dto.ProductPageResponse;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.ProductResponse;
import com.alphaz.orderflow.inventory.entity.Product;
import com.alphaz.orderflow.inventory.repository.ProductRepository;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductLockService productLocks;

    public ProductService(ProductRepository productRepository, ProductLockService productLocks) {
        this.productRepository = productRepository;
        this.productLocks = productLocks;
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        Product product = new Product(request.name(), request.description(), request.price());
        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse update(UUID id, ProductRequest request) {
        Product product = productLocks.lockAll(List.of(id)).getFirst();
        product.updateDetails(request.name(), request.description(), request.price());
        return ProductResponse.from(product);
    }

    @Transactional
    public void deactivate(UUID id) {
        productLocks.lockAll(List.of(id)).getFirst().deactivate();
    }

    @Transactional(readOnly = true)
    public ProductResponse findActive(UUID id) {
        return productRepository.findByIdAndActiveTrue(id).map(ProductResponse::from)
                .orElseThrow(() -> new NotFoundException("Produto não encontrado."));
    }

    @Transactional(readOnly = true)
    public ProductResponse findForAdministration(UUID id) {
        return ProductResponse.from(findRequired(id));
    }

    @Transactional(readOnly = true)
    public ProductPageResponse listActive(ProductPageRequest request) {
        return ProductPageResponse.from(productRepository.findAllByActiveTrue(pageable(request)));
    }

    @Transactional(readOnly = true)
    public ProductPageResponse listForAdministration(ProductPageRequest request) {
        return ProductPageResponse.from(productRepository.findAll(pageable(request)));
    }

    private Product findRequired(UUID id) {
        return productRepository.findById(id).orElseThrow(() -> new NotFoundException("Produto não encontrado."));
    }

    private Pageable pageable(ProductPageRequest request) {
        return PageRequest.of(request.page(), request.size(), Sort.by("name").ascending().and(Sort.by("id")));
    }
}
