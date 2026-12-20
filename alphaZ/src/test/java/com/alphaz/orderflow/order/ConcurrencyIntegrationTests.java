package com.alphaz.orderflow.order;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.order.dto.PurchaseItemRequest;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseResult;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.order.service.CancellationService;
import com.alphaz.orderflow.order.service.PurchaseService;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.shared.exception.ApiExceptionHandler;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ConcurrencyIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_concurrency_it_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private UserService users;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private StockService stock;
    @Autowired private PurchaseService purchases;
    @Autowired private CancellationService cancellations;
    @Autowired private OrderRepository orders;
    @Autowired private ApiExceptionHandler errors;
    @Autowired private JsonMapper mapper;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;
    private UUID customerId;
    private String customerToken;

    @DynamicPropertySource
    static void configureSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeAll
    void prepareAccount() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        customerId = users.register(new RegisterUserRequest("Concorrência", "concurrency@example.com", "ConcorrenciaTeste123!")).id();
        customerToken = "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(
                customerId.toString(), null, List.of())).accessToken();
    }

    @BeforeEach
    void resetFixtures() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        for (String table : List.of("purchase_requests", "refunds", "payments", "order_items", "orders", "products")) {
            jdbc.update("DELETE FROM " + table);
        }
        reset(processor);
        when(processor.charge(any())).thenReturn(approved());
        when(processor.refund(any())).thenReturn(approved());
    }

    @AfterAll
    void removeSchema() { jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE"); }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productLockSurvivesServiceReturnAndFlushUntilCommitOrRollback(boolean rollback) throws Exception {
        UUID id = product(2);
        UUID independent = product(2);
        var flushed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transaction().executeWithoutResult(status -> {
                buy(id);
                entityManager.flush();
                assertEquals("5s", jdbc.queryForObject("SHOW lock_timeout", String.class));
                flushed.countDown();
                await(release);
                if (rollback) { status.setRollbackOnly(); }
            }));
            try {
                assertTrue(flushed.await(5, TimeUnit.SECONDS));
                assertEquals(2, stock.find(id).availableQuantity());
                assertEquals(0, count("orders"));
                var addition = competing(executor, pid, () -> stock.add(id, new StockAdditionRequest(1)));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                assertFalse(addition.isDone());
                assertEquals(3, stock.add(independent, new StockAdditionRequest(1)).availableQuantity());
                release.countDown();
                first.get(10, TimeUnit.SECONDS);
                assertEquals(rollback ? 3 : 2, addition.get(10, TimeUnit.SECONDS).availableQuantity());
            } finally { release.countDown(); }
        }
        assertEquals(rollback ? 0 : 1, count("orders"));
        assertEquals(rollback ? 0 : 1, count("payments"));
        assertEquals(rollback ? 0 : 1, count("purchase_requests"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void reversedMultiProductPurchasesWaitForSameFirstProductAndHaveOneWinner() throws Exception {
        var ids = orderedProducts(1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return approved(); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> buy(ids.get(1), ids.get(0)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = competing(executor, pid, () -> buy(ids.get(0), ids.get(1)));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                first.get(10, TimeUnit.SECONDS);
                var failure = assertThrows(ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
                assertInstanceOf(ConflictException.class, failure.getCause());
            } finally { release.countDown(); }
        }
        for (UUID id : ids) { assertEquals(0, stock.find(id).availableQuantity()); }
        assertEquals(1, count("orders"));
        assertEquals(2, count("order_items"));
        assertEquals(1, count("payments"));
        assertEquals(1, count("purchase_requests"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void timeoutOnSecondProductRollsBackPurchaseAndReleasesEarlierLocks() throws Exception {
        var ids = orderedProducts(2);
        UUID key = UUID.randomUUID();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> transaction().executeWithoutResult(status -> {
                stock.add(ids.get(1), new StockAdditionRequest(1));
                locked.countDown(); await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                purchaseHttp(key, request(ids.get(1), ids.get(0)))
                        .andExpect(status().isConflict())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
                assertEquals(0, count("orders"));
                assertEquals(0, count("payments"));
                assertEquals(0, count("purchase_requests"));
                assertEquals(3, stock.add(ids.get(0), new StockAdditionRequest(1)).availableQuantity());
                verifyNoInteractions(processor);
            } finally { release.countDown(); }
            holder.get(10, TimeUnit.SECONDS);
        }
        purchaseHttp(key, request(ids.get(0), ids.get(1))).andExpect(status().isCreated());
        for (UUID id : ids) { assertEquals(2, stock.find(id).availableQuantity()); }
        assertEquals(1, count("orders"));
        verify(processor, times(1)).charge(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void waitingMultiProductPurchaseSeesOnlyCommittedCancellationStock(boolean rollback) throws Exception {
        var ids = orderedProducts(1);
        UUID oldOrder = buy(ids.get(0), ids.get(1)).orderId();
        var restored = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var cancellation = executor.submit(() -> transaction().executeWithoutResult(status -> {
                cancellations.cancelMine(oldOrder, customerId);
                entityManager.flush();
                restored.countDown(); await(release);
                if (rollback) { status.setRollbackOnly(); }
            }));
            try {
                assertTrue(restored.await(5, TimeUnit.SECONDS));
                for (UUID id : ids) { assertEquals(0, stock.find(id).availableQuantity()); }
                assertEquals("CONFIRMED", orderStatus(oldOrder));
                assertEquals(0, count("refunds"));
                var purchase = competing(executor, pid, () -> buy(ids.get(1), ids.get(0)));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                cancellation.get(10, TimeUnit.SECONDS);
                if (rollback) {
                    var failure = assertThrows(ExecutionException.class, () -> purchase.get(10, TimeUnit.SECONDS));
                    assertInstanceOf(ConflictException.class, failure.getCause());
                } else {
                    assertEquals("CONFIRMED", orderStatus(purchase.get(10, TimeUnit.SECONDS).orderId()));
                }
            } finally { release.countDown(); }
        }
        for (UUID id : ids) { assertEquals(0, stock.find(id).availableQuantity()); }
        assertEquals(rollback ? "CONFIRMED" : "CANCELED", orderStatus(oldOrder));
        assertEquals(rollback ? 0 : 1, count("refunds"));
        assertEquals(rollback ? 1 : 2, count("orders"));
        assertEquals(rollback ? 1 : 2, count("payments"));
        verify(processor, times(rollback ? 1 : 2)).charge(any());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void eightDistinctPurchasesPreserveMultiProductBalancesAndFinancialCounts() throws Exception {
        UUID limited = product(3);
        UUID other = product(5);
        var ready = new CountDownLatch(8);
        var start = new CountDownLatch(1);
        var attempts = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                boolean reversed = i % 2 == 0;
                attempts.add(executor.submit(() -> {
                    ready.countDown(); await(start);
                    try {
                        if (reversed) { buy(other, limited); } else { buy(limited, other); }
                        return true;
                    } catch (ConflictException exception) { return false; }
                }));
            }
            try { assertTrue(ready.await(5, TimeUnit.SECONDS)); } finally { start.countDown(); }
            int approved = 0;
            for (var attempt : attempts) { if (attempt.get(15, TimeUnit.SECONDS)) { approved++; } }
            assertEquals(3, approved);
        }
        assertEquals(0, stock.find(limited).availableQuantity());
        assertEquals(2, stock.find(other).availableQuantity());
        assertEquals(3, count("orders"));
        assertEquals(3, count("payments"));
        assertEquals(3, count("purchase_requests"));
        assertEquals(6, count("order_items"));
        assertEquals(0, count("refunds"));
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM orders WHERE status = 'CONFIRMED'", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM payments WHERE status = 'APPROVED'", Integer.class));
        verify(processor, times(3)).charge(any());
    }

    @Test
    void cancellationProductTimeoutRollsBackRefundAndReleasesOrderPaymentAndEarlierProduct() throws Exception {
        var ids = orderedProducts(3);
        UUID orderId = buy(ids.get(0), ids.get(1)).orderId();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> transaction().executeWithoutResult(status -> {
                stock.add(ids.get(1), new StockAdditionRequest(1));
                locked.countDown(); await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel").header(HttpHeaders.AUTHORIZATION, customerToken))
                        .andExpect(status().isConflict())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
                assertEquals("CONFIRMED", orderStatus(orderId));
                assertEquals(0, count("refunds"));
                assertEquals(3, stock.add(ids.get(0), new StockAdditionRequest(1)).availableQuantity());
                transaction().executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL lock_timeout = '1s'");
                    orders.findForUpdate(orderId).orElseThrow();
                    jdbc.queryForList("SELECT id FROM payments WHERE order_id = ? FOR UPDATE NOWAIT", orderId);
                });
            } finally { release.countDown(); }
            holder.get(10, TimeUnit.SECONDS);
        }
        assertEquals(ProcessingStatus.APPROVED, cancellations.cancelMine(orderId, customerId).refund().status());
        for (UUID id : ids) { assertEquals(4, stock.find(id).availableQuantity()); }
        assertEquals(1, count("refunds"));
        verify(processor, times(2)).refund(any());
    }

    @Test
    void deliberatelyReversedSqlLocksCauseDetectedDeadlockAndRollbackOneWholeTransaction() throws Exception {
        var ids = orderedProducts(1);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> unsafeSqlBatch(ids.get(0), ids.get(1), ready, start));
            var second = executor.submit(() -> unsafeSqlBatch(ids.get(1), ids.get(0), ready, start));
            try { assertTrue(ready.await(5, TimeUnit.SECONDS)); } finally { start.countDown(); }
            int committed = 0;
            int aborted = 0;
            for (var result : List.of(first, second)) {
                try { result.get(10, TimeUnit.SECONDS); committed++; }
                catch (ExecutionException exception) {
                    var failure = assertInstanceOf(PessimisticLockingFailureException.class, exception.getCause());
                    assertEquals("40P01", sqlState(failure));
                    assertEquals(409, errors.handleLockContention(failure).getStatusCode().value());
                    aborted++;
                }
            }
            assertEquals(1, committed);
            assertEquals(1, aborted);
        }
        for (UUID id : ids) { assertEquals(2, stock.find(id).availableQuantity()); }
        verifyNoInteractions(processor);
    }

    @Test
    void conditionalUpdateAlternativeRechecksStockAfterWaitingButDoesNotCreateCommercialPurchase() throws Exception {
        UUID id = product(1);
        long oldVersion = stock.find(id).version();
        var changed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transaction().execute(status -> {
                int affected = conditionalDecrement(id);
                changed.countDown(); await(release);
                return affected;
            }));
            try {
                assertTrue(changed.await(5, TimeUnit.SECONDS));
                var second = competing(executor, pid, () -> conditionalDecrement(id));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                assertEquals(1, first.get(10, TimeUnit.SECONDS));
                assertEquals(0, second.get(10, TimeUnit.SECONDS));
            } finally { release.countDown(); }
        }
        assertEquals(0, stock.find(id).availableQuantity());
        assertEquals(oldVersion + 1, stock.find(id).version());
        assertEquals(0, count("orders"));
        assertEquals(0, count("payments"));
        verifyNoInteractions(processor);
    }

    private void unsafeSqlBatch(UUID first, UUID second, CountDownLatch ready, CountDownLatch start) {
        transaction().executeWithoutResult(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '4s'");
            incrementSql(first);
            ready.countDown(); await(start);
            incrementSql(second);
        });
    }

    private void incrementSql(UUID id) {
        jdbc.update("UPDATE products SET available_quantity = available_quantity + 1, version = version + 1, updated_at = now() WHERE id = ?", id);
    }

    private int conditionalDecrement(UUID id) {
        return jdbc.update("UPDATE products SET available_quantity = available_quantity - 1, version = version + 1, updated_at = now() WHERE id = ? AND active = true AND available_quantity >= 1", id);
    }

    private <T> Future<T> competing(ExecutorService executor, CompletableFuture<Integer> pid, Supplier<T> action) {
        return executor.submit(() -> transaction().execute(status -> {
            pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            return action.get();
        }));
    }

    private UUID product(int quantity) {
        UUID id = products.create(new ProductRequest("Produto concorrência", null, new BigDecimal("10.00"))).id();
        stock.add(id, new StockAdditionRequest(quantity));
        return id;
    }

    private List<UUID> orderedProducts(int quantity) {
        return List.of(product(quantity), product(quantity)).stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    private PurchaseRequest request(UUID... ids) {
        return new PurchaseRequest(java.util.Arrays.stream(ids).map(id -> new PurchaseItemRequest(id, 1)).toList());
    }

    private PurchaseResult buy(UUID... ids) { return purchases.purchase(customerId, UUID.randomUUID(), request(ids)); }

    private org.springframework.test.web.servlet.ResultActions purchaseHttp(UUID key, PurchaseRequest request) throws Exception {
        return mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)));
    }

    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }
    private String orderStatus(UUID id) { return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, id); }

    private TransactionTemplate transaction() {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return transaction;
    }

    private static ProcessingResult approved() { return new ProcessingResult(ProcessingStatus.APPROVED, "concurrency-test", "TEST_APPROVAL"); }

    private static String sqlState(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) { return sql.getSQLState(); }
        }
        return null;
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
            if (!latch.await(15, TimeUnit.SECONDS)) { throw new IllegalStateException("Tempo esgotado coordenando concorrência."); }
        } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
    }
}
