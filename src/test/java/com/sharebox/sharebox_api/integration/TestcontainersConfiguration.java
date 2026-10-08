package com.sharebox.sharebox_api.integration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Postgres real y desechable para los tests: Testcontainers lo arranca en Docker al crear el contexto
 * y lo destruye al terminar. @ServiceConnection hace que Spring Boot configure el datasource apuntando
 * a este contenedor (ignorando DB_URL/DB_USERNAME/DB_PASSWORD), y Flyway aplica las migraciones sobre él.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:16"); // misma versión que docker-compose.yml
    }
}
