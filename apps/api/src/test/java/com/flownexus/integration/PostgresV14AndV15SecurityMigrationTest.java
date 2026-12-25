package com.flownexus.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus?currentSchema=verify_v15_sec",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=verify_v15_sec",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql"
})
class PostgresV14AndV15SecurityMigrationTest {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Flyway flyway;

    @Test
    void freshV1ThroughV15AndCompositeFkAndNullsNotDistinctAndUpgradeBackfillWorkOnPostgres16() {
        var applied = flyway.info().applied();
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "14".equals(m.getVersion().getVersion()));
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "15".equals(m.getVersion().getVersion()));
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "16".equals(m.getVersion().getVersion()));

        // Verify composite FK, CHECK constraints, and NULLS NOT DISTINCT in verify_v15_sec
        UUID t1 = UUID.randomUUID();
        UUID o1 = UUID.randomUUID();
        UUID t2 = UUID.randomUUID();
        UUID o2 = UUID.randomUUID();
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        UUID u1 = UUID.randomUUID();
        UUID tur1 = UUID.randomUUID();

        jdbcTemplate.update("INSERT INTO organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'T1', 'ACTIVE', ?, NOW(), NOW())", o1, t1, "ORG-" + t1.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'T2', 'ACTIVE', ?, NOW(), NOW())", o2, t2, "ORG-" + t2.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'D1', 'ACTIVE', NOW(), NOW())", d1, t1, o1);
        jdbcTemplate.update("INSERT INTO departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'D2', 'ACTIVE', NOW(), NOW())", d2, t2, o2);
        jdbcTemplate.update("INSERT INTO tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'u1@t1.io', 'hash', 'U1', 'ACTIVE', ?, NOW(), NOW())", u1, t1, o1, "USR-" + u1.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO tenant_user_roles (id, tenant_id, user_id, role_code, role_id) VALUES (?, ?, ?, 'ROLE_TENANT_DEPT_MANAGER', '10000000-0000-0000-0000-000000000003')", tur1, t1, u1);

        // Cross-tenant department FK must fail
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO tenant_user_role_scopes (id, tenant_id, tenant_user_role_id, scope_status, scope_type, department_id, created_at) VALUES (?, ?, ?, 'ACTIVE', 'DEPARTMENT', ?, NOW())",
                UUID.randomUUID(), t1, tur1, d2))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Same-tenant department scope succeeds
        jdbcTemplate.update(
                "INSERT INTO tenant_user_role_scopes (id, tenant_id, tenant_user_role_id, scope_status, scope_type, department_id, created_at) VALUES (?, ?, ?, 'ACTIVE', 'DEPARTMENT', ?, NOW())",
                UUID.randomUUID(), t1, tur1, d1);

        // Duplicate active DEPARTMENT scope blocked by NULLS NOT DISTINCT index
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO tenant_user_role_scopes (id, tenant_id, tenant_user_role_id, scope_status, scope_type, department_id, created_at) VALUES (?, ?, ?, 'ACTIVE', 'DEPARTMENT', ?, NOW())",
                UUID.randomUUID(), t1, tur1, d1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Distinct TEAM scopes on same assignment must NOT conflict
        UUID team1 = UUID.randomUUID();
        UUID team2 = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO teams (id, tenant_id, department_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'Team1', 'ACTIVE', NOW(), NOW())", team1, t1, d1);
        jdbcTemplate.update("INSERT INTO teams (id, tenant_id, department_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'Team2', 'ACTIVE', NOW(), NOW())", team2, t1, d1);
        jdbcTemplate.update("INSERT INTO tenant_user_role_scopes (id, tenant_id, tenant_user_role_id, scope_status, scope_type, team_id, created_at) VALUES (?, ?, ?, 'ACTIVE', 'TEAM', ?, NOW())", UUID.randomUUID(), t1, tur1, team1);
        jdbcTemplate.update("INSERT INTO tenant_user_role_scopes (id, tenant_id, tenant_user_role_id, scope_status, scope_type, team_id, created_at) VALUES (?, ?, ?, 'ACTIVE', 'TEAM', ?, NOW())", UUID.randomUUID(), t1, tur1, team2);

        // Upgrade path test in isolated schema verify_upgrade_v15
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS verify_upgrade_v15 CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA verify_upgrade_v15");
        Flyway preUpgrade = Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v15")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .target("13")
                .load();
        preUpgrade.migrate();

        UUID ut = UUID.randomUUID();
        UUID uo = UUID.randomUUID();
        UUID ud = UUID.randomUUID();
        UUID uuAdmin = UUID.randomUUID();
        UUID uuAmb = UUID.randomUUID();
        UUID turAdmin = UUID.randomUUID();
        UUID turAmb = UUID.randomUUID();

        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'UpOrg', 'ACTIVE', ?, NOW(), NOW())", uo, ut, "ORG-" + ut.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'UpDept', 'ACTIVE', NOW(), NOW())", ud, ut, uo);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'a@up.io', 'h', 'A', 'ACTIVE', ?, NOW(), NOW())", uuAdmin, ut, uo, "USR-" + uuAdmin.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'b@up.io', 'h', 'B', 'ACTIVE', ?, NOW(), NOW())", uuAmb, ut, uo, "USR-" + uuAmb.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.tenant_user_roles (id, tenant_id, user_id, role_code, role_id) VALUES (?, ?, ?, 'ROLE_TENANT_ORG_ADMIN', '10000000-0000-0000-0000-000000000002')", turAdmin, ut, uuAdmin);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.tenant_user_roles (id, tenant_id, user_id, role_code, role_id, department_id) VALUES (?, ?, ?, 'ROLE_TENANT_EMPLOYEE', '10000000-0000-0000-0000-000000000004', NULL)", turAmb, ut, uuAmb);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", ut, uo);

        UUID utEmpty = UUID.randomUUID();
        UUID uoEmpty = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'EmptyOrg', 'PENDING_ACTIVATION', ?, NOW(), NOW())", uoEmpty, utEmpty, "ORG-" + utEmpty.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v15.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", utEmpty, uoEmpty);

        Flyway fullUpgrade = Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v15")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .load();
        fullUpgrade.migrate();

        String adminScopeStatus = jdbcTemplate.queryForObject("SELECT scope_status FROM verify_upgrade_v15.tenant_user_role_scopes WHERE tenant_user_role_id = ?", String.class, turAdmin);
        String adminScopeType = jdbcTemplate.queryForObject("SELECT scope_type FROM verify_upgrade_v15.tenant_user_role_scopes WHERE tenant_user_role_id = ?", String.class, turAdmin);
        String ambScopeStatus = jdbcTemplate.queryForObject("SELECT scope_status FROM verify_upgrade_v15.tenant_user_role_scopes WHERE tenant_user_role_id = ?", String.class, turAmb);
        String ambScopeType = jdbcTemplate.queryForObject("SELECT scope_type FROM verify_upgrade_v15.tenant_user_role_scopes WHERE tenant_user_role_id = ?", String.class, turAmb);

        assertThat(adminScopeStatus).isEqualTo("ACTIVE");
        assertThat(adminScopeType).isEqualTo("ORGANIZATION");
        assertThat(ambScopeStatus).isEqualTo("PENDING_SCOPE_REVIEW");
        assertThat(ambScopeType).isNull();

        String upCoreStatus = jdbcTemplate.queryForObject("SELECT core_config_status FROM verify_upgrade_v15.organization_settings WHERE tenant_id = ?", String.class, ut);
        String emptyCoreStatus = jdbcTemplate.queryForObject("SELECT core_config_status FROM verify_upgrade_v15.organization_settings WHERE tenant_id = ?", String.class, utEmpty);
        assertThat(upCoreStatus).isEqualTo("LEGACY_GRANDFATHERED");
        assertThat(emptyCoreStatus).isEqualTo("NOT_STARTED");
    }
}
