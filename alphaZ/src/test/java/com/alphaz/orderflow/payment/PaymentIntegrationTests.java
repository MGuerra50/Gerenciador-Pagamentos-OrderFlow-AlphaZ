package com.alphaz.orderflow.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.entity.OrderStatus;
import com.alphaz.orderflow.order.service.OrderLifecycleService;
import com.alphaz.orderflow.order.service.OrderService;
import com.alphaz.orderflow.payment.api.*;
import com.alphaz.orderflow.payment.entity.Payment;
import com.alphaz.orderflow.payment.entity.Refund;
import com.alphaz.orderflow.payment.repository.PaymentRepository;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.shared.exception.NotFoundException;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_payment_it_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ProductService products;
    @Autowired private UserService users;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private AccessTokenService tokens;
    @Autowired private OrderLifecycleService lifecycle;
    @Autowired private OrderService orders;
    @Autowired private PaymentService service;
    @Autowired private PaymentRepository payments;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MockMvc mockMvc;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;

    private UUID customerId;
    private String adminToken;

    @DynamicPropertySource
    static void configureSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeAll
    void prepareAccounts() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        customerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "PagamentoTeste123!")).id();
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin", "admin@example.com", "PagamentoTeste123!"));
        UUID adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        adminToken = "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(adminId.toString(), null, List.of())).accessToken();
    }

    @BeforeEach
    void clearDataAndConfigureProcessor() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM refunds");
        jdbc.update("DELETE FROM payments");
        jdbc.update("DELETE FROM order_items");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM products");
        reset(processor);
        when(processor.charge(any())).thenReturn(result(true, "test-charge-approved"));
        when(processor.refund(any())).thenReturn(result(true, "test-refund-approved"));
    }

    @AfterAll
    void removeSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void chargeRecordsApprovalAndDoesNotChangeOrderOrStock() {
        UUID orderId = order();
        var receipt = charge(orderId);
        assertEquals(ProcessingStatus.APPROVED, receipt.status());
        assertEquals(new BigDecimal("20.00"), receipt.amount());
        assertEquals("BRL", receipt.currency());
        assertNotNull(receipt.processedAt());
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM payments WHERE id = ?", String.class, receipt.id()));
        assertEquals(OrderStatus.PENDING, orders.findMine(orderId, customerId).status());
        assertEquals(0, jdbc.queryForObject("SELECT available_quantity FROM products", Integer.class));
        verify(processor).charge(new ChargeCommand(receipt.id(), orderId, receipt.amount(), "BRL"));
    }

    @Test
    void declinedChargeIsACommittedResultAndRepeatDoesNotChargeAgain() {
        when(processor.charge(any())).thenReturn(result(false, "declined-charge"));
        UUID orderId = order();
        var declined = charge(orderId);
        assertEquals(ProcessingStatus.DECLINED, declined.status());
        var repeated = charge(orderId);
        assertEquals(declined.id(), repeated.id());
        assertEquals(1, count("payments"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void repeatedApprovedChargeReturnsExistingAndChangedAmountIsConflict() {
        UUID orderId = order();
        var first = charge(orderId);
        var repeated = tx().execute(status -> service.charge(new PaymentRequest(orderId, new BigDecimal("20"))));
        assertEquals(first.id(), repeated.id());
        assertThrows(ConflictException.class, () -> tx().execute(status -> service.charge(new PaymentRequest(orderId, new BigDecimal("21.00")))));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void fullRefundUsesRecordedAmountAndReferenceAndRepeatReturnsSameSuccess() {
        var charged = charge(order());
        var first = refund(charged.id());
        var repeated = refund(charged.id());
        assertEquals(first.id(), repeated.id());
        assertEquals(charged.amount(), first.amount());
        assertEquals(ProcessingStatus.APPROVED, first.status());
        assertEquals(1, count("refunds"));
        String originalReference = jdbc.queryForObject("SELECT processor_reference FROM payments WHERE id = ?", String.class, charged.id());
        verify(processor).refund(new RefundCommand(first.id(), charged.id(), originalReference, charged.amount(), "BRL"));
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM payments WHERE id = ?", String.class, charged.id()));
        assertEquals(OrderStatus.PENDING, orders.findMine(charged.orderId(), customerId).status());
    }

    @Test
    void declinedRefundRemainsInHistoryAndAllowsNewAttempt() {
        var charged = charge(order());
        when(processor.refund(any())).thenReturn(result(false, "first-declined"), result(true, "second-approved"));
        var first = refund(charged.id());
        var second = refund(charged.id());
        assertEquals(ProcessingStatus.DECLINED, first.status());
        assertEquals(ProcessingStatus.APPROVED, second.status());
        assertNotEquals(first.id(), second.id());
        assertEquals(2, count("refunds"));
        assertEquals(second.id(), refund(charged.id()).id());
        verify(processor, times(2)).refund(any());
    }

    @Test
    void declinedOrPendingPaymentCannotBeRefundedAndMissingPaymentIs404() {
        when(processor.charge(any())).thenReturn(result(false, "declined"));
        var declined = charge(order());
        assertThrows(ConflictException.class, () -> refund(declined.id()));
        UUID pending = tx().execute(status -> payments.saveAndFlush(new Payment(new PaymentRequest(order(), new BigDecimal("20.00")))).getId());
        assertThrows(ConflictException.class, () -> refund(pending));
        assertThrows(NotFoundException.class, () -> refund(UUID.randomUUID()));
        assertEquals(0, count("refunds"));
        verify(processor, never()).refund(any());
    }

    @Test
    void existingPendingClaimIsNotProcessedAgain() {
        UUID orderId = order();
        tx().executeWithoutResult(status -> payments.saveAndFlush(new Payment(new PaymentRequest(orderId, new BigDecimal("20.00")))));
        assertThrows(ConflictException.class, () -> charge(orderId));
        verify(processor, never()).charge(any());
    }

    @Test
    void paymentAndRefundRequireOuterTransaction() {
        assertThrows(IllegalTransactionStateException.class, () -> service.charge(new PaymentRequest(UUID.randomUUID(), BigDecimal.ONE)));
        assertThrows(IllegalTransactionStateException.class, () -> service.refund(UUID.randomUUID()));
        verifyNoInteractions(processor);
    }

    @Test
    void unexpectedChargeFailureRollsBackClaimAndAllowsNewLocalAttempt() {
        UUID orderId = order();
        when(processor.charge(any())).thenThrow(new IllegalStateException("Falha inesperada do processador"));
        assertThrows(IllegalStateException.class, () -> charge(orderId));
        assertEquals(0, count("payments"));
        doReturn(result(true, "retry-approved")).when(processor).charge(any());
        assertEquals(ProcessingStatus.APPROVED, charge(orderId).status());
        assertEquals(1, count("payments"));
    }

    @Test
    void nullProcessorResultRollsBackInsteadOfCommittingPending() {
        when(processor.charge(any())).thenReturn(null);
        UUID orderId = order();
        assertThrows(NullPointerException.class, () -> charge(orderId));
        assertEquals(0, count("payments"));
    }

    @Test
    void failureAfterCompletedChargeFlushStillRollsBackLocalPayment() {
        UUID orderId = order();
        assertThrows(IllegalStateException.class, () -> tx().executeWithoutResult(status -> {
            service.charge(new PaymentRequest(orderId, new BigDecimal("20.00")));
            throw new IllegalStateException("Falha posterior no fluxo da compra");
        }));
        assertEquals(0, count("payments"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void refundFailureRollsBackAttemptAndPreservesPayment() {
        var charged = charge(order());
        when(processor.refund(any())).thenThrow(new IllegalStateException("Falha no estorno"));
        assertThrows(IllegalStateException.class, () -> refund(charged.id()));
        assertEquals(0, count("refunds"));
        assertEquals(1, count("payments"));
        doReturn(result(true, "refund-retry")).when(processor).refund(any());
        assertEquals(ProcessingStatus.APPROVED, refund(charged.id()).status());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "10000000000000000000000", "1.001"})
    void invalidAmountsAreRejectedBeforeProcessing(String amount) {
        assertThrows(RuntimeException.class, () -> new PaymentRequest(UUID.randomUUID(), amount == null ? null : new BigDecimal(amount)));
        verifyNoInteractions(processor);
    }

    @Test
    void contractAndEntitiesRejectInvalidOrRepeatedFinalDecisions() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentRequest(null, BigDecimal.ONE));
        assertEquals(new BigDecimal("9999999999999999999999.99"), new PaymentRequest(UUID.randomUUID(), new BigDecimal("9999999999999999999999.99")).amount());
        assertThrows(IllegalArgumentException.class, () -> new ProcessingResult(ProcessingStatus.PENDING, "ref", "code"));
        assertThrows(IllegalArgumentException.class, () -> new ProcessingResult(ProcessingStatus.APPROVED, " ", "code"));
        assertThrows(IllegalArgumentException.class, () -> new ProcessingResult(ProcessingStatus.DECLINED, "ref", "x".repeat(81)));
        var payment = new Payment(new PaymentRequest(UUID.randomUUID(), BigDecimal.ONE));
        assertThrows(ConflictException.class, () -> new Refund(payment));
        payment.complete(result(true, "final"));
        assertThrows(ConflictException.class, () -> payment.complete(result(false, "overwrite")));
    }

    @Test
    void simultaneousChargesCallProcessorOnceAndDatabaseRejectsSecondClaim() throws Exception {
        UUID orderId = order();
        var processing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var competitorPid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> {
            processing.countDown();
            await(release);
            return result(true, "single-charge");
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> charge(orderId));
            try {
                assertTrue(processing.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> tx().execute(status -> {
                    competitorPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return service.charge(new PaymentRequest(orderId, new BigDecimal("20.00")));
                }));
                waitForBlock(competitorPid.get(5, TimeUnit.SECONDS));
                release.countDown();
                var approved = first.get(10, TimeUnit.SECONDS);
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
                assertInstanceOf(ConflictException.class, failure.getCause());
                assertEquals(approved.id(), charge(orderId).id());
            } finally {
                release.countDown();
            }
        }
        assertEquals(1, count("payments"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void concurrentRefundsWaitAndReturnOneSuccessfulAttempt() throws Exception {
        var charged = charge(order());
        var processing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var competitorPid = new CompletableFuture<Integer>();
        when(processor.refund(any())).thenAnswer(invocation -> {
            processing.countDown();
            await(release);
            return result(true, "single-refund");
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> refund(charged.id()));
            try {
                assertTrue(processing.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> tx().execute(status -> {
                    competitorPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return service.refund(charged.id());
                }));
                waitForBlock(competitorPid.get(5, TimeUnit.SECONDS));
                release.countDown();
                assertEquals(first.get(10, TimeUnit.SECONDS).id(), second.get(10, TimeUnit.SECONDS).id());
            } finally {
                release.countDown();
            }
        }
        assertEquals(1, count("refunds"));
        verify(processor, times(1)).refund(any());
    }

    @Test
    void refundLockWaitIsBoundedWithoutCreatingAttempt() throws Exception {
        var charged = charge(order());
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> tx().executeWithoutResult(status -> {
                payments.findForUpdate(charged.id()).orElseThrow();
                locked.countDown();
                await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                assertThrows(PessimisticLockingFailureException.class, () -> refund(charged.id()));
            } finally {
                release.countDown();
            }
            holder.get(10, TimeUnit.SECONDS);
        }
        assertEquals(0, count("refunds"));
        verify(processor, never()).refund(any());
    }

    @Test
    void databaseEnforcesOnePaymentAndOneApprovedRefundAndValidRecords() {
        var charged = charge(order());
        var refunded = refund(charged.id());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("INSERT INTO payments (id, order_id, amount, status, created_at, version) VALUES (?, ?, 20, 'PENDING', CURRENT_TIMESTAMP, 0)", UUID.randomUUID(), charged.orderId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE payments SET order_id = ? WHERE id = ?", UUID.randomUUID(), charged.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE payments SET amount = 'NaN'::numeric WHERE id = ?", charged.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE payments SET processed_at = NULL WHERE id = ?", charged.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE refunds SET amount = 0 WHERE id = ?", refunded.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE refunds SET payment_id = ? WHERE id = ?", UUID.randomUUID(), refunded.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("INSERT INTO refunds (id, payment_id, amount, status, processor_reference, result_code, created_at, processed_at, version) SELECT ?, payment_id, amount, status, processor_reference, result_code, created_at, processed_at, 0 FROM refunds WHERE id = ?", UUID.randomUUID(), refunded.id()));
        assertEquals(1, count("refunds"));
    }

    @Test
    void nonexistentOrderIsRejectedBeforeCallingProcessorAndNoPaymentRoutesAreExposed() throws Exception {
        assertThrows(DataIntegrityViolationException.class, () -> charge(UUID.randomUUID()));
        verifyNoInteractions(processor);
        for (String path : List.of("/api/v1/payments", "/api/v1/refunds")) {
            mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, adminToken).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/admin/payments").header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isNotFound());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/payments']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/refunds']").doesNotExist());
    }

    private UUID order() {
        UUID productId = products.create(new ProductRequest("Produto", null, new BigDecimal("10.00"))).id();
        return tx().execute(status -> lifecycle.createPending(customerId, List.of(new OrderLine(productId, "Produto", new BigDecimal("10.00"), 2))));
    }

    private PaymentReceipt charge(UUID orderId) {
        return tx().execute(status -> service.charge(new PaymentRequest(orderId, new BigDecimal("20.00"))));
    }

    private RefundReceipt refund(UUID paymentId) {
        return tx().execute(status -> service.refund(paymentId));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private TransactionTemplate tx() { return new TransactionTemplate(transactionManager); }

    private static ProcessingResult result(boolean approved, String reference) {
        return new ProcessingResult(approved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED,
                reference, approved ? "TEST_APPROVAL" : "TEST_DECLINE");
    }

    private void waitForBlock(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?)) > 0", Boolean.class, pid))) { return; }
            Thread.sleep(10);
        }
        fail("A transação concorrente não aguardou no PostgreSQL.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) { throw new IllegalStateException("Tempo esgotado aguardando processamento concorrente."); }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
