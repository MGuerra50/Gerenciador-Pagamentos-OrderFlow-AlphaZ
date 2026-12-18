package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.alphaz.orderflow.order.dto.CancellationResponse;
import com.alphaz.orderflow.order.service.CancellationService;

@RestController
@RequestMapping("/api/v1/orders/{id}/cancel")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Cancelamento", description = "Cancelamento integral dos próprios pedidos")
public class CancellationController {

    private final CancellationService cancellations;

    public CancellationController(CancellationService cancellations) {
        this.cancellations = cancellations;
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Solicitar cancelamento do meu pedido", description = "Sem corpo. Retorna estado atual e estorno, se houver. Recusa mantém CONFIRMED e permite nova tentativa. Pedido já cancelado não repete efeitos. Não exige Idempotency-Key.")
    @ApiResponse(responseCode = "200", description = "Solicitação processada ou pedido já cancelado; confira order.status e refund.status")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária")
    @ApiResponse(responseCode = "404", description = "Pedido inexistente ou de outra conta")
    @ApiResponse(responseCode = "409", description = "Pedido inelegível ou disputa por bloqueio; consulte o estado atual")
    public ResponseEntity<CancellationResponse> cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cancellations.cancelMine(id, UUID.fromString(jwt.getSubject())));
    }
}
