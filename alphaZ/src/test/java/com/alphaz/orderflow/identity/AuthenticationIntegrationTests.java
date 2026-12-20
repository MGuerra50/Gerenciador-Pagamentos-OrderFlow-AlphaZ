package com.alphaz.orderflow.identity;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.security.JwtProperties;
import com.alphaz.orderflow.identity.service.AdministratorProvisioner;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
@Import(AuthenticationIntegrationTests.AdminRouteConfiguration.class)
class AuthenticationIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_auth_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String PASSWORD = "AutenticacaoTeste123!";
    private static final String EMAIL = "cliente@example.com";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtEncoder encoder;
    @Autowired private JwtDecoder decoder;
    @Autowired private JwtProperties properties;
    @Autowired private AdministratorProvisioner provisioner;
    @Autowired private PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void configureTestSchema(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> TEST_SCHEMA);
    }

    @BeforeEach
    void clearTestUsers() {
        assertEquals(TEST_SCHEMA, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM users");
    }

    @AfterAll
    static void removeTestSchema(@Autowired JdbcTemplate jdbc) {
        jdbc.execute("DROP SCHEMA " + TEST_SCHEMA + " CASCADE");
    }

    @Test
    void logsInAndReadsOnlyTheAuthenticatedAccount(CapturedOutput output) throws Exception {
        UUID id = createCustomer();
        String token = loginToken(" CLIENTE@EXAMPLE.COM ", PASSWORD);
        var jwt = decoder.decode(token);
        assertEquals(id.toString(), jwt.getSubject());
        assertEquals(properties.issuer(), jwt.getIssuer().toString());
        assertEquals(List.of(properties.audience()), jwt.getAudience());
        assertEquals(900, Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).toSeconds());
        assertEquals("RS256", jwt.getHeaders().get("alg"));
        assertNull(jwt.getClaim("email"));
        assertNull(jwt.getClaim("password"));
        assertNull(jwt.getClaim("roles"));
        mockMvc.perform(get("/api/v1/users/me").param("userId", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertFalse(output.getAll().contains(PASSWORD));
        assertFalse(output.getAll().contains(token));
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong-password", "unknown-account", "disabled-account"})
    void invalidCredentialsReturnGenericUnauthorized(String scenario, CapturedOutput output) throws Exception {
        UUID id = createCustomer();
        if (scenario.equals("disabled-account")) {
            jdbc.update("UPDATE users SET enabled = false WHERE id = ?", id);
        }
        String email = scenario.equals("unknown-account") ? "inexistente@example.com" : EMAIL;
        String password = scenario.equals("wrong-password") ? "OutraSenhaTeste123!" : PASSWORD;
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Autenticação necessária ou credenciais inválidas."))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        assertFalse(output.getAll().contains(password));
    }

    @Test
    void missingOrMalformedTokensAreUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"expired", "future-not-before", "wrong-issuer", "wrong-audience", "missing-expiration",
            "missing-issued-at", "future-issued-at", "invalid-subject", "missing-subject"})
    void invalidClaimsAreRejected(String scenario) throws Exception {
        UUID id = createCustomer();
        String token = signedToken(id, claims -> {
            switch (scenario) {
                case "expired" -> claims.issuedAt(Instant.now().minusSeconds(900))
                        .notBefore(Instant.now().minusSeconds(900)).expiresAt(Instant.now().minusSeconds(120));
                case "future-not-before" -> claims.notBefore(Instant.now().plusSeconds(120));
                case "wrong-issuer" -> claims.issuer("https://other.local");
                case "wrong-audience" -> claims.audience(List.of("other-api"));
                case "missing-expiration" -> claims.claims(values -> values.remove("exp"));
                case "missing-issued-at" -> claims.claims(values -> values.remove("iat"));
                case "future-issued-at" -> claims.issuedAt(Instant.now().plusSeconds(120));
                case "invalid-subject" -> claims.subject("not-a-uuid");
                case "missing-subject" -> claims.claims(values -> values.remove("sub"));
                default -> throw new IllegalArgumentException("Cenário desconhecido.");
            }
        });
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void tamperedAndForeignSignaturesAreRejected() throws Exception {
        UUID id = createCustomer();
        String token = loginToken(EMAIL, PASSWORD);
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + "invalid-signature";
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized());

        var generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var foreignKey = generator.generateKeyPair();
        var jwk = new RSAKey.Builder((java.security.interfaces.RSAPublicKey) foreignKey.getPublic())
                .privateKey(foreignKey.getPrivate()).build();
        var foreignEncoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
        String foreignToken = foreignEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), defaultClaims(id).build())).getTokenValue();
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + foreignToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void hmacTokensCannotReplaceRsaTokens() throws Exception {
        UUID id = createCustomer();
        var secret = new SecretKeySpec(new byte[32], "HmacSHA256");
        var hmacEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(secret));
        String token = hmacEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                defaultClaims(id).build())).getTokenValue();
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void customerCannotUseAdministrativeRoutesOrTokenRoleClaims() throws Exception {
        UUID id = createCustomer();
        String token = signedToken(id, claims -> claims.claim("roles", List.of("ADMIN")));
        mockMvc.perform(get("/api/v1/admin/security-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void currentRoleOverridesAnExistingTokensPrivileges() throws Exception {
        UUID id = createCustomer();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", id);
        String token = loginToken(EMAIL, PASSWORD);
        mockMvc.perform(get("/api/v1/admin/security-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        jdbc.update("UPDATE users SET role = 'CUSTOMER' WHERE id = ?", id);
        mockMvc.perform(get("/api/v1/admin/security-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "deleted"})
    void unavailableAccountsInvalidateExistingTokens(String scenario) throws Exception {
        UUID id = createCustomer();
        String token = loginToken(EMAIL, PASSWORD);
        if (scenario.equals("disabled")) {
            jdbc.update("UPDATE users SET enabled = false WHERE id = ?", id);
        } else {
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cookiesDoNotAuthenticateAndNewRoutesAreDenied() throws Exception {
        createCustomer();
        String token = loginToken(EMAIL, PASSWORD);
        mockMvc.perform(get("/api/v1/users/me").cookie(new jakarta.servlet.http.Cookie("accessToken", token)))
                .andExpect(status().isUnauthorized());
        String basic = java.util.Base64.getEncoder().encodeToString((EMAIL + ":" + PASSWORD)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Basic " + basic))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/not-configured").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void firstAdministratorProvisioningIsExplicitAndIdempotent() throws Exception {
        var request = new RegisterUserRequest("Administrador", "admin@example.com", PASSWORD);
        assertTrue(provisioner.provisionFirstAdministrator(request));
        assertFalse(provisioner.provisionFirstAdministrator(request));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN'", Integer.class));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertTrue(passwordEncoder.matches(PASSWORD, hash));
        assertThrows(IllegalStateException.class, () -> provisioner.provisionFirstAdministrator(
                new RegisterUserRequest("Administrador", "admin@example.com", "OutraSenhaTeste123!")));
        assertThrows(IllegalStateException.class, () -> provisioner.provisionFirstAdministrator(
                new RegisterUserRequest("Outro", "outro-admin@example.com", PASSWORD)));
        String token = loginToken("admin@example.com", PASSWORD);
        mockMvc.perform(get("/api/v1/admin/security-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
    }

    @Test
    void documentsBearerAuthenticationAndPublicLogin() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/api/v1/users/me'].get.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").doesNotExist());
    }

    @Test
    void provisioningDoesNotPromoteCustomersOrAcceptInvalidData() throws Exception {
        createCustomer();
        assertThrows(IllegalStateException.class, () -> provisioner.provisionFirstAdministrator(
                new RegisterUserRequest("Matheus", EMAIL, PASSWORD)));
        assertEquals("CUSTOMER", jdbc.queryForObject("SELECT role FROM users", String.class));
        assertThrows(IllegalArgumentException.class, () -> provisioner.provisionFirstAdministrator(
                new RegisterUserRequest("", "email-invalido", "x")));
    }

    @Test
    void concurrentProvisioningCreatesOnlyOneAdministrator() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(provisioningAttempt("primeiro@example.com", ready, start));
            var second = executor.submit(provisioningAttempt("segundo@example.com", ready, start));
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            int created = (first.get(15, TimeUnit.SECONDS) ? 1 : 0) + (second.get(15, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, created);
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN'", Integer.class));
    }

    private Callable<Boolean> provisioningAttempt(String email, CountDownLatch ready, CountDownLatch start) {
        return () -> {
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tempo esgotado aguardando provisionamento concorrente.");
            }
            try {
                return provisioner.provisionFirstAdministrator(new RegisterUserRequest("Administrador", email, PASSWORD));
            } catch (IllegalStateException expected) {
                return false;
            }
        };
    }

    private UUID createCustomer() throws Exception {
        String body = mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Cliente", "email", EMAIL, "password", PASSWORD))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asText());
    }

    private String loginToken(String email, String password) throws Exception {
        var result = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(cookie().doesNotExist("JSESSIONID")).andReturn();
        assertNull(result.getRequest().getSession(false));
        return JsonMapper.builder().build().readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private JwtClaimsSet.Builder defaultClaims(UUID id) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder().issuer(properties.issuer()).audience(List.of(properties.audience()))
                .subject(id.toString()).issuedAt(now).notBefore(now).expiresAt(now.plusSeconds(900));
    }

    private String signedToken(UUID id, Consumer<JwtClaimsSet.Builder> customization) {
        var claims = defaultClaims(id);
        customization.accept(claims);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(),
                claims.build())).getTokenValue();
    }

    private static String json(Map<String, ?> value) {
        return JsonMapper.builder().build().writeValueAsString(value);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AdminRouteConfiguration {
        @Bean
        AdminProbeController adminProbeController() {
            return new AdminProbeController();
        }
    }

    @TestComponent
    @RestController
    static class AdminProbeController {
        @GetMapping("/api/v1/admin/security-check")
        ResponseEntity<Void> check() {
            return ResponseEntity.noContent().build();
        }
    }

}
