package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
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

import com.alphaz.orderflow.order.service.OrderFinancialService;
import com.alphaz.orderflow.payment.api.PaymentReceipt;
import com.alphaz.orderflow.payment.api.RefundPageResponse;
import com.alphaz.orderflow.payment.api.RefundQueryRequest;

@RestController
@RequestMapping("/api/v1/admin/orders/{id}")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Histórico financeiro administrativo", description = "Consulta por pedido, exclusiva de ADMIN")
@ApiResponse(responseCode = "403", description = "Perfil ADMIN necessário")
@ApiResponse(responseCode = "404", description = "Pedido inexistente")
public class OrderFinancialAdminController {

    private final OrderFinancialService financial;

    public OrderFinancialAdminController(OrderFinancialService financial) { this.financial = financial; }

    @GetMapping("/payment")
    @Operation(summary = "Consultar pagamento para administração")
    @ApiResponse(responseCode = "404", description = "Pedido inexistente ou pagamento ausente")
    public ResponseEntity<PaymentReceipt> payment(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(financial.findPaymentForAdministration(id));
    }

    @GetMapping("/refunds")
    @Operation(summary = "Listar tentativas de estorno para administração", description = "Mesmos filtros/paginação do titular. A conta é determinada pelo pedido selecionado, sem seleção de outro pagamento pela query string.")
    public ResponseEntity<RefundPageResponse> refunds(@PathVariable UUID id,
            @Valid @ModelAttribute @ParameterObject RefundQueryRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(financial.listRefundsForAdministration(id, request));
    }
}
