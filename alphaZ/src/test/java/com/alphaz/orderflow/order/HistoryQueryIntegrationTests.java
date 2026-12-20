package com.alphaz.orderflow.order;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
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
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.order.dto.OrderLine;
import com.alphaz.orderflow.order.dto.PurchaseItemRequest;
import com.alphaz.orderflow.order.dto.PurchaseRequest;
import com.alphaz.orderflow.order.entity.PurchaseOrder;
import com.alphaz.orderflow.order.service.CancellationService;
import com.alphaz.orderflow.order.service.OrderLifecycleService;
import com.alphaz.orderflow.order.service.PurchaseService;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
import com.alphaz.orderflow.payment.entity.Payment;
import com.alphaz.orderflow.payment.entity.Refund;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HistoryQueryIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_history_it_" + UUID.randomUUID().toString().replace("-", "");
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
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;
    private UUID ownerId;
    private UUID otherId;
    private String ownerToken;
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
        ownerId = users.register(new RegisterUserRequest("Cliente", "cliente@example.com", "HistoricoTeste123!")).id();
        otherId = users.register(new RegisterUserRequest("Outro", "outro@example.com", "HistoricoTeste123!")).id();
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin", "admin@example.com", "HistoricoTeste123!"));
        UUID adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        ownerToken = token(ownerId);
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
        reset(processor);
        when(processor.charge(any())).thenReturn(decision(true));
        when(processor.refund(any())).thenReturn(decision(true));
    }

    @AfterAll
    void removeSchema() { jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE"); }

    @Test
    void catalogCombinesLiteralNamePriceRangePaginationAndWhitelistedSort() throws Exception {
        UUID cheap = product("Mouse básico", "10.00");
        UUID expensive = product("Mouse sem fio", "20.00");
        product("Cabo", "5.00");
        UUID inactive = product("Mouse inativo", "15.00");
        products.deactivate(inactive);
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("name", "mOuSe").param("minPrice", "10.00").param("maxPrice", "20.00")
                        .param("sort", "PRICE").param("direction", "DESC").param("size", "1").param("active", "false"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.items[0].id").value(expensive.toString()));
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("name", "mouse").param("sort", "PRICE").param("direction", "DESC").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(cheap.toString()));
        mockMvc.perform(get("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("active", "false").param("name", "mouse"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(inactive.toString()));
    }

    @Test
    void catalogEscapesPercentUnderscoreAndBackslashInsteadOfAcceptingPatterns() throws Exception {
        for (String name : List.of("100% desconto", "100x desconto", "A_B", "A7B", "Pasta\\Nome", "PastaNome")) {
            product(name, "10.00");
        }
        for (String literal : List.of("%", "_", "\\")) {
            mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, ownerToken).param("name", literal))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        }
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, ownerToken).param("name", "não existe"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"minPrice=0", "maxPrice=-1", "minPrice=1.001", "maxPrice=10000000000",
            "minPrice=20&maxPrice=10", "sort=passwordHash", "direction=unknown", "page=-1", "size=101"})
    void invalidCatalogFiltersReturn400(String query) throws Exception {
        mockMvc.perform(get("/api/v1/products?" + query).header(HttpHeaders.AUTHORIZATION, ownerToken)).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/products?" + query).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isBadRequest());
    }

    @Test
    void invalidAdminCatalogBooleanAndLongNameAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken).param("active", "maybe"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, ownerToken).param("name", "x".repeat(161)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void orderStatusPeriodAndOwnerFiltersAreCombinedInDatabase() throws Exception {
        UUID first = buy(ownerId, "10.00");
        UUID second = buy(ownerId, "20.00");
        UUID foreign = buy(otherId, "30.00");
        dateOrder(first, "2026-01-01T00:00:00Z");
        dateOrder(second, "2026-02-01T00:00:00Z");
        dateOrder(foreign, "2026-01-10T00:00:00Z");
        cancellations.cancelMine(first, ownerId);
        cancellations.cancelMine(foreign, otherId);
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("status", "CANCELED").param("customerId", otherId.toString())
                        .param("createdFrom", "2026-01-01T00:00:00Z").param("createdTo", "2026-02-01T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(first.toString()));
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("createdFrom", "2025-12-31T21:00:00-03:00").param("createdTo", "2026-01-31T21:00:00-03:00"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(first.toString()));
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("customerId", otherId.toString()).param("status", "CANCELED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(foreign.toString()));
    }

    @Test
    void orderSortSupportsTotalAndIdTieBreakWithoutReturningItems() throws Exception {
        UUID first = buy(ownerId, "10.00");
        UUID second = buy(ownerId, "20.00");
        dateOrder(first, "2026-01-01T00:00:00Z");
        dateOrder(second, "2026-01-01T00:00:00Z");
        UUID largerId = first.toString().compareTo(second.toString()) > 0 ? first : second;
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(largerId.toString()))
                .andExpect(jsonPath("$.items[0].items").doesNotExist());
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("sort", "TOTAL").param("direction", "ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first.toString()));
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken).param("page", "9"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=UNKNOWN", "sort=customerId", "direction=wrong", "createdFrom=invalid",
            "createdFrom=2026-01-01", "createdFrom=2026-01-01T00:00:00Z&createdTo=2026-01-01T00:00:00Z",
            "createdFrom=2026-02-01T00:00:00Z&createdTo=2026-01-01T00:00:00Z", "size=101"})
    void invalidOrderFiltersAre400(String query) throws Exception {
        mockMvc.perform(get("/api/v1/orders?" + query).header(HttpHeaders.AUTHORIZATION, ownerToken)).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/orders?" + query).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isBadRequest());
    }

    @Test
    void malformedAdministrativeOwnerIs400AndUnknownOwnerReturnsEmptyPage() throws Exception {
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, adminToken).param("customerId", "invalid"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, adminToken).param("customerId", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void paymentAndRefundHistoryKeepOriginalChargeAndEveryBusinessAttempt() throws Exception {
        UUID id = buy(ownerId, "10.00");
        when(processor.refund(any())).thenReturn(decision(false), decision(true));
        var declined = cancellations.cancelMine(id, ownerId).refund();
        var approved = cancellations.cancelMine(id, ownerId).refund();
        dateRefund(declined.id(), "2026-01-05T00:00:00Z");
        dateRefund(approved.id(), "2026-01-08T00:00:00Z");
        clearInvocations(processor);
        var payment = mockMvc.perform(get(base(id) + "/payment").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.amount").value(10.00))
                .andExpect(jsonPath("$.currency").value("BRL")).andExpect(jsonPath("$.processorReference").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertFalse(payment.contains("hidden-provider-reference"));
        mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("size", "1").param("direction", "ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(declined.id().toString()))
                .andExpect(jsonPath("$.items[0].processorReference").doesNotExist());
        mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("status", "APPROVED").param("createdFrom", "2026-01-06T00:00:00Z")
                        .param("createdTo", "2026-01-09T00:00:00Z").param("sort", "STATUS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(approved.id().toString()));
        mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .param("createdFrom", "2026-01-05T00:00:00Z").param("createdTo", "2026-01-08T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(declined.id().toString()));
        verifyNoInteractions(processor);
    }

    @Test
    void financialReadAuthorizationCannotBeOverriddenByQueryParameters() throws Exception {
        UUID id = buy(ownerId, "10.00");
        UUID foreign = buy(otherId, "20.00");
        cancellations.cancelMine(id, ownerId);
        for (String resource : List.of("payment", "refunds")) {
            mockMvc.perform(get(base(id) + "/" + resource).header(HttpHeaders.AUTHORIZATION, otherToken)
                            .param("customerId", ownerId.toString()).param("orderId", foreign.toString()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Pedido não encontrado."));
            mockMvc.perform(get(base(id) + "/" + resource).header(HttpHeaders.AUTHORIZATION, adminToken))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get(adminBase(id) + "/" + resource).header(HttpHeaders.AUTHORIZATION, ownerToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(adminBase(id) + "/" + resource).header(HttpHeaders.AUTHORIZATION, adminToken))
                    .andExpect(status().isOk());
            mockMvc.perform(get(base(id) + "/" + resource)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(adminBase(id) + "/" + resource)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(base(UUID.randomUUID()) + "/" + resource).header(HttpHeaders.AUTHORIZATION, ownerToken))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(get(base(foreign) + "/refunds").header(HttpHeaders.AUTHORIZATION, otherToken)
                        .param("paymentId", jdbc.queryForObject("SELECT id FROM payments WHERE order_id = ?", UUID.class, id).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void orderWithoutPaymentHas404ForPaymentAndEmptyRefundHistory() throws Exception {
        UUID productId = product("Fixture", "10.00");
        UUID id = new TransactionTemplate(transactionManager).execute(status -> lifecycle.createPending(ownerId,
                List.of(new OrderLine(productId, "Fixture", new BigDecimal("10.00"), 1))));
        mockMvc.perform(get(base(id) + "/payment").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Pagamento não encontrado."));
        mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken).param("size", "5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.size").value(5));
        mockMvc.perform(get("/api/v1/orders/invalid/payment").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=UNKNOWN", "sort=processorReference", "direction=wrong", "createdTo=invalid", "size=0", "size=101", "page=-1",
            "createdFrom=2026-02-01T00:00:00Z&createdTo=2026-01-01T00:00:00Z"})
    void invalidRefundFiltersAre400ForBothRoutes(String query) throws Exception {
        UUID id = buy(ownerId, "10.00");
        mockMvc.perform(get(base(id) + "/refunds?" + query).header(HttpHeaders.AUTHORIZATION, ownerToken)).andExpect(status().isBadRequest());
        mockMvc.perform(get(adminBase(id) + "/refunds?" + query).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isBadRequest());
    }

    @Test
    void refundReadQueriesStayConstantAndProjectionsDoNotLoadFinancialEntities() throws Exception {
        UUID id = buy(ownerId, "10.00");
        when(processor.refund(any())).thenReturn(decision(false));
        for (int i = 0; i < 25; i++) { cancellations.cancelMine(id, ownerId); }
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken).param("size", "2"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
            long smallPage = statistics.getPrepareStatementCount();
            assertEquals(0, statistics.getEntityStatistics(Payment.class.getName()).getLoadCount());
            assertEquals(0, statistics.getEntityStatistics(Refund.class.getName()).getLoadCount());
            assertEquals(0, statistics.getEntityStatistics(PurchaseOrder.class.getName()).getLoadCount());
            assertEquals(0, statistics.getCollectionFetchCount());
            statistics.clear();
            mockMvc.perform(get(base(id) + "/refunds").header(HttpHeaders.AUTHORIZATION, ownerToken).param("size", "20"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(20));
            assertEquals(smallPage, statistics.getPrepareStatementCount());
            assertEquals(0, statistics.getCollectionFetchCount());
            statistics.clear();
            mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, ownerToken)).andExpect(status().isOk());
            assertEquals(0, statistics.getCollectionFetchCount());
        } finally { statistics.setStatisticsEnabled(false); }
    }

    @Test
    void openApiDocumentsFiltersAndScopedHistoryWithoutWriteEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}/payment'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}/refunds'].get.parameters[?(@.name=='status')]").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/products'].get.parameters[?(@.name=='minPrice')]").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/admin/orders'].get.parameters[?(@.name=='customerId')]").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/payments']").doesNotExist());
    }

    private UUID product(String name, String price) {
        UUID id = products.create(new ProductRequest(name, null, new BigDecimal(price))).id();
        stock.add(id, new StockAdditionRequest(10));
        return id;
    }

    private UUID buy(UUID customerId, String price) {
        UUID id = product("Produto", price);
        return purchases.purchase(customerId, UUID.randomUUID(),
                new PurchaseRequest(List.of(new PurchaseItemRequest(id, 1)))).orderId();
    }

    private void dateOrder(UUID id, String date) { jdbc.update("UPDATE orders SET created_at = ?::timestamptz WHERE id = ?", date, id); }
    private void dateRefund(UUID id, String date) { jdbc.update("UPDATE refunds SET created_at = ?::timestamptz WHERE id = ?", date, id); }
    private static String base(UUID id) { return "/api/v1/orders/" + id; }
    private static String adminBase(UUID id) { return "/api/v1/admin/orders/" + id; }

    private String token(UUID id) {
        return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken();
    }

    private static ProcessingResult decision(boolean approved) {
        return new ProcessingResult(approved ? ProcessingStatus.APPROVED : ProcessingStatus.DECLINED,
                "hidden-provider-reference", approved ? "TEST_APPROVAL" : "TEST_DECLINE");
    }
}
