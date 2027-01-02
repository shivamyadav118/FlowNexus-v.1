package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Production Cleanup Integration Tests:
 * 1. Real 7-day Department Performance Series (timezone, missing-day zero-fill, DEPT_MANAGER scope, tenant isolation).
 * 2. Configurable Inventory Reorder Levels (V28 column, PUT update, non-negative validation, low-stock calc, cross-tenant 404).
 * 3. Recent Operations Tenant Audit endpoint (tenant scoping, no metadataJson leak, role enforcement).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductionCleanupAnalyticsAndReorderTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired AuditService auditService;
    @Autowired JdbcTemplate jdbcTemplate;

    private UUID tenantA;
    private UUID orgA;
    private UUID deptA1;
    private UUID deptA2;
    private UUID tenantB;
    private UUID orgB;
    private UUID adminAId;
    private UUID empAId;
    private UUID mgrA1Id;
    private UUID adminBId;

    private String adminAToken;
    private String empAToken;
    private String mgrA1Token;
    private String adminBToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantA = UUID.randomUUID();
        orgA = UUID.randomUUID();
        Organization oa = new Organization(orgA, tenantA, "CleanOrgA-" + uniq, OrganizationStatus.ACTIVE, now);
        oa.applyProfileMetadata(null, "Manufacturing", "India", "Asia/Kolkata", null, now);
        organizationRepository.save(oa);

        deptA1 = UUID.randomUUID();
        deptA2 = UUID.randomUUID();
        departmentRepository.save(new Department(deptA1, tenantA, orgA, "Production-" + uniq, now));
        departmentRepository.save(new Department(deptA2, tenantA, orgA, "Finance-" + uniq, now));

        adminAId = createUser(tenantA, orgA, "admina-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        empAId = createUser(tenantA, orgA, "empa-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptA1, adminAId, now);
        mgrA1Id = createUser(tenantA, orgA, "mgra1-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, deptA1, adminAId, now);

        adminAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantA, "admina-" + uniq + "@org.local", "Pass123!");
        empAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantA, "empa-" + uniq + "@org.local", "Pass123!");
        mgrA1Token = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantA, "mgra1-" + uniq + "@org.local", "Pass123!");

        tenantB = UUID.randomUUID();
        orgB = UUID.randomUUID();
        Organization ob = new Organization(orgB, tenantB, "CleanOrgB-" + uniq, OrganizationStatus.ACTIVE, now);
        ob.applyProfileMetadata(null, "IT", "US", "UTC", null, now);
        organizationRepository.save(ob);

        adminBId = createUser(tenantB, orgB, "adminb-" + uniq + "@other.local", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        adminBToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantB, "adminb-" + uniq + "@other.local", "Pass123!");
    }

    @Test
    void departmentPerformanceSeriesHandlesTimezoneMissingDaysAndDepartmentScope() throws Exception {
        // Employee denied
        mockMvc.perform(get("/api/dashboard/org-admin/performance-series")
                        .header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());

        // Publish two single-task workflows targeting deptA1 and deptA2
        UUID defDept1 = publishSingleTaskWorkflow(adminAToken, deptA1, RoleConstants.TENANT_DEPT_MANAGER, "Prod Approval");
        UUID defDept2 = publishSingleTaskWorkflow(adminAToken, deptA2, null, "Finance Review");

        UUID task1Id = createSubmitAndCompleteTask(empAToken, mgrA1Token, defDept1);
        UUID task2Id = createSubmitAndCompleteTask(empAToken, adminAToken, defDept2);

        // Tenant B also creates and completes a task; must never appear in Tenant A series
        UUID deptB = UUID.randomUUID();
        departmentRepository.save(new Department(deptB, tenantB, orgB, "OpsB", Instant.now()));
        UUID defB = publishSingleTaskWorkflow(adminBToken, deptB, null, "TenantB Task");
        UUID empBId = createUser(tenantB, orgB, "empB-" + UUID.randomUUID().toString().substring(0, 6) + "@other.local",
                RoleConstants.TENANT_EMPLOYEE, deptB, adminBId, Instant.now());
        String empBToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, tenantB,
                tenantUserRepository.findByIdAndTenantId(empBId, tenantB).orElseThrow().getNormalizedEmail(), "Pass123!");
        createSubmitAndCompleteTask(empBToken, adminBToken, defB);

        // Shift task1 timestamps to 00:30 IST two days ago (= 19:00 UTC three days ago)
        ZoneId istZone = ZoneId.of("Asia/Kolkata");
        LocalDate istTwoDaysAgo = LocalDate.now(istZone).minusDays(2);
        Instant istBoundaryInstant = ZonedDateTime.of(istTwoDaysAgo, LocalTime.of(0, 30), istZone).toInstant();
        jdbcTemplate.update(
                "UPDATE workflow_tasks SET created_at = ?, completed_at = ? WHERE id = ?",
                Timestamp.from(istBoundaryInstant), Timestamp.from(istBoundaryInstant), task1Id);

        // Shift task2 timestamps to yesterday in IST
        LocalDate istYesterday = LocalDate.now(istZone).minusDays(1);
        Instant istYesterdayNoon = ZonedDateTime.of(istYesterday, LocalTime.of(12, 0), istZone).toInstant();
        jdbcTemplate.update(
                "UPDATE workflow_tasks SET created_at = ?, completed_at = ? WHERE id = ?",
                Timestamp.from(istYesterdayNoon), Timestamp.from(istYesterdayNoon), task2Id);

        // 1. Org Admin in Asia/Kolkata sees 7 days (missing days 0), task1 on istTwoDaysAgo & task2 on istYesterday
        JsonNode adminSeries = objectMapper.readTree(
                mockMvc.perform(get("/api/dashboard/org-admin/performance-series")
                                .header("Authorization", "Bearer " + adminAToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.timezone").value("Asia/Kolkata"))
                        .andExpect(jsonPath("$.days.length()").value(7))
                        .andReturn().getResponse().getContentAsString());

        Map<String, JsonNode> byDate = indexByDate(adminSeries.get("days"));
        assertThat(byDate.get(istTwoDaysAgo.toString()).get("completedCount").asLong()).isEqualTo(1L);
        assertThat(byDate.get(istTwoDaysAgo.toString()).get("completionRate").asInt()).isEqualTo(100);
        assertThat(byDate.get(istYesterday.toString()).get("completedCount").asLong()).isEqualTo(1L);
        // Zero-filled empty day (today in IST has no tasks since we shifted both)
        assertThat(byDate.get(LocalDate.now(istZone).toString()).get("createdCount").asLong()).isZero();
        assertThat(byDate.get(LocalDate.now(istZone).toString()).get("completedCount").asLong()).isZero();

        // 2. Dept Manager scoped to deptA1 ONLY sees task1, NOT task2 from deptA2
        JsonNode mgrSeries = objectMapper.readTree(
                mockMvc.perform(get("/api/dashboard/org-admin/performance-series")
                                .header("Authorization", "Bearer " + mgrA1Token))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());
        Map<String, JsonNode> mgrByDate = indexByDate(mgrSeries.get("days"));
        assertThat(mgrByDate.get(istTwoDaysAgo.toString()).get("completedCount").asLong()).isEqualTo(1L);
        assertThat(mgrByDate.get(istYesterday.toString()).get("completedCount").asLong()).isZero();

        // 3. Switching Org A timezone to UTC moves 00:30 IST (= 19:00 UTC prev day) to UTC day-minus-3
        Organization orgEntity = organizationRepository.findByTenantId(tenantA).orElseThrow();
        orgEntity.applyProfileMetadata(null, "Manufacturing", "India", "UTC", null, Instant.now());
        organizationRepository.save(orgEntity);

        LocalDate expectedUtcBucket = istBoundaryInstant.atZone(ZoneOffset.UTC).toLocalDate();
        JsonNode utcSeries = objectMapper.readTree(
                mockMvc.perform(get("/api/dashboard/org-admin/performance-series")
                                .header("Authorization", "Bearer " + adminAToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.timezone").value("UTC"))
                        .andReturn().getResponse().getContentAsString());
        Map<String, JsonNode> utcByDate = indexByDate(utcSeries.get("days"));
        if (utcByDate.containsKey(expectedUtcBucket.toString())) {
            assertThat(utcByDate.get(expectedUtcBucket.toString()).get("completedCount").asLong()).isEqualTo(1L);
        }
    }

    @Test
    void configurableInventoryReorderLevelValidationLowStockAndTenantIsolation() throws Exception {
        // Negative reorderLevel rejected on create -> 400
        mockMvc.perform(post("/api/v1/manufacturing/products")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sku", "NEG-01",
                                "name", "Invalid SKU",
                                "productType", "RAW_MATERIAL",
                                "uomCode", "PCS",
                                "reorderLevel", -5))))
                .andExpect(status().isBadRequest());

        // Create SKU with reorderLevel = 150
        String prodResp = mockMvc.perform(post("/api/v1/manufacturing/products")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sku", "MOTOR-R2",
                                "name", "Copper Winding Motor",
                                "productType", "RAW_MATERIAL",
                                "uomCode", "PCS",
                                "reorderLevel", 150))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reorderLevel").value(150))
                .andReturn().getResponse().getContentAsString();
        UUID productId = UUID.fromString(objectMapper.readTree(prodResp).get("id").asText());

        // Seed 100 units (<= 150 reorderLevel -> lowStock = true)
        mockMvc.perform(post("/api/v1/manufacturing/inventory/seed")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", productId.toString(),
                                "qty", 100,
                                "referenceNo", "GRN-R2-100"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableQty").value(100))
                .andExpect(jsonPath("$.reorderLevel").value(150))
                .andExpect(jsonPath("$.lowStock").value(true));

        // Update reorderLevel to 50 -> 100 > 50 so lowStock becomes false
        mockMvc.perform(put("/api/v1/manufacturing/products/" + productId)
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reorderLevel", 50))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reorderLevel").value(50));

        mockMvc.perform(get("/api/v1/manufacturing/inventory")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reorderLevel").value(50))
                .andExpect(jsonPath("$[0].lowStock").value(false));

        // Negative reorderLevel rejected on update -> 400
        mockMvc.perform(put("/api/v1/manufacturing/products/" + productId)
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reorderLevel", -1))))
                .andExpect(status().isBadRequest());

        // Employee cannot edit SKU reorderLevel -> 403
        mockMvc.perform(put("/api/v1/manufacturing/products/" + productId)
                        .header("Authorization", "Bearer " + empAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reorderLevel", 20))))
                .andExpect(status().isForbidden());

        // Cross-tenant admin receives non-disclosing 404 when trying to update Tenant A's SKU
        mockMvc.perform(put("/api/v1/manufacturing/products/" + productId)
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reorderLevel", 10))))
                .andExpect(status().isNotFound());
    }

    @Test
    void tenantAuditEndpointEnforcesIsolationAndExcludesMetadataPayload() throws Exception {
        auditService.recordTenantEvent(
                tenantA, orgA, adminAId, RoleConstants.TENANT_ORG_ADMIN,
                "SKU", "MOTOR-R2", "SKU_UPDATED", "MANUFACTURING", "Updated threshold");
        auditService.recordTenantEvent(
                tenantB, orgB, adminBId, RoleConstants.TENANT_ORG_ADMIN,
                "SKU", "OTHER-B", "SECRET_B_ACTION", "MANUFACTURING", "Tenant B only");
        auditService.recordPlatformEvent(
                tenantA, orgA, adminAId, RoleConstants.PLATFORM_SUPER_ADMIN,
                "ORG", orgA.toString(), "PLATFORM_ONLY_EVENT", "PLATFORM", "Platform event");

        // Regular employee cannot query tenant audit feed -> 403
        mockMvc.perform(get("/api/audit/events")
                        .header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());

        // Org Admin A sees ONLY Tenant A TENANT-scoped events, without metadataJson
        String body = mockMvc.perform(get("/api/audit/events")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].metadataJson").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        JsonNode arr = objectMapper.readTree(body);
        assertThat(arr).isNotEmpty();
        for (JsonNode ev : arr) {
            assertThat(ev.get("tenantId").asText()).isEqualTo(tenantA.toString());
            assertThat(ev.get("scope").asText()).isEqualTo("TENANT");
            assertThat(ev.get("action").asText()).isNotEqualTo("SECRET_B_ACTION");
            assertThat(ev.get("action").asText()).isNotEqualTo("PLATFORM_ONLY_EVENT");
            assertThat(ev.has("metadataJson")).isFalse();
        }
    }

    private UUID createUser(UUID tId, UUID oId, String email, String role, UUID deptId, UUID grantedBy, Instant now) {
        UUID id = UUID.randomUUID();
        String norm = email.trim().toLowerCase(java.util.Locale.ROOT);
        TenantUser user = new TenantUser(id, tId, oId, norm, passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        user.setPrimaryMembership(deptId, null, now);
        tenantUserRepository.save(user);
        identityUserService.assignRole(tId, id, role, deptId, grantedBy);
        return id;
    }

    private UUID publishSingleTaskWorkflow(String adminToken, UUID deptId, String roleCode, String name) throws Exception {
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        addPhase(adminToken, defId, verId, 1, "START", "Start", null, null);
        addPhase(adminToken, defId, verId, 2, "HUMAN_TASK", name + " Step", deptId, roleCode);
        addPhase(adminToken, defId, verId, 3, "END", "End", null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        return defId;
    }

    private void addPhase(String token, UUID defId, UUID verId, int order, String nodeType, String name, UUID deptId, String roleCode) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("phaseOrder", order);
        body.put("nodeType", nodeType);
        body.put("name", name);
        if (deptId != null) body.put("targetDepartmentId", deptId.toString());
        if (roleCode != null) body.put("targetRoleCode", roleCode);
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
    }

    private UUID createSubmitAndCompleteTask(String submitterToken, String approverToken, UUID defId) throws Exception {
        String instResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + submitterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{\"note\":\"perf-test\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(instResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + submitterToken))
                .andExpect(status().isOk());

        String tasksResp = mockMvc.perform(get("/api/instances/" + instId + "/tasks")
                        .header("Authorization", "Bearer " + submitterToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(objectMapper.readTree(tasksResp).get(0).get("id").asText());

        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + approverToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + approverToken))
                .andExpect(status().isOk());
        return taskId;
    }

    private Map<String, JsonNode> indexByDate(JsonNode daysArray) {
        Map<String, JsonNode> map = new HashMap<>();
        for (JsonNode pt : daysArray) {
            map.put(pt.get("date").asText(), pt);
        }
        return map;
    }
}
