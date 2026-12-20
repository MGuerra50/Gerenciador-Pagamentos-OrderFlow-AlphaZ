package com.alphaz.orderflow.inventory;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.repository.ProductRepository;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProductCatalogIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_catalog_it_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private UserService userService;
    @Autowired private AccessTokenService accessTokenService;
    @Autowired private ProductRepository productRepository;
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

    @BeforeEach
    void prepareAccounts() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        provisioner.provisionFirstAdministrator(new RegisterUserRequest("Admin catálogo", "admin@example.com", "CatalogoTeste123!"));
        UUID adminId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        UUID customerId = userService.register(new RegisterUserRequest("Cliente", "cliente@example.com", "CatalogoTeste123!")).id();
        adminToken = tokenFor(adminId);
        customerToken = tokenFor(customerId);
    }

    @AfterAll
    static void removeTestSchema(@Autowired JdbcTemplate jdbc) {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void administratorCreatesProductWithExactPriceAndCurrency() throws Exception {
        mockMvc.perform(post("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("  Mouse  ", "  Sem fio  ", "99.90")))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.name").value("Mouse"))
                .andExpect(jsonPath("$.description").value("Sem fio"))
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.version").doesNotExist());
        assertEquals(new BigDecimal("99.90"), jdbc.queryForObject("SELECT price FROM products", BigDecimal.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidProducts")
    void invalidCreateAndUpdateDoNotChangeProducts(String scenario, String body) throws Exception {
        mockMvc.perform(post("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM products", Integer.class));
        UUID id = createProduct("Original", "10.00");
        mockMvc.perform(put("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertEquals("Original", jdbc.queryForObject("SELECT name FROM products WHERE id = ?", String.class, id));
        assertEquals(new BigDecimal("10.00"), jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, id));
    }

    static Stream<Arguments> invalidProducts() {
        String valid = productJson("Mouse", null, "10.00");
        return Stream.of(
                Arguments.of("nome vazio", productJson(" ", null, "10.00")),
                Arguments.of("nome ausente", productJson(null, null, "10.00")),
                Arguments.of("nome longo", productJson("a".repeat(161), null, "10.00")),
                Arguments.of("descrição longa", productJson("Mouse", "a".repeat(2001), "10.00")),
                Arguments.of("preço ausente", productJson("Mouse", null, null)),
                Arguments.of("preço zero", productJson("Mouse", null, "0")),
                Arguments.of("preço negativo", productJson("Mouse", null, "-1.00")),
                Arguments.of("mais de duas casas", productJson("Mouse", null, "10.001")),
                Arguments.of("preço fora da precisão", productJson("Mouse", null, "10000000000.00")),
                Arguments.of("estado informado pelo cliente", valid.replace("}", ",\"active\":false}")),
                Arguments.of("moeda diferente", valid.replace("}", ",\"currency\":\"USD\"}")),
                Arguments.of("JSON inválido", "{\"name\":\"Mouse\","));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "9999999999.99", "10", "10.5"})
    void acceptsPriceBoundariesWithoutBinaryRounding(String price) throws Exception {
        UUID id = createProduct("Preço", price);
        assertEquals(new BigDecimal(price).setScale(2), jdbc.queryForObject(
                "SELECT price FROM products WHERE id = ?", BigDecimal.class, id));
    }

    @Test
    void catalogIsPaginatedAndContainsOnlyActiveProducts() throws Exception {
        UUID first = createProduct("A produto", "1.00");
        UUID inactive = createProduct("B produto", "2.00");
        UUID last = createProduct("C produto", "3.00");
        mockMvc.perform(delete("/api/v1/admin/products/{id}", inactive).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/products").param("page", "0").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first.toString()))
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get("/api/v1/products").param("page", "1").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(last.toString()));
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20));
        mockMvc.perform(get("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "page=abc", "size=abc"})
    void rejectsInvalidPagination(String query) throws Exception {
        String[] parameter = query.split("=");
        mockMvc.perform(get("/api/v1/products").param(parameter[0], parameter[1])
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void updatesProductAndPreservesIdentity() throws Exception {
        UUID id = createProduct("Mouse", "99.90");
        mockMvc.perform(put("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("Mouse atualizado", "   ", "120.50")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.name").value("Mouse atualizado"))
                .andExpect(jsonPath("$.description").isEmpty());
        mockMvc.perform(get("/api/v1/products/{id}", id).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(120.5));
        assertEquals(1, jdbc.queryForObject("SELECT version FROM products WHERE id = ?", Long.class, id));
    }

    @Test
    void deactivationIsIdempotentAndKeepsTheRow() throws Exception {
        UUID id = createProduct("Mouse", "99.90");
        mockMvc.perform(delete("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNoContent());
        Long version = jdbc.queryForObject("SELECT version FROM products WHERE id = ?", Long.class, id);
        mockMvc.perform(delete("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNoContent());
        assertEquals(version, jdbc.queryForObject("SELECT version FROM products WHERE id = ?", Long.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM products WHERE id = ?", Integer.class, id));
        mockMvc.perform(get("/api/v1/products/{id}", id).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(put("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("Mouse alterado", null, "100.00")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "DELETE", "GET", "GET-LIST"})
    void customersCannotAdministerProducts(String method) throws Exception {
        UUID id = createProduct("Original", "10.00");
        String path = method.equals("POST") || method.equals("GET-LIST") ? "/api/v1/admin/products" : "/api/v1/admin/products/" + id;
        HttpMethod httpMethod = method.equals("GET-LIST") ? HttpMethod.GET : HttpMethod.valueOf(method);
        mockMvc.perform(request(httpMethod, path).header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("Alteração indevida", null, "1.00")))
                .andExpect(status().isForbidden());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM products", Integer.class));
        assertEquals("Original", jdbc.queryForObject("SELECT name FROM products WHERE id = ?", String.class, id));
        assertTrue(jdbc.queryForObject("SELECT active FROM products WHERE id = ?", Boolean.class, id));
    }

    @Test
    void anonymousRequestsAndMissingProductsHaveConsistentErrors() throws Exception {
        mockMvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("Mouse", null, "10.00"))).andExpect(status().isUnauthorized());
        UUID missing = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/products/{id}", missing).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/v1/admin/products/{id}", missing).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/admin/products/{id}", missing).header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("Mouse", null, "10.00")))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/admin/products/{id}", missing).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/products/not-a-uuid").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void databaseRejectsInvalidPricesEvenWithoutTheController() throws Exception {
        UUID id = createProduct("Mouse", "10.00");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE products SET price = -1 WHERE id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE products SET price = 'NaN'::numeric WHERE id = ?", id));
        assertEquals(new BigDecimal("10.00"), jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, id));
    }

    @Test
    void staleEditCannotOverwriteACommittedDeactivation() throws Exception {
        UUID id = createProduct("Original", "10.00");
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch deactivated = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var staleEdit = executor.submit(() -> {
                try {
                    transaction.executeWithoutResult(status -> {
                        var product = productRepository.findById(id).orElseThrow();
                        loaded.countDown();
                        await(deactivated);
                        product.updateDetails("Edição antiga", null, new BigDecimal("20.00"));
                    });
                    return false;
                } catch (OptimisticLockingFailureException expected) {
                    return true;
                }
            });
            try {
                assertTrue(loaded.await(5, TimeUnit.SECONDS));
                mockMvc.perform(delete("/api/v1/admin/products/{id}", id).header(HttpHeaders.AUTHORIZATION, adminToken))
                        .andExpect(status().isNoContent());
            } finally {
                deactivated.countDown();
            }
            assertTrue(staleEdit.get(15, TimeUnit.SECONDS));
        }
        assertFalse(jdbc.queryForObject("SELECT active FROM products WHERE id = ?", Boolean.class, id));
        assertEquals("Original", jdbc.queryForObject("SELECT name FROM products WHERE id = ?", String.class, id));
        assertEquals(new BigDecimal("10.00"), jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, id));
    }

    @Test
    void documentsProductOperationsAndPagination() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/admin/products'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/products/{id}'].delete.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/products'].get.parameters[?(@.name=='page')]").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/products'].get.parameters[?(@.name=='size')]").isNotEmpty());
    }

    private UUID createProduct(String name, String price) throws Exception {
        String body = mockMvc.perform(post("/api/v1/admin/products").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(productJson(name, null, price)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asText());
    }

    private String tokenFor(UUID id) {
        var authenticated = UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of());
        return "Bearer " + accessTokenService.issue(authenticated).accessToken();
    }

    private static String productJson(String name, String description, String price) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", name);
        fields.put("description", description);
        fields.put("price", price == null ? null : new BigDecimal(price));
        return JsonMapper.builder().build().writeValueAsString(fields);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tempo esgotado aguardando desativação concorrente.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
