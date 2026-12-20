package com.alphaz.orderflow.inventory.controller;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.dto.StockAdjustmentRequest;
import com.alphaz.orderflow.inventory.dto.StockResponse;
import com.alphaz.orderflow.inventory.service.StockService;

@RestController
@RequestMapping("/api/v1/admin/products/{productId}/stock")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Administração de estoque", description = "Saldo e movimentações exclusivos de ADMIN, inclusive produtos inativos")
@ApiResponse(responseCode = "404", description = "Produto inexistente")
public class StockAdminController {

    private final StockService stockService;

    public StockAdminController(StockService stockService) {
        this.stockService = stockService;
    }

    @GetMapping
    @Operation(summary = "Consultar saldo e versão", description = "A consulta não reserva unidades. A versão muda também com alterações de catálogo.")
    public StockResponse find(@PathVariable UUID productId) {
        return stockService.find(productId);
    }

    @PostMapping(value = "/additions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Adicionar unidades ao saldo atual", description = "Incremento positivo sob bloqueio. Repetir a requisição adiciona novamente; não há idempotência nesta operação.")
    @ApiResponse(responseCode = "409", description = "Limite de saldo ou disputa por bloqueio; consulte o estado atual")
    public StockResponse add(@PathVariable UUID productId, @Valid @RequestBody StockAdditionRequest request) {
        return stockService.add(productId, request);
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Ajustar saldo absoluto", description = "Exige quantity >= 0 e expectedVersion da consulta. Se o produto mudou, retorna 409 sem sobrescrever o saldo.")
    @ApiResponse(responseCode = "409", description = "Versão desatualizada ou disputa por bloqueio; consulte o estado atual")
    public StockResponse adjust(@PathVariable UUID productId, @Valid @RequestBody StockAdjustmentRequest request) {
        return stockService.adjust(productId, request);
    }
}
