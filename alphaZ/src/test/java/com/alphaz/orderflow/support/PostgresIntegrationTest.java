package com.alphaz.orderflow.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

public abstract class PostgresIntegrationTest {

    private static final PostgreSQLContainer DATABASE = startDatabase();

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    private static PostgreSQLContainer startDatabase() {
        var database = new PostgreSQLContainer("postgres:18.7-bookworm")
                .withDatabaseName("orderflow_test")
                .withUsername("orderflow_test")
                .withPassword("test-only-password");
        database.start();
        return database;
    }
}
