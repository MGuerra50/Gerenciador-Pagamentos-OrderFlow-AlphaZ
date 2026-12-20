package com.alphaz.orderflow.identity;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.alphaz.orderflow.identity.bootstrap.AdminBootstrapProperties;
import com.alphaz.orderflow.identity.dto.LoginRequest;
import com.alphaz.orderflow.identity.dto.LoginResponse;
import com.alphaz.orderflow.identity.dto.RegisterUserRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitiveDataTests {

    private static final String SECRET = "test-secret-do-not-log";

    @ParameterizedTest
    @MethodSource("sensitiveObjects")
    void diagnosticRepresentationDoesNotRevealCredentials(Object value) {
        assertFalse(value.toString().contains(SECRET));
        assertTrue(value.toString().contains("redacted"));
    }

    static Stream<Object> sensitiveObjects() {
        return Stream.of(new LoginRequest("test@example.com", SECRET),
                new RegisterUserRequest("Teste", "test@example.com", SECRET),
                new LoginResponse(SECRET, "Bearer", 900),
                new AdminBootstrapProperties("Admin", "admin@example.com", SECRET));
    }
}
