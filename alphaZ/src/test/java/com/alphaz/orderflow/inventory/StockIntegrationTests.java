package com.alphaz.orderflow.inventory;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.api.InventoryService;
import com.alphaz.orderflow.inventory.api.StockQuantity;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.dto.StockAdjustmentRequest;
import com.alphaz.orderflow.inventory.dto.StockResponse;
import com.alphaz.orderflow.inventory.repository.ProductRepository;
import com.alphaz.orderflow.inventory.service.ProductLockService;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.shared.exception.ConflictException;
import com.alphaz.orderflow.shared.exception.NotFoundException;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StockIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_stock_it_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private UserService users;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductLockService productLocks;
    @Autowired private StockService stock;
    @Autowired private InventoryService inventory;
    @Autowired private PlatformTransactionManager transactionManager;

    private String adminToken;
    private String customerToken;

    @DynamicPropertySource
    static void configureTestSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeAll
    void prepareAccounts() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin estoque", "admin@example.com", "EstoqueTeste123!"));
        UUID adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        UUID customerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "EstoqueTeste123!")).id();
        adminToken = tokenFor(adminId);
        customerToken = tokenFor(customerId);
    }

    @BeforeEach
    void clearProducts() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM products");
    }

    @AfterAll
    void removeTestSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void stockStartsAtZeroAndAdditionReturnsCommittedVersion() throws Exception {
        UUID id = createProduct(0);
        mockMvc.perform(get(path(id)).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableQuantity").value(0))
                .andExpect(jsonPath("$.version").value(0));
        mockMvc.perform(post(path(id) + "/additions").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":5}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableQuantity").value(5))
                .andExpect(jsonPath("$.version").value(1));
        assertEquals(1L, stock.find(id).version());
    }

    @Test
    void absoluteAdjustmentRequiresCurrentVersionAndMaySetZero() throws Exception {
        UUID id = createProduct(5);
        long version = stock.find(id).version();
        mockMvc.perform(put(path(id)).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(adjustment(0, version)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableQuantity").value(0))
                .andExpect(jsonPath("$.version").value(version + 1));
        mockMvc.perform(put(path(id)).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(adjustment(8, version)))
                .andExpect(status().isConflict());
        assertEquals(0, stock.find(id).availableQuantity());
    }

    @Test
    void unchangedAbsoluteAdjustmentDoesNotChangeVersion() {
        UUID id = createProduct(3);
        StockResponse before = stock.find(id);
        assertEquals(before, stock.adjust(id, new StockAdjustmentRequest(3, before.version())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"quantity\":null}", "{\"quantity\":0}", "{\"quantity\":-1}",
            "{\"quantity\":1.5}", "{\"quantity\":2147483648}", "{\"quantity\":1,\"other\":true}"})
    void invalidAdditionsDoNotChangeStock(String body) throws Exception {
        UUID id = createProduct(4);
        mockMvc.perform(post(path(id) + "/additions").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertEquals(4, stock.find(id).availableQuantity());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"quantity\":1}", "{\"quantity\":-1,\"expectedVersion\":1}",
            "{\"quantity\":1,\"expectedVersion\":-1}", "{\"quantity\":1.5,\"expectedVersion\":1}",
            "{\"quantity\":1,\"expectedVersion\":1.5}", "{\"quantity\":null,\"expectedVersion\":1}"})
    void invalidAdjustmentsDoNotChangeStock(String body) throws Exception {
        UUID id = createProduct(4);
        mockMvc.perform(put(path(id)).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertEquals(4, stock.find(id).availableQuantity());
    }

    @Test
    void balanceLimitAndDatabaseConstraintPreventInvalidStock() throws Exception {
        UUID id = createProduct(Integer.MAX_VALUE);
        mockMvc.perform(post(path(id) + "/additions").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE products SET available_quantity = -1 WHERE id = ?", id));
        assertEquals(Integer.MAX_VALUE, stock.find(id).availableQuantity());
    }

    @Test
    void everyStockEndpointRequiresAdministratorAndExistingProduct() throws Exception {
        UUID id = createProduct(1);
        for (String token : List.of("", customerToken)) {
            int expectedStatus = token.isEmpty() ? 401 : 403;
            mockMvc.perform(get(path(id)).header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().is(expectedStatus));
            mockMvc.perform(post(path(id) + "/additions").header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                    .andExpect(status().is(expectedStatus));
            mockMvc.perform(put(path(id)).header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON).content(adjustment(0, 0)))
                    .andExpect(status().is(expectedStatus));
        }
        UUID missing = UUID.randomUUID();
        mockMvc.perform(get(path(missing)).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isNotFound());
        mockMvc.perform(post(path(missing) + "/additions").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(path(missing)).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(adjustment(0, 0)))
                .andExpect(status().isNotFound());
    }

    @Test
    void reserveProducesPriceSnapshotAndReleaseWorksForInactiveProduct() {
        UUID id = createProduct(5);
        var reserved = transaction().execute(status -> inventory.reserve(List.of(item(id, 2))));
        assertEquals(new BigDecimal("10.00"), reserved.getFirst().unitPrice());
        assertEquals(2, reserved.getFirst().quantity());
        assertEquals(3, stock.find(id).availableQuantity());
        products.deactivate(id);
        transaction().executeWithoutResult(status -> inventory.release(List.of(item(id, 2))));
        assertEquals(5, stock.find(id).availableQuantity());
        stock.add(id, new StockAdditionRequest(1));
        assertEquals(6, stock.find(id).availableQuantity());
        assertThrows(ConflictException.class,
                () -> transaction().execute(status -> inventory.reserve(List.of(item(id, 1)))));
    }

    @Test
    void reserveAndReleaseRequireOuterTransaction() {
        UUID id = createProduct(1);
        assertThrows(IllegalTransactionStateException.class, () -> inventory.reserve(List.of(item(id, 1))));
        assertThrows(IllegalTransactionStateException.class, () -> inventory.release(List.of(item(id, 1))));
        assertEquals(1, stock.find(id).availableQuantity());
    }

    @Test
    void failedBatchAndOuterFailureRollbackAllUnits() {
        UUID first = createProduct(3);
        UUID second = createProduct(0);
        assertThrows(ConflictException.class, () -> transaction().execute(status ->
                inventory.reserve(List.of(item(first, 2), item(second, 1)))));
        assertEquals(3, stock.find(first).availableQuantity());
        assertThrows(IllegalStateException.class, () -> transaction().executeWithoutResult(status -> {
            inventory.reserve(List.of(item(first, 2)));
            throw new IllegalStateException("Falha posterior na compra");
        }));
        assertEquals(3, stock.find(first).availableQuantity());
    }

    @Test
    void releaseOverflowRollsBackEarlierItemsAndReserveReleaseShareTransaction() {
        UUID first = createProduct(1);
        UUID full = createProduct(Integer.MAX_VALUE);
        assertThrows(ConflictException.class, () -> transaction().executeWithoutResult(status ->
                inventory.release(List.of(item(first, 2), item(full, 1)))));
        assertEquals(1, stock.find(first).availableQuantity());
        transaction().executeWithoutResult(status -> {
            inventory.reserve(List.of(item(first, 1)));
            inventory.release(List.of(item(first, 1)));
        });
        assertEquals(1, stock.find(first).availableQuantity());
    }

    @Test
    void validatesInternalBatchContractWithoutPartialMovement() {
        UUID id = createProduct(3);
        assertThrows(IllegalArgumentException.class, () -> new StockQuantity(id, 0));
        assertThrows(IllegalArgumentException.class, () -> new StockQuantity(null, 1));
        assertThrows(IllegalArgumentException.class, () -> transaction().execute(status -> inventory.reserve(List.of())));
        assertThrows(IllegalArgumentException.class, () -> transaction().execute(status ->
                inventory.reserve(List.of(item(id, 1), item(id, 1)))));
        var tooMany = java.util.stream.IntStream.range(0, 101).mapToObj(i -> item(UUID.randomUUID(), 1)).toList();
        assertThrows(IllegalArgumentException.class, () -> transaction().execute(status -> inventory.reserve(tooMany)));
        assertThrows(NotFoundException.class, () -> transaction().execute(status ->
                inventory.reserve(List.of(item(id, 1), item(UUID.randomUUID(), 1)))));
        assertEquals(3, stock.find(id).availableQuantity());
    }

    @Test
    void lastUnitHasExactlyOneSuccessfulReservation() throws Exception {
        UUID id = createProduct(1);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> whileProductLocked(id,
                () -> inventory.reserve(List.of(item(id, 1))),
                () -> inventory.reserve(List.of(item(id, 1)))));
        assertInstanceOf(ConflictException.class, failure.getCause());
        assertEquals(0, stock.find(id).availableQuantity());
    }

    @Test
    void concurrentAdditionsAccumulateInsteadOfOverwriting() throws Exception {
        UUID id = createProduct(2);
        StockResponse after = whileProductLocked(id, () -> stock.add(id, new StockAdditionRequest(3)),
                () -> stock.add(id, new StockAdditionRequest(4)));
        assertEquals(9, after.availableQuantity());
        assertEquals(9, stock.find(id).availableQuantity());
    }

    @Test
    void absoluteAdjustmentWaitingForReservationCannotOverwriteMovement() {
        UUID id = createProduct(2);
        long oldVersion = stock.find(id).version();
        var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> whileProductLocked(id,
                () -> inventory.reserve(List.of(item(id, 1))),
                () -> stock.adjust(id, new StockAdjustmentRequest(10, oldVersion))));
        assertInstanceOf(ConflictException.class, failure.getCause());
        assertEquals(1, stock.find(id).availableQuantity());
    }

    @Test
    void reservationRevalidatesActivityAfterWaitingForDeactivation() throws Exception {
        UUID id = createProduct(2);
        var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> whileProductLocked(id,
                () -> products.deactivate(id), () -> inventory.reserve(List.of(item(id, 1)))));
        assertInstanceOf(ConflictException.class, failure.getCause());
        assertEquals(2, stock.find(id).availableQuantity());
    }

    @Test
    void managedOldProductIsRejectedInsteadOfUsingStaleStock() throws Exception {
        UUID id = createProduct(1);
        var read = new CountDownLatch(1);
        var changed = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var stale = executor.submit(() -> transaction().execute(status -> {
                assertEquals(1, productRepository.findById(id).orElseThrow().getAvailableQuantity());
                read.countDown();
                await(changed);
                return inventory.reserve(List.of(item(id, 2)));
            }));
            try {
                assertTrue(read.await(5, TimeUnit.SECONDS));
                stock.add(id, new StockAdditionRequest(1));
            } finally {
                changed.countDown();
            }
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> stale.get(10, TimeUnit.SECONDS));
            assertInstanceOf(OptimisticLockingFailureException.class, failure.getCause());
        }
        assertEquals(2, stock.find(id).availableQuantity());
    }

    @Test
    void reversedBatchesAcquireLocksInSameOrder() throws Exception {
        UUID first = createProduct(3);
        UUID second = createProduct(3);
        UUID lower = first.toString().compareTo(second.toString()) < 0 ? first : second;
        UUID higher = lower.equals(first) ? second : first;
        var result = whileProductLocked(lower,
                () -> inventory.reserve(List.of(item(higher, 1), item(lower, 1))),
                () -> transaction().execute(status -> inventory.reserve(List.of(item(lower, 1), item(higher, 1)))));
        assertEquals(2, result.size());
        assertEquals(1, stock.find(first).availableQuantity());
        assertEquals(1, stock.find(second).availableQuantity());
    }

    @Test
    void catalogEditWaitsForReservationAndPreservesItsBalance() throws Exception {
        UUID id = createProduct(2);
        var edited = whileProductLocked(id, () -> inventory.reserve(List.of(item(id, 1))),
                () -> products.update(id, new ProductRequest("Novo nome", null, new BigDecimal("12.50"))));
        assertEquals(new BigDecimal("12.50"), edited.price());
        assertEquals(1, stock.find(id).availableQuantity());
    }

    @Test
    void reservationUsesPriceCommittedByCatalogEditAndInvalidatesOldAdjustment() throws Exception {
        UUID id = createProduct(2);
        long oldVersion = stock.find(id).version();
        var reserved = whileProductLocked(id,
                () -> products.update(id, new ProductRequest("Novo nome", null, new BigDecimal("12.50"))),
                () -> inventory.reserve(List.of(item(id, 1))));
        assertEquals(new BigDecimal("12.50"), reserved.getFirst().unitPrice());
        assertEquals("Novo nome", reserved.getFirst().name());
        assertThrows(ConflictException.class, () -> stock.adjust(id, new StockAdjustmentRequest(8, oldVersion)));
        assertEquals(1, stock.find(id).availableQuantity());
    }

    @Test
    void lockWaitIsBoundedAndReportedAs409WithoutChangingStock() throws Exception {
        UUID id = createProduct(1);
        var release = new CountDownLatch(1);
        var locked = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> transaction().executeWithoutResult(status -> {
                productLocks.lockAll(List.of(id));
                locked.countDown();
                await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                long start = System.nanoTime();
                mockMvc.perform(post(path(id) + "/additions").header(HttpHeaders.AUTHORIZATION, adminToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                        .andExpect(status().isConflict())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
                assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() >= 4000);
            } finally {
                release.countDown();
            }
            holder.get(10, TimeUnit.SECONDS);
        }
        assertEquals(1, stock.find(id).availableQuantity());
    }

    @Test
    void documentsStockContractsAndConflictResponse() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/admin/products/{productId}/stock'].put.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/products/{productId}/stock/additions'].post").exists())
                .andExpect(jsonPath("$.components.schemas.StockAdjustmentRequest.required").value(org.hamcrest.Matchers.hasItem("expectedVersion")));
    }

    private <T> T whileProductLocked(UUID id, Runnable holderAction, Supplier<T> competitor) throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var competitorPid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var holder = executor.submit(() -> transaction().executeWithoutResult(status -> {
                productLocks.lockAll(List.of(id));
                holderAction.run();
                locked.countDown();
                await(release);
            }));
            try {
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                var competing = executor.submit(() -> transaction().execute(status -> {
                    competitorPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return competitor.get();
                }));
                waitForDatabaseBlock(competitorPid.get(5, TimeUnit.SECONDS));
                assertFalse(competing.isDone());
                release.countDown();
                holder.get(10, TimeUnit.SECONDS);
                return competing.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
    }

    private void waitForDatabaseBlock(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?)) > 0", Boolean.class, pid))) {
                return;
            }
            Thread.sleep(10);
        }
        fail("A segunda transação não aguardou o bloqueio de linha esperado.");
    }

    private UUID createProduct(int quantity) {
        UUID id = products.create(new ProductRequest("Produto estoque", null, new BigDecimal("10.00"))).id();
        if (quantity > 0) {
            stock.add(id, new StockAdditionRequest(quantity));
        }
        return id;
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    private StockQuantity item(UUID id, int quantity) {
        return new StockQuantity(id, quantity);
    }

    private String tokenFor(UUID id) {
        return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken();
    }

    private static String path(UUID id) {
        return "/api/v1/admin/products/" + id + "/stock";
    }

    private static String adjustment(int quantity, long version) {
        return "{\"quantity\":" + quantity + ",\"expectedVersion\":" + version + "}";
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tempo esgotado aguardando transação concorrente.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
