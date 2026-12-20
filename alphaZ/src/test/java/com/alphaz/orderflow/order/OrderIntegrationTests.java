package com.alphaz.orderflow.order;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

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
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.dto.OrderPageRequest;
import com.alphaz.orderflow.order.entity.OrderStatus;
import com.alphaz.orderflow.order.entity.PurchaseOrder;
import com.alphaz.orderflow.order.repository.OrderRepository;
import com.alphaz.orderflow.order.service.OrderLifecycleService;
import com.alphaz.orderflow.order.service.OrderService;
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
class OrderIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_order_it_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private UserService users;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private OrderRepository repository;
    @Autowired private OrderService orders;
    @Autowired private OrderLifecycleService lifecycle;
    @Autowired private PlatformTransactionManager transactionManager;

    private UUID customerId;
    private UUID otherId;
    private String adminToken;
    private String customerToken;
    private String otherToken;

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
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin pedidos", "admin@example.com", "PedidosTeste123!"));
        adminToken = tokenFor(jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com"));
        customerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "PedidosTeste123!")).id();
        otherId = users.register(new RegisterUserRequest("Outro cliente", "outro@example.com", "PedidosTeste123!")).id();
        customerToken = tokenFor(customerId);
        otherToken = tokenFor(otherId);
    }

    @BeforeEach
    void clearOrders() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM order_items");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM products");
    }

    @AfterAll
    void removeSchema() {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void persistsItemsWithExactCalculatedTotalAndReturnsSafeDetail() throws Exception {
        UUID first = product("Mouse", "99.90");
        UUID second = product("Cabo", "10.05");
        UUID id = create(customerId, List.of(line(first, "Mouse", "99.90", 2), line(second, "Cabo", "10.05", 3)));
        assertEquals(new BigDecimal("229.95"), jdbc.queryForObject("SELECT total FROM orders WHERE id = ?", BigDecimal.class, id));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM order_items WHERE order_id = ?", Integer.class, id));
        mockMvc.perform(get("/api/v1/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.total").value(229.95))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(first.toString()))
                .andExpect(jsonPath("$.items[0].subtotal").value(199.80))
                .andExpect(jsonPath("$.items[1].position").value(1))
                .andExpect(jsonPath("$.version").doesNotExist())
                .andExpect(jsonPath("$.items[0].order").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void historicalSnapshotSurvivesPriceNameChangeAndDeactivation() throws Exception {
        UUID productId = product("Nome original", "10.00");
        UUID id = create(customerId, List.of(line(productId, "Nome original", "10.00", 2)));
        products.update(productId, new ProductRequest("Novo nome", null, new BigDecimal("25.00")));
        products.deactivate(productId);
        mockMvc.perform(get("/api/v1/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(20.00))
                .andExpect(jsonPath("$.items[0].productName").value("Nome original"))
                .andExpect(jsonPath("$.items[0].unitPrice").value(10.00));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("DELETE FROM products WHERE id = ?", productId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("DELETE FROM users WHERE id = ?", customerId));
    }

    @Test
    void foreignOrderAndMissingOrderReturnSame404() throws Exception {
        UUID id = create(customerId, List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1)));
        String foreign = mockMvc.perform(get("/api/v1/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Pedido não encontrado."))
                .andReturn().getResponse().getContentAsString();
        assertFalse(foreign.contains(customerId.toString()));
        mockMvc.perform(get("/api/v1/orders/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Pedido não encontrado."));
        mockMvc.perform(get("/api/v1/admin/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerId").value(customerId.toString()));
        mockMvc.perform(get("/api/v1/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void ownListingIgnoresSuppliedCustomerAndAdminListsAll() throws Exception {
        UUID productId = product("Mouse", "10.00");
        UUID own = create(customerId, List.of(line(productId, "Mouse", "10.00", 1)));
        create(otherId, List.of(line(productId, "Mouse", "10.00", 1)));
        mockMvc.perform(get("/api/v1/orders").param("customerId", otherId.toString())
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(own.toString()))
                .andExpect(jsonPath("$.items[0].items").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void paginationIsStableForTiedDatesAndUsesSummaryOnly() {
        UUID productId = product("Mouse", "10.00");
        var ids = IntStream.range(0, 3).mapToObj(i -> create(customerId, List.of(line(productId, "Mouse", "10.00", 1)))).toList();
        jdbc.update("UPDATE orders SET created_at = '2026-01-01T00:00:00Z'");
        var expected = ids.stream().sorted(java.util.Comparator.comparing(UUID::toString).reversed()).toList();
        var page = orders.listMine(customerId, new OrderPageRequest(0, 2));
        assertEquals(expected.subList(0, 2), page.items().stream().map(item -> item.id()).toList());
        assertEquals(3, page.totalElements());
        assertEquals(2, page.totalPages());
        assertEquals(expected.get(2), orders.listMine(customerId, new OrderPageRequest(1, 2)).items().getFirst().id());
        assertTrue(orders.listMine(customerId, new OrderPageRequest(9, 2)).items().isEmpty());
    }

    @Test
    void emptyListAndDefaultsAreValid() throws Exception {
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "page=abc", "size=1.5"})
    void invalidPaginationIs400OnBothRoutes(String query) throws Exception {
        for (String path : List.of("/api/v1/orders", "/api/v1/admin/orders")) {
            mockMvc.perform(get(path + "?" + query).header(HttpHeaders.AUTHORIZATION, adminToken))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void authenticationRolesInvalidIdsAndMissingAdminOrderAreHandled() throws Exception {
        for (String path : List.of("/api/v1/orders", "/api/v1/orders/" + UUID.randomUUID(),
                "/api/v1/admin/orders", "/api/v1/admin/orders/" + UUID.randomUUID())) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/orders/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/orders/invalid").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/orders/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void purchaseRequiresValidInputAndOtherHttpMutationsRemainUnavailable() throws Exception {
        UUID id = create(customerId, List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1)));
        mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/admin/orders/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isMethodNotAllowed());
        assertEquals(OrderStatus.PENDING, orders.findMine(id, customerId).status());
    }

    @Test
    void internalMutationsRequireAnOuterTransaction() {
        var lines = List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1));
        assertThrows(IllegalTransactionStateException.class, () -> lifecycle.createPending(customerId, lines));
        assertThrows(IllegalTransactionStateException.class, () -> lifecycle.confirm(UUID.randomUUID()));
        assertThrows(IllegalTransactionStateException.class, () -> lifecycle.cancel(UUID.randomUUID()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class));
    }

    @Test
    void confirmationAndCancellationPreserveDatesAndRejectInvalidTransitions() {
        UUID id = create(customerId, List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1)));
        tx().executeWithoutResult(status -> lifecycle.confirm(id));
        var confirmed = orders.findMine(id, customerId);
        assertEquals(OrderStatus.CONFIRMED, confirmed.status());
        assertNotNull(confirmed.confirmedAt());
        assertNull(confirmed.canceledAt());
        assertThrows(ConflictException.class, () -> tx().executeWithoutResult(status -> lifecycle.confirm(id)));
        tx().executeWithoutResult(status -> lifecycle.cancel(id));
        var canceled = orders.findMine(id, customerId);
        assertEquals(OrderStatus.CANCELED, canceled.status());
        assertEquals(confirmed.confirmedAt(), canceled.confirmedAt());
        assertNotNull(canceled.canceledAt());
        assertThrows(ConflictException.class, () -> tx().executeWithoutResult(status -> lifecycle.confirm(id)));
        assertThrows(ConflictException.class, () -> tx().executeWithoutResult(status -> lifecycle.cancel(id)));
    }

    @Test
    void pendingOrderCanBeCanceledWithoutConfirmationAndMissingMutationIsRejected() {
        UUID id = create(customerId, List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1)));
        tx().executeWithoutResult(status -> lifecycle.cancel(id));
        var canceled = orders.findMine(id, customerId);
        assertEquals(OrderStatus.CANCELED, canceled.status());
        assertNull(canceled.confirmedAt());
        assertThrows(NotFoundException.class, () -> tx().executeWithoutResult(status -> lifecycle.confirm(UUID.randomUUID())));
    }

    @Test
    void failureAfterFlushRollsBackOrderAndItems() {
        var lines = List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1));
        assertThrows(IllegalStateException.class, () -> tx().executeWithoutResult(status -> {
            lifecycle.createPending(customerId, lines);
            repository.flush();
            throw new IllegalStateException("Falha após persistir pedido e itens");
        }));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM order_items", Integer.class));
    }

    @Test
    void staleTransitionCannotOverwriteCommittedCancellation() throws Exception {
        UUID id = create(customerId, List.of(line(product("Mouse", "10.00"), "Mouse", "10.00", 1)));
        var loaded = new CountDownLatch(1);
        var canceled = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var stale = executor.submit(() -> {
                try {
                    tx().executeWithoutResult(status -> {
                        var order = repository.findById(id).orElseThrow();
                        loaded.countDown();
                        await(canceled);
                        order.confirm();
                    });
                    return false;
                } catch (OptimisticLockingFailureException expected) {
                    return true;
                }
            });
            try {
                assertTrue(loaded.await(5, TimeUnit.SECONDS));
                tx().executeWithoutResult(status -> lifecycle.cancel(id));
            } finally {
                canceled.countDown();
            }
            assertTrue(stale.get(10, TimeUnit.SECONDS));
        }
        assertEquals(OrderStatus.CANCELED, orders.findMine(id, customerId).status());
    }

    @Test
    void validatesInternalLinesAndOrderShapeWithoutAllowingItemMutation() {
        UUID id = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> line(null, "Nome", "1.00", 1));
        assertThrows(IllegalArgumentException.class, () -> line(id, " ", "1.00", 1));
        assertThrows(IllegalArgumentException.class, () -> line(id, "a".repeat(161), "1.00", 1));
        assertThrows(IllegalArgumentException.class, () -> new OrderLine(id, "Nome", null, 1));
        assertThrows(IllegalArgumentException.class, () -> line(id, "Nome", "0.00", 1));
        assertThrows(IllegalArgumentException.class, () -> line(id, "Nome", "10000000000.00", 1));
        assertThrows(IllegalArgumentException.class, () -> line(id, "Nome", "1.00", 0));
        assertThrows(ArithmeticException.class, () -> line(id, "Nome", "1.001", 1));
        OrderLine valid = line(id, " Nome ", "1", 1);
        assertEquals("Nome", valid.productName());
        assertThrows(IllegalArgumentException.class, () -> new PurchaseOrder(null, List.of(valid)));
        assertThrows(IllegalArgumentException.class, () -> new PurchaseOrder(customerId, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new PurchaseOrder(customerId, List.of(valid, valid)));
        List<OrderLine> nullLine = new ArrayList<>();
        nullLine.add(null);
        assertThrows(IllegalArgumentException.class, () -> new PurchaseOrder(customerId, nullLine));
        assertThrows(IllegalArgumentException.class, () -> new PurchaseOrder(customerId,
                IntStream.range(0, 101).mapToObj(i -> line(UUID.randomUUID(), "Nome", "1.00", 1)).toList()));
        var order = new PurchaseOrder(customerId, List.of(valid));
        assertThrows(UnsupportedOperationException.class, () -> order.getItems().clear());
    }

    @Test
    void supportsMaximumProductQuantityAndOneHundredLinesWithoutTotalOverflow() {
        var lines = IntStream.range(0, 100).mapToObj(i -> {
            UUID id = product("Produto " + i, "9999999999.99");
            return line(id, "Produto " + i, "9999999999.99", Integer.MAX_VALUE);
        }).toList();
        UUID id = create(customerId, lines);
        var expected = new BigDecimal("9999999999.99").multiply(BigDecimal.valueOf(Integer.MAX_VALUE)).multiply(BigDecimal.valueOf(100));
        assertEquals(expected, orders.findMine(id, customerId).total());
        assertEquals(100, orders.findMine(id, customerId).items().size());
    }

    @Test
    void foreignKeysAndChecksProtectDatabaseWithoutController() {
        UUID productId = product("Mouse", "10.00");
        UUID id = create(customerId, List.of(line(productId, "Mouse", "10.00", 1)));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE orders SET customer_id = ? WHERE id = ?", UUID.randomUUID(), id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE order_items SET product_id = ? WHERE order_id = ?", UUID.randomUUID(), id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE order_items SET quantity = 0 WHERE order_id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE order_items SET unit_price = 'NaN'::numeric WHERE order_id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE orders SET total = 'NaN'::numeric WHERE id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE orders SET status = 'CONFIRMED' WHERE id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE orders SET status = 'UNKNOWN' WHERE id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE order_items SET position = 100 WHERE order_id = ?", id));
    }

    @Test
    void documentsReadOnlyRoutesAndOwnership() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/orders'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='size')]").isNotEmpty());
    }

    private UUID create(UUID owner, List<OrderLine> lines) {
        return tx().execute(status -> lifecycle.createPending(owner, lines));
    }

    private UUID product(String name, String price) {
        return products.create(new ProductRequest(name, null, new BigDecimal(price))).id();
    }

    private OrderLine line(UUID productId, String name, String price, int quantity) {
        return new OrderLine(productId, name, new BigDecimal(price), quantity);
    }

    private String tokenFor(UUID id) {
        return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken();
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tempo esgotado aguardando cancelamento concorrente.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
