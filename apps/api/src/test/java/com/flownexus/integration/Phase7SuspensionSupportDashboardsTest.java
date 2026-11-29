package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 7 Integration Tests — Organization Suspension/Reactivation Recovery,
 * Controlled Support Access (Normal + Emergency), and Role-Aware Dashboards.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase7SuspensionSupportDashboardsTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PlatformAccountRepository platformAccountRepository;
    @Autowired PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;

    private UUID tenantId;
    private UUID orgId;
    private String superAdminToken;
    private String orgAdminToken;
    private String employeeToken;
    private UUID publishedDefId;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID superId = UUID.randomUUID();
        String superEmail = "super-" + uniq + "@platform.local";
        platformAccountRepository.save(new PlatformAccount(
                superId, superEmail, passwordEncoder.encode("SuperSecret1!"), "Super Admin", "ACTIVE", now));
        platformRoleAssignmentRepository.save(new PlatformRoleAssignment(
                UUID.randomUUID(), superId, RoleConstants.PLATFORM_SUPER_ADMIN, now));

        superAdminToken = objectMapper.readTree(
                mockMvc.perform(post("/api/platform/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "email", superEmail, "password", "SuperSecret1!"))))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("accessToken").asText();

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "P7Org-" + uniq, OrganizationStatus.ACTIVE, now));

        createTenantUser("admin-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, now);
        createTenantUser("emp-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, now);

        orgAdminToken = loginTenant("admin-" + uniq + "@org.local");
        employeeToken = loginTenant("emp-" + uniq + "@org.local");

        // Publish a workflow
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "P7 WF"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        publishedDefId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());
        UUID verId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(get("/api/workflows/" + publishedDefId + "/versions")
                                .header("Authorization", "Bearer " + employeeToken))
                        .andReturn().getResponse().getContentAsString()).get(0).get("id").asText());

        addPhase(publishedDefId, verId, 1, "START", "Start");
        addPhase(publishedDefId, verId, 2, "APPROVAL", "Approval");
        addPhase(publishedDefId, verId, 3, "END", "End");
        mockMvc.perform(post("/api/workflows/" + publishedDefId + "/publish")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk());
    }

    @Test
    void orgSuspensionPausesActiveInstancesAndReactivationSupportsLinkedRestart() throws Exception {
        // Employee starts an instance -> IN_PROGRESS
        String instResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", publishedDefId.toString(),
                                "formDataJson", "{\"item\":\"laptop\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(instResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // Super Admin suspends org -> existing tenant token blocked (401), instance paused
        mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/suspend")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Billing hold"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/instances/" + instId)
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isUnauthorized());

        // Super Admin reactivates org -> Org Admin lists paused instances and resolves with RESTART_EXPIRED
        mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/activate")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Resolved"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/instances/paused")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(instId.toString()))
                .andExpect(jsonPath("$[0].pausedDuringSuspension").value(true));

        mockMvc.perform(post("/api/instances/" + instId + "/resolve-suspension")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("resolution", "RESTART_EXPIRED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.linkedPreviousInstanceId").value(instId.toString()));
    }

    @Test
    void supportAccessNormalRequiresOrgApprovalAndEmergencyRequiresIncidentAndAuditReview() throws Exception {
        // 1. Normal support access: Super Admin requests -> cannot read until Org Admin approves
        String reqResp = mockMvc.perform(post("/api/platform/support-access/request")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "reason", "Investigate stuck task",
                                "durationHours", 2))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_ORG_APPROVAL"))
                .andReturn().getResponse().getContentAsString();
        UUID sessionId = UUID.fromString(objectMapper.readTree(reqResp).get("id").asText());

        // Blocked before Org Admin approval -> 403
        mockMvc.perform(get("/api/platform/support-access/" + sessionId + "/tenant-summary")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isForbidden());

        // Org Admin approves -> ACTIVE -> read succeeds
        mockMvc.perform(post("/api/support-access/" + sessionId + "/approve")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get("/api/platform/support-access/" + sessionId + "/tenant-summary")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()));

        // Org Admin revokes -> blocked again
        mockMvc.perform(post("/api/support-access/" + sessionId + "/revoke")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"));

        mockMvc.perform(get("/api/platform/support-access/" + sessionId + "/tenant-summary")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isForbidden());

        // 2. Emergency support access: requires incidentReference
        mockMvc.perform(post("/api/platform/support-access/emergency")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "incidentReference", "",
                                "reason", "Outage",
                                "durationHours", 1))))
                .andExpect(status().isBadRequest());

        String emergResp = mockMvc.perform(post("/api/platform/support-access/emergency")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "incidentReference", "INC-9001",
                                "reason", "P1 workflow deadlock",
                                "durationHours", 1))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.incidentReference").value("INC-9001"))
                .andReturn().getResponse().getContentAsString();
        UUID emergId = UUID.fromString(objectMapper.readTree(emergResp).get("id").asText());

        mockMvc.perform(post("/api/platform/support-access/" + emergId + "/review-audit")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditReviewedAt").isNotEmpty());
    }

    @Test
    void roleAwareDashboardEndpointsEnforceVisibilityBoundaries() throws Exception {
        // Super Admin dashboard: allowed for Super Admin, denied for Org Admin
        mockMvc.perform(get("/api/platform/dashboard/summary")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOrganizations").isNumber());

        mockMvc.perform(get("/api/platform/dashboard/summary")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isForbidden());

        // Org Admin dashboard: allowed for Org Admin, denied for Employee & Super Admin
        mockMvc.perform(get("/api/dashboard/org-admin")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployees").value(2));

        mockMvc.perform(get("/api/dashboard/org-admin")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        // Employee dashboard: allowed for Employee
        mockMvc.perform(get("/api/dashboard/employee")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myDrafts").isNumber());
    }

    private void createTenantUser(String email, String role, Instant now) {
        UUID id = UUID.randomUUID();
        tenantUserRepository.save(new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, role));
    }

    private String loginTenant(String email) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "email", email, "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    private void addPhase(UUID defId, UUID versionId, int order, String nodeType, String name) throws Exception {
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", order, "nodeType", nodeType, "name", name))))
                .andExpect(status().isCreated());
    }
}
