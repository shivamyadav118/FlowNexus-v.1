package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.aiconfigurator.infrastructure.AiUsageLogRepository;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinitionStatus;
import com.flownexus.modules.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseP2AiConfiguratorTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private WorkflowDefinitionRepository wfDefRepo;
    @Autowired private AiUsageLogRepository usageRepo;
    @Autowired private AuditEventRepository auditRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtTokenService jwtTokenService;

    private record OrgFixture(UUID orgId, UUID tenantId, String adminToken) {}

    private OrgFixture createActiveOrg(String suffix) throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "P2 Org " + suffix, OrganizationStatus.ACTIVE, Instant.now()));
        String token = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantId, orgId, "admin-" + suffix + "@p2.test", "Admin@12345!");
        UUID adminId = userRepo.findByTenantId(tenantId).get(0).getId();
        UUID roleId = userRoleRepo.findByTenantIdAndUserId(tenantId, adminId).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, roleId, adminId, Instant.now()));
        return new OrgFixture(orgId, tenantId, token);
    }

    @Test
    void documentIngestionProposalVersioningApprovalAndGenericPublication() throws Exception {
        OrgFixture orgA = createActiveOrg("a");
        OrgFixture orgB = createActiveOrg("b");

        // Malware signature rejected
        mockMvc.perform(post("/api/v1/documents/text")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fileName", "bad.txt",
                                "content", "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*"))))
                .andExpect(status().isBadRequest());

        // 1. Upload SOP with reporting line candidate (triggers OS-DEC-09 block)
        MvcResult docRes = mockMvc.perform(post("/api/v1/documents/text")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fileName", "apex-sop.txt",
                                "content", "Department: Winding\nDepartment: Testing\nSupervisor reports to Plant Head"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parseStatus").value("PARSED"))
                .andReturn();
        UUID docId = UUID.fromString(objectMapper.readTree(docRes.getResponse().getContentAsString()).get("id").asText());

        // Cross-tenant document read -> 404
        mockMvc.perform(get("/api/v1/documents/" + docId)
                        .header("Authorization", "Bearer " + orgB.adminToken()))
                .andExpect(status().isNotFound());

        // 2. Generate v1 proposal
        MvcResult genRes = mockMvc.perform(post("/api/v1/ai/proposals/generate")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("documentId", docId.toString(), "title", "Apex Config"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(1))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andReturn();
        JsonNode v1Json = objectMapper.readTree(genRes.getResponse().getContentAsString());
        UUID proposalId = UUID.fromString(v1Json.get("proposalId").asText());

        // Cannot publish unapproved v1 (CONF-01 / AI-WF-DEC-01) -> 409
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/1/publish")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isConflict());

        // Cannot approve v1 while OS-DEC-09 reportingLineCandidates present -> 409
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/1/approve")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isConflict());

        // 3. Create edited v2 without reportingLineCandidates -> v1 becomes SUPERSEDED
        String cleanProposalJson = """
                {
                  "organizationStructure": {
                    "businessUnits": [{"code": "BU_FANS", "name": "Fans BU", "description": "Fans"}],
                    "branches": [],
                    "locations": [],
                    "departments": [{"name": "Winding", "businessUnitCode": "BU_FANS", "teamNames": ["Coil Team"]}]
                  },
                  "workflows": [{
                    "name": "Winding Material Request",
                    "description": "AI draft",
                    "category": "MANUFACTURING",
                    "phases": [
                      {"sequenceOrder": 1, "nodeType": "START", "name": "Start"},
                      {"sequenceOrder": 2, "nodeType": "APPROVAL", "name": "Lead Review", "targetDepartmentName": "Winding", "targetRoleCode": "ROLE_TENANT_DEPT_MANAGER"},
                      {"sequenceOrder": 3, "nodeType": "END", "name": "Done"}
                    ]
                  }],
                  "dashboards": [{
                    "dashboardName": "Winding Overview",
                    "widgets": [{"widgetType": "WORKFLOW_KPI", "title": "Pending", "positionOrder": 1}]
                  }],
                  "reportingLineCandidates": []
                }
                """;
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("proposalJson", cleanProposalJson))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(2))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));

        // Non-admin employee cannot approve -> 403
        UUID empId = UUID.randomUUID();
        TenantUser emp = new TenantUser(empId, orgA.tenantId(), orgA.orgId(), "emp@p2.test",
                passwordEncoder.encode("Emp@123!"), "Emp", TenantUserStatus.ACTIVE, Instant.now());
        emp.markEmailVerified(Instant.now());
        userRepo.save(emp);
        String empToken = jwtTokenService.issueTenantToken(
                empId, orgA.tenantId(), orgA.orgId(), "emp@p2.test", Set.of("ROLE_TENANT_EMPLOYEE"), emp.getTokenVersion()).token();
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/2/approve")
                        .header("Authorization", "Bearer " + empToken))
                .andExpect(status().isForbidden());

        // 4. Approve v2 -> Publish idempotently
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/2/approve")
                        .header("Authorization", "Bearer " + orgA.adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/2/publish")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .header("Idempotency-Key", "idem-p2-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Idempotent replay with same Idempotency-Key returns same PUBLISHED version without duplicating org/wf
        mockMvc.perform(post("/api/v1/ai/proposals/" + proposalId + "/versions/2/publish")
                        .header("Authorization", "Bearer " + orgA.adminToken())
                        .header("Idempotency-Key", "idem-p2-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Verify Department created & Workflow created strictly as DRAFT (AI-WF-DEC-01)
        assertThat(deptRepo.findByTenantId(orgA.tenantId())).anyMatch(d -> "Winding".equals(d.getName()));
        assertThat(wfDefRepo.findAllByTenantId(orgA.tenantId()))
                .anyMatch(w -> "Winding Material Request".equals(w.getName()) && w.getStatus() == WorkflowDefinitionStatus.DRAFT);

        // Verify AI usage log & Audit trail
        assertThat(usageRepo.findByTenantIdOrderByCreatedAtDesc(orgA.tenantId())).hasSize(1);
        assertThat(auditRepo.findByTenantIdOrderByOccurredAtDesc(orgA.tenantId()))
                .anyMatch(a -> "AI_PROPOSAL_PUBLISHED".equals(a.getAction()));
    }
}
