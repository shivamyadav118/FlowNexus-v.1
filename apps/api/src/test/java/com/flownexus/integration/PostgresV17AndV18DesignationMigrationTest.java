package com.flownexus.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus?currentSchema=verify_v18_desig",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=verify_v18_desig",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql"
})
class PostgresV17AndV18DesignationMigrationTest {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Flyway flyway;

    @Test
    void freshV1ThroughV18AndV13ToV18UpgradeAndPgExclusionConstraintsWorkOnPostgres16() {
        var applied = flyway.info().applied();
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "17".equals(m.getVersion().getVersion()));
        assertThat(applied).anyMatch(m -> m.getVersion() != null && "18".equals(m.getVersion().getVersion()));

        UUID t1 = UUID.randomUUID();
        UUID o1 = UUID.randomUUID();
        UUID t2 = UUID.randomUUID();
        UUID o2 = UUID.randomUUID();
        UUID u1 = UUID.randomUUID();
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        UUID dept1 = UUID.randomUUID();
        UUID team1 = UUID.randomUUID();

        String sfx1 = t1.toString().substring(0, 6).toUpperCase();
        String sfx2 = t2.toString().substring(0, 6).toUpperCase();

        jdbcTemplate.update("INSERT INTO organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'Org1', 'ACTIVE', ?, NOW(), NOW())", o1, t1, "ORG-" + sfx1);
        jdbcTemplate.update("INSERT INTO organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'Org2', 'ACTIVE', ?, NOW(), NOW())", o2, t2, "ORG-" + sfx2);
        jdbcTemplate.update("INSERT INTO departments (id, tenant_id, organization_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'Dept1', 'ACTIVE', NOW(), NOW())", dept1, t1, o1);
        jdbcTemplate.update("INSERT INTO teams (id, tenant_id, department_id, name, status, created_at, updated_at) VALUES (?, ?, ?, 'Team1', 'ACTIVE', NOW(), NOW())", team1, t1, dept1);
        jdbcTemplate.update("INSERT INTO tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, ?, 'h', 'U1', 'ACTIVE', ?, NOW(), NOW())",
                u1, t1, o1, "u1-" + sfx1 + "@t1.io", "USR-" + sfx1 + "01");

        jdbcTemplate.update("INSERT INTO designations (id, tenant_id, code, name, level_order, status, created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'ACTIVE', NOW(), NOW())",
                d1, t1, "ENG_SR_" + sfx1, "Senior Engineer " + sfx1);
        jdbcTemplate.update("INSERT INTO designations (id, tenant_id, code, name, level_order, status, created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'ACTIVE', NOW(), NOW())",
                d2, t2, "ENG_SR_" + sfx2, "Senior Engineer " + sfx2);

        // 1. Invalid code format rejected by chk_designations_code_format
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO designations (id, tenant_id, code, name, level_order, status, created_at, updated_at) VALUES (?, ?, 'bad code!', 'Bad', 0, 'ACTIVE', NOW(), NOW())",
                UUID.randomUUID(), t1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 2. Case-insensitive name uniqueness rejected by uq_designations_tenant_name_ci
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO designations (id, tenant_id, code, name, level_order, status, created_at, updated_at) VALUES (?, ?, ?, ?, 2, 'ACTIVE', NOW(), NOW())",
                UUID.randomUUID(), t1, "ENG_2_" + sfx1, "senior engineer " + sfx1.toLowerCase()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 3. Cross-tenant composite FK rejected on tenant_users, invitations, and employee_designation_history
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE tenant_users SET designation_id = ? WHERE id = ? AND tenant_id = ?", d2, u1, t1))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO invitations (id, tenant_id, organization_id, normalized_email, display_name, department_id, team_id, role_code, token_hash, status, expires_at, invited_by, designation_id, created_at, updated_at) VALUES (?, ?, ?, 'inv@t1.io', 'Inv', ?, ?, 'ROLE_TENANT_EMPLOYEE', ?, 'PENDING', NOW() + INTERVAL '1 day', ?, ?, NOW(), NOW())",
                UUID.randomUUID(), t1, o1, dept1, team1, "tok-" + sfx1, u1, d2))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO employee_designation_history (id, tenant_id, user_id, designation_id, valid_from, valid_to, changed_by) VALUES (?, ?, ?, ?, NOW(), NULL, ?)",
                UUID.randomUUID(), t1, u1, d2, u1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 4. Duplicate open history row (valid_to IS NULL) rejected by uq_emp_desig_history_current
        jdbcTemplate.update(
                "INSERT INTO employee_designation_history (id, tenant_id, user_id, designation_id, valid_from, valid_to, changed_by) VALUES (?, ?, ?, ?, '2026-01-01T00:00:00Z', NULL, ?)",
                UUID.randomUUID(), t1, u1, d1, u1);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO employee_designation_history (id, tenant_id, user_id, designation_id, valid_from, valid_to, changed_by) VALUES (?, ?, ?, ?, '2026-01-02T00:00:00Z', NULL, ?)",
                UUID.randomUUID(), t1, u1, d1, u1))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 5. Overlapping closed interval rejected by btree_gist ex_edh_no_overlap (SQLSTATE 23P01)
        UUID u2 = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, ?, 'h', 'U2', 'ACTIVE', ?, NOW(), NOW())",
                u2, t1, o1, "u2-" + sfx1 + "@t1.io", "USR-" + sfx1 + "02");
        jdbcTemplate.update(
                "INSERT INTO employee_designation_history (id, tenant_id, user_id, designation_id, valid_from, valid_to, changed_by) VALUES (?, ?, ?, ?, '2026-01-01T00:00:00Z', '2026-01-10T00:00:00Z', ?)",
                UUID.randomUUID(), t1, u2, d1, u1);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO employee_designation_history (id, tenant_id, user_id, designation_id, valid_from, valid_to, changed_by) VALUES (?, ?, ?, ?, '2026-01-05T00:00:00Z', '2026-01-15T00:00:00Z', ?)",
                UUID.randomUUID(), t1, u2, d1, u1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> {
                    Throwable root = ex.getCause();
                    while (root != null && !(root instanceof SQLException)) {
                        root = root.getCause();
                    }
                    assertThat(root).isInstanceOf(SQLException.class);
                    assertThat(((SQLException) root).getSQLState()).isEqualTo("23P01");
                });

        // 6. V13-to-V18 upgrade path in verify_upgrade_v18_desig
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS verify_upgrade_v18_desig CASCADE");
        jdbcTemplate.execute("CREATE SCHEMA verify_upgrade_v18_desig");
        Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v18_desig")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .target("13")
                .load()
                .migrate();

        UUID ut = UUID.randomUUID();
        UUID uo = UUID.randomUUID();
        UUID uu = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO verify_upgrade_v18_desig.organizations (id, tenant_id, name, status, org_code, created_at, updated_at) VALUES (?, ?, 'UpOrg', 'ACTIVE', ?, NOW(), NOW())",
                uo, ut, "ORG-" + ut.toString().substring(0, 6));
        jdbcTemplate.update("INSERT INTO verify_upgrade_v18_desig.organization_settings (tenant_id, organization_id, invitation_expiry_hours, updated_at) VALUES (?, ?, 72, NOW())", ut, uo);
        jdbcTemplate.update("INSERT INTO verify_upgrade_v18_desig.tenant_users (id, tenant_id, organization_id, normalized_email, password_hash, display_name, status, user_code, created_at, updated_at) VALUES (?, ?, ?, 'u@up.io', 'h', 'U', 'ACTIVE', ?, NOW(), NOW())",
                uu, ut, uo, "USR-" + uu.toString().substring(0, 6));

        Flyway.configure()
                .dataSource("jdbc:postgresql://localhost:5432/flownexus", "flownexus", "flownexus")
                .schemas("verify_upgrade_v18_desig")
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .load()
                .migrate();

        Boolean desigEnabled = jdbcTemplate.queryForObject("SELECT designation_enabled FROM verify_upgrade_v18_desig.organization_settings WHERE tenant_id = ?", Boolean.class, ut);
        Long cfgVersion = jdbcTemplate.queryForObject("SELECT core_config_version FROM verify_upgrade_v18_desig.organization_settings WHERE tenant_id = ?", Long.class, ut);
        UUID userDesigId = jdbcTemplate.queryForObject("SELECT designation_id FROM verify_upgrade_v18_desig.tenant_users WHERE id = ?", UUID.class, uu);

        assertThat(desigEnabled).isFalse();
        assertThat(cfgVersion).isEqualTo(1L);
        assertThat(userDesigId).isNull();
    }
}
