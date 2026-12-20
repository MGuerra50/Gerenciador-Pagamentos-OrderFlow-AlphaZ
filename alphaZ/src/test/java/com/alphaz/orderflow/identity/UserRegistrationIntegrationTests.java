package com.alphaz.orderflow.identity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.json.JsonMapper;
import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class UserRegistrationIntegrationTests extends PostgresIntegrationTest {

    private static final String TEST_SCHEMA = "orderflow_identity_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String PASSWORD = "SenhaDeTeste123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    UserRegistrationIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbc, PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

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
    void registersCustomerWithNormalizedEmailAndPasswordHash(CapturedOutput output) throws Exception {
        String response = mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("  Matheus  ", "  Matheus@Example.com  ", PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.name").value("Matheus"))
                .andExpect(jsonPath("$.email").value("matheus@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class,
                "matheus@example.com");
        assertTrue(hash.startsWith("{bcrypt}"));
        assertTrue(passwordEncoder.matches(PASSWORD, hash));
        assertFalse(hash.contains(PASSWORD));
        assertFalse(response.contains(hash));
        assertFalse(output.getAll().contains(PASSWORD));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequests")
    void rejectsInvalidRequestsWithoutSavingOrLeakingPassword(String scenario, String body, String password,
            CapturedOutput output) throws Exception {
        String response = mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andReturn().getResponse().getContentAsString();

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
        if (password != null && !password.isBlank()) {
            assertFalse(response.contains(password));
            assertFalse(output.getAll().contains(password));
        }
    }

    static Stream<Arguments> invalidRequests() {
        String oversizedUtf8Password = "á".repeat(37);
        String adminRequest = registrationJson("Matheus", "matheus@example.com", PASSWORD)
                .replace("}", ",\"role\":\"ADMIN\"}");
        return Stream.of(
                Arguments.of("nome vazio", registrationJson(" ", "matheus@example.com", PASSWORD), PASSWORD),
                Arguments.of("nome longo", registrationJson("a".repeat(121), "matheus@example.com", PASSWORD), PASSWORD),
                Arguments.of("email inválido", registrationJson("Matheus", "email-invalido", PASSWORD), PASSWORD),
                Arguments.of("email ausente", registrationJson("Matheus", null, PASSWORD), PASSWORD),
                Arguments.of("senha curta", registrationJson("Matheus", "matheus@example.com", "xZ9!"), "xZ9!"),
                Arguments.of("senha ausente", registrationJson("Matheus", "matheus@example.com", null), null),
                Arguments.of("senha em branco", registrationJson("Matheus", "matheus@example.com", "        "), null),
                Arguments.of("senha excede bytes UTF-8", registrationJson("Matheus", "matheus@example.com",
                        oversizedUtf8Password), oversizedUtf8Password),
                Arguments.of("perfil administrativo injetado", adminRequest, PASSWORD),
                Arguments.of("JSON malformado", "{\"password\":\"" + PASSWORD + "\",", PASSWORD),
                Arguments.of("corpo ausente", "", null));
    }

    @Test
    void acceptsPasswordAtUtf8ByteLimit() throws Exception {
        String password = "á".repeat(36);
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Matheus", "limite@example.com", password)))
                .andExpect(status().isCreated());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertTrue(passwordEncoder.matches(password, hash));
    }

    @Test
    void duplicateEmailReturnsConflict() throws Exception {
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Matheus", "matheus@example.com", PASSWORD)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Outro", "MATHEUS@EXAMPLE.COM", PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Este e-mail já está cadastrado."));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
    }

    @Test
    void concurrentRegistrationsCreateOnlyOneUser() throws Exception {
        String body = registrationJson("Matheus", "concorrente@example.com", PASSWORD);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> registration = () -> {
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tempo esgotado aguardando início concorrente.");
            }
            return mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andReturn().getResponse().getStatus();
        };

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(registration);
            var second = executor.submit(registration);
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            List<Integer> results = Stream.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))
                    .sorted().toList();
            assertEquals(List.of(201, 409), results);
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
    }

    @Test
    void databaseRejectsCaseInsensitiveDuplicate() throws Exception {
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Matheus", "banco@example.com", PASSWORD)))
                .andExpect(status().isCreated());

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO users (id, name, email, password_hash, role, created_at) "
                        + "SELECT ?, name, upper(email), password_hash, role, created_at FROM users",
                UUID.randomUUID()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
    }

    @Test
    void exposesRegistrationDocumentation() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/users'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/users'].post.responses['409']").exists())
                .andExpect(jsonPath("$.components.schemas.RegisterUserRequest.properties.password.writeOnly").value(true));
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    private static String registrationJson(String name, String email, String password) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("name", name);
        fields.put("email", email);
        fields.put("password", password);
        return JsonMapper.builder().build().writeValueAsString(fields);
    }
}
