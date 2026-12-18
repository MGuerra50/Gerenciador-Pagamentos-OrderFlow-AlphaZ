package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
@RequestMapping("/api/v1/orders/{id}")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Histórico financeiro do pedido", description = "Somente o titular; inclui resultados aprovados e recusados")
@ApiResponse(responseCode = "404", description = "Pedido inexistente/alheio, ou pagamento ausente na consulta de pagamento")
public class OrderFinancialController {

    private final OrderFinancialService financial;

    public OrderFinancialController(OrderFinancialService financial) { this.financial = financial; }

    @GetMapping("/payment")
    @Operation(summary = "Consultar pagamento do meu pedido", description = "Estado da cobrança original; estornos são consultados separadamente.")
    public ResponseEntity<PaymentReceipt> payment(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(financial.findPaymentMine(id, UUID.fromString(jwt.getSubject())));
    }

    @GetMapping("/refunds")
    @Operation(summary = "Listar tentativas de estorno do meu pedido", description = "Páginas de até 100, filtros por status e criação em [createdFrom, createdTo). sort CREATED_AT/STATUS; direction ASC/DESC; ID desempata. Pedido próprio sem estornos retorna página vazia.")
    public ResponseEntity<RefundPageResponse> refunds(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
            @Valid @ModelAttribute @ParameterObject RefundQueryRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(financial.listRefundsMine(id, UUID.fromString(jwt.getSubject()), request));
    }
}
