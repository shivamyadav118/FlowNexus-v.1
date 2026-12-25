package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.application.DesignationService;
import com.flownexus.modules.organization.domain.CoreConfigurationStatus;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.CoreSecurityConfigChangedEvent;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseBDesignationAndCoreVersioningTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TeamRepository teamRepository;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired DesignationRepository designationRepository;
    @Autowired EmployeeDesignationHistoryRepository historyRepository;
    @Autowired AuditEventRepository auditEventRepository;
    @Autowired DesignationService designationService;
    @Autowired ApplicationEventPublisher eventPublisher;
    @Autowired TransactionTemplate transactionTemplate;

    private Organization orgA;
    private Organization orgB;
    private Department deptA1;
    private Department deptA2;
    private TenantUser adminA;
    private TenantUser mgrA1;
    private TenantUser empA1;
    private TenantUser empA2;
    private TenantUser adminB;
    private String adminAToken;
    private String mgrA1Token;
    private String empA1Token;
    private String adminBToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        orgA = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PhaseB Org A " + uniq, OrganizationStatus.ACTIVE, now));
        orgB = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PhaseB Org B " + uniq, OrganizationStatus.ACTIVE, now));

        deptA1 = departmentRepository.save(new Department(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(), "Eng " + uniq, now));
        deptA2 = departmentRepository.save(new Department(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(), "Fin " + uniq, now));
        Team teamA1 = teamRepository.save(new Team(UUID.randomUUID(), orgA.getTenantId(), deptA1.getId(), "Core " + uniq, now));
        Team teamA2 = teamRepository.save(new Team(UUID.randomUUID(), orgA.getTenantId(), deptA2.getId(), "Ops " + uniq, now));

        adminA = createVerifiedUser(orgA, "admin-a-" + uniq + "@pb.local", "AdminPass1!", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        mgrA1 = createVerifiedUser(orgA, "mgr-a-" + uniq + "@pb.local", "MgrPass1!", RoleConstants.TENANT_DEPT_MANAGER, deptA1.getId(), teamA1.getId(), now);
        empA1 = createVerifiedUser(orgA, "emp1-a-" + uniq + "@pb.local", "EmpPass1!", RoleConstants.TENANT_EMPLOYEE, deptA1.getId(), teamA1.getId(), now);
        empA2 = createVerifiedUser(orgA, "emp2-a-" + uniq + "@pb.local", "EmpPass1!", RoleConstants.TENANT_EMPLOYEE, deptA2.getId(), teamA2.getId(), now);
        adminB = createVerifiedUser(orgB, "admin-b-" + uniq + "@pb.local", "AdminPass1!", RoleConstants.TENANT_ORG_ADMIN, null, null, now);

        settingsRepository.save(new OrganizationSettings(orgA.getTenantId(), orgA.getId(), 72, now));
        settingsRepository.save(new OrganizationSettings(orgB.getTenantId(), orgB.getId(), 72, now));

        adminAToken = login(orgA.getTenantId(), adminA.getUserCode(), "AdminPass1!");
        mgrA1Token = login(orgA.getTenantId(), mgrA1.getUserCode(), "MgrPass1!");
        empA1Token = login(orgA.getTenantId(), empA1.getUserCode(), "EmpPass1!");
        adminBToken = login(orgB.getTenantId(), adminB.getUserCode(), "AdminPass1!");
    }

    @Test
    void designationCrudArchiveIsolationPermissionsAndHistoryLifecycleWork() throws Exception {
        // 1. Disabled by default -> create returns 409; read returns 200
        mockMvc.perform(get("/api/designations").header("Authorization", "Bearer " + empA1Token))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "SR_ENG", "name", "Senior Engineer", "levelOrder", 2))))
                .andExpect(status().isConflict());

        // Enable designation management via settings
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.designationEnabled").value(true));

        // 2. Dept Manager and Employee cannot create/update/archive designations (403)
        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + mgrA1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "MGR_DENIED", "name", "Denied", "levelOrder", 1))))
                .andExpect(status().isForbidden());

        // 3. Invalid code / level rejected (400)
        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "bad code!", "name", "Bad", "levelOrder", 1))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "VALID_CODE", "name", "Valid", "levelOrder", -1))))
                .andExpect(status().isBadRequest());

        // 4. Create two designations
        MvcResult d1Res = mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "sr_eng", "name", "Senior Engineer", "levelOrder", 2))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SR_ENG"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        UUID d1Id = UUID.fromString(objectMapper.readTree(d1Res.getResponse().getContentAsString()).get("id").asText());

        MvcResult d2Res = mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "STAFF_ENG", "name", "Staff Engineer", "levelOrder", 3))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID d2Id = UUID.fromString(objectMapper.readTree(d2Res.getResponse().getContentAsString()).get("id").asText());

        // 5. Cross-tenant access/assignment returns 404 (non-disclosing)
        mockMvc.perform(get("/api/designations/" + d1Id).header("Authorization", "Bearer " + adminBToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/employees/" + empA1.getId() + "/designation")
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationId", d1Id))))
                .andExpect(status().isNotFound());

        // 6. Dept Manager scope: can assign empA1 (deptA1), denied for empA2 (deptA2)
        mockMvc.perform(put("/api/employees/" + empA2.getId() + "/designation")
                        .header("Authorization", "Bearer " + mgrA1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationId", d1Id, "reason", "Out of scope"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/employees/" + empA1.getId() + "/designation")
                        .header("Authorization", "Bearer " + mgrA1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationId", d1Id, "reason", "Initial"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.designationId").value(d1Id.toString()));

        // 7. Archiving assigned designation rejected (409)
        mockMvc.perform(post("/api/designations/" + d1Id + "/archive")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isConflict());

        // 8. Change designation d1 -> d2, then clear -> null
        mockMvc.perform(put("/api/employees/" + empA1.getId() + "/designation")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationId", d2Id, "reason", "Promoted"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.designationId").value(d2Id.toString()));

        mockMvc.perform(put("/api/employees/" + empA1.getId() + "/designation")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Cleared"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.designationId").doesNotExist());

        // Verify history has 3 intervals (d1 closed, d2 closed, null open) with monotonic valid_to > valid_from
        var historyPage = mockMvc.perform(get("/api/employees/" + empA1.getId() + "/designation-history")
                        .header("Authorization", "Bearer " + empA1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andReturn();
        var content = objectMapper.readTree(historyPage.getResponse().getContentAsString()).get("content");
        assertThat(content.get(0).get("designationId").isNull()).isTrue();
        assertThat(content.get(0).get("validTo").isNull()).isTrue();
        assertThat(content.get(1).get("designationId").asText()).isEqualTo(d2Id.toString());
        assertThat(content.get(1).get("validTo").asText()).isEqualTo(content.get(0).get("validFrom").asText());

        // 9. Archive d1 now succeeds (terminal: subsequent update returns 409)
        mockMvc.perform(post("/api/designations/" + d1Id + "/archive")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Retired"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        mockMvc.perform(patch("/api/designations/" + d1Id)
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Updated", "levelOrder", 5))))
                .andExpect(status().isConflict());
    }

    @Test
    void coreConfigVersioningInvalidationResubmissionDeduplicationAndRollbackWork() throws Exception {
        // 1. Enable designation management -> requires at least 1 active designation before employeeDesignationConfigured=true
        mockMvc.perform(patch("/api/organization/settings")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("designationEnabled", true))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", true,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isConflict());

        // Create 1 active designation
        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "ENG_1", "name", "Engineer I", "levelOrder", 1))))
                .andExpect(status().isCreated());

        // 2. Dept Manager cannot update/submit/approve Core Config (403)
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + mgrA1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true, "employeeDesignationConfigured", true,
                                "rolesConfigured", true, "permissionsConfigured", true, "accessScopesConfigured", true))))
                .andExpect(status().isForbidden());

        // 3. Update checklist -> submit -> self-approve
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true, "employeeDesignationConfigured", true,
                                "rolesConfigured", true, "permissionsConfigured", true, "accessScopesConfigured", true))))
                .andExpect(status().isOk());

        MvcResult subRes = mockMvc.perform(post("/api/organization/core-config/submit")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andReturn();
        long submittedVer = objectMapper.readTree(subRes.getResponse().getContentAsString()).get("submittedVersion").asLong();

        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approvedVersion").value(submittedVer))
                .andExpect(jsonPath("$.approvedBy").value(adminA.getId().toString()));

        // 4. Master-data mutation (create designation) invalidates approval and clears submittedVersion -> approve returns 409 until resubmitted
        mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "ENG_2", "name", "Engineer II", "levelOrder", 2))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isConflict());

        // Resubmit & approve succeeds
        mockMvc.perform(post("/api/organization/core-config/submit")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // 5. Event deduplication within same transaction vs independent transactions + rollback consistency
        long versionBeforeDedup = settingsRepository.findByTenantId(orgA.getTenantId()).orElseThrow().getCoreConfigVersion();
        UUID sameEventId = UUID.randomUUID();
        var adminPrincipal = new AuthenticatedPrincipal(adminA.getId(), PrincipalScope.TENANT, orgA.getTenantId(), orgA.getId(),
                adminA.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");

        transactionTemplate.executeWithoutResult(status -> {
            var ev = new CoreSecurityConfigChangedEvent(sameEventId, orgA.getTenantId(), orgA.getId(), adminA.getId(), RoleConstants.TENANT_ORG_ADMIN, "DEDUP_TEST");
            eventPublisher.publishEvent(ev);
            eventPublisher.publishEvent(ev);
        });
        long versionAfterDedup = settingsRepository.findByTenantId(orgA.getTenantId()).orElseThrow().getCoreConfigVersion();
        assertThat(versionAfterDedup).isEqualTo(versionBeforeDedup + 1);

        // Rollback consistency: failed transaction rolls back version increment
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            eventPublisher.publishEvent(new CoreSecurityConfigChangedEvent(
                    UUID.randomUUID(), orgA.getTenantId(), orgA.getId(), adminA.getId(), RoleConstants.TENANT_ORG_ADMIN, "ROLLBACK_TEST"));
            throw new RuntimeException("Simulated failure");
        })).isInstanceOf(RuntimeException.class);
        assertThat(settingsRepository.findByTenantId(orgA.getTenantId()).orElseThrow().getCoreConfigVersion())
                .isEqualTo(versionAfterDedup);
    }

    private TenantUser createVerifiedUser(
            Organization org, String email, String rawPass, String role, UUID deptId, UUID teamId, Instant now
    ) {
        TenantUser user = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(), email,
                passwordEncoder.encode(rawPass), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        if (deptId != null) {
            user.setPrimaryMembership(deptId, teamId, now);
        }
        user = tenantUserRepository.save(user);
        if (deptId != null) {
            identityUserService.assignRole(org.getTenantId(), user.getId(), role, deptId, user.getId());
        } else {
            identityUserService.assignRole(org.getTenantId(), user.getId(), role);
        }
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
