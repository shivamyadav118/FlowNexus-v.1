package com.flownexus.integration;

import com.flownexus.modules.aiconfigurator.application.AiConfiguratorService;
import com.flownexus.modules.aiconfigurator.application.FlowNexusKnowledgeService;
import com.flownexus.modules.aiconfigurator.domain.AiKnowledgeEntry;
import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import com.flownexus.modules.aiconfigurator.domain.ProposalStatus;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.operationregistry.application.OperationBindingService;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.domain.NodeType;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowVersion;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class Phase2DeepIntegrationTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private DocumentIntelligenceService docService;
    @Autowired private AiConfiguratorService configuratorService;
    @Autowired private FlowNexusKnowledgeService knowledgeService;
    @Autowired private OperationConfigurationService operationConfigService;
    @Autowired private OperationBindingService operationBindingService;
    @Autowired private ManufacturingService mfgService;
    @Autowired private OrganizationStructureService orgService;
    @Autowired private WorkflowDefinitionService wfDefService;
    @Autowired private WorkflowRuntimeService wfRuntimeService;
    @Autowired private WorkflowTaskRepository taskRepo;

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    private void setAuth(AuthenticatedPrincipal p, String... extraAuthorities) {
        List<SimpleGrantedAuthority> auths = new ArrayList<>();
        auths.add(new SimpleGrantedAuthority("SCOPE_" + p.scope().name()));
        for (String r : p.roles()) {
            auths.add(new SimpleGrantedAuthority(r));
        }
        for (String a : extraAuthorities) {
            auths.add(new SimpleGrantedAuthority(a));
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, auths));
    }

    private AuthenticatedPrincipal createTenantAdmin(UUID tenantId, UUID orgId, String emailPrefix) {
        Instant now = Instant.now();
        UUID adminId = UUID.randomUUID();
        TenantUser user = new TenantUser(
                adminId, tenantId, orgId, emailPrefix + "@abc.local",
                passwordEncoder.encode("Pass123!"), "Admin " + emailPrefix, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        userRepo.save(user);
        identityUserService.assignRole(tenantId, adminId, RoleConstants.TENANT_ORG_ADMIN, null, null);
        return new AuthenticatedPrincipal(
                adminId, PrincipalScope.TENANT, tenantId, orgId, user.getNormalizedEmail(),
                Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-" + emailPrefix);
    }

    private AuthenticatedPrincipal createTenantUser(UUID tenantId, UUID orgId, String emailPrefix, String role, UUID deptId) {
        Instant now = Instant.now();
        UUID uid = UUID.randomUUID();
        TenantUser user = new TenantUser(
                uid, tenantId, orgId, emailPrefix + "@abc.local",
                passwordEncoder.encode("Pass123!"), "User " + emailPrefix, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        userRepo.save(user);
        identityUserService.assignRole(tenantId, uid, role, deptId, null);
        return new AuthenticatedPrincipal(
                uid, PrincipalScope.TENANT, tenantId, orgId, user.getNormalizedEmail(),
                Set.of(role), 1L, "jti-" + emailPrefix);
    }

    @Test
    void phaseB_abcElectronicsManufacturingEndToEndOrganizationConfiguration() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "ABC Electronics Manufacturing " + uniq, OrganizationStatus.ACTIVE, now));
        AuthenticatedPrincipal admin = createTenantAdmin(tenantId, orgId, "abc-admin-" + uniq);
        setAuth(admin, "OPERATION_CONFIG_MANAGE", "ORG_EMPLOYEE_MANAGE");

        operationConfigService.configure(
                admin, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());

        String abcPolicyDoc = """
                Company: ABC Electronics Manufacturing
                Products: Ceiling fans, LED lights, Electric motors, Electrical components
                Department: Management
                Department: Sales
                Department: Engineering and R&D
                Department: Procurement
                Department: Inventory
                Department: Production Planning
                Department: Manufacturing
                Department: Quality Assurance
                Department: Maintenance
                Department: Dispatch
                Department: Finance
                Department: HR
                Department: IT
                """;
        UploadedDocument doc = docService.ingestDocument(
                tenantId, orgId, "abc-policy.txt", "text/plain",
                abcPolicyDoc.getBytes(StandardCharsets.UTF_8), admin);

        AiProposalVersion v1 = configuratorService.generateFromDocument(
                tenantId, orgId, doc.getId(), "ABC Electronics Blueprint", admin);
        assertThat(v1.getVersionNumber()).isEqualTo(1);
        assertThat(v1.getProposalJson()).contains("MFG_INVENTORY_AVAILABILITY_CHECK");
        assertThat(v1.getProposalJson()).contains("Quality Assurance");

        // Validate -> Edit (supersedes v1) -> Validate v2 -> Submit -> Approve -> Apply
        AiProposalVersion validatedV1 = configuratorService.validateVersion(tenantId, v1.getProposalId(), 1, admin);
        assertThat(validatedV1.getStatus()).isEqualTo(ProposalStatus.VALIDATED);

        AiProposalVersion v2 = configuratorService.createEditedVersion(
                tenantId, v1.getProposalId(), v1.getProposalJson(), admin);
        assertThat(v2.getVersionNumber()).isEqualTo(2);
        assertThat(configuratorService.listVersions(tenantId, v1.getProposalId()).stream()
                .filter(v -> v.getVersionNumber() == 1).findFirst().orElseThrow().getStatus())
                .isEqualTo(ProposalStatus.SUPERSEDED);

        configuratorService.validateVersion(tenantId, v1.getProposalId(), 2, admin);
        configuratorService.submitForApproval(tenantId, v1.getProposalId(), 2, admin);
        configuratorService.approveVersion(tenantId, v1.getProposalId(), 2, admin);
        AiProposalVersion applied = configuratorService.applyVersion(
                tenantId, v1.getProposalId(), 2, "abc-apply-" + uniq, admin);
        assertThat(applied.getStatus()).isEqualTo(ProposalStatus.APPLIED);

        // Verify actual persisted domain records
        List<Department> persistedDepts = orgService.listActiveDepartments(tenantId);
        assertThat(persistedDepts).extracting(Department::getName).containsExactlyInAnyOrder(
                "Management", "Sales", "Engineering and R&D", "Procurement", "Inventory",
                "Production Planning", "Manufacturing", "Quality Assurance", "Maintenance",
                "Dispatch", "Finance", "HR", "IT");
        assertThat(roleRepo.findByTenantIdAndCode(tenantId, "OPERATIONS_COORDINATOR")).isPresent();
        assertThat(wfDefService.listByTenant(tenantId))
                .anyMatch(wf -> "Inventory to Procurement Replenishment".equals(wf.getName()));

        // Idempotent replay with same key returns APPLIED without duplicating departments
        AiProposalVersion replay = configuratorService.applyVersion(
                tenantId, v1.getProposalId(), 2, "abc-apply-" + uniq, admin);
        assertThat(replay.getId()).isEqualTo(applied.getId());
        assertThat(orgService.listActiveDepartments(tenantId)).hasSize(13);
    }

    @Test
    void phaseC_interdepartmentalWorkflowIntegrationScenarios() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "ABC Ops " + uniq, OrganizationStatus.ACTIVE, now));
        AuthenticatedPrincipal admin = createTenantAdmin(tenantId, orgId, "ops-admin-" + uniq);
        setAuth(admin, "OPERATION_CONFIG_MANAGE", "MFG_INVENTORY_READ",
                "WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT", "WORKFLOW_VALIDATE", "WORKFLOW_PUBLISH");

        Department inventoryDept = orgService.createDepartment(tenantId, orgId, "Inventory", null, admin);
        Department procurementDept = orgService.createDepartment(tenantId, orgId, "Procurement", null, admin);
        Department salesDept = orgService.createDepartment(tenantId, orgId, "Sales", null, admin);
        Department ppcDept = orgService.createDepartment(tenantId, orgId, "Production Planning", null, admin);
        Department mfgDept = orgService.createDepartment(tenantId, orgId, "Manufacturing", null, admin);
        Department qaDept = orgService.createDepartment(tenantId, orgId, "Quality Assurance", null, admin);

        AuthenticatedPrincipal procMgr = createTenantUser(
                tenantId, orgId, "proc-" + uniq, RoleConstants.TENANT_DEPT_MANAGER, procurementDept.getId());
        AuthenticatedPrincipal ppcMgr = createTenantUser(
                tenantId, orgId, "ppc-" + uniq, RoleConstants.TENANT_DEPT_MANAGER, ppcDept.getId());
        AuthenticatedPrincipal qaMgr = createTenantUser(
                tenantId, orgId, "qa-" + uniq, RoleConstants.TENANT_DEPT_MANAGER, qaDept.getId());

        // Seed inventory item for Scenario 1
        mfgService.createUom(tenantId, "PCS", "Pieces");
        MfgProduct stator = mfgService.createProduct(tenantId, "CF-STATOR-01", "Ceiling Fan Stator Coil", "RAW_MATERIAL", "PCS", 10L);
        mfgService.seedStock(tenantId, stator.getId(), 25L, "INIT-STOCK", admin.actorId());
        operationConfigService.configure(
                admin, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());

        // Scenario 1: Inventory -> Procurement via BUSINESS_OPERATION + APPROVAL
        WorkflowDefinition invProcDef = wfDefService.createDraft(
                tenantId, orgId, inventoryDept.getId(), "Inv to Procurement " + uniq, "Replenishment", "OPERATIONS", admin);
        WorkflowVersion invVer = wfDefService.listVersions(tenantId, invProcDef.getId()).get(0);
        wfDefService.addPhase(tenantId, invProcDef.getId(), invVer.getId(), 1,
                NodeType.START, "Start", null, false, "ALL", null, inventoryDept.getId(), null, admin);
        wfDefService.addPhase(tenantId, invProcDef.getId(), invVer.getId(), 2,
                NodeType.BUSINESS_OPERATION, "Check Stock", null, false, "ALL",
                "{\"workflowNodeId\":\"inv-check-node\"}", inventoryDept.getId(), null, admin);
        wfDefService.addPhase(tenantId, invProcDef.getId(), invVer.getId(), 3,
                NodeType.APPROVAL, "Procurement Review", null, false, "ALL", null,
                procurementDept.getId(), RoleConstants.TENANT_DEPT_MANAGER, admin);
        wfDefService.addPhase(tenantId, invProcDef.getId(), invVer.getId(), 4,
                NodeType.END, "Done", null, false, "ALL", null, procurementDept.getId(), null, admin);
        operationBindingService.createOrUpdateBinding(
                admin, invProcDef.getId(), "inv-check-node",
                MfgInventoryAvailabilityHandler.OPERATION_CODE, 1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"sku\"},\"requestedQty\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"requiredQuantity\"}}",
                "{\"inventoryAvailable\":\"sufficientDirect\"}", true);
        wfDefService.validateAndPublish(tenantId, invProcDef.getId(), admin, "{}");

        WorkflowInstance invDraft = wfRuntimeService.createDraft(
                tenantId, orgId, invProcDef.getId(), admin.actorId(),
                "{\"sku\":\"CF-STATOR-01\",\"requiredQuantity\":50}");
        WorkflowInstance invInst = wfRuntimeService.submit(
                tenantId, orgId, invDraft.getId(), admin.actorId(), RoleConstants.TENANT_ORG_ADMIN, "inv-proc-" + uniq);
        List<WorkflowTask> procTasks = taskRepo.findAllByInstanceIdAndTenantId(invInst.getId(), tenantId);
        assertThat(procTasks).hasSize(1);
        WorkflowTask procTask = procTasks.get(0);
        assertThat(procTask.getTargetDepartmentId()).isEqualTo(procurementDept.getId());
        wfRuntimeService.claimTask(tenantId, orgId, procTask.getId(), procMgr.actorId(), RoleConstants.TENANT_DEPT_MANAGER);
        wfRuntimeService.approveTask(tenantId, orgId, invInst.getId(), procTask.getId(), procMgr.actorId(),
                RoleConstants.TENANT_DEPT_MANAGER, "PO initiated");
        assertThat(wfRuntimeService.getInstance(tenantId, invInst.getId()).getStatus())
                .isEqualTo(InstanceStatus.COMPLETED);

        // Scenario 2: Sales -> Production Planning
        WorkflowDefinition salesPpcDef = wfDefService.createDraft(
                tenantId, orgId, salesDept.getId(), "Sales to PPC " + uniq, "Order planning", "OPERATIONS", admin);
        WorkflowVersion salesVer = wfDefService.listVersions(tenantId, salesPpcDef.getId()).get(0);
        wfDefService.addPhase(tenantId, salesPpcDef.getId(), salesVer.getId(), 1,
                NodeType.START, "Order Verified", null, false, "ALL", null, salesDept.getId(), null, admin);
        wfDefService.addPhase(tenantId, salesPpcDef.getId(), salesVer.getId(), 2,
                NodeType.APPROVAL, "PPC Capacity Review", null, false, "ALL", null,
                ppcDept.getId(), RoleConstants.TENANT_DEPT_MANAGER, admin);
        wfDefService.addPhase(tenantId, salesPpcDef.getId(), salesVer.getId(), 3,
                NodeType.END, "Scheduled", null, false, "ALL", null, ppcDept.getId(), null, admin);
        wfDefService.validateAndPublish(tenantId, salesPpcDef.getId(), admin, "{}");

        WorkflowInstance salesDraft = wfRuntimeService.createDraft(
                tenantId, orgId, salesPpcDef.getId(), admin.actorId(), "{\"orderCode\":\"SO-1001\",\"qty\":500}");
        WorkflowInstance salesInst = wfRuntimeService.submit(
                tenantId, orgId, salesDraft.getId(), admin.actorId(), RoleConstants.TENANT_ORG_ADMIN, "sales-ppc-" + uniq);
        WorkflowTask ppcTask = taskRepo.findAllByInstanceIdAndTenantId(salesInst.getId(), tenantId).get(0);
        assertThat(ppcTask.getTargetDepartmentId()).isEqualTo(ppcDept.getId());
        wfRuntimeService.claimTask(tenantId, orgId, ppcTask.getId(), ppcMgr.actorId(), RoleConstants.TENANT_DEPT_MANAGER);
        wfRuntimeService.approveTask(tenantId, orgId, salesInst.getId(), ppcTask.getId(), ppcMgr.actorId(),
                RoleConstants.TENANT_DEPT_MANAGER, "Capacity confirmed");
        assertThat(wfRuntimeService.getInstance(tenantId, salesInst.getId()).getStatus())
                .isEqualTo(InstanceStatus.COMPLETED);

        // Scenario 3: Production -> Quality (rejection rework path + pass completion path)
        WorkflowDefinition prodQaDef = wfDefService.createDraft(
                tenantId, orgId, mfgDept.getId(), "Prod to QA " + uniq, "Inspection", "QUALITY", admin);
        WorkflowVersion qaVer = wfDefService.listVersions(tenantId, prodQaDef.getId()).get(0);
        wfDefService.addPhase(tenantId, prodQaDef.getId(), qaVer.getId(), 1,
                NodeType.START, "Batch Produced", null, false, "ALL", null, mfgDept.getId(), null, admin);
        wfDefService.addPhase(tenantId, prodQaDef.getId(), qaVer.getId(), 2,
                NodeType.APPROVAL, "QA Inspection", null, false, "ALL", null,
                qaDept.getId(), RoleConstants.TENANT_DEPT_MANAGER, admin);
        wfDefService.addPhase(tenantId, prodQaDef.getId(), qaVer.getId(), 3,
                NodeType.END, "Released", null, false, "ALL", null, qaDept.getId(), null, admin);
        wfDefService.validateAndPublish(tenantId, prodQaDef.getId(), admin, "{}");

        WorkflowInstance qaFailDraft = wfRuntimeService.createDraft(
                tenantId, orgId, prodQaDef.getId(), admin.actorId(), "{\"batch\":\"B-01\"}");
        WorkflowInstance qaFailInst = wfRuntimeService.submit(
                tenantId, orgId, qaFailDraft.getId(), admin.actorId(), RoleConstants.TENANT_ORG_ADMIN, "qa-fail-" + uniq);
        WorkflowTask qaFailTask = taskRepo.findAllByInstanceIdAndTenantId(qaFailInst.getId(), tenantId).get(0);
        wfRuntimeService.claimTask(tenantId, orgId, qaFailTask.getId(), qaMgr.actorId(), RoleConstants.TENANT_DEPT_MANAGER);
        wfRuntimeService.rejectTask(tenantId, orgId, qaFailInst.getId(), qaFailTask.getId(), qaMgr.actorId(),
                RoleConstants.TENANT_DEPT_MANAGER, "REWORK_REQUIRED", "Insulation resistance failed");
        assertThat(wfRuntimeService.getInstance(tenantId, qaFailInst.getId()).getStatus())
                .isEqualTo(InstanceStatus.REJECTED);

        WorkflowInstance qaPassDraft = wfRuntimeService.createDraft(
                tenantId, orgId, prodQaDef.getId(), admin.actorId(), "{\"batch\":\"B-02\"}");
        WorkflowInstance qaPassInst = wfRuntimeService.submit(
                tenantId, orgId, qaPassDraft.getId(), admin.actorId(), RoleConstants.TENANT_ORG_ADMIN, "qa-pass-" + uniq);
        WorkflowTask qaPassTask = taskRepo.findAllByInstanceIdAndTenantId(qaPassInst.getId(), tenantId).get(0);
        wfRuntimeService.claimTask(tenantId, orgId, qaPassTask.getId(), qaMgr.actorId(), RoleConstants.TENANT_DEPT_MANAGER);
        wfRuntimeService.approveTask(tenantId, orgId, qaPassInst.getId(), qaPassTask.getId(), qaMgr.actorId(),
                RoleConstants.TENANT_DEPT_MANAGER, "QA passed");
        assertThat(wfRuntimeService.getInstance(tenantId, qaPassInst.getId()).getStatus())
                .isEqualTo(InstanceStatus.COMPLETED);
    }

    @Test
    void phaseD_and_phaseE_lifecycleSecurityIdempotencyAndTenantIsolation() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantA = UUID.randomUUID();
        UUID orgA = UUID.randomUUID();
        orgRepo.save(new Organization(orgA, tenantA, "Sec A " + uniq, OrganizationStatus.ACTIVE, now));
        AuthenticatedPrincipal adminA = createTenantAdmin(tenantA, orgA, "sec-a-" + uniq);
        AuthenticatedPrincipal empA = createTenantUser(tenantA, orgA, "emp-a-" + uniq, RoleConstants.TENANT_EMPLOYEE, null);

        UUID tenantB = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        orgRepo.save(new Organization(orgB, tenantB, "Sec B " + uniq, OrganizationStatus.ACTIVE, now));
        AuthenticatedPrincipal adminB = createTenantAdmin(tenantB, orgB, "sec-b-" + uniq);

        setAuth(adminA, "ORG_EMPLOYEE_MANAGE");
        UploadedDocument docA = docService.ingestDocument(
                tenantA, orgA, "sec.txt", "text/plain",
                "Department: Finance\n".getBytes(StandardCharsets.UTF_8), adminA);
        AiProposalVersion v1 = configuratorService.generateFromDocument(tenantA, orgA, docA.getId(), "Sec Proposal", adminA);

        // Unauthorized employee cannot approve or apply
        assertThatThrownBy(() -> configuratorService.approveVersion(tenantA, v1.getProposalId(), 1, empA))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> configuratorService.applyVersion(tenantA, v1.getProposalId(), 1, "k1", empA))
                .isInstanceOf(AccessDeniedException.class);

        // Cross-tenant isolation: tenant B cannot read or mutate tenant A's proposal or knowledge
        AiKnowledgeEntry knowA = knowledgeService.addTenantKnowledge(
                tenantA, "PRODUCT_DOC", "Secret A", "Confidential", "a", "ref-a");
        assertThatThrownBy(() -> configuratorService.listVersions(tenantB, v1.getProposalId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> knowledgeService.updateTenantKnowledge(tenantB, knowA.getId(), "Hacked", "x", null))
                .isInstanceOf(IllegalArgumentException.class);

        // Invalid blueprint cannot be approved directly
        AiProposalVersion badVer = configuratorService.createEditedVersion(
                tenantA, v1.getProposalId(), "{\"organizationStructure\":{\"departments\":[]}}", adminA);
        assertThatThrownBy(() -> configuratorService.approveVersion(tenantA, v1.getProposalId(), badVer.getVersionNumber(), adminA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only valid blueprints can be approved");

        // Rejected version cannot be applied
        AiProposalVersion v3 = configuratorService.createEditedVersion(
                tenantA, v1.getProposalId(), v1.getProposalJson(), adminA);
        configuratorService.validateVersion(tenantA, v1.getProposalId(), v3.getVersionNumber(), adminA);
        configuratorService.rejectVersion(tenantA, v1.getProposalId(), v3.getVersionNumber(), "Not aligned", adminA);
        assertThatThrownBy(() -> configuratorService.applyVersion(tenantA, v1.getProposalId(), v3.getVersionNumber(), "k-rej", adminA))
                .isInstanceOf(IllegalStateException.class);

        // Blank idempotency key rejected & conflicting idempotency key across versions rejected
        AiProposalVersion v4 = configuratorService.createEditedVersion(
                tenantA, v1.getProposalId(), v1.getProposalJson(), adminA);
        configuratorService.validateVersion(tenantA, v1.getProposalId(), v4.getVersionNumber(), adminA);
        configuratorService.approveVersion(tenantA, v1.getProposalId(), v4.getVersionNumber(), adminA);
        assertThatThrownBy(() -> configuratorService.applyVersion(tenantA, v1.getProposalId(), v4.getVersionNumber(), "   ", adminA))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INVALID_IDEMPOTENCY_KEY");

        configuratorService.applyVersion(tenantA, v1.getProposalId(), v4.getVersionNumber(), "unique-key-" + uniq, adminA);
        AiProposalVersion v5 = configuratorService.createEditedVersion(
                tenantA, v1.getProposalId(), v1.getProposalJson(), adminA);
        configuratorService.validateVersion(tenantA, v1.getProposalId(), v5.getVersionNumber(), adminA);
        configuratorService.approveVersion(tenantA, v1.getProposalId(), v5.getVersionNumber(), adminA);
        assertThatThrownBy(() -> configuratorService.applyVersion(tenantA, v1.getProposalId(), v5.getVersionNumber(), "unique-key-" + uniq, adminA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("IDEMPOTENCY_KEY_CONFLICT");

        // Admin B cannot read Tenant A's document
        assertThatThrownBy(() -> docService.getDocument(tenantB, docA.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(adminB).isNotNull();
    }
}
