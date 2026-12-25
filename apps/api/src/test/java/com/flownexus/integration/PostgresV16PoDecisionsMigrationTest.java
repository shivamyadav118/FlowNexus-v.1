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
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus?currentSchema=verify_v16_po",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=verify_v16_po",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql"
})
class PostgresV16PoDecisionsMigrationTest {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Flyway flyway;

    @Test
    void freshV1ThroughV16AndV13ToV16UpgradeBackfillAndConstraintsWorkOnPostgres16() {
        var applied = flyway.info().applied();
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "16".equals(m.getVersion().getVersion()));

        // 1. Fresh schema constraint verification: uq_tenant_users_tenant_user_code & chk_org_settings_core_config_status
        UUID t1 = UUID.randomUUID();
        UUID o1 = UUID.randomUUID();
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        String sharedCode = "USR-" + t1.toString().substring(0, 8).toUpperCase();

        jdbcTemplate.update("INSERT INTO organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'Org1', 'ACTIVE', ?, NOW(), NOW())", o1, t1, "ORG-" + t1.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'u1@org1.io', 'hash', 'U1', 'ACTIVE', ?, NOW(), NOW())", u1, t1, o1, sharedCode);

        // Duplicate (tenant_id, user_code) must fail
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'u2@org1.io', 'hash', 'U2', 'ACTIVE', ?, NOW(), NOW())",
                u2, t1, o1, sharedCode))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Invalid core_config_status must fail CHECK constraint
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO organization_settings (tenant_id, organization_id, invitation_expiry_hours, core_config_status, updated_at) VALUES (?, ?, 72, 'INVALID_STATUS', NOW())",
                t1, o1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 2. Supported V13-to-V16 upgrade path in isolated schema verify_upgrade_v16_po
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS verify_upgrade_v16_po CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA verify_upgrade_v16_po");
        Flyway preUpgrade = Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v16_po")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .target("13")
                .load();
        preUpgrade.migrate();

        // Org A: ACTIVE with dept + user -> LEGACY_GRANDFATHERED
        UUID tA = UUID.randomUUID();
        UUID oA = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'ActivePopulated', 'ACTIVE', ?, NOW(), NOW())", oA, tA, "ORG-" + tA.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'DeptA', 'ACTIVE', NOW(), NOW())", UUID.randomUUID(), tA, oA);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'a@a.io', 'h', 'A', 'ACTIVE', ?, NOW(), NOW())", UUID.randomUUID(), tA, oA, "USR-" + tA.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", tA, oA);

        // Org B: ACTIVE with dept but NO users -> NOT_STARTED
        UUID tB = UUID.randomUUID();
        UUID oB = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'ActiveNoUsers', 'ACTIVE', ?, NOW(), NOW())", oB, tB, "ORG-" + tB.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'DeptB', 'ACTIVE', NOW(), NOW())", UUID.randomUUID(), tB, oB);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", tB, oB);

        // Org C: PENDING_ACTIVATION with dept + user -> NOT_STARTED
        UUID tC = UUID.randomUUID();
        UUID oC = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'PendingOrg', 'PENDING_ACTIVATION', ?, NOW(), NOW())", oC, tC, "ORG-" + tC.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'DeptC', 'ACTIVE', NOW(), NOW())", UUID.randomUUID(), tC, oC);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'c@c.io', 'h', 'C', 'ACTIVE', ?, NOW(), NOW())", UUID.randomUUID(), tC, oC, "USR-" + tC.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v16_po.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", tC, oC);

        Flyway fullUpgrade = Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v16_po")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .load();
        fullUpgrade.migrate();

        assertThat(jdbcTemplate.queryForObject("SELECT core_config_status FROM verify_upgrade_v16_po.organization_settings WHERE tenant_id = ?", String.class, tA))
                .isEqualTo("LEGACY_GRANDFATHERED");
        assertThat(jdbcTemplate.queryForObject("SELECT core_config_status FROM verify_upgrade_v16_po.organization_settings WHERE tenant_id = ?", String.class, tB))
                .isEqualTo("NOT_STARTED");
        assertThat(jdbcTemplate.queryForObject("SELECT core_config_status FROM verify_upgrade_v16_po.organization_settings WHERE tenant_id = ?", String.class, tC))
                .isEqualTo("NOT_STARTED");
    }
}
