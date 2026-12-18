package com.alphaz.orderflow.order.service;

import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.order.dto.OrderPageRequest;
import com.alphaz.orderflow.order.dto.OrderPageResponse;
import com.alphaz.orderflow.order.dto.OrderResponse;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.order.repository.OrderSpecifications;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public OrderPageResponse listMine(UUID customerId, OrderPageRequest request) {
        return OrderPageResponse.from(orderRepository.findAll(OrderSpecifications.matching(customerId, request), pageable(request)));
    }

    public OrderResponse findMine(UUID id, UUID customerId) {
        return orderRepository.findWithItemsByIdAndCustomerId(id, customerId).map(OrderResponse::from)
                .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
    }

    public OrderPageResponse listForAdministration(OrderPageRequest request, UUID customerId) {
        return OrderPageResponse.from(orderRepository.findAll(OrderSpecifications.matching(customerId, request), pageable(request)));
    }

    public OrderResponse findForAdministration(UUID id) {
        return orderRepository.findWithItemsById(id).map(OrderResponse::from)
                .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
    }

    private Pageable pageable(OrderPageRequest request) {
        return PageRequest.of(request.page(), request.size(), Sort.by(request.direction(), request.sort().property(), "id"));
    }
}
