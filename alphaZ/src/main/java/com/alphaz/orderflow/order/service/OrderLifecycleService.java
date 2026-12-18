package com.alphaz.orderflow.order.service;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.entity.PurchaseOrder;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.shared.exception.NotFoundException;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderLifecycleService {

    private final OrderRepository orderRepository;

    public OrderLifecycleService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public UUID createPending(UUID customerId, List<OrderLine> lines) {
        return orderRepository.save(new PurchaseOrder(customerId, lines)).getId();
    }

    public void confirm(UUID id) {
        findRequired(id).confirm();
    }

    public void cancel(UUID id) {
        findRequired(id).cancel();
    }

    private PurchaseOrder findRequired(UUID id) {
        return orderRepository.findById(id).orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
    }
}
