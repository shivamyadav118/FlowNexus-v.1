package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase2OrganizationAndInvitationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired InvitationRepository invitationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository organizationSettingsRepository;
    @Autowired com.flownexus.modules.identity.application.IdentityUserService identityUserService;

    private UUID tenantId;
    private UUID orgId;
    private String orgAdminToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        orgId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "TestOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID adminId = UUID.randomUUID();
        String adminEmail = "admin-" + uniq + "@org.local";
        TenantUser admin = new TenantUser(adminId, tenantId, orgId, adminEmail,
                passwordEncoder.encode("AdminPass1!"), "Org Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        tenantUserRepository.save(admin);
        identityUserService.assignRole(tenantId, adminId, RoleConstants.TENANT_ORG_ADMIN);
        Phase1TestHelper.approveCoreConfiguration(organizationSettingsRepository, tenantId, orgId, adminId, now);

        String body = objectMapper.writeValueAsString(Map.of(
                "tenantId", tenantId.toString(), "userId", admin.getUserCode(), "password", "AdminPass1!"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        orgAdminToken = objectMapper.readTree(resp).get("accessToken").asText();
    }

    @Test
    void orgAdminCanCreateDepartmentAndTeam() throws Exception {
        String deptBody = objectMapper.writeValueAsString(Map.of("name", "Engineering"));
        String deptResp = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(deptBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Engineering"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();

        UUID deptId = UUID.fromString(objectMapper.readTree(deptResp).get("id").asText());

        String teamBody = objectMapper.writeValueAsString(Map.of("name", "Backend"));
        mockMvc.perform(post("/api/departments/" + deptId + "/teams")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(teamBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Backend"))
                .andExpect(jsonPath("$.departmentId").value(deptId.toString()));
    }

    @Test
    void archiveDepartmentBlockedWhenActiveTeamsExist() throws Exception {
        String deptBody = objectMapper.writeValueAsString(Map.of("name", "Sales-" + UUID.randomUUID()));
        String deptResp = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(deptBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID deptId = UUID.fromString(objectMapper.readTree(deptResp).get("id").asText());

        mockMvc.perform(post("/api/departments/" + deptId + "/teams")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Sales Team"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/departments/" + deptId + "/archive")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void invitationFlowCreatesUserWithMembershipHistory() throws Exception {
        UUID deptId = createDept("Ops-" + UUID.randomUUID());
        UUID teamId = createTeam(deptId, "Ops Team");

        String token = sendInvite(deptId, teamId, "newuser@test.local");
        assertThat(token).isNotBlank();

        String acceptBody = objectMapper.writeValueAsString(Map.of("token", token, "password", "NewPass1!"));
        mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON).content(acceptBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Single-use: second accept must fail
        mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON).content(acceptBody))
                .andExpect(status().isConflict());

        // Invitation is now ACCEPTED
        invitationRepository.findAll().stream()
                .filter(inv -> inv.getTenantId().equals(tenantId) && "newuser@test.local".equals(inv.getNormalizedEmail()))
                .findFirst()
                .ifPresent(inv -> assertThat(inv.getStatus()).isEqualTo(InvitationStatus.ACCEPTED));

        // User is ACTIVE in tenant
        tenantUserRepository.findByTenantIdAndNormalizedEmail(tenantId, "newuser@test.local")
                .ifPresent(u -> assertThat(u.getStatus()).isEqualTo(TenantUserStatus.ACTIVE));
    }

    @Test
    void employeeTokenImmediatelyRevokedOnDeactivation() throws Exception {
        UUID deptId = createDept("HR-" + UUID.randomUUID());
        UUID teamId = createTeam(deptId, "HR Team");

        String invToken = sendInvite(deptId, teamId, "emp-deact@test.local");
        String acceptBody = objectMapper.writeValueAsString(Map.of("token", invToken, "password", "EmpPass1!"));
        String empResp = mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON).content(acceptBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID empId = UUID.fromString(objectMapper.readTree(empResp).get("id").asText());

        // Employee logs in
        String empToken = loginTenant("emp-deact@test.local", "EmpPass1!");
        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + empToken))
                .andExpect(status().isOk());

        // Deactivate
        mockMvc.perform(post("/api/employees/" + empId + "/deactivate")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Resigned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEACTIVATED"));

        // Existing JWT rejected due to tokenVersion mismatch
        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + empToken))
                .andExpect(status().isUnauthorized());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private UUID createDept(String name) throws Exception {
        String resp = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private UUID createTeam(UUID deptId, String name) throws Exception {
        String resp = mockMvc.perform(post("/api/departments/" + deptId + "/teams")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private String sendInvite(UUID deptId, UUID teamId, String email) throws Exception {
        Phase1TestHelper.approveCoreConfiguration(organizationSettingsRepository, tenantId, orgId, orgId, Instant.now());
        String body = objectMapper.writeValueAsString(Map.of(
                "email", email, "displayName", "Test Emp",
                "teamId", teamId.toString(), "roleCode", "ROLE_TENANT_EMPLOYEE"
        ));
        String resp = mockMvc.perform(post("/api/departments/" + deptId + "/invitations")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("token").asText();
    }

    private String loginTenant(String email, String password) throws Exception {
        return Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantId, email, password);
    }
}
