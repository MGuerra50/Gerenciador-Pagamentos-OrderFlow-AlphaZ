package com.alphaz.orderflow;

import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.alphaz.orderflow.support.JwtTestKeys;
import com.alphaz.orderflow.support.PostgresIntegrationTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class OrderFlowApplicationTests extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void configureJwtKeys(DynamicPropertyRegistry registry) {
        JwtTestKeys.configure(registry);
    }

    @Test
    void connectsToPostgres(@Autowired DataSource dataSource) throws SQLException {
        try (var connection = dataSource.getConnection()) {
            assertTrue(connection.isValid(2));
            assertEquals("PostgreSQL", connection.getMetaData().getDatabaseProductName());
            assertEquals("orderflow_test", connection.getSchema());
        }
    }
}
