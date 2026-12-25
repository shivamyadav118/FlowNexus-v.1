package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.modules.workflowruntime.infrastructure.TaskReassignmentHistoryRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase10AuthRbacLifecycleTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PlatformOrganizationService platformOrganizationService;
    @Autowired private OrganizationRepository organizationRepository;
    @Autowired private PlatformAccountRepository platformAccountRepository;
    @Autowired private PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private OrganizationStructureService orgStructureService;
    @Autowired private TaskReassignmentHistoryRepository reassignmentHistoryRepository;
    @Autowired private AuthService authService;
    @Autowired private PasswordEncoder passwordEncoder;

    private AuthenticatedPrincipal platformAdmin;
    private UUID adminId;
    private UUID roleAssignmentId;
    private Organization org;
    private Department dept1;
    private Department dept2;
    private Team team1;
    private TenantUser orgAdmin;
    private TenantUser deptManager;
    private TenantUser employee;

    @BeforeEach
    void setup() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        adminId = UUID.randomUUID();
        platformAccountRepository.save(new PlatformAccount(
                adminId, "super." + suffix + "@flownexus.io",
                passwordEncoder.encode("SuperSecret1!"), "Super Admin", "ACTIVE", Instant.now()
        ));
        roleAssignmentId = UUID.randomUUID();
        platformRoleAssignmentRepository.save(new PlatformRoleAssignment(
                roleAssignmentId, adminId, RoleConstants.PLATFORM_SUPER_ADMIN, Instant.now()
        ));
        platformAdmin = new AuthenticatedPrincipal(
                adminId, PrincipalScope.PLATFORM, null, null,
                "super." + suffix + "@flownexus.io", Set.of(RoleConstants.PLATFORM_SUPER_ADMIN), 1L, "jti"
        );

        org = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "Acme " + suffix, OrganizationStatus.ACTIVE, Instant.now()
        ));

        UUID orgAdminId = UUID.randomUUID();
        orgAdmin = identityUserService.createUser(
                orgAdminId, org.getTenantId(), org.getId(),
                "admin." + suffix + "@acme.io", passwordEncoder.encode("AdminPass123!"),
                "Org Admin", TenantUserStatus.ACTIVE, Instant.now()
        );
        orgAdmin.markEmailVerified(Instant.now());
        orgAdmin = identityUserService.save(orgAdmin);
        identityUserService.assignRole(org.getTenantId(), orgAdminId, RoleConstants.TENANT_ORG_ADMIN);

        AuthenticatedPrincipal orgAdminPrincipal = new AuthenticatedPrincipal(
                orgAdminId, PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                orgAdmin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti2"
        );
        dept1 = orgStructureService.createDepartment(org.getTenantId(), org.getId(), "Engineering " + suffix, orgAdminPrincipal);
        dept2 = orgStructureService.createDepartment(org.getTenantId(), org.getId(), "Finance " + suffix, orgAdminPrincipal);
        team1 = orgStructureService.createTeam(org.getTenantId(), dept1.getId(), "Core " + suffix, orgAdminPrincipal);

        UUID mgrId = UUID.randomUUID();
        deptManager = identityUserService.createUser(
                mgrId, org.getTenantId(), org.getId(),
                "mgr." + suffix + "@acme.io", passwordEncoder.encode("MgrPass123!"),
                "Dept Manager", TenantUserStatus.ACTIVE, Instant.now()
        );
        deptManager.markEmailVerified(Instant.now());
        deptManager.setPrimaryMembership(dept1.getId(), team1.getId(), Instant.now());
        deptManager = identityUserService.save(deptManager);
        identityUserService.assignRole(org.getTenantId(), mgrId, RoleConstants.TENANT_DEPT_MANAGER, dept1.getId(), orgAdminId);

        UUID empId = UUID.randomUUID();
        employee = identityUserService.createUser(
                empId, org.getTenantId(), org.getId(),
                "emp." + suffix + "@acme.io", passwordEncoder.encode("EmpPass123!"),
                "Employee", TenantUserStatus.ACTIVE, Instant.now()
        );
        employee.markEmailVerified(Instant.now());
        employee.setPrimaryMembership(dept1.getId(), team1.getId(), Instant.now());
        employee = identityUserService.save(employee);
        identityUserService.assignRole(org.getTenantId(), empId, RoleConstants.TENANT_EMPLOYEE, dept1.getId(), orgAdminId);
    }

    @AfterEach
    void cleanupPlatformAccount() {
        if (roleAssignmentId != null) {
            platformRoleAssignmentRepository.deleteById(roleAssignmentId);
        }
        if (adminId != null) {
            platformAccountRepository.deleteById(adminId);
        }
    }

    @Test
    void identifyOrganizationByOrgCodeAndEnforceActiveStatus() throws Exception {
        mockMvc.perform(post("/api/auth/identify-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orgCode", org.getOrgCode().toLowerCase()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(org.getTenantId().toString()))
                .andExpect(jsonPath("$.orgCode").value(org.getOrgCode()))
                .andExpect(jsonPath("$.name").value(org.getName()));

        platformOrganizationService.suspendOrganization(org.getTenantId(), "Audit", platformAdmin);

        mockMvc.perform(post("/api/auth/identify-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orgCode", org.getOrgCode()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void refreshTokenRotationAndReuseDetectionRevokesFamily() throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", org.getTenantId(),
                                "userId", orgAdmin.getUserCode(),
                                "password", "AdminPass123!"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();

        jakarta.servlet.http.Cookie refreshCookie1 = loginRes.getResponse().getCookie("fn_refresh");
        assertThat(refreshCookie1).isNotNull();
        String refresh1 = refreshCookie1.getValue();

        MvcResult refreshRes = mockMvc.perform(post("/api/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .cookie(refreshCookie1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();

        jakarta.servlet.http.Cookie refreshCookie2 = refreshRes.getResponse().getCookie("fn_refresh");
        assertThat(refreshCookie2).isNotNull();
        String refresh2 = refreshCookie2.getValue();
        assertThat(refresh2).isNotEqualTo(refresh1);

        // Reuse old refresh1 -> triggers family revocation
        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .cookie(refreshCookie1))
                .andExpect(status().isUnauthorized());

        // Subsequent use of refresh2 must now fail because the family was revoked
        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .cookie(refreshCookie2))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordResetUpdatesPasswordInvalidatesOldTokensAndAllowsNewLogin() throws Exception {
        String loginBody = objectMapper.writeValueAsString(Map.of(
                "tenantId", org.getTenantId(),
                "userId", employee.getUserCode(),
                "password", "EmpPass123!"
        ));
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andReturn();
        String oldAccessToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();

        // Generic endpoint never leaks whether user exists
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgCode", org.getOrgCode(),
                                "email", "nobody@acme.io"
                        ))))
                .andExpect(status().isOk());

        String rawResetToken = authService.requestPasswordReset(org.getOrgCode(), employee.getNormalizedEmail())
                .orElseThrow();

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", rawResetToken,
                                "newPassword", "NewEmpPass456!"
                        ))))
                .andExpect(status().isNoContent());

        // Old access token must be rejected due to bumped token_version
        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + oldAccessToken))
                .andExpect(status().isUnauthorized());

        // Login with new password succeeds
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", org.getTenantId(),
                                "userId", employee.getUserCode(),
                                "password", "NewEmpPass456!"
                        ))))
                .andExpect(status().isOk());
    }

    @Test
    void customRbacRoleCreationAndReactivationReviewAndResendAndTaskReassignmentHistory() throws Exception {
        String adminToken = loginAndGetAccessToken(org.getTenantId(), orgAdmin.getUserCode(), "AdminPass123!");
        String mgrToken = loginAndGetAccessToken(org.getTenantId(), deptManager.getUserCode(), "MgrPass123!");

        // /api/tenant/me includes resolved permissions
        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions").isArray());

        // Create organization-defined custom role
        mockMvc.perform(post("/api/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "CUSTOM_AUDITOR",
                                "name", "Workflow Auditor",
                                "description", "Custom tenant role",
                                "permissionCodes", List.of("WORKFLOW_EXECUTE", "ORG_SETTINGS_READ")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("CUSTOM_AUDITOR"))
                .andExpect(jsonPath("$.isSystem").value(false));

        // Approve core configuration after custom role creation so invitations are enabled
        orgStructureService.updateCoreConfiguration(org.getTenantId(), org.getId(), true, true, true, true, true,
                new AuthenticatedPrincipal(orgAdmin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                        orgAdmin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-core"));
        orgStructureService.submitCoreConfiguration(org.getTenantId(), org.getId(),
                new AuthenticatedPrincipal(orgAdmin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                        orgAdmin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-core"));
        orgStructureService.approveCoreConfiguration(org.getTenantId(), org.getId(),
                new AuthenticatedPrincipal(orgAdmin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                        orgAdmin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-core"));

        // Invite + resend in dept1 by deptManager succeeds, dept2 by deptManager fails
        MvcResult inviteRes = mockMvc.perform(post("/api/departments/" + dept1.getId() + "/invitations")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "newbie@acme.io",
                                "displayName", "Newbie",
                                "teamId", team1.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String invitationId = objectMapper.readTree(inviteRes.getResponse().getContentAsString()).get("invitationId").asText();

        mockMvc.perform(post("/api/departments/" + dept1.getId() + "/invitations/" + invitationId + "/resend")
                        .header("Authorization", "Bearer " + mgrToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        // Deactivate employee & reactivate with explicit identity verification + fresh dept + role review
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/deactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Leave\"}"))
                .andExpect(status().isOk());

        // Reactivation without department -> 400
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Missing dept",
                                "verifiedIdentity", employee.getUserCode(),
                                "roleCodes", List.of("CUSTOM_AUDITOR")
                        ))))
                .andExpect(status().isBadRequest());

        // Reactivation without roles -> 400
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Missing roles",
                                "verifiedIdentity", employee.getUserCode(),
                                "departmentId", dept2.getId()
                        ))))
                .andExpect(status().isBadRequest());

        // Reactivation with mismatched identity -> 400
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Wrong identity",
                                "verifiedIdentity", "wrong@acme.io",
                                "departmentId", dept2.getId(),
                                "roleCodes", List.of("CUSTOM_AUDITOR")
                        ))))
                .andExpect(status().isBadRequest());

        // Valid reactivation preserves original User ID and historical records
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Returned with new role",
                                "verifiedIdentity", employee.getUserCode(),
                                "departmentId", dept2.getId(),
                                "roleCodes", List.of("CUSTOM_AUDITOR")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(employee.getId().toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.departmentId").value(dept2.getId().toString()));

        mockMvc.perform(get("/api/employees/" + employee.getId() + "/membership-history")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Verify task reassignment writes to task_reassignment_history
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Test WF " + UUID.randomUUID()))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        var p1 = new java.util.HashMap<String, Object>();
        p1.put("phaseOrder", 1);
        p1.put("nodeType", "APPROVAL");
        p1.put("name", "Approval");
        p1.put("targetDepartmentId", dept1.getId().toString());
        p1.put("targetRoleCode", RoleConstants.TENANT_EMPLOYEE);
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(p1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("phaseOrder", 2, "nodeType", "END", "name", "End"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String instResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("workflowDefinitionId", defId.toString(), "formDataJson", "{}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(instResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String tasksResp = mockMvc.perform(get("/api/instances/" + instId + "/tasks")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode tasksJson = objectMapper.readTree(tasksResp);
        assertThat(tasksJson.size()).isGreaterThanOrEqualTo(1);
        UUID taskId = UUID.fromString(tasksJson.get(0).get("id").asText());

        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newAssigneeId", employee.getId(),
                                "reason", "Rebalancing workload"
                        ))))
                .andExpect(status().isOk());

        var history = reassignmentHistoryRepository.findByTenantIdAndTaskIdOrderByCreatedAtDesc(org.getTenantId(), taskId);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getNewAssigneeId()).isEqualTo(employee.getId());
        assertThat(history.get(0).getReason()).isEqualTo("Rebalancing workload");
    }

    @Test
    void negativeAuthorizationChecksBlockPrivilegeEscalationAndCrossTenantAssignment() throws Exception {
        String adminToken = loginAndGetAccessToken(org.getTenantId(), orgAdmin.getUserCode(), "AdminPass123!");
        String mgrToken = loginAndGetAccessToken(org.getTenantId(), deptManager.getUserCode(), "MgrPass123!");

        // 1. Dept Manager inviting outside their department -> 403
        mockMvc.perform(post("/api/departments/" + dept2.getId() + "/invitations")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "outside@acme.io",
                                "displayName", "Outside",
                                "teamId", team1.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE
                        ))))
                .andExpect(status().isForbidden());

        // 2. Dept Manager inviting ROLE_TENANT_ORG_ADMIN -> 403
        mockMvc.perform(post("/api/departments/" + dept1.getId() + "/invitations")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "escalate@acme.io",
                                "displayName", "Escalate",
                                "teamId", team1.getId(),
                                "roleCode", RoleConstants.TENANT_ORG_ADMIN
                        ))))
                .andExpect(status().isForbidden());

        // 3. Tenant user with RBAC_ROLE_MANAGE (non-ORG_ADMIN) cannot assign ROLE_TENANT_ORG_ADMIN -> 403
        mockMvc.perform(post("/api/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "ROLE_DELEGATE",
                                "name", "Delegate Role Manager",
                                "description", "Has RBAC_ROLE_MANAGE without ORG_ADMIN",
                                "permissionCodes", List.of("RBAC_ROLE_MANAGE")
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/rbac/users/" + employee.getId() + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "ROLE_DELEGATE"))))
                .andExpect(status().isCreated());

        String empToken = loginAndGetAccessToken(org.getTenantId(), employee.getUserCode(), "EmpPass123!");
        mockMvc.perform(post("/api/rbac/users/" + employee.getId() + "/roles")
                        .header("Authorization", "Bearer " + empToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", RoleConstants.TENANT_ORG_ADMIN))))
                .andExpect(status().isForbidden());

        // 4. Cross-tenant role assignment -> rejected (404)
        Organization otherOrg = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "Other " + UUID.randomUUID(), OrganizationStatus.ACTIVE, Instant.now()
        ));
        TenantUser otherUser = identityUserService.createUser(
                UUID.randomUUID(), otherOrg.getTenantId(), otherOrg.getId(),
                "other." + UUID.randomUUID() + "@other.io", passwordEncoder.encode("OtherPass123!"),
                "Other User", TenantUserStatus.ACTIVE, Instant.now()
        );

        mockMvc.perform(post("/api/rbac/users/" + otherUser.getId() + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", RoleConstants.TENANT_EMPLOYEE))))
                .andExpect(status().isNotFound());
    }

    private String loginAndGetAccessToken(UUID tenantId, String userId, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId,
                                "userId", userId,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
