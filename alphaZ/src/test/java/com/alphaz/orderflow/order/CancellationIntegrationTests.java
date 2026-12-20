package com.alphaz.orderflow.order;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.api.InventoryService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.dto.StockAdjustmentRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseItemRequest;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.order.service.CancellationService;
import com.alphaz.orderflow.order.service.OrderLifecycleService;
import com.alphaz.orderflow.order.service.PurchaseService;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.PaymentRequest;
import com.alphaz.orderflow.payment.api.PaymentService;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.api.RefundCommand;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CancellationIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_cancel_it_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserService users;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private StockService stock;
    @Autowired private PurchaseService purchases;
    @Autowired private CancellationService cancellations;
    @Autowired private OrderLifecycleService lifecycle;
    @Autowired private PaymentService payments;
    @Autowired private OrderRepository orders;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;
    @Autowired private JsonMapper mapper;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;
    @MockitoSpyBean private InventoryService inventory;
    private InventoryService inventoryTarget;
    private UUID customerId;
    private String customerToken;
    private String otherToken;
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
        inventoryTarget = AopTestUtils.getUltimateTargetObject(inventory);
        assertTrue(mockingDetails(inventoryTarget).isSpy());
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        customerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "CancelarTeste123!")).id();
        UUID otherId = users.register(new RegisterUserRequest("Outro", "outro@example.com", "CancelarTeste123!")).id();
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin", "admin@example.com", "CancelarTeste123!"));
        UUID adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        customerToken = token(customerId);
        otherToken = token(otherId);
        adminToken = token(adminId);
    }

    @BeforeEach
    void resetFixtures() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM purchase_requests");
        jdbc.update("DELETE FROM refunds");
        jdbc.update("DELETE FROM payments");
        jdbc.update("DELETE FROM order_items");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM products");
        reset(processor, inventoryTarget);
        when(processor.charge(any())).thenReturn(decision(true, "charge"));
        when(processor.refund(any())).thenReturn(decision(true, "refund"));
    }

    @AfterAll
    void removeSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void ownerCancelsEntireOrderAndRestoresUnitsWithOriginalRefundAmount() throws Exception {
        UUID first = product("10.00", 5);
        UUID second = product("2.50", 4);
        UUID orderId = buy(first, 2, second, 3);
        products.update(first, new ProductRequest("Preço novo", null, new BigDecimal("99.90")));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.order.status").value("CANCELED"))
                .andExpect(jsonPath("$.order.confirmedAt").isNotEmpty())
                .andExpect(jsonPath("$.order.canceledAt").isNotEmpty())
                .andExpect(jsonPath("$.refund.status").value("APPROVED"))
                .andExpect(jsonPath("$.refund.amount").value(27.50));
        assertEquals(5, stock.find(first).availableQuantity());
        assertEquals(4, stock.find(second).availableQuantity());
        assertEquals(1, refundCount());
        verify(processor).refund(argThat(command -> command.amount().compareTo(new BigDecimal("27.50")) == 0
                && command.originalReference().equals("charge")));
    }

    @Test
    void repeatReturnsExistingRefundWithoutChangingDateStockOrCallingProcessor() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        var first = cancellations.cancelMine(orderId, customerId);
        var canceledAt = jdbc.queryForObject("SELECT canceled_at FROM orders WHERE id = ?", java.sql.Timestamp.class, orderId);
        var second = cancellations.cancelForAdministration(orderId);
        assertEquals(first.refund().id(), second.refund().id());
        assertEquals(canceledAt, jdbc.queryForObject("SELECT canceled_at FROM orders WHERE id = ?", java.sql.Timestamp.class, orderId));
        assertEquals(5, stock.find(productId).availableQuantity());
        assertEquals(1, refundCount());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void administratorCanCancelOthersOnlyThroughAdministrativeRoute() throws Exception {
        UUID productId = product("10.00", 3);
        UUID orderId = buy(productId, 1);
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(adminPath(orderId)).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.customerId").value(customerId.toString()));
        assertEquals(3, stock.find(productId).availableQuantity());
    }

    @Test
    void foreignOrderIs404EvenWhenCallerSuppliesOwnerAndAmountInBody() throws Exception {
        UUID productId = product("10.00", 3);
        UUID orderId = buy(productId, 1);
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, otherToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"customerId\":\"" + customerId + "\",\"amount\":0.01}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Pedido não encontrado."));
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(2, stock.find(productId).availableQuantity());
        verify(processor, never()).refund(any());
    }

    @Test
    void authenticationRoleMissingOrderAndInvalidIdAreHandled() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(post(path(id))).andExpect(status().isUnauthorized());
        mockMvc.perform(post(adminPath(id))).andExpect(status().isUnauthorized());
        mockMvc.perform(post(adminPath(id)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isForbidden());
        mockMvc.perform(post(path(id)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isNotFound());
        mockMvc.perform(post(adminPath(id)).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/orders/invalid/cancel").header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isBadRequest());
        verifyNoInteractions(processor);
    }

    @Test
    void declinedRefundIsCommittedWithoutCancelingOrReturningStock() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        when(processor.refund(any())).thenReturn(decision(false, "refused"));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.order.canceledAt").isEmpty()).andExpect(jsonPath("$.refund.status").value("DECLINED"));
        assertEquals(3, stock.find(productId).availableQuantity());
        assertEquals(1, refundCount());
        assertEquals("DECLINED", jdbc.queryForObject("SELECT status FROM refunds", String.class));
    }

    @Test
    void newRequestAfterRefusalCanSucceedAndFurtherRequestsDoNotRefundAgain() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        when(processor.refund(any())).thenReturn(decision(false, "first-refused"), decision(true, "second-approved"));
        var first = cancellations.cancelMine(orderId, customerId);
        var second = cancellations.cancelForAdministration(orderId);
        var repeated = cancellations.cancelMine(orderId, customerId);
        assertEquals(ProcessingStatus.DECLINED, first.refund().status());
        assertEquals(ProcessingStatus.APPROVED, second.refund().status());
        assertNotEquals(first.refund().id(), second.refund().id());
        assertEquals(second.refund().id(), repeated.refund().id());
        assertEquals(2, refundCount());
        assertEquals(5, stock.find(productId).availableQuantity());
        verify(processor, times(2)).refund(any());
    }

    @Test
    void alreadyCanceledPurchaseWithDeclinedPaymentNeedsNoRefund() throws Exception {
        UUID productId = product("10.00", 5);
        when(processor.charge(any())).thenReturn(decision(false, "declined-charge"));
        UUID orderId = buy(productId, 2);
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("CANCELED"))
                .andExpect(jsonPath("$.refund").isEmpty());
        assertEquals(5, stock.find(productId).availableQuantity());
        assertEquals(0, refundCount());
        verify(processor, never()).refund(any());
    }

    @Test
    void pendingOrderAndConfirmedOrderWithoutPaymentAreIneligible() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = transaction().execute(status -> lifecycle.createPending(customerId,
                List.of(new OrderLine(productId, "Produto", new BigDecimal("10.00"), 1))));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isConflict());
        transaction().executeWithoutResult(status -> lifecycle.confirm(orderId));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isConflict());
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(0, refundCount());
        verifyNoInteractions(processor);
    }

    @Test
    void confirmedOrderWithDeclinedPaymentCannotRefund() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = transaction().execute(status -> lifecycle.createPending(customerId,
                List.of(new OrderLine(productId, "Produto", new BigDecimal("10.00"), 1))));
        when(processor.charge(any())).thenReturn(decision(false, "declined-fixture"));
        transaction().executeWithoutResult(status -> {
            payments.charge(new PaymentRequest(orderId, new BigDecimal("10.00")));
            lifecycle.confirm(orderId);
        });
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isConflict());
        assertEquals(0, refundCount());
        verify(processor, never()).refund(any());
    }

    @Test
    void deactivatedProductCanReceiveUnitsBack() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        products.deactivate(productId);
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isOk());
        assertEquals(5, stock.find(productId).availableQuantity());
        assertFalse(products.findForAdministration(productId).active());
    }

    @Test
    void unexpectedRefundFailureLeavesOrderAndStockUnchangedAndAllowsRetry() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        when(processor.refund(any())).thenThrow(new IllegalStateException("Falha inesperada no estorno"));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.detail").value("Não foi possível concluir a operação."));
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(3, stock.find(productId).availableQuantity());
        assertEquals(0, refundCount());
        doReturn(decision(true, "retry")).when(processor).refund(any());
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isOk());
        assertEquals(5, stock.find(productId).availableQuantity());
    }

    @Test
    void stockOverflowAfterApprovedSimulationRollsBackRefundAndOrderChange() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        stock.adjust(productId, new StockAdjustmentRequest(Integer.MAX_VALUE, stock.find(productId).version()));
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isConflict());
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(Integer.MAX_VALUE, stock.find(productId).availableQuantity());
        assertEquals(0, refundCount());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void failureAfterRestoringUnitsAndFlushingSqlRollsBackAllCancellationEffects() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            entityManager.flush();
            throw new IllegalStateException("Falha depois de devolver unidades");
        }).when(inventoryTarget).release(anyList());
        mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isInternalServerError());
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(3, stock.find(productId).availableQuantity());
        assertEquals(0, refundCount());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void existingApprovedRefundDoesNotRunProcessorAgainWhenFinishingCancellation() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        var previous = transaction().execute(status -> payments.refundForOrder(orderId));
        var completed = cancellations.cancelMine(orderId, customerId);
        assertEquals(previous.id(), completed.refund().id());
        assertEquals(5, stock.find(productId).availableQuantity());
        assertEquals(1, refundCount());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void purchaseReplayRemainsOriginalReceiptWhileGetShowsCancellation() throws Exception {
        UUID productId = product("10.00", 5);
        UUID key = UUID.randomUUID();
        var request = request(productId, 2);
        var original = purchases.purchase(customerId, key, request);
        cancellations.cancelMine(original.orderId(), customerId);
        var replay = purchases.purchase(customerId, key, request);
        assertEquals(original.responseBody(), replay.responseBody());
        assertEquals("CONFIRMED", mapper.readTree(replay.responseBody()).get("order").get("status").asText());
        mockMvc.perform(get("/api/v1/orders/{id}", original.orderId()).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELED"));
        assertEquals(5, stock.find(productId).availableQuantity());
    }

    @Test
    void simultaneousOwnerAndAdministratorCancelWithOneRefundAndOneReturn() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.refund(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true, "single-refund"); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cancellations.cancelMine(orderId, customerId));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return cancellations.cancelForAdministration(orderId);
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                var ownerResult = first.get(10, TimeUnit.SECONDS);
                var adminResult = second.get(10, TimeUnit.SECONDS);
                assertEquals(ownerResult.refund().id(), adminResult.refund().id());
                assertEquals(ownerResult.order().status(), adminResult.order().status());
            } finally { release.countDown(); }
        }
        assertEquals(1, refundCount());
        assertEquals(5, stock.find(productId).availableQuantity());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void waitingRequestMayRetryAfterFirstRefundDeclines() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.refund(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(false, "declined-first"); })
                .thenReturn(decision(true, "approved-next"));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cancellations.cancelMine(orderId, customerId));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return cancellations.cancelForAdministration(orderId);
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                assertEquals(ProcessingStatus.DECLINED, first.get(10, TimeUnit.SECONDS).refund().status());
                assertEquals(ProcessingStatus.APPROVED, second.get(10, TimeUnit.SECONDS).refund().status());
            } finally { release.countDown(); }
        }
        assertEquals(2, refundCount());
        assertEquals(5, stock.find(productId).availableQuantity());
        assertEquals("CANCELED", orderStatus(orderId));
        verify(processor, times(2)).refund(any());
    }

    @Test
    void twoOrdersWithSharedProductsCanCancelConcurrently() throws Exception {
        UUID firstProduct = product("10.00", 5);
        UUID secondProduct = product("2.50", 5);
        UUID firstOrder = buy(firstProduct, 1, secondProduct, 1);
        UUID secondOrder = buy(secondProduct, 1, firstProduct, 1);
        var ready = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        when(processor.refund(any())).thenAnswer(invocation -> { ready.countDown(); await(release); return decision(true, "shared-products"); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cancellations.cancelMine(firstOrder, customerId));
            var second = executor.submit(() -> cancellations.cancelMine(secondOrder, customerId));
            try { assertTrue(ready.await(5, TimeUnit.SECONDS)); } finally { release.countDown(); }
            assertEquals(ProcessingStatus.APPROVED, first.get(10, TimeUnit.SECONDS).refund().status());
            assertEquals(ProcessingStatus.APPROVED, second.get(10, TimeUnit.SECONDS).refund().status());
        }
        assertEquals(5, stock.find(firstProduct).availableQuantity());
        assertEquals(5, stock.find(secondProduct).availableQuantity());
        assertEquals(2, refundCount());
    }

    @Test
    void cancellationWaitingForAnotherPurchasePreservesBothBalances() throws Exception {
        UUID productId = product("10.00", 5);
        UUID oldOrder = buy(productId, 2);
        var refundEntered = new CountDownLatch(1);
        var chargeEntered = new CountDownLatch(1);
        var releaseRefund = new CountDownLatch(1);
        var releaseCharge = new CountDownLatch(1);
        var cancelPid = new CompletableFuture<Integer>();
        when(processor.refund(any())).thenAnswer(invocation -> {
            cancelPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            refundEntered.countDown(); await(releaseRefund); return decision(true, "refund-old");
        });
        when(processor.charge(any())).thenAnswer(invocation -> { chargeEntered.countDown(); await(releaseCharge); return decision(true, "charge-new"); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var cancellation = executor.submit(() -> cancellations.cancelMine(oldOrder, customerId));
            try {
                assertTrue(refundEntered.await(5, TimeUnit.SECONDS));
                var purchase = executor.submit(() -> buy(productId, 3));
                assertTrue(chargeEntered.await(5, TimeUnit.SECONDS));
                releaseRefund.countDown();
                waitForBlock(cancelPid.get(5, TimeUnit.SECONDS));
                releaseCharge.countDown();
                UUID newOrder = purchase.get(10, TimeUnit.SECONDS);
                cancellation.get(10, TimeUnit.SECONDS);
                assertEquals("CONFIRMED", orderStatus(newOrder));
                assertEquals("CANCELED", orderStatus(oldOrder));
            } finally { releaseRefund.countDown(); releaseCharge.countDown(); }
        }
        assertEquals(2, stock.find(productId).availableQuantity());
        assertEquals(1, refundCount());
    }

    @Test
    void boundedOrderLockWaitReturns409WithoutRefundAttempt() throws Exception {
        UUID productId = product("10.00", 5);
        UUID orderId = buy(productId, 2);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> transaction().executeWithoutResult(status -> {
                orders.findForUpdate(orderId).orElseThrow(); locked.countDown(); await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                mockMvc.perform(post(path(orderId)).header(HttpHeaders.AUTHORIZATION, customerToken))
                        .andExpect(status().isConflict()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
            } finally { release.countDown(); }
            holder.get(10, TimeUnit.SECONDS);
        }
        assertEquals("CONFIRMED", orderStatus(orderId));
        assertEquals(3, stock.find(productId).availableQuantity());
        verify(processor, never()).refund(any());
    }

    @Test
    void documentsBothCancellationRoutesWithoutFinancialBypass() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}/cancel'].post.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}/cancel'].post.requestBody").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/admin/orders/{id}/cancel'].post.responses['403']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/refunds']").doesNotExist());
    }

    private UUID product(String price, int quantity) {
        UUID id = products.create(new ProductRequest("Produto", null, new BigDecimal(price))).id();
        stock.add(id, new StockAdditionRequest(quantity));
        return id;
    }

    private UUID buy(Object... pairs) {
        return purchases.purchase(customerId, UUID.randomUUID(), request(pairs)).orderId();
    }

    private PurchaseRequest request(Object... pairs) {
        var items = new java.util.ArrayList<PurchaseItemRequest>();
        for (int i = 0; i < pairs.length; i += 2) { items.add(new PurchaseItemRequest((UUID) pairs[i], (Integer) pairs[i + 1])); }
        return new PurchaseRequest(items);
    }

    private String orderStatus(UUID id) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, id);
    }

    private int refundCount() { return jdbc.queryForObject("SELECT count(*) FROM refunds", Integer.class); }
    private TransactionTemplate transaction() { return new TransactionTemplate(transactionManager); }
    private static String path(UUID id) { return "/api/v1/orders/" + id + "/cancel"; }
    private static String adminPath(UUID id) { return "/api/v1/admin/orders/" + id + "/cancel"; }

    private String token(UUID id) {
        return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken();
    }

    private static ProcessingResult decision(boolean approved, String reference) {
        return new ProcessingResult(approved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED,
                reference, approved ? "TEST_APPROVAL" : "TEST_DECLINE");
    }

    private void waitForBlock(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?)) > 0", Boolean.class, pid))) { return; }
            Thread.sleep(10);
        }
        fail("A segunda transação não aguardou no PostgreSQL.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) { throw new IllegalStateException("Tempo esgotado aguardando cancelamento concorrente."); }
        } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
    }
}
