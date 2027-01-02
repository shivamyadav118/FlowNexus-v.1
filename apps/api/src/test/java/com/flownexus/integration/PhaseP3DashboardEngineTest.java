package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseP3DashboardEngineTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtTokenService jwtTokenService;

    private record OrgFixture(UUID orgId, UUID tenantId, String adminToken) {}

    private OrgFixture createActiveOrg(String suffix) throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "P3 Org " + suffix, OrganizationStatus.ACTIVE, Instant.now()));
        String token = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantId, orgId, "admin-" + suffix + "@p3.test", "Admin@12345!");
        UUID adminId = userRepo.findByTenantId(tenantId).get(0).getId();
        UUID roleId = userRoleRepo.findByTenantIdAndUserId(tenantId, adminId).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, roleId, adminId, Instant.now()));
        return new OrgFixture(orgId, tenantId, token);
    }

    @Test
    void spiProvidersServeWidgetsWithPermissionFilteringAndTenantIsolation() throws Exception {
        OrgFixture orgA = createActiveOrg("a");
        OrgFixture orgB = createActiveOrg("b");

        // Verify all 3 P-3 SPI providers registered
        mockMvc.perform(get("/api/v1/dashboards/widget-types")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("ORG_STRUCTURE_KPI")))
                .andExpect(jsonPath("$", hasItem("WORKFLOW_KPI")))
                .andExpect(jsonPath("$", hasItem("SLA_COMPLIANCE_KPI")));

        // Create dashboard & add public + permission-gated widgets
        MvcResult dashRes = mockMvc.perform(post("/api/v1/dashboards")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Ops Board", "description", "SPI"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID dashId = UUID.fromString(objectMapper.readTree(dashRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/dashboards/" + dashId + "/widgets")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "widgetType", "ORG_STRUCTURE_KPI", "title", "Org KPI", "positionOrder", 1))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/dashboards/" + dashId + "/widgets")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "widgetType", "SLA_COMPLIANCE_KPI", "title", "Admin SLA",
                                "positionOrder", 2, "requiredPermission", "ORG_EMPLOYEE_MANAGE"))))
                .andExpect(status().isCreated());

        // Org Admin sees both widgets
        mockMvc.perform(get("/api/v1/dashboards/" + dashId + "/data")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        // Employee without ORG_EMPLOYEE_MANAGE sees only the public widget (permission-aware filtering)
        UUID empId = UUID.randomUUID();
        TenantUser emp = new TenantUser(empId, orgA.tenantId(), orgA.orgId(), "emp@p3.test",
                passwordEncoder.encode("Emp@123!"), "Emp", TenantUserStatus.ACTIVE, Instant.now());
        emp.markEmailVerified(Instant.now());
        userRepo.save(emp);
        String empToken = jwtTokenService.issueTenantToken(
                empId, orgA.tenantId(), orgA.orgId(), "emp@p3.test", Set.of("ROLE_TENANT_EMPLOYEE"), emp.getTokenVersion()).token();

        mockMvc.perform(get("/api/v1/dashboards/" + dashId + "/data")
                        .header("Authorization", "Bearer " + empToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].widgetType").value("ORG_STRUCTURE_KPI"));

        // Cross-tenant query -> 404
        mockMvc.perform(get("/api/v1/dashboards/" + dashId + "/data")
                        .header("Authorization", "Bearer " + orgB.adminToken()))
                .andExpect(status().isNotFound());
    }
}
