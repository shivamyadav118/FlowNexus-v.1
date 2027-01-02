package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.modules.identity.domain.ScopeStatus;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseP1OrganizationStructureTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private MembershipHistoryRepository membershipHistoryRepo;
    @Autowired private AuditEventRepository auditRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private AuthorizationEvaluator authorizationEvaluator;

    private record OrgFixture(UUID orgId, UUID tenantId, String adminToken) {}

    private OrgFixture createActiveOrg(String suffix) throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "P1 Org " + suffix, OrganizationStatus.ACTIVE, Instant.now()));
        String token = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantId, orgId, "admin-" + suffix + "@p1.test", "Admin@12345!");
        UUID adminId = userRepo.findByTenantId(tenantId).get(0).getId();
        UUID roleAssignmentId = userRoleRepo.findByTenantIdAndUserId(tenantId, adminId).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, roleAssignmentId, adminId, Instant.now()));
        return new OrgFixture(orgId, tenantId, token);
    }

    @Test
    void catalogsDeptLocationMappingArchiveGuardsAndTransferScopeRevocation() throws Exception {
        OrgFixture orgA = createActiveOrg("a");
        OrgFixture orgB = createActiveOrg("b");

        // 1. Create Business Unit, Branch, and Locations (one under Branch, one directly under Org)
        MvcResult buRes = mockMvc.perform(post("/api/business-units")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "BU_APPL", "name", "Appliances Division"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("BU_APPL"))
                .andReturn();
        UUID buId = UUID.fromString(objectMapper.readTree(buRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult brRes = mockMvc.perform(post("/api/branches")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "BR_NORTH", "name", "North Plant"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID branchId = UUID.fromString(objectMapper.readTree(brRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult loc1Res = mockMvc.perform(post("/api/locations")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "branchId", branchId.toString(), "code", "LOC_FAN_1", "name", "Fan Assembly Hall 1"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID loc1Id = UUID.fromString(objectMapper.readTree(loc1Res.getResponse().getContentAsString()).get("id").asText());

        MvcResult loc2Res = mockMvc.perform(post("/api/locations")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "LOC_HQ", "name", "Corporate HQ"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID loc2Id = UUID.fromString(objectMapper.readTree(loc2Res.getResponse().getContentAsString()).get("id").asText());

        // Cross-tenant GET returns 404
        mockMvc.perform(get("/api/business-units/" + buId)
                        .header("Authorization", "Bearer " + orgB.adminToken()))
                .andExpect(status().isNotFound());

        // 2. Create Departments (one under BU, one directly under Org) & Teams
        MvcResult d1Res = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Production", "businessUnitId", buId.toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.businessUnitId").value(buId.toString()))
                .andReturn();
        UUID prodDeptId = UUID.fromString(objectMapper.readTree(d1Res.getResponse().getContentAsString()).get("id").asText());

        MvcResult d2Res = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Quality Control"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID qcDeptId = UUID.fromString(objectMapper.readTree(d2Res.getResponse().getContentAsString()).get("id").asText());

        // Department-Location M:N mapping
        mockMvc.perform(put("/api/departments/" + prodDeptId + "/locations")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("locationIds", List.of(loc1Id.toString())))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(loc1Id.toString()));

        MvcResult t1Res = mockMvc.perform(post("/api/departments/" + prodDeptId + "/teams")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Ceiling Fan Line", "locationId", loc1Id.toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locationId").value(loc1Id.toString()))
                .andReturn();
        UUID team1Id = UUID.fromString(objectMapper.readTree(t1Res.getResponse().getContentAsString()).get("id").asText());

        MvcResult t2Res = mockMvc.perform(post("/api/departments/" + qcDeptId + "/teams")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Final Inspection"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID team2Id = UUID.fromString(objectMapper.readTree(t2Res.getResponse().getContentAsString()).get("id").asText());

        // Archive guards (OS-DEC-07): BU with active dept, Branch with active location, Location with active team -> 409
        mockMvc.perform(post("/api/business-units/" + buId + "/archive")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/branches/" + branchId + "/archive")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/locations/" + loc1Id + "/archive")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isConflict());

        // Unused location loc2 can be archived cleanly
        mockMvc.perform(post("/api/locations/" + loc2Id + "/archive")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        // 3. Employee Transfer & OS-DEC-06 automatic revocation of non-ORGANIZATION scopes
        UUID empId = UUID.randomUUID();
        TenantUser emp = new TenantUser(
                empId, orgA.tenantId(), orgA.orgId(), "worker@p1.test",
                passwordEncoder.encode("Emp@12345!"), "Floor Lead", TenantUserStatus.ACTIVE, Instant.now());
        emp.markEmailVerified(Instant.now());
        emp.applyPrimaryMembership(prodDeptId, team1Id, buId, branchId, loc1Id, Instant.now());
        userRepo.save(emp);
        membershipHistoryRepo.save(new MembershipHistory(
                UUID.randomUUID(), orgA.tenantId(), empId, prodDeptId, team1Id,
                buId, branchId, loc1Id, Instant.now().minusSeconds(60), empId, "Initial"));

        TenantUserRole assignment = userRoleRepo.save(new TenantUserRole(
                UUID.randomUUID(), orgA.tenantId(), empId, "ROLE_TENANT_DEPT_MANAGER"));
        TenantUserRoleScope deptScope = scopeRepo.save(
                TenantUserRoleScope.department(orgA.tenantId(), assignment.getId(), prodDeptId, empId, Instant.now()));
        TenantUserRoleScope buScope = scopeRepo.save(
                TenantUserRoleScope.businessUnit(orgA.tenantId(), assignment.getId(), buId, empId, Instant.now()));

        // OS-DEC-08: Exact-ID scope matching (BUSINESS_UNIT scope does NOT match DEPARTMENT or LOCATION)
        AuthenticatedPrincipal mgrPrincipal = new AuthenticatedPrincipal(
                empId, PrincipalScope.TENANT, orgA.tenantId(), orgA.orgId(),
                "worker@p1.test", Set.of("ROLE_TENANT_DEPT_MANAGER"), emp.getTokenVersion(), "jti-1");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(mgrPrincipal, null, List.of()));
        try {
            assertThat(authorizationEvaluator.hasAccess(
                    mgrPrincipal, "DEPT_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forBusinessUnit(orgA.tenantId(), buId))).isTrue();
            assertThat(authorizationEvaluator.hasAccess(
                    mgrPrincipal, "DEPT_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forDepartment(orgA.tenantId(), qcDeptId))).isFalse();
        } finally {
            SecurityContextHolder.clearContext();
        }

        // Non-admin cannot transfer -> 403
        String empToken = jwtTokenService.issueTenantToken(
                empId, orgA.tenantId(), orgA.orgId(), "worker@p1.test",
                Set.of("ROLE_TENANT_DEPT_MANAGER"), emp.getTokenVersion()).token();
        mockMvc.perform(post("/api/employees/" + empId + "/transfer")
                        .header("Authorization", "Bearer " + empToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", qcDeptId.toString(), "teamId", team2Id.toString()))))
                .andExpect(status().isForbidden());

        // Org Admin transfers employee from Production -> Quality Control
        mockMvc.perform(post("/api/employees/" + empId + "/transfer")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", qcDeptId.toString(),
                                "teamId", team2Id.toString(),
                                "reason", "Line rotation"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departmentId").value(qcDeptId.toString()))
                .andExpect(jsonPath("$.teamId").value(team2Id.toString()));

        // Verify old non-ORG scopes are REVOKED (OS-DEC-06)
        assertThat(scopeRepo.findById(deptScope.getId()).orElseThrow().getScopeStatus()).isEqualTo(ScopeStatus.REVOKED);
        assertThat(scopeRepo.findById(buScope.getId()).orElseThrow().getScopeStatus()).isEqualTo(ScopeStatus.REVOKED);

        // Verify MembershipHistory has 1 closed + 1 open row
        List<MembershipHistory> hist = membershipHistoryRepo.findByTenantIdAndUserIdOrderByValidFromDesc(orgA.tenantId(), empId);
        assertThat(hist).hasSize(2);
        assertThat(hist.get(0).getValidTo()).isNull();
        assertThat(hist.get(0).getDepartmentId()).isEqualTo(qcDeptId);
        assertThat(hist.get(1).getValidTo()).isNotNull();

        // Verify Audit events
        var audits = auditRepo.findByTenantIdOrderByOccurredAtDesc(orgA.tenantId());
        assertThat(audits).anyMatch(a -> "EMPLOYEE_TRANSFERRED".equals(a.getAction()));
        assertThat(audits).anyMatch(a -> "ROLE_SCOPES_REVOKED_ON_TRANSFER".equals(a.getAction()));
    }
}
