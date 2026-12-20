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
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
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
    @Operation(summary = "Comprar produtos", description = "Idempotency-Key é UUID obrigatório, com escopo por usuário/compra. Ordem dos itens não muda o conteúdo. Mesma chave/itens retorna recibo original, inclusive recusa, após mudança de preço ou cancelamento; GET mostra o estado atual. Conteúdo diferente gera 409: não o reenvie como se fosse a mesma compra. Sem expiração/limpeza automática na V1; apagar a chave remove a proteção. Rollback não guarda recibo. Preços vêm do banco; recusa cria pedido cancelado e retorna 201. Resposta incerta/timeout: aguarde e preserve chave/itens; não troque a chave automaticamente.")
    @ApiResponse(responseCode = "201", description = "Compra processada ou recibo original reapresentado",
            headers = {
                    @Header(name = "Location", description = "URI do pedido para consultar o estado atual", schema = @Schema(type = "string")),
                    @Header(name = "Idempotency-Replayed", description = "true quando reapresenta recibo confirmado; false na primeira execução", schema = @Schema(type = "boolean")),
                    @Header(name = "Cache-Control", description = "Recibo privado: no-store", schema = @Schema(type = "string")) },
            content = @Content(schema = @Schema(implementation = PurchaseResponse.class)))
    @ApiResponse(responseCode = "400", description = "Itens, JSON ou chave inválidos/ausentes")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária")
    @ApiResponse(responseCode = "404", description = "Produto inexistente")
    @ApiResponse(responseCode = "409", description = "Estoque/atividade, conteúdo incompatível ou disputa de lock/chave. Aguarde para resultado incerto; conflito de conteúdo exige corrigir a intenção, não repetir cegamente")
    public ResponseEntity<String> purchase(@AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "UUID por intenção de compra; mantenha o valor nos reenvios", example = "ab3fbd89-98d0-4c18-9f6c-69107f99c128")
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PurchaseRequest request) {
        var result = purchases.purchase(UUID.fromString(jwt.getSubject()), key, request);
        return ResponseEntity.created(URI.create("/api/v1/orders/" + result.orderId()))
                .contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.responseBody());
    }
}
