package com.nexxserve.nexxauth;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** {@link VerificationEnforcementIntegrationTest} on real Postgres: its bulk updates are hand-written JPQL. See {@link PostgresIt}. */
@EnabledIfEnvironmentVariable(named = "POSTGRES_IT", matches = "true")
class VerificationEnforcementPostgresTest extends VerificationEnforcementIntegrationTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        PostgresIt.datasource(registry);
    }
}
