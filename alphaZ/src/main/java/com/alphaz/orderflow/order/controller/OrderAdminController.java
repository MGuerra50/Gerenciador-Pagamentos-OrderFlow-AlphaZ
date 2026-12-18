package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import com.alphaz.orderflow.order.dto.OrderPageRequest;
import com.alphaz.orderflow.order.dto.OrderPageResponse;
import com.alphaz.orderflow.order.dto.OrderResponse;
import com.alphaz.orderflow.order.service.OrderService;

@RestController
@RequestMapping("/api/v1/admin/orders")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Administração de pedidos", description = "Consultas de pedidos de todas as contas, exclusivas de ADMIN")
public class OrderAdminController {

    private final OrderService orderService;

    public OrderAdminController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    @Operation(summary = "Listar pedidos para administração", description = "Resumos filtrados por status/período de criação e customerId opcional. Ordenação CREATED_AT/TOTAL e direção ASC/DESC; ID desempata.")
    public OrderPageResponse list(@Valid @ModelAttribute @ParameterObject OrderPageRequest request,
            @RequestParam(required = false) UUID customerId) {
        return orderService.listForAdministration(request, customerId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar pedido para administração")
    @ApiResponse(responseCode = "404", description = "Pedido inexistente")
    public OrderResponse find(@PathVariable UUID id) {
        return orderService.findForAdministration(id);
    }
}
