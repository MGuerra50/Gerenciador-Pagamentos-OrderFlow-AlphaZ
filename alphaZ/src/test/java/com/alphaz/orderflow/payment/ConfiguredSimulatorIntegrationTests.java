package com.alphaz.orderflow.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.service.OrderLifecycleService;
import com.alphaz.orderflow.order.service.PurchaseService;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseItemRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.payment.api.*;
import com.alphaz.orderflow.payment.entity.Payment;
import com.alphaz.orderflow.payment.repository.PaymentRepository;
import com.alphaz.orderflow.payment.simulator.SimulatedPaymentProcessor;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"orderflow.payment.simulator.charge-approved=false", "orderflow.payment.simulator.refund-approved=true"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ConfiguredSimulatorIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_payment_config_it_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserService users;
    @Autowired private ProductService products;
    @Autowired private OrderLifecycleService lifecycle;
    @Autowired private PurchaseService purchases;
    @Autowired private StockService stock;
    @Autowired private PaymentService service;
    @Autowired private PaymentProcessor processor;
    @Autowired private PaymentRepository payments;
    @Autowired private PlatformTransactionManager transactionManager;
    private UUID customerId;

    @DynamicPropertySource
    static void configureSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeAll
    void prepareCustomer() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        customerId = users.register(new RegisterUserRequest("Cliente", "config@example.com", "SimuladorTeste123!")).id();
    }

    @BeforeEach
    void clearFixtures() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM purchase_requests");
        jdbc.update("DELETE FROM refunds");
        jdbc.update("DELETE FROM payments");
        jdbc.update("DELETE FROM order_items");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM products");
    }

    @AfterAll
    void removeSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void injectedRealSimulatorPersistsConfiguredDecline() {
        assertInstanceOf(SimulatedPaymentProcessor.class, processor);
        UUID orderId = order();
        var result = tx().execute(status -> service.charge(new PaymentRequest(orderId, new BigDecimal("20.00"))));
        assertEquals(ProcessingStatus.DECLINED, result.status());
        assertEquals("SIMULATED_DECLINE", result.resultCode());
        assertEquals("sim-charge-" + result.id(), jdbc.queryForObject("SELECT processor_reference FROM payments WHERE id = ?", String.class, result.id()));
    }

    @Test
    void injectedRealSimulatorApprovesRefundIndependentlyOfChargeConfiguration() {
        UUID orderId = order();
        UUID paymentId = tx().execute(status -> {
            Payment payment = new Payment(new PaymentRequest(orderId, new BigDecimal("20.00")));
            payment.complete(new ProcessingResult(ProcessingStatus.APPROVED, "fixture-approved-charge", "FIXTURE_APPROVAL"));
            return payments.saveAndFlush(payment).getId();
        });
        var result = tx().execute(status -> service.refund(paymentId));
        assertEquals(ProcessingStatus.APPROVED, result.status());
        assertEquals("SIMULATED_APPROVAL", result.resultCode());
        assertEquals("sim-refund-" + result.id(), jdbc.queryForObject("SELECT processor_reference FROM refunds WHERE id = ?", String.class, result.id()));
    }

    private UUID order() {
        UUID productId = products.create(new ProductRequest("Produto", null, new BigDecimal("20.00"))).id();
        return tx().execute(status -> lifecycle.createPending(customerId, List.of(new OrderLine(productId, "Produto", new BigDecimal("20.00"), 1))));
    }

    @Test
    void realDeclinedPurchasePreservesReceiptAndRestoresStock() {
        UUID productId = products.create(new ProductRequest("Produto", null, new BigDecimal("20.00"))).id();
        stock.add(productId, new StockAdditionRequest(3));
        UUID key = UUID.randomUUID();
        var request = new PurchaseRequest(List.of(new PurchaseItemRequest(productId, 2)));
        var result = purchases.purchase(customerId, key, request);
        assertTrue(result.responseBody().contains("SIMULATED_DECLINE"));
        assertEquals("CANCELED", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, result.orderId()));
        assertEquals(3, stock.find(productId).availableQuantity());
        assertEquals(result.responseBody(), purchases.purchase(customerId, key, request).responseBody());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM payments", Integer.class));
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }
}
