package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseCInvitationAndLifecycleDesignationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TeamRepository teamRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired DesignationRepository designationRepository;
    @Autowired EmployeeDesignationHistoryRepository historyRepository;
    @Autowired InvitationRepository invitationRepository;

    private Organization orgA;
    private Organization orgB;
    private Department deptA;
    private Team teamA;
    private TenantUser adminA;
    private TenantUser adminB;
    private String adminAToken;
    private String adminBToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        orgA = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PhaseC Org A " + uniq, OrganizationStatus.ACTIVE, now));
        orgB = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PhaseC Org B " + uniq, OrganizationStatus.ACTIVE, now));

        deptA = departmentRepository.save(new Department(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(), "Eng " + uniq, now));
        teamA = teamRepository.save(new Team(UUID.randomUUID(), orgA.getTenantId(), deptA.getId(), "Core " + uniq, now));

        adminA = createVerifiedAdmin(orgA, "admin-a-" + uniq + "@pc.local", now);
        adminB = createVerifiedAdmin(orgB, "admin-b-" + uniq + "@pc.local", now);

        settingsRepository.save(new OrganizationSettings(orgA.getTenantId(), orgA.getId(), 72, now));
        settingsRepository.save(new OrganizationSettings(orgB.getTenantId(), orgB.getId(), 72, now));

        adminAToken = login(orgA.getTenantId(), adminA.getUserCode(), "AdminPass1!");
        adminBToken = login(orgB.getTenantId(), adminB.getUserCode(), "AdminPass1!");
    }

    @Test
    void invitationWithAndWithoutDesignationResendDisabledArchivedAndAcceptanceHistoryWork() throws Exception {
        // Approve Core Config (designationEnabled=false)
        approveCoreConfig(adminAToken);

        // 1. Invitation without designation succeeds when designationEnabled=false
        MvcResult noDesigInv = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "nodesig@pc.local",
                                "displayName", "No Desig",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE))))
                .andExpect(status().isCreated())
                .andReturn();
        String noDesigToken = objectMapper.readTree(noDesigInv.getResponse().getContentAsString()).get("token").asText();

        MvcResult acceptedNoDesig = mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", noDesigToken, "password", "EmpPass1!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.designationId").doesNotExist())
                .andReturn();
        UUID noDesigUserId = UUID.fromString(objectMapper.readTree(acceptedNoDesig.getResponse().getContentAsString()).get("id").asText());
        assertThat(historyRepository.findByTenantIdAndUserId(orgA.getTenantId(), noDesigUserId, Pageable.unpaged()).getContent()).isEmpty();

        // 2. Enable designations + create designations in Org A and Org B
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk());

        UUID desigAId = createDesignation(adminAToken, "ENG_A", "Engineer A");
        UUID desigBId = createDesignation(adminBToken, "ENG_B", "Engineer B");
        approveCoreConfig(adminAToken);

        // 3. Cross-tenant designation rejected (404)
        mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "cross@pc.local",
                                "displayName", "Cross",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE,
                                "designationId", desigBId))))
                .andExpect(status().isNotFound());

        // 4. Invite with designationA -> resend preserves designationA -> accept creates pointer + history (changed_by = userId)
        MvcResult invRes = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "withdesig@pc.local",
                                "displayName", "With Desig",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE,
                                "designationId", desigAId))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID invId = UUID.fromString(objectMapper.readTree(invRes.getResponse().getContentAsString()).get("invitationId").asText());

        MvcResult resendRes = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations/" + invId + "/resend")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andReturn();
        String resentToken = objectMapper.readTree(resendRes.getResponse().getContentAsString()).get("token").asText();

        MvcResult acceptRes = mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", resentToken, "password", "EmpPass1!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.designationId").value(desigAId.toString()))
                .andReturn();
        UUID acceptedUserId = UUID.fromString(objectMapper.readTree(acceptRes.getResponse().getContentAsString()).get("id").asText());

        var hist = historyRepository.findByTenantIdAndUserId(orgA.getTenantId(), acceptedUserId, Pageable.unpaged()).getContent();
        assertThat(hist).hasSize(1);
        assertThat(hist.get(0).getDesignationId()).isEqualTo(desigAId);
        assertThat(hist.get(0).getChangedBy()).isEqualTo(acceptedUserId);
        assertThat(hist.get(0).getValidTo()).isNull();

        // Replay already-used token fails (409)
        mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", resentToken, "password", "EmpPass1!"))))
                .andExpect(status().isConflict());

        // 5. Invite with designation, then disable designation_enabled -> acceptance fails (409), not silently discarded!
        MvcResult invDisabled = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "disabledaccept@pc.local",
                                "displayName", "Disabled Accept",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE,
                                "designationId", desigAId))))
                .andExpect(status().isCreated())
                .andReturn();
        String disabledAcceptToken = objectMapper.readTree(invDisabled.getResponse().getContentAsString()).get("token").asText();

        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", false))))
                .andExpect(status().isOk());

        // Creating new invitation with designation while disabled -> 409
        approveCoreConfig(adminAToken);
        mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "blocked@pc.local",
                                "displayName", "Blocked",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE,
                                "designationId", desigAId))))
                .andExpect(status().isConflict());

        // Acceptance while disabled -> 409
        mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", disabledAcceptToken, "password", "EmpPass1!"))))
                .andExpect(status().isConflict());
    }

    @Test
    void reactivationHandlesActiveArchivedAndDisabledDesignationsWithoutRestoringOldRoles() throws Exception {
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk());

        UUID d1 = createDesignation(adminAToken, "ENG_1", "Engineer 1");
        UUID d2 = createDesignation(adminAToken, "ENG_2", "Engineer 2");
        approveCoreConfig(adminAToken);

        // Create employee with ROLE_TENANT_DEPT_MANAGER and designation d1
        MvcResult inv = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "react@pc.local",
                                "displayName", "Reactivate Emp",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_DEPT_MANAGER,
                                "designationId", d1))))
                .andExpect(status().isCreated())
                .andReturn();
        String invToken = objectMapper.readTree(inv.getResponse().getContentAsString()).get("token").asText();

        MvcResult empRes = mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", invToken, "password", "EmpPass1!"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID empId = UUID.fromString(objectMapper.readTree(empRes.getResponse().getContentAsString()).get("id").asText());
        TenantUser emp = tenantUserRepository.findByIdAndTenantId(empId, orgA.getTenantId()).orElseThrow();

        // Deactivate employee -> historical designation remains intact, roles cleared
        mockMvc.perform(post("/api/employees/" + empId + "/deactivate")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk());

        // Archive d1 (succeeds because emp is DEACTIVATED, not ACTIVE)
        mockMvc.perform(post("/api/designations/" + d1 + "/archive")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk());

        // Reactivate without clearing/replacing archived d1 -> 409 Conflict
        mockMvc.perform(post("/api/employees/" + empId + "/reactivate")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "verifiedIdentity", emp.getUserCode(),
                                "departmentId", deptA.getId(),
                                "roleCodes", List.of(RoleConstants.TENANT_EMPLOYEE)))))
                .andExpect(status().isConflict());

        // Disable designation feature -> assigning new d2 on reactivation fails (409), but clearing archived d1 succeeds!
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", false))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/employees/" + empId + "/reactivate")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "verifiedIdentity", emp.getUserCode(),
                                "departmentId", deptA.getId(),
                                "roleCodes", List.of(RoleConstants.TENANT_EMPLOYEE),
                                "designationId", d2))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/employees/" + empId + "/reactivate")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "verifiedIdentity", emp.getUserCode(),
                                "departmentId", deptA.getId(),
                                "roleCodes", List.of(RoleConstants.TENANT_EMPLOYEE),
                                "clearDesignation", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.designationId").doesNotExist());

        // Verify previous ROLE_TENANT_DEPT_MANAGER was NOT restored; only ROLE_TENANT_EMPLOYEE exists
        var roles = tenantUserRoleRepository.findByTenantIdAndUserId(orgA.getTenantId(), empId);
        assertThat(roles).extracting("roleCode").containsExactly(RoleConstants.TENANT_EMPLOYEE);

        // History has 2 rows (d1 closed, null open)
        var hist = historyRepository.findByTenantIdAndUserId(orgA.getTenantId(), empId, Pageable.unpaged()).getContent();
        assertThat(hist).hasSize(2);
    }

    @Test
    void expiredInvitationWithDesignationIsRejected() throws Exception {
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk());
        UUID desigId = createDesignation(adminAToken, "EXP_ENG", "Expired Test Eng");
        approveCoreConfig(adminAToken);

        String rawToken = "expired-desig-token-" + UUID.randomUUID();
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hashBytes = digest.digest(rawToken.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : hashBytes) hex.append(String.format("%02x", b));

        Instant now = Instant.now();
        invitationRepository.save(new com.flownexus.modules.organization.domain.Invitation(
                UUID.randomUUID(),
                orgA.getTenantId(),
                orgA.getId(),
                "expired-desig@pc.local",
                "Expired User",
                deptA.getId(),
                teamA.getId(),
                RoleConstants.TENANT_EMPLOYEE,
                desigId,
                hex.toString(),
                now.minusSeconds(60),
                adminA.getId(),
                now.minusSeconds(3600)
        ));

        mockMvc.perform(post("/api/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", rawToken, "password", "EmpPass1!"))))
                .andExpect(status().isConflict());

        assertThat(tenantUserRepository.findByTenantIdAndNormalizedEmail(orgA.getTenantId(), "expired-desig@pc.local")).isEmpty();
    }

    private UUID createDesignation(String token, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", code, "name", name, "levelOrder", 1))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void approveCoreConfig(String token) throws Exception {
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", true,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/organization/core-config/submit")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private TenantUser createVerifiedAdmin(Organization org, String email, Instant now) {
        TenantUser user = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), email,
                passwordEncoder.encode("AdminPass1!"), "Admin", TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        user = tenantUserRepository.save(user);
        identityUserService.assignRole(org.getTenantId(), user.getId(), RoleConstants.TENANT_ORG_ADMIN);
        return user;
    }

    private String login(UUID tenantId, String userId, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId, "userId", userId, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
