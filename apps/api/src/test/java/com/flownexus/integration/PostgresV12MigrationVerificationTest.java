package com.flownexus.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 5.2.1 Verification — Clean PostgreSQL migration from V1 through V12
 * (including db/postgresql/V11) in an isolated schema with Hibernate schema validation.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus?currentSchema=verify_v12",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=verify_v12",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql"
})
class PostgresV12MigrationVerificationTest {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Flyway flyway;

    @Test
    void allMigrationsV1ThroughV12ApplyCleanlyOnPostgresql() {
        var applied = flyway.info().applied();
        assertThat(applied).hasSize(12);
        assertThat(applied[10].getVersion().getVersion()).isEqualTo("11");
        assertThat(applied[11].getVersion().getVersion()).isEqualTo("12");

        List<String> orgCols = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns " +
                        "WHERE table_schema = 'verify_v12' AND table_name = 'organizations'",
                String.class
        );
        assertThat(orgCols).contains(
                "legal_name", "industry", "country", "timezone", "contact_email", "activated_at"
        );

        List<String> tokenCols = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns " +
                        "WHERE table_schema = 'verify_v12' AND table_name = 'organization_activation_tokens'",
                String.class
        );
        assertThat(tokenCols).contains(
                "id", "tenant_id", "organization_id", "normalized_email", "display_name",
                "token_hash", "status", "expires_at", "used_at", "created_by_platform_account_id", "created_at"
        );

        Integer fkCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints " +
                        "WHERE table_schema = 'verify_v12' AND table_name = 'organization_activation_tokens' AND constraint_type = 'FOREIGN KEY'",
                Integer.class
        );
        assertThat(fkCount).isEqualTo(2);

        List<String> nullableDepts = jdbcTemplate.queryForList(
                "SELECT is_nullable FROM information_schema.columns " +
                        "WHERE table_schema = 'verify_v12' AND table_name = 'invitations' AND column_name IN ('department_id', 'team_id')",
                String.class
        );
        assertThat(nullableDepts).containsExactly("NO", "NO");
    }
}
