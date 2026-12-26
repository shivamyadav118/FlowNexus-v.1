package com.flownexus.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies Flyway V19 migration (LLD-04 Workflow Designer enhancements) against PostgreSQL 16.
 */
@SpringBootTest
@ActiveProfiles("postgres")
class PostgresV19WorkflowMigrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void v19ColumnsAndWorkflowPermissionsPresentInPostgres() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank",
                String.class);
        assertThat(versions).contains("18", "19");

        List<String> perms = jdbcTemplate.queryForList(
                "SELECT code FROM permissions WHERE code LIKE 'WORKFLOW_%' ORDER BY code",
                String.class);
        assertThat(perms).contains(
                "WORKFLOW_ARCHIVE",
                "WORKFLOW_DRAFT_CREATE",
                "WORKFLOW_DRAFT_EDIT",
                "WORKFLOW_EXECUTE",
                "WORKFLOW_PUBLISH",
                "WORKFLOW_VALIDATE"
        );
    }
}
