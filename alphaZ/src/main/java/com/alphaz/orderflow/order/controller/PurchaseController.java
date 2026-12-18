package com.alphaz.orderflow.order.controller;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseResponse;
import com.alphaz.orderflow.order.service.PurchaseService;

@RestController
@RequestMapping("/api/v1/orders")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Compra", description = "Compra transacional com pagamento simulado e chave de idempotência por usuário")
public class PurchaseController {

    private final PurchaseService purchases;

    public PurchaseController(PurchaseService purchases) {
        this.purchases = purchases;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Comprar produtos", description = "Idempotency-Key é um UUID obrigatório. Mesma chave/usuário/itens retorna o recibo original; conteúdo diferente gera 409. Preços vêm do banco. Recusa de pagamento cria pedido cancelado e também retorna 201.")
    @ApiResponse(responseCode = "201", description = "Compra processada ou recibo original reapresentado",
            content = @Content(schema = @Schema(implementation = PurchaseResponse.class)))
    @ApiResponse(responseCode = "400", description = "Itens, JSON ou chave inválidos/ausentes")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária")
    @ApiResponse(responseCode = "404", description = "Produto inexistente")
    @ApiResponse(responseCode = "409", description = "Estoque/atividade, conflito de conteúdo ou operação em andamento; reenvie a mesma chave/conteúdo após espera")
    public ResponseEntity<String> purchase(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PurchaseRequest request) {
        var result = purchases.purchase(UUID.fromString(jwt.getSubject()), key, request);
        return ResponseEntity.created(URI.create("/api/v1/orders/" + result.orderId()))
                .contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.responseBody());
    }
}
