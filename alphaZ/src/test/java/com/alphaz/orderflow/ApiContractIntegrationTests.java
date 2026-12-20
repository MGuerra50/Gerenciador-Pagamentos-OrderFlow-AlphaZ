package com.alphaz.orderflow;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.AccessTokenService;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.identity.service.UserService;
import com.alphaz.orderflow.inventory.dto.ProductRequest;
import com.alphaz.orderflow.inventory.dto.StockAdditionRequest;
import com.alphaz.orderflow.inventory.service.ProductService;
import com.alphaz.orderflow.inventory.service.StockService;
import com.alphaz.orderflow.payment.api.PaymentProcessor;
import com.alphaz.orderflow.payment.api.ProcessingResult;
import com.alphaz.orderflow.payment.api.ProcessingStatus;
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
class ApiContractIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_contract_it_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;
    @Autowired private UserService users;
    @Autowired private AdministratorProvisioner administrators;
    @Autowired private AccessTokenService tokens;
    @Autowired private ProductService products;
    @Autowired private StockService stock;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    @MockitoBean(enforceOverride = true) private PaymentProcessor processor;
    private String customerToken;
    private String adminToken;
    private JsonNode specification;

    @DynamicPropertySource
    static void configureSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeAll
    void prepareAccountsAndSpecification() throws Exception {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        UUID customer = users.register(new RegisterUserRequest("Cliente", "contract@example.com", "ContratoTeste123!")).id();
        administrators.provisionFirstAdministrator(new RegisterUserRequest("Admin", "admin@example.com", "ContratoTeste123!"));
        UUID admin = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "admin@example.com");
        customerToken = token(customer);
        adminToken = token(admin);
        specification = mapper.readTree(mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @BeforeEach
    void resetFixtures() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        for (String table : List.of("purchase_requests", "refunds", "payments", "order_items", "orders", "products")) { jdbc.update("DELETE FROM " + table); }
        reset(processor);
        when(processor.charge(any())).thenReturn(approved());
        when(processor.refund(any())).thenReturn(approved());
    }

    @AfterAll
    void removeSchema() { jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE"); }

    @Test
    void specificationMatchesEveryMappedApiOperationAndDocumentsSecurityAndProblemMedia() {
        var mapped = new HashSet<String>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> mapping.getPatternValues().forEach(path -> {
            if (path.startsWith("/api/v1/")) {
                mapping.getMethodsCondition().getMethods().forEach(method -> mapped.add(method.name().toLowerCase(java.util.Locale.ROOT) + " " + path));
            }
        }));
        var documented = new HashSet<String>();
        for (var path : specification.get("paths").properties()) {
            for (String method : List.of("get", "post", "put", "delete")) {
                JsonNode operation = path.getValue().get(method);
                if (operation == null) { continue; }
                documented.add(method + " " + path.getKey());
                boolean publicRoute = path.getKey().equals("/api/v1/users") || path.getKey().equals("/api/v1/auth/login");
                if (!publicRoute) {
                    assertNotNull(operation.get("security"), path.getKey());
                    assertNotNull(operation.get("responses").get("401"));
                } else { assertTrue(operation.get("security") == null || operation.get("security").isEmpty()); }
                if (path.getKey().startsWith("/api/v1/admin/")) { assertNotNull(operation.get("responses").get("403")); }
                assertNotNull(operation.get("responses").get("500"));
                for (var response : operation.get("responses").properties()) {
                    if (response.getKey().matches("[45]\\d\\d")) {
                        var content = response.getValue().get("content");
                        assertEquals(1, content.size());
                        assertEquals("#/components/schemas/ApiProblem", content.get("application/problem+json").get("schema").get("$ref").asText());
                    }
                }
            }
        }
        assertEquals(mapped, documented);
        assertNotNull(specification.get("components").get("schemas").get("ApiProblem").get("properties").get("errors"));
    }

    @Test
    void validationBindingAndJsonErrorsMatchDocumented400WithoutReflectingValues() throws Exception {
        var validation = mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\",\"email\":\"invalid\",\"password\":\"short\"}")).andReturn();
        assertProblem("/api/v1/users", "post", validation, 400);
        var body = mapper.readTree(validation.getResponse().getContentAsString());
        assertNotNull(body.get("errors").get("email"));
        assertFalse(validation.getResponse().getContentAsString().contains("short"));
        assertProblem("/api/v1/users", "post", mockMvc.perform(post("/api/v1/users")
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andReturn(), 400);
        assertProblem("/api/v1/products", "get", mockMvc.perform(get("/api/v1/products?size=101")
                .header(HttpHeaders.AUTHORIZATION, customerToken)).andReturn(), 400);
        assertProblem("/api/v1/products/{id}", "get", mockMvc.perform(get("/api/v1/products/not-a-uuid")
                .header(HttpHeaders.AUTHORIZATION, customerToken)).andReturn(), 400);
    }

    @Test
    void authenticationAuthorizationMissingResourceAndConflictMatchDocumentedProblems() throws Exception {
        var unauthorized = mockMvc.perform(get("/api/v1/orders")).andReturn();
        assertProblem("/api/v1/orders", "get", unauthorized, 401);
        assertEquals("Bearer", unauthorized.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE));
        assertProblem("/api/v1/admin/products", "get", mockMvc.perform(get("/api/v1/admin/products")
                .header(HttpHeaders.AUTHORIZATION, customerToken)).andReturn(), 403);
        assertProblem("/api/v1/orders/{id}", "get", mockMvc.perform(get("/api/v1/orders/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, customerToken)).andReturn(), 404);
        assertProblem("/api/v1/auth/login", "post", mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"contract@example.com\",\"password\":\"WrongPassword123!\"}")).andReturn(), 401);
        UUID id = products.create(new ProductRequest("Sem estoque", null, new BigDecimal("10.00"))).id();
        assertProblem("/api/v1/orders", "post", buy(id, UUID.randomUUID()).andReturn(), 409);
    }

    @Test
    void unexpectedFailureHasDocumented500AndDoesNotExposeInternalException() throws Exception {
        UUID id = availableProduct();
        when(processor.charge(any())).thenThrow(new IllegalStateException("internal-reference-do-not-expose"));
        var result = buy(id, UUID.randomUUID()).andReturn();
        assertProblem("/api/v1/orders", "post", result, 500);
        assertEquals("Não foi possível concluir a operação.", mapper.readTree(result.getResponse().getContentAsString()).get("detail").asText());
        assertFalse(result.getResponse().getContentAsString().contains("internal-reference-do-not-expose"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM purchase_requests", Integer.class));
        assertEquals(2, stock.find(id).availableQuantity());
    }

    @Test
    void unsupportedMediaAndRepresentationUseDocumented415And406() throws Exception {
        assertProblem("/api/v1/users", "post", mockMvc.perform(post("/api/v1/users").contentType(MediaType.TEXT_PLAIN).content("invalid")).andReturn(), 415);
        assertProblem("/api/v1/products", "get", mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, customerToken)
                .accept(MediaType.APPLICATION_XML)).andReturn(), 406);
    }

    @Test
    void purchaseReplayCancellationAndNoContentMatchDocumentedSuccessContracts() throws Exception {
        UUID id = availableProduct();
        UUID key = UUID.randomUUID();
        var original = buy(id, key).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")).andReturn();
        var success = specification.get("paths").get("/api/v1/orders").get("post").get("responses").get("201");
        for (String name : List.of("Location", "Idempotency-Replayed", "Cache-Control")) { assertNotNull(success.get("headers").get(name)); }
        assertEquals("#/components/schemas/PurchaseResponse", success.get("content").get("application/json").get("schema").get("$ref").asText());
        String location = original.getResponse().getHeader("Location");
        mockMvc.perform(get(location).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mockMvc.perform(post(location + "/cancel").header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.order.status").value("CANCELED")).andExpect(jsonPath("$.refund.status").value("APPROVED"));
        buy(id, key).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(content().string(original.getResponse().getContentAsString()));
        mockMvc.perform(get(location).header(HttpHeaders.AUTHORIZATION, customerToken)).andExpect(jsonPath("$.status").value("CANCELED"));
        mockMvc.perform(delete("/api/v1/admin/products/" + id).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        var noContent = specification.get("paths").get("/api/v1/admin/products/{id}").get("delete").get("responses").get("204");
        assertTrue(noContent.get("content") == null || noContent.get("content").isEmpty());
        verify(processor, times(1)).charge(any());
        verify(processor, times(1)).refund(any());
    }

    @Test
    void rootRedirectsToSwaggerUiAndNonGetRootRemainsDenied() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "/swagger-ui/index.html"));
        mockMvc.perform(post("/")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/").header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isForbidden());
    }

    @Test
    void publicHealthExposesOnlyStatusAndManagementInternalsRemainDenied() throws Exception {
        for (String endpoint : List.of("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")) {
            mockMvc.perform(get(endpoint)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.components").doesNotExist())
                    .andExpect(jsonPath("$.details").doesNotExist());
        }
        for (String endpoint : List.of("/actuator/env", "/actuator/configprops", "/actuator/metrics", "/actuator/health/db")) {
            mockMvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(endpoint).header(HttpHeaders.AUTHORIZATION, adminToken)).andExpect(status().isForbidden());
        }
    }

    @Test
    void authenticatedResponsesHaveSecurityHeadersAndDoNotCreateServerSessions() throws Exception {
        var result = mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(cookie().doesNotExist("JSESSIONID")).andReturn();
        assertNull(result.getRequest().getSession(false));
    }

    private void assertProblem(String path, String method, MvcResult result, int status) throws Exception {
        assertEquals(status, result.getResponse().getStatus());
        assertTrue(MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType())));
        var body = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(status, body.get("status").asInt());
        for (String field : List.of("title", "detail")) { assertNotNull(body.get(field), field + ": " + body); }
        assertNull(body.get("trace"));
        assertNull(body.get("exception"));
        assertNotNull(specification.get("paths").get(path).get(method).get("responses").get(Integer.toString(status)).get("content").get("application/problem+json"));
    }

    private UUID availableProduct() {
        UUID id = products.create(new ProductRequest("Produto", null, new BigDecimal("10.00"))).id();
        stock.add(id, new StockAdditionRequest(2));
        return id;
    }

    private org.springframework.test.web.servlet.ResultActions buy(UUID id, UUID key) throws Exception {
        return mockMvc.perform(post("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"productId\":\"" + id + "\",\"quantity\":1}]}"));
    }

    private String token(UUID id) { return "Bearer " + tokens.issue(UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of())).accessToken(); }
    private static ProcessingResult approved() { return new ProcessingResult(ProcessingStatus.APPROVED, "contract-test", "TEST_APPROVAL"); }
}
