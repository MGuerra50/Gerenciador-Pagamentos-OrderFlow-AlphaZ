package com.alphaz.orderflow.order.controller;

import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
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

import com.alphaz.orderflow.order.dto.OrderPageRequest;
import com.alphaz.orderflow.order.dto.OrderPageResponse;
import com.alphaz.orderflow.order.dto.OrderResponse;
import com.alphaz.orderflow.order.service.OrderService;

@RestController
@RequestMapping("/api/v1/orders")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Meus pedidos", description = "A identidade vem do JWT; inclui apenas pedidos da própria conta")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    @Operation(summary = "Listar meus pedidos", description = "Resumos filtrados por status e criação em [createdFrom, createdTo). sort CREATED_AT/TOTAL, direction ASC/DESC; ID desempata. O titular vem sempre do JWT.")
    public OrderPageResponse list(@AuthenticationPrincipal Jwt jwt,
            @Valid @ModelAttribute @ParameterObject OrderPageRequest request) {
        return orderService.listMine(UUID.fromString(jwt.getSubject()), request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar meu pedido", description = "Inclui nomes e preços históricos dos itens em BRL.")
    @ApiResponse(responseCode = "404", description = "Pedido inexistente ou pertencente a outra conta")
    public OrderResponse find(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return orderService.findMine(id, UUID.fromString(jwt.getSubject()));
    }
}
