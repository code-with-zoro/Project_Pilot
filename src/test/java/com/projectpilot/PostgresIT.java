package com.projectpilot;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class PostgresIT extends IntakeTest {
    @Container
    static PostgreSQLContainer<?> db = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry config) {
        config.add("spring.datasource.url", db::getJdbcUrl);
        config.add("spring.datasource.username", db::getUsername);
        config.add("spring.datasource.password", db::getPassword);
    }
}
