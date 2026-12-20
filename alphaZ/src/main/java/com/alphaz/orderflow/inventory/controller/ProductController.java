package com.alphaz.orderflow.inventory.controller;

import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import com.alphaz.orderflow.inventory.dto.ProductPageRequest;
import com.alphaz.orderflow.inventory.dto.ProductPageResponse;
import com.alphaz.orderflow.inventory.dto.ProductResponse;
import com.alphaz.orderflow.inventory.service.ProductService;

@RestController
@RequestMapping("/api/v1/products")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Catálogo", description = "Consulta autenticada de produtos ativos")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @Operation(summary = "Listar produtos ativos", description = "Nome contém o texto literal, ignorando maiúsculas; minPrice/maxPrice em BRL inclusivos. sort NAME/PRICE/CREATED_AT, direction ASC/DESC; ID desempata. Sempre apenas ativos; até 100 por página.")
    public ProductPageResponse list(@Valid @ModelAttribute @ParameterObject ProductPageRequest request) {
        return productService.listActive(request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar produto ativo", description = "Produto inexistente ou desativado retorna 404.")
    @ApiResponse(responseCode = "404", description = "Produto inexistente ou desativado")
    public ProductResponse find(@PathVariable UUID id) {
        return productService.findActive(id);
    }
}
