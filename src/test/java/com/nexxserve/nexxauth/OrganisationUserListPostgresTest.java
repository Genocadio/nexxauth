package com.nexxserve.nexxauth;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** {@link OrganisationUserListIntegrationTest} on real Postgres: its list queries are hand-written JPQL. See {@link PostgresIt}. */
@EnabledIfEnvironmentVariable(named = "POSTGRES_IT", matches = "true")
class OrganisationUserListPostgresTest extends OrganisationUserListIntegrationTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        PostgresIt.datasource(registry);
    }
}
