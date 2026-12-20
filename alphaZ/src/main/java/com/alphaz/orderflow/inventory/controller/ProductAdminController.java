package com.alphaz.orderflow.inventory.controller;

import java.net.URI;
import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;

import com.alphaz.orderflow.inventory.dto.ProductPageRequest;
import com.alphaz.orderflow.inventory.dto.ProductPageResponse;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.ProductResponse;
import com.alphaz.orderflow.inventory.service.ProductService;

@RestController
@RequestMapping("/api/v1/admin/products")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Administração de produtos", description = "Operações exclusivas de ADMIN; inclui produtos desativados")
public class ProductAdminController {

    private final ProductService productService;

    public ProductAdminController(ProductService productService) {
        this.productService = productService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Cadastrar produto", description = "Preço em BRL; o produto nasce ativo.")
    @ApiResponse(responseCode = "201", description = "Produto cadastrado",
            headers = @Header(name = "Location", description = "URI administrativa do produto criado", schema = @Schema(type = "string")),
            content = @Content(schema = @Schema(implementation = ProductResponse.class)))
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request) {
        ProductResponse product = productService.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/products/" + product.id())).body(product);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Atualizar produto", description = "Substitui nome, descrição e preço; não reativa produtos. Conflito concorrente retorna 409.")
    @ApiResponse(responseCode = "404", description = "Produto inexistente")
    @ApiResponse(responseCode = "409", description = "Disputa por bloqueio ou versão concorrente; consulte o estado atual")
    public ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
        return productService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Desativar produto", description = "Mantém o registro. Repetir a desativação continua retornando 204.")
    @ApiResponse(responseCode = "204", description = "Produto desativado; sem corpo", content = @Content)
    @ApiResponse(responseCode = "404", description = "Produto inexistente")
    @ApiResponse(responseCode = "409", description = "Disputa por bloqueio ou versão concorrente; consulte o estado atual")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        productService.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @Operation(summary = "Listar produtos para administração", description = "Filtros por nome, faixa de preço e active opcional. Ordenação limitada aos campos documentados; ID desempata.")
    public ProductPageResponse list(@Valid @ModelAttribute @ParameterObject ProductPageRequest request,
            @RequestParam(required = false) Boolean active) {
        return productService.listForAdministration(request, active);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar produto para administração", description = "Permite consultar também produtos desativados.")
    @ApiResponse(responseCode = "404", description = "Produto inexistente")
    public ProductResponse find(@PathVariable UUID id) {
        return productService.findForAdministration(id);
    }
}
