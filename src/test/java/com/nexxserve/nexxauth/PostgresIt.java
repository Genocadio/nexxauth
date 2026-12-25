package com.nexxserve.nexxauth;

import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * The real Postgres that tests marked {@code POSTGRES_IT=true} run against.
 * Start one with:
 * <pre>
 *   docker run -d --name nexxauth-it-pg -e POSTGRES_DB=nexxauth \
 *     -e POSTGRES_USER=nexxauth -e POSTGRES_PASSWORD=nexxauth \
 *     -p 5433:5432 postgres:18-alpine
 *   POSTGRES_IT=true ./gradlew test --tests '*PostgresTest'
 * </pre>
 * {@code POSTGRES_URL}, {@code POSTGRES_USER} and {@code POSTGRES_PASSWORD} override the defaults.
 */
final class PostgresIt {

    private PostgresIt() {
    }

    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> System.getenv().getOrDefault("POSTGRES_URL", "jdbc:postgresql://localhost:5433/nexxauth"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("POSTGRES_USER", "nexxauth"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("POSTGRES_PASSWORD", "nexxauth"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }
}
