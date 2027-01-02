package com.flownexus.integration;

import com.flownexus.modules.aiconfigurator.application.AiConfiguratorService;
import com.flownexus.modules.aiconfigurator.application.BlueprintValidator;
import com.flownexus.modules.aiconfigurator.application.CapabilityContextService;
import com.flownexus.modules.aiconfigurator.application.FlowNexusKnowledgeService;
import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import com.flownexus.modules.aiconfigurator.domain.ProposalStatus;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class OrganizationIntelligenceIntegrationTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private FlowNexusKnowledgeService knowledgeService;
    @Autowired private CapabilityContextService capabilityContextService;
    @Autowired private OperationConfigurationService operationConfigService;
    @Autowired private BlueprintValidator blueprintValidator;
    @Autowired private DocumentIntelligenceService docService;
    @Autowired private AiConfiguratorService configuratorService;
    @Autowired private OrganizationStructureService orgStructureService;
    @Autowired private WorkflowDefinitionService wfDefService;

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void enforcesKnowledgeIsolationCapabilityAuthorizationBlueprintValidationAndFullLifecycle() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID tenantA = UUID.randomUUID();
        UUID orgA = UUID.randomUUID();
        orgRepo.save(new Organization(orgA, tenantA, "Intel A " + uniq, OrganizationStatus.ACTIVE, now));
        UUID adminAId = UUID.randomUUID();
        TenantUser adminA = new TenantUser(adminAId, tenantA, orgA, "intel-a-" + uniq + "@a.local",
                passwordEncoder.encode("Pass123!"), "Admin A", TenantUserStatus.ACTIVE, now);
        adminA.markEmailVerified(now);
        userRepo.save(adminA);
        identityUserService.assignRole(tenantA, adminAId, RoleConstants.TENANT_ORG_ADMIN, null, null);
        AuthenticatedPrincipal pA = new AuthenticatedPrincipal(
                adminAId, PrincipalScope.TENANT, tenantA, orgA, adminA.getNormalizedEmail(),
                Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-a");

        UUID tenantB = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        orgRepo.save(new Organization(orgB, tenantB, "Intel B " + uniq, OrganizationStatus.ACTIVE, now));

        // 1. Knowledge isolation: global entries visible to both, tenantA entry hidden from tenantB
        knowledgeService.addTenantKnowledge(
                tenantA, "PRODUCT_DOC", "Tenant A Secret Policy", "Confidential SOP A", "secret", "sop-a");
        assertThat(knowledgeService.listVisibleKnowledge(tenantA))
                .anyMatch(k -> "Tenant A Secret Policy".equals(k.getTitle()));
        assertThat(knowledgeService.listVisibleKnowledge(tenantB))
                .noneMatch(k -> "Tenant A Secret Policy".equals(k.getTitle()));

        // 2. Capability discovery: disabled by default -> empty; enabled -> MFG_INVENTORY_AVAILABILITY_CHECK exposed
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(pA, null, List.of()));
        assertThat(capabilityContextService.listAuthorizedCapabilities(pA)).isEmpty();
        operationConfigService.configure(pA, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());
        assertThat(capabilityContextService.listAuthorizedCapabilities(pA))
                .extracting(op -> op.operationCode())
                .containsExactly(MfgInventoryAvailabilityHandler.OPERATION_CODE);

        // 3. BlueprintValidator catches circular hierarchy, missing START/END, unauthorized ops, and OS-DEC-09
        String invalidBlueprint = """
                {
                  "schemaVersion": "1.0",
                  "organizationStructure": {
                    "departments": [
                      { "name": "DeptA", "parentDepartmentName": "DeptB" },
                      { "name": "DeptB", "parentDepartmentName": "DeptA" }
                    ]
                  },
                  "workflows": [{
                    "name": "Bad WF",
                    "phases": [{ "sequenceOrder": 1, "nodeType": "BUSINESS_OPERATION", "name": "BadOp", "operationCode": "UNREGISTERED_OP" }]
                  }],
                  "reportingLineCandidates": ["Bob reports to Alice"]
                }
                """;
        var badResult = blueprintValidator.validate(invalidBlueprint, pA);
        assertThat(badResult.valid()).isFalse();
        assertThat(badResult.errors()).anyMatch(e -> e.contains("CIRCULAR_DEPARTMENT_HIERARCHY"));
        assertThat(badResult.errors()).anyMatch(e -> e.contains("MISSING_START_NODE"));
        assertThat(badResult.errors()).anyMatch(e -> e.contains("UNAUTHORIZED_OR_DISABLED_OPERATION"));
        assertThat(badResult.errors()).anyMatch(e -> e.contains("OS_DEC_09_REPORTING_HIERARCHY_DEFERRED"));

        // 4. Full lifecycle: generate -> edit -> validate -> submit-approval -> approve -> apply (idempotent)
        UploadedDocument doc = docService.ingestDocument(
                tenantA, orgA, "blueprint.txt", "text/plain",
                "Department: Engineering\nDepartment: Quality".getBytes(StandardCharsets.UTF_8), pA);
        AiProposalVersion v1 = configuratorService.generateFromDocument(tenantA, orgA, doc.getId(), "Intel Blueprint", pA);
        assertThat(v1.getStatus()).isEqualTo(ProposalStatus.PENDING_REVIEW);

        String richBlueprint = """
                {
                  "schemaVersion": "1.0",
                  "assistantSummary": "Adapted IT & Quality blueprint",
                  "organizationDetails": { "organizationType": "IT & Engineering", "operationalSummary": "Agile delivery" },
                  "organizationStructure": {
                    "businessUnits": [], "branches": [], "locations": [],
                    "departments": [
                      { "name": "Engineering", "description": "Software delivery", "responsibilities": ["Build"], "rationale": "Core", "teamNames": ["Platform"] },
                      { "name": "Quality", "description": "QA verification", "responsibilities": ["Verify"], "rationale": "Release gate", "teamNames": ["Automation"] }
                    ]
                  },
                  "roles": [
                    {
                      "roleCode": "QA_REVIEWER",
                      "name": "QA Reviewer",
                      "departmentName": "Quality",
                      "responsibilities": ["Approve releases"],
                      "recommendedPermissions": ["MFG_INVENTORY_READ", "RBAC_ROLE_MANAGE"],
                      "rationale": "Needs read access without admin privileges"
                    }
                  ],
                  "communicationRelationships": [
                    { "fromDepartment": "Engineering", "toDepartment": "Quality", "handoffType": "APPROVAL", "purpose": "Release sign-off" }
                  ],
                  "workflows": [{
                    "name": "Release Gate",
                    "description": "QA release approval",
                    "category": "ENGINEERING",
                    "phases": [
                      { "sequenceOrder": 1, "nodeType": "START", "name": "Start" },
                      { "sequenceOrder": 2, "nodeType": "APPROVAL", "name": "QA Signoff", "targetDepartmentName": "Quality", "targetRoleCode": "QA_REVIEWER" },
                      { "sequenceOrder": 3, "nodeType": "END", "name": "Complete" }
                    ]
                  }],
                  "dashboards": [],
                  "assumptions": ["Single release branch"],
                  "warnings": [],
                  "sourceReferences": [],
                  "reportingLineCandidates": []
                }
                """;
        AiProposalVersion v2 = configuratorService.createEditedVersion(tenantA, v1.getProposalId(), richBlueprint, pA);
        assertThat(v2.getVersionNumber()).isEqualTo(2);

        AiProposalVersion validated = configuratorService.validateVersion(tenantA, v1.getProposalId(), 2, pA);
        assertThat(validated.getStatus()).isEqualTo(ProposalStatus.VALIDATED);

        AiProposalVersion pendingApproval = configuratorService.submitForApproval(tenantA, v1.getProposalId(), 2, pA);
        assertThat(pendingApproval.getStatus()).isEqualTo(ProposalStatus.PENDING_APPROVAL);

        // Cannot apply before approval
        assertThatThrownBy(() -> configuratorService.applyVersion(tenantA, v1.getProposalId(), 2, "apply-1", pA))
                .isInstanceOf(IllegalStateException.class);

        AiProposalVersion approved = configuratorService.approveVersion(tenantA, v1.getProposalId(), 2, pA);
        assertThat(approved.getStatus()).isEqualTo(ProposalStatus.APPROVED);

        AiProposalVersion applied = configuratorService.applyVersion(tenantA, v1.getProposalId(), 2, "apply-1", pA);
        assertThat(applied.getStatus()).isEqualTo(ProposalStatus.APPLIED);

        // Idempotent duplicate apply returns same APPLIED version without duplicating departments/workflows
        AiProposalVersion reApplied = configuratorService.applyVersion(tenantA, v1.getProposalId(), 2, "apply-1", pA);
        assertThat(reApplied.getId()).isEqualTo(applied.getId());

        assertThat(orgStructureService.listActiveDepartments(tenantA))
                .extracting(d -> d.getName())
                .contains("Engineering", "Quality");
        assertThat(roleRepo.findByTenantIdAndCode(tenantA, "QA_REVIEWER")).isPresent();
        assertThat(wfDefService.listByTenant(tenantA))
                .extracting(w -> w.getName())
                .contains("Release Gate");
    }
}
