package com.alphaz.orderflow.order;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.order.dto.PurchaseItemRequest;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.dto.PurchaseResult;
import com.alphaz.orderflow.order.service.PurchaseService;
import com.alphaz.orderflow.order.repository.PurchaseRequestRepository;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.shared.exception.ConflictException;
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
class PurchaseIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_purchase_it_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserService users;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private StockService stock;
    @Autowired private PurchaseService purchases;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JsonMapper mapper;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;
    @MockitoSpyBean private PurchaseRequestRepository requestRecords;
    private UUID customerId;
    private UUID otherId;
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
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        customerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "CompraTeste123!")).id();
        otherId = users.register(new RegisterUserRequest("Outro", "outro@example.com", "CompraTeste123!")).id();
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin", "admin@example.com", "CompraTeste123!"));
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
        reset(processor, requestRecords);
        when(processor.charge(any())).thenReturn(decision(true));
    }

    @AfterAll
    void removeSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void approvedPurchaseUsesDatabasePricesAndCommitsEveryPart() throws Exception {
        UUID first = product("Mouse", "10.05", 5);
        UUID second = product("Cabo", "2.10", 8);
        UUID key = UUID.randomUUID();
        var response = purchase(customerToken, key, request(first, 2, second, 3));
        response.andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().exists(HttpHeaders.LOCATION)).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.order.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.order.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.order.total").value(26.40))
                .andExpect(jsonPath("$.payment.amount").value(26.40))
                .andExpect(jsonPath("$.payment.status").value("APPROVED"));
        UUID orderId = UUID.fromString(mapper.readTree(response.andReturn().getResponse().getContentAsString()).get("order").get("id").asText());
        assertEquals(3, stock.find(first).availableQuantity());
        assertEquals(5, stock.find(second).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(2, count("order_items"));
        assertEquals(1, count("payments"));
        assertEquals(1, count("purchase_requests"));
        mockMvc.perform(get("/api/v1/orders/{id}", orderId).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mockMvc.perform(get("/api/v1/orders/{id}", orderId).header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound());
        verify(processor, times(1)).charge(any());
    }

    @Test
    void declinedPurchaseCommitsRefusalAndCancellationButRestoresAllUnits() throws Exception {
        when(processor.charge(any())).thenReturn(decision(false));
        UUID id = product("Mouse", "10.00", 5);
        UUID key = UUID.randomUUID();
        var first = purchase(customerToken, key, request(id, 2)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.order.status").value("CANCELED"))
                .andExpect(jsonPath("$.order.confirmedAt").isEmpty())
                .andExpect(jsonPath("$.order.canceledAt").isNotEmpty())
                .andExpect(jsonPath("$.payment.status").value("DECLINED")).andReturn();
        String body = first.getResponse().getContentAsString();
        purchase(customerToken, key, request(id, 2)).andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true")).andExpect(content().string(body));
        assertEquals(5, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(1, count("payments"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void reorderedItemsReplayExactReceiptAfterCatalogAndStockChange() throws Exception {
        UUID first = product("Original", "10.00", 2);
        UUID second = product("Outro", "5.00", 1);
        UUID key = UUID.randomUUID();
        var original = purchase(customerToken, key, request(first, 2, second, 1)).andExpect(status().isCreated()).andReturn();
        products.update(first, new ProductRequest("Novo nome", null, new BigDecimal("99.90")));
        products.deactivate(first);
        var replay = purchase(customerToken, key, request(second, 1, first, 2)).andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true")).andReturn();
        assertEquals(original.getResponse().getContentAsString(), replay.getResponse().getContentAsString());
        assertEquals(original.getResponse().getHeader("Location"), replay.getResponse().getHeader("Location"));
        assertEquals(0, stock.find(first).availableQuantity());
        assertEquals(1, count("orders"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void sameKeyWithChangedQuantityOrProductConflicts() throws Exception {
        UUID first = product("Primeiro", "10.00", 5);
        UUID second = product("Segundo", "10.00", 5);
        UUID key = UUID.randomUUID();
        purchase(customerToken, key, request(first, 1)).andExpect(status().isCreated());
        purchase(customerToken, key, request(first, 2)).andExpect(status().isConflict());
        purchase(customerToken, key, request(second, 1)).andExpect(status().isConflict());
        assertEquals(4, stock.find(first).availableQuantity());
        assertEquals(5, stock.find(second).availableQuantity());
        verify(processor, times(1)).charge(any());
    }

    @Test
    void keysAreScopedByUserAndDifferentKeysCreateSeparatePurchases() throws Exception {
        UUID id = product("Produto", "10.00", 6);
        UUID key = UUID.randomUUID();
        purchase(customerToken, key, request(id, 1)).andExpect(status().isCreated());
        purchase(otherToken, key, request(id, 1)).andExpect(status().isCreated()).andExpect(jsonPath("$.order.customerId").value(otherId.toString()));
        purchase(customerToken, UUID.randomUUID(), request(id, 1)).andExpect(status().isCreated());
        purchase(adminToken, UUID.randomUUID(), request(id, 1)).andExpect(status().isCreated());
        assertEquals(4, count("orders"));
        assertEquals(4, count("payments"));
        assertEquals(2, stock.find(id).availableQuantity());
        verify(processor, times(4)).charge(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"items\":null}", "{\"items\":[]}", "{\"items\":[null]}",
            "{\"items\":[{}]}", "{\"items\":[{\"productId\":\"invalid\",\"quantity\":1}]}",
            "{\"items\":[{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":0}]}",
            "{\"items\":[{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":-1}]}",
            "{\"items\":[{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":1.5}]}",
            "{\"items\":[{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":2147483648}]}",
            "{\"items\":[],\"customerId\":\"00000000-0000-0000-0000-000000000001\"}",
            "{\"items\":[],\"amount\":0.01}", "{\"items\":[{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":1,\"price\":0.01}]}",
            "{\"items\":["})
    void invalidInputsCannotCreateClaimsOrCharge(String body) throws Exception {
        mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                        .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertNoPurchase();
        verifyNoInteractions(processor);
    }

    @Test
    void duplicatedProductsAndOversizedListAreRejectedBeforeAnyEffect() throws Exception {
        UUID id = product("Produto", "10.00", 2);
        purchase(customerToken, UUID.randomUUID(), request(id, 1, id, 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.items").value("Um produto não pode aparecer mais de uma vez na compra."));
        var tooMany = new PurchaseRequest(java.util.stream.IntStream.range(0, 101)
                .mapToObj(i -> new PurchaseItemRequest(UUID.randomUUID(), 1)).toList());
        purchase(customerToken, UUID.randomUUID(), tooMany).andExpect(status().isBadRequest());
        assertNoPurchase();
        assertEquals(2, stock.find(id).availableQuantity());
        verifyNoInteractions(processor);
    }

    @Test
    void headerAndAuthenticationAreRequired() throws Exception {
        String body = mapper.writeValueAsString(request(UUID.randomUUID(), 1));
        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        for (String key : List.of("", "invalid", "x".repeat(1000))) {
            mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertNoPurchase();
        verifyNoInteractions(processor);
    }

    @Test
    void insufficientInactiveAndMissingProductsLeaveNoPartialPurchase() throws Exception {
        UUID id = product("Produto", "10.00", 1);
        UUID key = UUID.randomUUID();
        purchase(customerToken, key, request(id, 2)).andExpect(status().isConflict());
        assertNoPurchase();
        products.deactivate(id);
        purchase(customerToken, key, request(id, 1)).andExpect(status().isConflict());
        purchase(customerToken, key, request(UUID.randomUUID(), 1)).andExpect(status().isNotFound());
        assertNoPurchase();
        assertEquals(1, stock.find(id).availableQuantity());
        verifyNoInteractions(processor);
    }

    @Test
    void failedRequestReleasesKeyAndCanBeRetriedAfterReplenishment() throws Exception {
        UUID id = product("Produto", "10.00", 0);
        UUID key = UUID.randomUUID();
        purchase(customerToken, key, request(id, 1)).andExpect(status().isConflict());
        assertNoPurchase();
        stock.add(id, new StockAdditionRequest(1));
        purchase(customerToken, key, request(id, 1)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "false"));
        assertEquals(0, stock.find(id).availableQuantity());
    }

    @Test
    void unexpectedProcessorFailureRollsBackStockOrderPaymentAndKey() throws Exception {
        UUID id = product("Produto", "10.00", 5);
        UUID key = UUID.randomUUID();
        when(processor.charge(any())).thenThrow(new IllegalStateException("Falha simulada inesperada"));
        purchase(customerToken, key, request(id, 2)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Não foi possível concluir a operação."));
        assertEquals(5, stock.find(id).availableQuantity());
        assertNoPurchase();
        doReturn(decision(true)).when(processor).charge(any());
        purchase(customerToken, key, request(id, 2)).andExpect(status().isCreated());
        assertEquals(3, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
    }

    @Test
    void failureAfterFinancialResultStillRollsBackEverything() throws Exception {
        UUID id = product("Produto", "10.00", 5);
        doThrow(new IllegalStateException("Falha ao armazenar recibo")).when(requestRecords)
                .complete(any(), any(), any(), anyString());
        purchase(customerToken, UUID.randomUUID(), request(id, 2)).andExpect(status().isInternalServerError());
        assertNoPurchase();
        assertEquals(5, stock.find(id).availableQuantity());
        verify(processor, times(1)).charge(any());
    }

    @Test
    void pendingCommittedRecordIsConflictAndDatabaseEnforcesScopeAndResultPair() throws Exception {
        UUID id = product("Produto", "10.00", 2);
        UUID key = UUID.randomUUID();
        String payload = "purchase:v1;" + id + "=1";
        jdbc.update("INSERT INTO purchase_requests (customer_id,idempotency_key,request_payload) VALUES (?,?,?)", customerId, key, payload);
        purchase(customerToken, key, request(id, 1)).andExpect(status().isConflict());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("INSERT INTO purchase_requests (customer_id,idempotency_key,request_payload) VALUES (?,?,?)", customerId, key, payload));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE purchase_requests SET response_body = '{}' WHERE customer_id = ?", customerId));
        assertEquals(0, count("orders"));
        assertEquals(2, stock.find(id).availableQuantity());
        verifyNoInteractions(processor);
    }

    @Test
    void maximumQuantityAndOneHundredDistinctProductsAreSupported() throws Exception {
        UUID max = product("Quantidade máxima", "9999999999.99", Integer.MAX_VALUE);
        purchase(customerToken, UUID.randomUUID(), request(max, Integer.MAX_VALUE)).andExpect(status().isCreated());
        assertEquals(0, stock.find(max).availableQuantity());
        var items = new ArrayList<PurchaseItemRequest>();
        for (int i = 0; i < 100; i++) {
            items.add(new PurchaseItemRequest(product("Produto " + i, "0.01", 1), 1));
        }
        purchase(customerToken, UUID.randomUUID(), new PurchaseRequest(items)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.order.items.length()").value(100)).andExpect(jsonPath("$.order.total").value(1.00));
        assertEquals(2, count("orders"));
    }

    @Test
    void concurrentSameKeyReturnsSameReceiptWithOneCharge() throws Exception {
        UUID id = product("Produto", "10.00", 3);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(id, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(customerId, key, request(id, 1));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                var original = first.get(10, TimeUnit.SECONDS);
                var replay = second.get(10, TimeUnit.SECONDS);
                assertFalse(original.replayed());
                assertTrue(replay.replayed());
                assertEquals(original.responseBody(), replay.responseBody());
            } finally { release.countDown(); }
        }
        assertEquals(2, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void concurrentChangedPayloadCannotReuseWinningKey() throws Exception {
        UUID id = product("Produto", "10.00", 3);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(id, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(customerId, key, request(id, 2));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                first.get(10, TimeUnit.SECONDS);
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
                assertInstanceOf(ConflictException.class, failure.getCause());
            } finally { release.countDown(); }
        }
        assertEquals(2, stock.find(id).availableQuantity());
        verify(processor, times(1)).charge(any());
    }

    @Test
    void lastUnitAcrossDifferentKeysAndUsersHasOneWinner() throws Exception {
        UUID id = product("Última unidade", "10.00", 1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> purchases.purchase(customerId, UUID.randomUUID(), request(id, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(otherId, UUID.randomUUID(), request(id, 1));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                first.get(10, TimeUnit.SECONDS);
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
                assertInstanceOf(ConflictException.class, failure.getCause());
            } finally { release.countDown(); }
        }
        assertEquals(0, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(1, count("purchase_requests"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void concurrentWaiterCanTakeKeyIfFirstTransactionRollsBack() throws Exception {
        UUID id = product("Produto", "10.00", 2);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        var calls = new AtomicInteger();
        when(processor.charge(any())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown(); await(release); throw new IllegalStateException("Falha da primeira tentativa");
            }
            return decision(true);
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(id, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(customerId, key, request(id, 1));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                assertThrows(java.util.concurrent.ExecutionException.class, () -> first.get(10, TimeUnit.SECONDS));
                assertFalse(second.get(10, TimeUnit.SECONDS).replayed());
            } finally { release.countDown(); }
        }
        assertEquals(1, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(1, count("payments"));
        assertEquals(1, count("purchase_requests"));
        assertEquals(2, calls.get());
    }

    @Test
    void inProgressKeyReturns409AfterBoundedWaitAndCanBeReplayedLater() throws Exception {
        UUID id = product("Produto", "10.00", 2);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(id, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                purchase(customerToken, key, request(id, 1)).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.detail").value("Esta chave pode estar em processamento. Aguarde e reenvie a mesma chave e os mesmos itens."));
            } finally { release.countDown(); }
            first.get(10, TimeUnit.SECONDS);
        }
        purchase(customerToken, key, request(id, 1)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void purchaseUsesPriceAndNameCommittedWhileItWaitedForAdministrator() throws Exception {
        UUID id = product("Produto", "10.00", 2);
        var changed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var administrator = executor.submit(() -> transaction().executeWithoutResult(status -> {
                products.update(id, new ProductRequest("Nome novo", null, new BigDecimal("25.00")));
                changed.countDown(); await(release);
            }));
            try {
                assertTrue(changed.await(5, TimeUnit.SECONDS));
                var buyer = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(customerId, UUID.randomUUID(), request(id, 1));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                administrator.get(10, TimeUnit.SECONDS);
                var result = mapper.readTree(buyer.get(10, TimeUnit.SECONDS).responseBody());
                assertEquals(0, new BigDecimal("25.00").compareTo(result.get("payment").get("amount").decimalValue()));
                assertEquals("Nome novo", result.get("order").get("items").get(0).get("productName").asText());
            } finally { release.countDown(); }
        }
        verify(processor).charge(argThat(command -> command.amount().compareTo(new BigDecimal("25.00")) == 0));
    }

    @Test
    void openApiDescribesHeaderAndPurchaseReceipt() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['201'].content['application/json'].schema['$ref']").value("#/components/schemas/PurchaseResponse"))
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post.parameters[?(@.name=='Idempotency-Key')].required").value(org.hamcrest.Matchers.hasItem(true)));
    }

    @Test
    void concurrentEquivalentJsonUsesCanonicalItemsAndReturnsOriginalReceipt() throws Exception {
        UUID firstProduct = product("Primeiro", "10.00", 3);
        UUID secondProduct = product("Segundo", "2.00", 3);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        String reorderedJson = """
                { "items": [
                    { "quantity": 1, "productId": "%s" },
                    { "quantity": 2, "productId": "%s" }
                ] }
                """.formatted(secondProduct.toString().toUpperCase(Locale.ROOT), firstProduct.toString().toUpperCase(Locale.ROOT));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var original = executor.submit(() -> purchases.purchase(customerId, key, request(firstProduct, 2, secondProduct, 1)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var repeated = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    try {
                        return mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                                        .header("Idempotency-Key", key.toString().toUpperCase(Locale.ROOT))
                                        .contentType(MediaType.APPLICATION_JSON).content(reorderedJson))
                                .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true")).andReturn();
                    } catch (Exception exception) { throw new IllegalStateException(exception); }
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                var receipt = original.get(10, TimeUnit.SECONDS);
                var replay = repeated.get(10, TimeUnit.SECONDS).getResponse();
                assertEquals(receipt.responseBody(), replay.getContentAsString());
                assertEquals("/api/v1/orders/" + receipt.orderId(), replay.getHeader("Location"));
            } finally { release.countDown(); }
        }
        assertEquals(1, count("purchase_requests"));
        assertEquals(1, count("orders"));
        assertEquals(1, stock.find(firstProduct).availableQuantity());
        assertEquals(2, stock.find(secondProduct).availableQuantity());
        verify(processor, times(1)).charge(any());
    }

    @Test
    void sameKeyForDifferentOwnersCanProcessAtTheSameTime() throws Exception {
        UUID firstProduct = product("Primeiro", "10.00", 2);
        UUID secondProduct = product("Segundo", "10.00", 2);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(firstProduct, 1)));
            var second = executor.submit(() -> purchases.purchase(otherId, key, request(secondProduct, 1)));
            try { assertTrue(entered.await(5, TimeUnit.SECONDS)); } finally { release.countDown(); }
            assertNotEquals(first.get(10, TimeUnit.SECONDS).orderId(), second.get(10, TimeUnit.SECONDS).orderId());
        }
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM purchase_requests WHERE idempotency_key = ?", Integer.class, key));
        assertEquals(2, count("payments"));
        assertEquals(1, stock.find(firstProduct).availableQuantity());
        assertEquals(1, stock.find(secondProduct).availableQuantity());
        verify(processor, times(2)).charge(any());
    }

    @Test
    void simultaneousEquivalentAndDifferentPayloadsShareOneWinnerWithoutOverwritingReceipt() throws Exception {
        UUID id = product("Produto", "10.00", 10);
        UUID key = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(processor.charge(any())).thenAnswer(invocation -> { entered.countDown(); await(release); return decision(true); });
        var waiters = new ArrayList<Future<PurchaseResult>>();
        try (var executor = Executors.newFixedThreadPool(5)) {
            var first = executor.submit(() -> purchases.purchase(customerId, key, request(id, 2)));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                for (int quantity : List.of(2, 3, 2, 4)) {
                    var pid = new CompletableFuture<Integer>();
                    waiters.add(executor.submit(() -> transaction().execute(status -> {
                        pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        return purchases.purchase(customerId, key, request(id, quantity));
                    })));
                    waitForBlock(pid.get(5, TimeUnit.SECONDS));
                }
                release.countDown();
                var original = first.get(10, TimeUnit.SECONDS);
                int replays = 0;
                int conflicts = 0;
                for (var waiter : waiters) {
                    try {
                        var result = waiter.get(10, TimeUnit.SECONDS);
                        assertTrue(result.replayed());
                        assertEquals(original.responseBody(), result.responseBody());
                        replays++;
                    } catch (java.util.concurrent.ExecutionException exception) {
                        assertInstanceOf(ConflictException.class, exception.getCause()); conflicts++;
                    }
                }
                assertEquals(2, replays);
                assertEquals(2, conflicts);
                assertEquals(original.responseBody(), requestRecords.find(customerId, key).orElseThrow().responseBody());
            } finally { release.countDown(); }
        }
        assertEquals(8, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(1, count("payments"));
        assertEquals(1, count("purchase_requests"));
        verify(processor, times(1)).charge(any());
    }

    @Test
    void rollbackAfterCompletingReceiptLetsWaitingDifferentPayloadBecomeNewPurchase() throws Exception {
        UUID id = product("Produto", "10.00", 4);
        UUID key = UUID.randomUUID();
        var completed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pid = new CompletableFuture<Integer>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var aborted = executor.submit(() -> transaction().execute(status -> {
                var result = purchases.purchase(customerId, key, request(id, 1));
                assertEquals(result.responseBody(), requestRecords.find(customerId, key).orElseThrow().responseBody());
                completed.countDown(); await(release);
                status.setRollbackOnly();
                return result;
            }));
            try {
                assertTrue(completed.await(5, TimeUnit.SECONDS));
                assertTrue(requestRecords.find(customerId, key).isEmpty());
                var waiting = executor.submit(() -> transaction().execute(status -> {
                    pid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return purchases.purchase(customerId, key, request(id, 2));
                }));
                waitForBlock(pid.get(5, TimeUnit.SECONDS));
                release.countDown();
                var oldResult = aborted.get(10, TimeUnit.SECONDS);
                var newResult = waiting.get(10, TimeUnit.SECONDS);
                assertFalse(newResult.replayed());
                assertNotEquals(oldResult.orderId(), newResult.orderId());
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM orders WHERE id = ?", Integer.class, oldResult.orderId()));
            } finally { release.countDown(); }
        }
        assertEquals(2, stock.find(id).availableQuantity());
        assertEquals(1, count("orders"));
        assertEquals(1, count("payments"));
        assertEquals(1, count("purchase_requests"));
        verify(processor, times(2)).charge(any());
    }

    @Test
    void deferredDatabaseFailureAtCommitRemovesCompletedReceiptAndAllowsRetry() throws Exception {
        UUID id = product("Produto", "10.00", 3);
        UUID key = UUID.randomUUID();
        jdbc.execute("""
                CREATE FUNCTION reject_purchase_commit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Falha de commit controlada' USING ERRCODE = '23514'; END; $$
                """);
        try {
            jdbc.execute("""
                    CREATE CONSTRAINT TRIGGER reject_purchase_commit AFTER INSERT ON purchase_requests
                    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION reject_purchase_commit()
                    """);
            purchase(customerToken, key, request(id, 1)).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.detail").value("Não foi possível concluir a operação."))
                    .andExpect(jsonPath("$.trace").doesNotExist()).andExpect(jsonPath("$.exception").doesNotExist());
            verify(requestRecords).complete(eq(customerId), eq(key), any(), anyString());
            assertNoPurchase();
            assertEquals(3, stock.find(id).availableQuantity());
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS reject_purchase_commit ON purchase_requests");
            jdbc.execute("DROP FUNCTION reject_purchase_commit()");
        }
        purchase(customerToken, key, request(id, 1)).andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"));
        assertEquals(2, stock.find(id).availableQuantity());
        assertEquals(1, count("purchase_requests"));
        verify(processor, times(2)).charge(any());
    }

    @Test
    void deletingRetainedKeyOutsideApplicationRemovesProtectionAgainstAnotherPurchase() throws Exception {
        UUID id = product("Produto", "10.00", 4);
        UUID key = UUID.randomUUID();
        var first = purchases.purchase(customerId, key, request(id, 1));
        assertEquals(1, jdbc.update("DELETE FROM purchase_requests WHERE customer_id = ? AND idempotency_key = ?", customerId, key));
        var second = purchases.purchase(customerId, key, request(id, 1));
        assertFalse(second.replayed());
        assertNotEquals(first.orderId(), second.orderId());
        assertEquals(2, count("orders"));
        assertEquals(2, count("payments"));
        assertEquals(1, count("purchase_requests"));
        assertEquals(2, stock.find(id).availableQuantity());
        verify(processor, times(2)).charge(any());
    }

    private org.springframework.test.web.servlet.ResultActions purchase(String token, UUID key, PurchaseRequest request) throws Exception {
        return mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)));
    }

    private PurchaseRequest request(Object... pairs) {
        var items = new ArrayList<PurchaseItemRequest>();
        for (int i = 0; i < pairs.length; i += 2) {
            items.add(new PurchaseItemRequest((UUID) pairs[i], (Integer) pairs[i + 1]));
        }
        return new PurchaseRequest(items);
    }

    private UUID product(String name, String price, int quantity) {
        UUID id = products.create(new ProductRequest(name, null, new BigDecimal(price))).id();
        if (quantity > 0) { stock.add(id, new StockAdditionRequest(quantity)); }
        return id;
    }

    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }

    private void assertNoPurchase() {
        for (String table : List.of("purchase_requests", "orders", "order_items", "payments", "refunds")) { assertEquals(0, count(table), table); }
    }

    private String token(UUID id) {
        return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken();
    }

    private TransactionTemplate transaction() { return new TransactionTemplate(transactionManager); }

    private static ProcessingResult decision(boolean approved) {
        return new ProcessingResult(approved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED,
                "purchase-test-reference", approved ? "TEST_APPROVAL" : "TEST_DECLINE");
    }

    private void waitForBlock(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT cardinality(pg_blocking_pids(?)) > 0", Boolean.class, pid))) { return; }
            Thread.sleep(10);
        }
        fail("A transação não aguardou o bloqueio esperado no banco.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) { throw new IllegalStateException("Tempo esgotado aguardando compra concorrente."); }
        } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
    }
}
