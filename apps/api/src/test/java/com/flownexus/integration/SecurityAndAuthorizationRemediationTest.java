package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.dashboards.application.DashboardService;
import com.flownexus.modules.identity.application.AuthorizationScopeEvaluator;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.modules.identity.application.RbacService;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityAndAuthorizationRemediationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired OrganizationRepository orgRepo;
    @Autowired PlatformAccountRepository platformAccountRepo;
    @Autowired PlatformRoleAssignmentRepository platformRoleRepo;
    @Autowired TenantUserRepository userRepo;
    @Autowired TenantUserRoleRepository userRoleRepo;
    @Autowired TenantUserRoleScopeRepository scopeRepo;
    @Autowired IdentityUserService identityUserService;
    @Autowired RbacService rbacService;
    @Autowired OrganizationStructureService orgService;
    @Autowired WorkflowDefinitionService wfDefService;
    @Autowired PlatformOrganizationService platformOrgService;
    @Autowired DashboardService dashboardService;
    @Autowired AuthorizationScopeEvaluator evaluator;
    @Autowired JwtTokenService jwtTokenService;
    @Autowired PasswordEncoder passwordEncoder;

    private Organization org;
    private Department deptA;
    private Department deptB;
    private Team teamA;
    private TenantUser orgAdmin;
    private TenantUser deptAManager;
    private TenantUser employee;
    private String adminToken;
    private String managerToken;
    private String employeeToken;

    @BeforeEach
    void setup() throws Exception {
        SecurityContextHolder.clearContext();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        Instant now = Instant.now();
        org = orgRepo.save(new Organization(UUID.randomUUID(), UUID.randomUUID(), "SecOrg-" + suffix, OrganizationStatus.ACTIVE, now));
        var actor = new AuthenticatedPrincipal(UUID.randomUUID(), PrincipalScope.TENANT, org.getTenantId(), org.getId(), "sys@sec.io", Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");

        deptA = orgService.createDepartment(org.getTenantId(), org.getId(), "DeptA-" + suffix, actor);
        deptB = orgService.createDepartment(org.getTenantId(), org.getId(), "DeptB-" + suffix, actor);
        teamA = orgService.createTeam(org.getTenantId(), deptA.getId(), "TeamA-" + suffix, actor);

        orgAdmin = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), "admin-" + suffix + "@sec.io", passwordEncoder.encode("AdminPass123!"), "Admin", TenantUserStatus.ACTIVE, now);
        orgAdmin.markEmailVerified(now);
        orgAdmin = userRepo.save(orgAdmin);
        identityUserService.assignRole(org.getTenantId(), orgAdmin.getId(), RoleConstants.TENANT_ORG_ADMIN);

        deptAManager = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), "mgr-" + suffix + "@sec.io", passwordEncoder.encode("MgrPass123!"), "Manager", TenantUserStatus.ACTIVE, now);
        deptAManager.markEmailVerified(now);
        deptAManager.setPrimaryMembership(deptA.getId(), teamA.getId(), now);
        deptAManager = userRepo.save(deptAManager);
        identityUserService.assignRole(org.getTenantId(), deptAManager.getId(), RoleConstants.TENANT_DEPT_MANAGER, deptA.getId(), orgAdmin.getId());

        employee = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), "emp-" + suffix + "@sec.io", passwordEncoder.encode("EmpPass123!"), "Employee", TenantUserStatus.ACTIVE, now);
        employee.markEmailVerified(now);
        employee.setPrimaryMembership(deptA.getId(), teamA.getId(), now);
        employee = userRepo.save(employee);
        identityUserService.assignRole(org.getTenantId(), employee.getId(), RoleConstants.TENANT_EMPLOYEE, deptA.getId(), orgAdmin.getId());

        adminToken = login(org.getTenantId(), orgAdmin.getNormalizedEmail(), "AdminPass123!");
        managerToken = login(org.getTenantId(), deptAManager.getNormalizedEmail(), "MgrPass123!");
        employeeToken = login(org.getTenantId(), employee.getNormalizedEmail(), "EmpPass123!");
    }

    private String login(UUID tenantId, String email, String password) throws Exception {
        return Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantId, email, password);
    }

    @Test
    void sameAssignmentCorrelationBlocksCrossRoleCombinationAndAllowsSameAssignmentOr() {
        var adminPrincipal = new AuthenticatedPrincipal(orgAdmin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(), orgAdmin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");
        Role roleP1 = rbacService.createCustomRole(org.getTenantId(), org.getId(), "ROLE_P1_" + UUID.randomUUID().toString().substring(0, 4), "P1", null, List.of("DEPT_EMPLOYEE_MANAGE"), adminPrincipal);
        Role roleP2 = rbacService.createCustomRole(org.getTenantId(), org.getId(), "ROLE_P2_" + UUID.randomUUID().toString().substring(0, 4), "P2", null, List.of("WORKFLOW_EXECUTE"), adminPrincipal);

        TenantUser multi = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), "multi-" + UUID.randomUUID().toString().substring(0, 4) + "@sec.io", passwordEncoder.encode("Pass123!"), "Multi", TenantUserStatus.ACTIVE, Instant.now());
        multi = userRepo.save(multi);

        // Assignment A: P1 on deptA ONLY
        TenantUserRole assignA = userRoleRepo.save(new TenantUserRole(UUID.randomUUID(), org.getTenantId(), multi.getId(), roleP1.getCode(), roleP1.getId(), deptA.getId(), orgAdmin.getId(), Instant.now()));
        scopeRepo.save(TenantUserRoleScope.department(org.getTenantId(), assignA.getId(), deptA.getId(), orgAdmin.getId(), Instant.now()));

        // Assignment B: P2 on deptB ONLY
        TenantUserRole assignB = userRoleRepo.save(new TenantUserRole(UUID.randomUUID(), org.getTenantId(), multi.getId(), roleP2.getCode(), roleP2.getId(), deptB.getId(), orgAdmin.getId(), Instant.now()));
        scopeRepo.save(TenantUserRoleScope.department(org.getTenantId(), assignB.getId(), deptB.getId(), orgAdmin.getId(), Instant.now()));

        var multiPrincipal = new AuthenticatedPrincipal(multi.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(), multi.getNormalizedEmail(), Set.of(roleP1.getCode(), roleP2.getCode()), 1L, "jti");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(multiPrincipal, null));
        try {
            // Cross-role P1 on deptB must be DENIED
            assertThat(evaluator.hasAccess(multiPrincipal, "DEPT_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forDepartment(org.getTenantId(), deptB.getId()))).isFalse();
            // Same-assignment P1 on deptA must be ALLOWED
            assertThat(evaluator.hasAccess(multiPrincipal, "DEPT_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forDepartment(org.getTenantId(), deptA.getId()))).isTrue();
            // Add second scope (deptB) to assignA -> OR semantics within assignA now allows P1 on deptB
            scopeRepo.save(TenantUserRoleScope.department(org.getTenantId(), assignA.getId(), deptB.getId(), orgAdmin.getId(), Instant.now()));
            assertThat(evaluator.hasAccess(multiPrincipal, "DEPT_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forDepartment(org.getTenantId(), deptB.getId()))).isTrue();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void workflowDefinitionAndDepartmentRenameEnforceScopeBoundaries() throws Exception {
        WorkflowDefinition defA = wfDefService.createDraft(org.getTenantId(), org.getId(), deptA.getId(), "WF-A", null, orgAdmin.getId());

        // Employee cannot edit/archive workflow definition -> 403
        mockMvc.perform(post("/api/workflows/" + defA.getId() + "/archive")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        // DeptA Manager can rename DeptA -> 200, cannot rename DeptB -> 403
        mockMvc.perform(patch("/api/departments/" + deptA.getId())
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"DeptA-Renamed\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/departments/" + deptB.getId())
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"DeptB-Hijacked\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleAssignmentBumpsTokenVersionAndBlocksOldJwtImmediately() throws Exception {
        mockMvc.perform(post("/api/rbac/users/" + employee.getId() + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", RoleConstants.TENANT_DEPT_MANAGER, "departmentId", deptA.getId()))))
                .andExpect(status().isCreated());

        // Old employee JWT must now be rejected with 401
        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshCookieBoundaryAndOriginCsrfAndSuspensionWork() throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tenantId", org.getTenantId(), "userId", orgAdmin.getUserCode(), "password", "AdminPass123!"))))
                .andExpect(status().isOk())
                .andReturn();
        Cookie tenantCookie = loginRes.getResponse().getCookie("fn_refresh");
        assertThat(tenantCookie).isNotNull();

        // Tenant cookie on platform refresh -> 401
        mockMvc.perform(post("/api/platform/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .cookie(tenantCookie))
                .andExpect(status().isUnauthorized());

        // Untrusted Origin on refresh -> 403 (blocked by CORS policy)
        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .header("Origin", "https://evil.attacker.example")
                        .cookie(tenantCookie))
                .andExpect(status().isForbidden());

        // Org suspension revokes refresh tokens AND rejects existing JWT
        var platActor = new AuthenticatedPrincipal(UUID.randomUUID(), PrincipalScope.PLATFORM, null, null, "plat@fn.io", Set.of(RoleConstants.PLATFORM_SUPER_ADMIN), 1L, "jti");
        platformOrgService.suspendOrganization(org.getTenantId(), "Security test", platActor);

        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").header("X-FlowNexus-Client", "web").cookie(tenantCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordOver72Utf8BytesRejectedAndReactivationChallengeEnforced() throws Exception {
        String long73 = "a".repeat(73);
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", "dummy", "newPassword", long73))))
                .andExpect(status().isBadRequest());

        // Deactivate employee -> issue cryptographic challenge -> non-admin cannot reactivate without challenge -> valid challenge succeeds
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/deactivate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Dept Manager without challengeToken is denied (403)
        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("verifiedIdentity", employee.getUserCode(), "departmentId", deptA.getId(), "roleCodes", List.of(RoleConstants.TENANT_EMPLOYEE)))))
                .andExpect(status().isForbidden());

        MvcResult challengeRes = mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate-challenge")
                        .header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andReturn();
        String challengeToken = objectMapper.readTree(challengeRes.getResponse().getContentAsString()).get("challengeToken").asText();

        mockMvc.perform(post("/api/employees/" + employee.getId() + "/reactivate")
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("challengeToken", challengeToken, "departmentId", deptA.getId(), "roleCodes", List.of(RoleConstants.TENANT_EMPLOYEE)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Replay of used challenge fails
        assertThatThrownBy(() -> identityUserService.verifyAndConsumeReactivationChallenge(org.getTenantId(), employee.getId(), challengeToken))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void jwtRejectsWrongAudienceOrUnknownKid() {
        var issued = jwtTokenService.issueTenantToken(orgAdmin.getId(), org.getTenantId(), org.getId(), orgAdmin.getNormalizedEmail(), List.of(RoleConstants.TENANT_ORG_ADMIN), 1L);
        assertThat(jwtTokenService.parse(issued.token()).principal().actorId()).isEqualTo(orgAdmin.getId());

        JwtTokenService otherKey = new JwtTokenService("other-32-byte-secret-key-for-testing-1234", 30, "unknown-kid", "", "");
        var badToken = otherKey.issueTenantToken(orgAdmin.getId(), org.getTenantId(), org.getId(), orgAdmin.getNormalizedEmail(), List.of(RoleConstants.TENANT_ORG_ADMIN), 1L);
        assertThatThrownBy(() -> jwtTokenService.parse(badToken.token()))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void deptManagerDashboardDeniesWithoutActiveDepartmentScopeAndAllowsWithActiveScope() {
        // User with primaryDepartmentId = deptA but NO active DEPARTMENT scope -> AccessDeniedException
        TenantUser noScopeMgr = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), "noscope-" + UUID.randomUUID().toString().substring(0, 4) + "@sec.io", passwordEncoder.encode("Pass123!"), "NoScope", TenantUserStatus.ACTIVE, Instant.now());
        noScopeMgr.setPrimaryMembership(deptA.getId(), teamA.getId(), Instant.now());
        TenantUser savedNoScope = userRepo.save(noScopeMgr);

        assertThatThrownBy(() -> dashboardService.getDeptManagerSummary(org.getTenantId(), savedNoScope.getId()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        // Authorized deptAManager with ACTIVE DEPARTMENT scope succeeds
        var summary = dashboardService.getDeptManagerSummary(org.getTenantId(), deptAManager.getId());
        assertThat(summary.get("departmentId")).isEqualTo(deptA.getId().toString());
    }
}
