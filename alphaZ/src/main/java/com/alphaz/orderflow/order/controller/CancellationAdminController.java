package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
@RequestMapping("/api/v1/admin/orders/{id}/cancel")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Cancelamento administrativo", description = "Cancelamento integral de pedidos, exclusivo de ADMIN")
public class CancellationAdminController {

    private final CancellationService cancellations;

    public CancellationAdminController(CancellationService cancellations) {
        this.cancellations = cancellations;
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Solicitar cancelamento para administração", description = "Mesmas regras do cancelamento do titular, com permissão para pedidos de outras contas. Recusa é registrada e mantém o pedido confirmado; nova solicitação pode tentar novamente.")
    @ApiResponse(responseCode = "200", description = "Solicitação processada ou pedido já cancelado; confira order.status e refund.status")
    @ApiResponse(responseCode = "403", description = "Perfil ADMIN necessário")
    @ApiResponse(responseCode = "404", description = "Pedido inexistente")
    @ApiResponse(responseCode = "409", description = "Pedido inelegível ou disputa por bloqueio")
    public ResponseEntity<CancellationResponse> cancel(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cancellations.cancelForAdministration(id));
    }
}
