package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.domain.AuditScope;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.*;
import com.flownexus.modules.identity.infrastructure.*;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.manufacturing.infrastructure.MfgPurchaseRequisitionRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgStockReservationRepository;
import com.flownexus.modules.operationregistry.application.OperationBindingService;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationBinding;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationBindingRepository;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationExecutionRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.application.WorkflowGraphValidator;
import com.flownexus.modules.workflowdefinition.domain.*;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.*;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.ScopeType;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * R5 H2 Integration Tests for Workflow-to-Business Operation Integration.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WorkflowOperationBindingIntegrationTest {

    @TestConfiguration
    static class R5NonReadOnlyTestOpsConfig {
        @Bean
        BusinessOperationHandler testWriteDirectOp() {
            BusinessOperationDescriptor desc = new BusinessOperationDescriptor(
                    "TEST_WRITE_DIRECT_OP",
                    "test",
                    "Test Write Direct Op",
                    "Used to verify R5 rejects non-READ_ONLY bindings",
                    1,
                    new OperationContractSchema(1, List.of(
                            OperationFieldRule.stringField("sku", true, "SKU", 1, 32, null)
                    ), List.of(), false),
                    new OperationContractSchema(1, List.of(
                            OperationFieldRule.boolField("done", true, "Done")
                    ), List.of(), false),
                    Set.of(ScopeType.ORGANIZATION),
                    "MFG_INVENTORY_READ",
                    OperationExecutionMode.WRITE_DIRECT_AUTHORIZED,
                    ApprovalRequirement.NONE,
                    IdempotencyPolicy.KEY_MANDATORY,
                    AuditPolicy.ALWAYS,
                    List.of(),
                    null
            );
            return new BusinessOperationHandler() {
                @Override public BusinessOperationDescriptor descriptor() { return desc; }
                @Override public OperationExecutionResult execute(OperationExecutionContext ctx) {
                    return OperationExecutionResult.ok(Map.of("done", true));
                }
            };
        }

        @Bean
        BusinessOperationHandler testApprovalGatedOp() {
            BusinessOperationDescriptor desc = new BusinessOperationDescriptor(
                    "TEST_APPROVAL_GATED_OP",
                    "test",
                    "Test Approval Gated Op",
                    "Used to verify R5 rejects approval-gated bindings",
                    1,
                    new OperationContractSchema(1, List.of(
                            OperationFieldRule.stringField("sku", true, "SKU", 1, 32, null)
                    ), List.of(), false),
                    new OperationContractSchema(1, List.of(
                            OperationFieldRule.boolField("done", true, "Done")
                    ), List.of(), false),
                    Set.of(ScopeType.ORGANIZATION),
                    "MFG_INVENTORY_READ",
                    OperationExecutionMode.APPROVAL_GATED,
                    ApprovalRequirement.MANDATORY,
                    IdempotencyPolicy.KEY_MANDATORY,
                    AuditPolicy.ALWAYS,
                    List.of(),
                    null
            );
            return new BusinessOperationHandler() {
                @Override public BusinessOperationDescriptor descriptor() { return desc; }
                @Override public OperationExecutionResult execute(OperationExecutionContext ctx) {
                    return OperationExecutionResult.ok(Map.of("done", true));
                }
            };
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository orgRepo;
    @Autowired TenantUserRepository userRepo;
    @Autowired RoleRepository roleRepo;
    @Autowired PermissionRepository permissionRepo;
    @Autowired RolePermissionRepository rolePermissionRepo;
    @Autowired TenantUserRoleRepository userRoleRepo;
    @Autowired TenantUserRoleScopeRepository scopeRepo;
    @Autowired IdentityUserService identityUserService;
    @Autowired ManufacturingService mfgService;
    @Autowired MfgStockReservationRepository reservationRepo;
    @Autowired MfgPurchaseRequisitionRepository prRepo;
    @Autowired OperationConfigurationService configService;
    @Autowired OperationBindingService bindingService;
    @Autowired OperationBindingPort bindingPort;
    @Autowired BusinessOperationBindingRepository bindingRepo;
    @Autowired BusinessOperationExecutionRepository executionRepo;
    @Autowired WorkflowDefinitionService wfDefService;
    @Autowired WorkflowRuntimeService wfRuntimeService;
    @Autowired WorkflowTaskRepository taskRepo;
    @Autowired WorkflowInstanceHistoryRepository historyRepo;
    @Autowired AuditEventRepository auditRepo;
    @Autowired EntityManagerFactory entityManagerFactory;

    private UUID tenantA;
    private UUID orgA;
    private UUID tenantB;
    private UUID orgB;

    private UUID adminAId;
    private UUID empAuthorizedId;
    private UUID empUnauthorizedId;
    private UUID adminBId;

    private AuthenticatedPrincipal adminAPrincipal;
    private AuthenticatedPrincipal empAuthorizedPrincipal;
    private AuthenticatedPrincipal empUnauthorizedPrincipal;
    private AuthenticatedPrincipal adminBPrincipal;

    @BeforeEach
    void setup() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantA = UUID.randomUUID();
        orgA = UUID.randomUUID();
        orgRepo.save(new Organization(orgA, tenantA, "R5 Mfg A " + uniq, OrganizationStatus.ACTIVE, now));

        tenantB = UUID.randomUUID();
        orgB = UUID.randomUUID();
        orgRepo.save(new Organization(orgB, tenantB, "R5 Mfg B " + uniq, OrganizationStatus.ACTIVE, now));

        adminAId = createUser(tenantA, orgA, "admin-r5-" + uniq + "@a.local", "Admin R5");
        identityUserService.assignRole(tenantA, adminAId, RoleConstants.TENANT_ORG_ADMIN, null, null);

        empAuthorizedId = createUser(tenantA, orgA, "planner-r5-" + uniq + "@a.local", "Planner R5");
        identityUserService.assignRole(tenantA, empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, null, null);
        grantCustomOrgRole(tenantA, empAuthorizedId, "INV_PLANNER_" + uniq, "MFG_INVENTORY_READ");

        empUnauthorizedId = createUser(tenantA, orgA, "basic-r5-" + uniq + "@a.local", "Basic R5");
        identityUserService.assignRole(tenantA, empUnauthorizedId, RoleConstants.TENANT_EMPLOYEE, null, null);

        adminBId = createUser(tenantB, orgB, "admin-r5-" + uniq + "@b.local", "Admin B R5");
        identityUserService.assignRole(tenantB, adminBId, RoleConstants.TENANT_ORG_ADMIN, null, null);

        adminAPrincipal = principal(adminAId, tenantA, orgA, "admin-r5@a.local", Set.of(RoleConstants.TENANT_ORG_ADMIN));
        empAuthorizedPrincipal = principal(empAuthorizedId, tenantA, orgA, "planner-r5@a.local",
                Set.of(RoleConstants.TENANT_EMPLOYEE, "INV_PLANNER_" + uniq));
        empUnauthorizedPrincipal = principal(empUnauthorizedId, tenantA, orgA, "basic-r5@a.local",
                Set.of(RoleConstants.TENANT_EMPLOYEE));
        adminBPrincipal = principal(adminBId, tenantB, orgB, "admin-r5@b.local", Set.of(RoleConstants.TENANT_ORG_ADMIN));

        // Enable MFG_INVENTORY_AVAILABILITY_CHECK for tenantA
        setAuth(adminAPrincipal, "OPERATION_CONFIG_MANAGE", "MFG_INVENTORY_READ",
                "WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT", "WORKFLOW_VALIDATE", "WORKFLOW_PUBLISH");
        configService.configure(
                adminAPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());

        mfgService.createUom(tenantA, "PCS", "Pieces");
        MfgProduct fan = mfgService.createProduct(tenantA, "FAN-R5", "R5 Ceiling Fan", "FINISHED_GOOD", "PCS", 10L);
        mfgService.seedStock(tenantA, fan.getId(), 20L, "R5-INIT", adminAId);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsNonReadOnlyOperationsAndEnforcesCrossTenantIsolationAndOptimisticLocking() throws Exception {
        setAuth(adminAPrincipal, "WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT", "OPERATION_CONFIG_MANAGE");
        WorkflowDefinition wfA = wfDefService.createDraft(tenantA, orgA, null, "WF R5 Guard", "desc", adminAPrincipal);

        // Reject WRITE_DIRECT_AUTHORIZED
        assertThatThrownBy(() -> bindingService.createOrUpdateBinding(
                adminAPrincipal, wfA.getId(), "node-w", "TEST_WRITE_DIRECT_OP", 1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"sku\"}}", "{}", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("READ_ONLY");

        // Reject APPROVAL_GATED
        assertThatThrownBy(() -> bindingService.createOrUpdateBinding(
                adminAPrincipal, wfA.getId(), "node-a", "TEST_APPROVAL_GATED_OP", 1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"sku\"}}", "{}", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("READ_ONLY");

        // Create valid binding via REST API
        String body = objectMapper.writeValueAsString(Map.of(
                "workflowDefinitionId", wfA.getId(),
                "workflowNodeId", "stock-node",
                "operationCode", MfgInventoryAvailabilityHandler.OPERATION_CODE,
                "contractVersion", 1,
                "inputMappingJson", "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.productSku\"},\"requestedQty\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.requestedQty\"}}",
                "outputMappingJson", "{\"inventoryAvailable\":\"sufficientDirect\",\"stockShortageQty\":\"shortageQty\"}",
                "enabled", true
        ));

        String respJson = mockMvc.perform(post("/api/v1/operations/admin/bindings")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(
                                authToken(adminAPrincipal, "OPERATION_CONFIG_MANAGE")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operationCode").value(MfgInventoryAvailabilityHandler.OPERATION_CODE))
                .andExpect(jsonPath("$.enabled").value(true))
                .andReturn().getResponse().getContentAsString();
        UUID bindingId = UUID.fromString(objectMapper.readTree(respJson).get("id").asText());

        // Cross-tenant GET returns 404
        mockMvc.perform(get("/api/v1/operations/admin/bindings/" + bindingId)
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(
                                authToken(adminBPrincipal, "OPERATION_CONFIG_MANAGE"))))
                .andExpect(status().isNotFound());

        // Cross-tenant binding creation against tenantA workflow returns 404
        setAuth(adminBPrincipal, "OPERATION_CONFIG_MANAGE");
        assertThatThrownBy(() -> bindingService.createOrUpdateBinding(
                adminBPrincipal, wfA.getId(), "stock-node", MfgInventoryAvailabilityHandler.OPERATION_CODE, 1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"sku\"},\"requestedQty\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"qty\"}}",
                "{}", true))
                .isInstanceOf(ResourceNotFoundException.class);

        // Optimistic locking @Version verification on stale entity save
        BusinessOperationBinding copy1 = bindingRepo.findByIdAndTenantId(bindingId, tenantA).orElseThrow();
        BusinessOperationBinding copy2 = bindingRepo.findByIdAndTenantId(bindingId, tenantA).orElseThrow();
        copy1.update(copy1.getOperationCode(), 1, copy1.getInputMappingJson(), copy1.getOutputMappingJson(),
                false, adminAId, Instant.now());
        bindingRepo.saveAndFlush(copy1);
        copy2.update(copy2.getOperationCode(), 1, copy2.getInputMappingJson(), copy2.getOutputMappingJson(),
                true, adminAId, Instant.now());
        assertThatThrownBy(() -> bindingRepo.saveAndFlush(copy2))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void executesEndToEndWorkflowWithConditionalBranchingDeepCopyAndZeroReservations() {
        PublishedTestWorkflow wf = buildAndPublishInventoryCheckWorkflow("WF E2E R5");

        // 1) Sufficient stock (20 available, request 8) -> CONDITION inventoryAvailable == false is FALSE -> completes directly
        setAuth(empAuthorizedPrincipal);
        WorkflowInstance okDraft = wfRuntimeService.createDraft(
                tenantA, orgA, wf.definitionId(), empAuthorizedId,
                "{\"order\":{\"productSku\":\"FAN-R5\",\"requestedQty\":8}}");
        WorkflowInstance okResult = wfRuntimeService.submit(
                tenantA, orgA, okDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "r5-ok-1");

        assertThat(okResult.getStatus()).isEqualTo(InstanceStatus.COMPLETED);
        assertThat(okResult.getExecutionVariablesJson()).contains("\"inventoryAvailable\":true");
        assertThat(okResult.getExecutionVariablesJson()).contains("\"stockShortageQty\":0");
        assertThat(okResult.getExecutionVariablesJson()).contains("\"stockAvailableQty\":20");
        assertThat(okResult.getOperationEvaluationsJson()).contains("\"reservationCreated\":false");
        assertThat(okResult.getOperationEvaluationsJson()).contains("\"evaluatedAt\"");
        assertThat(taskRepo.findAllByInstanceIdAndTenantId(okResult.getId(), tenantA)).isEmpty();

        // 2) Insufficient stock (20 available, request 25) -> CONDITION inventoryAvailable == false is TRUE -> creates APPROVAL task
        WorkflowInstance lowDraft = wfRuntimeService.createDraft(
                tenantA, orgA, wf.definitionId(), empAuthorizedId,
                "{\"order\":{\"productSku\":\"FAN-R5\",\"requestedQty\":25}}");
        WorkflowInstance lowResult = wfRuntimeService.submit(
                tenantA, orgA, lowDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "r5-low-1");

        assertThat(lowResult.getStatus()).isEqualTo(InstanceStatus.IN_PROGRESS);
        assertThat(lowResult.getExecutionVariablesJson()).contains("\"inventoryAvailable\":false");
        assertThat(lowResult.getExecutionVariablesJson()).contains("\"stockShortageQty\":5");
        assertThat(taskRepo.findAllByInstanceIdAndTenantId(lowResult.getId(), tenantA)).hasSize(1);

        // Zero stock reservations or purchase requisitions created
        assertThat(reservationRepo.findAll()).noneMatch(r -> tenantA.equals(r.getTenantId()));
        assertThat(prRepo.findAll()).noneMatch(pr -> tenantA.equals(pr.getTenantId()));

        // Audit & history recorded
        List<WorkflowInstanceHistory> hist = historyRepo.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(lowResult.getId(), tenantA);
        assertThat(hist).anyMatch(h -> "OPERATION_EXECUTED".equals(h.getAction()));
        assertThat(auditRepo.findByTenantIdAndScopeOrderByOccurredAtDesc(tenantA, AuditScope.TENANT))
                .extracting(e -> e.getAction())
                .contains("WORKFLOW_OPERATION_EXECUTED");

        // 3) WF-DEC-03 Deep copy preserves workflowNodeId binding reference on v2 draft
        setAuth(adminAPrincipal, "WORKFLOW_DRAFT_CREATE", "WORKFLOW_VALIDATE");
        WorkflowVersion v2 = wfDefService.createNewDraftFromPublished(tenantA, wf.definitionId(), adminAPrincipal);
        WorkflowGraphValidator.ValidationReport v2Report = wfDefService.validateDraft(
                tenantA, wf.definitionId(), v2.getId(), adminAPrincipal);
        assertThat(v2Report.valid()).isTrue();
    }

    @Test
    void enforcesInitiatorAuthorizationDisabledStatesSuspensionAndSafeBackgroundRetry() {
        PublishedTestWorkflow wf = buildAndPublishInventoryCheckWorkflow("WF Security R5");

        // 1) Unauthorized initiator (lacks MFG_INVENTORY_READ) fails closed
        setAuth(empUnauthorizedPrincipal);
        WorkflowInstance unauthDraft = wfRuntimeService.createDraft(
                tenantA, orgA, wf.definitionId(), empUnauthorizedId,
                "{\"order\":{\"productSku\":\"FAN-R5\",\"requestedQty\":5}}");
        assertThatThrownBy(() -> wfRuntimeService.submit(
                tenantA, orgA, unauthDraft.getId(), empUnauthorizedId, RoleConstants.TENANT_EMPLOYEE, "unauth-1"))
                .isInstanceOf(AccessDeniedException.class);

        // 2) Missing SKU fails cleanly without partial advance
        setAuth(empAuthorizedPrincipal);
        WorkflowInstance badSkuDraft = wfRuntimeService.createDraft(
                tenantA, orgA, wf.definitionId(), empAuthorizedId,
                "{\"order\":{\"productSku\":\"NO-SUCH-SKU\",\"requestedQty\":5}}");
        assertThatThrownBy(() -> wfRuntimeService.submit(
                tenantA, orgA, badSkuDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "bad-sku-1"))
                .isInstanceOf(ResourceNotFoundException.class);

        // 3) Disabled binding fails closed
        setAuth(adminAPrincipal, "OPERATION_CONFIG_MANAGE");
        bindingService.setBindingEnabled(adminAPrincipal, wf.bindingId(), false);
        setAuth(empAuthorizedPrincipal);
        WorkflowInstance disabledBindDraft = wfRuntimeService.createDraft(
                tenantA, orgA, wf.definitionId(), empAuthorizedId,
                "{\"order\":{\"productSku\":\"FAN-R5\",\"requestedQty\":5}}");
        assertThatThrownBy(() -> wfRuntimeService.submit(
                tenantA, orgA, disabledBindDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "dis-bind-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        // Re-enable binding, disable tenant operation -> fails closed
        setAuth(adminAPrincipal, "OPERATION_CONFIG_MANAGE");
        bindingService.setBindingEnabled(adminAPrincipal, wf.bindingId(), true);
        configService.configure(adminAPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, false, null, 1, Map.of());
        setAuth(empAuthorizedPrincipal);
        assertThatThrownBy(() -> wfRuntimeService.submit(
                tenantA, orgA, disabledBindDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "dis-op-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not enabled");

        // Re-enable op, suspend org -> fails closed
        setAuth(adminAPrincipal, "OPERATION_CONFIG_MANAGE");
        configService.configure(adminAPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());
        Organization orgEntity = orgRepo.findByTenantId(tenantA).orElseThrow();
        orgEntity.suspend(Instant.now());
        orgRepo.save(orgEntity);
        setAuth(empAuthorizedPrincipal);
        assertThatThrownBy(() -> wfRuntimeService.submit(
                tenantA, orgA, disabledBindDraft.getId(), empAuthorizedId, RoleConstants.TENANT_EMPLOYEE, "susp-org-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not active");

        // Reactivate org
        orgEntity.activate(Instant.now());
        orgRepo.save(orgEntity);

        // 4) Background retry (NO HTTP SecurityContext!) revalidates original initiator & records separate systemExecutorId
        SecurityContextHolder.clearContext();
        UUID bgInstId = UUID.randomUUID();
        WorkflowOperationInvocationOutcome bgOutcome = bindingPort.executeBoundOperation(
                new WorkflowOperationInvocationRequest(
                        tenantA, orgA, wf.definitionId(), wf.versionId(), bgInstId, wf.opPhaseId(), "check-inv-node",
                        empAuthorizedId, null, 1, null,
                        Map.of("order", Map.of("productSku", "FAN-R5", "requestedQty", 5))
                ));
        assertThat(bgOutcome.success()).isTrue();
        assertThat(bgOutcome.idempotentReplay()).isFalse();

        // Retry same node execution -> idempotent replay with zero duplicate rows
        WorkflowOperationInvocationOutcome bgReplay = bindingPort.executeBoundOperation(
                new WorkflowOperationInvocationRequest(
                        tenantA, orgA, wf.definitionId(), wf.versionId(), bgInstId, wf.opPhaseId(), "check-inv-node",
                        empAuthorizedId, null, 1, null,
                        Map.of("order", Map.of("productSku", "FAN-R5", "requestedQty", 5))
                ));
        assertThat(bgReplay.idempotentReplay()).isTrue();
        assertThat(bgReplay.executionId()).isEqualTo(bgOutcome.executionId());

        String expectedKey = "wf:" + bgInstId.toString().replace("-", "")
                + ":" + wf.opPhaseId().toString().replace("-", "") + ":s1";
        var persistedExec = executionRepo.findByTenantIdAndOperationCodeAndIdempotencyKey(
                tenantA, MfgInventoryAvailabilityHandler.OPERATION_CODE, expectedKey).orElseThrow();
        assertThat(persistedExec.getRequesterId()).isEqualTo(empAuthorizedId);
        assertThat(persistedExec.getSystemExecutorId()).isEqualTo(OperationBindingService.WORKFLOW_SYSTEM_EXECUTOR_ID);

        // 5) Deactivated initiator fails closed in background retry!
        TenantUser plannerUser = userRepo.findByIdAndTenantId(empAuthorizedId, tenantA).orElseThrow();
        plannerUser.deactivate(Instant.now());
        userRepo.save(plannerUser);

        assertThatThrownBy(() -> bindingPort.executeBoundOperation(
                new WorkflowOperationInvocationRequest(
                        tenantA, orgA, wf.definitionId(), wf.versionId(), UUID.randomUUID(), wf.opPhaseId(), "check-inv-node",
                        empAuthorizedId, null, 1, null,
                        Map.of("order", Map.of("productSku", "FAN-R5", "requestedQty", 5))
                )))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("no longer active");
    }

    @Test
    void graphValidatorRejectsMissingBindingOrParallelBusinessOperation() {
        setAuth(adminAPrincipal, "WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT", "WORKFLOW_VALIDATE");
        WorkflowDefinition wf = wfDefService.createDraft(tenantA, orgA, null, "WF Invalid Op", "desc", adminAPrincipal);
        WorkflowVersion v1 = wfDefService.listVersions(tenantA, wf.getId()).get(0);

        wfDefService.addPhase(tenantA, wf.getId(), v1.getId(), 1,
                NodeType.START, "Start", null, false, "ALL", null, null, null, adminAPrincipal);
        wfDefService.addPhase(tenantA, wf.getId(), v1.getId(), 2,
                NodeType.BUSINESS_OPERATION, "Unbound Op", null, false, "ALL",
                "{\"workflowNodeId\":\"missing-binding\"}", null, null, adminAPrincipal);
        wfDefService.addPhase(tenantA, wf.getId(), v1.getId(), 3,
                NodeType.END, "End", null, false, "ALL", null, null, null, adminAPrincipal);

        WorkflowGraphValidator.ValidationReport report = wfDefService.validateDraft(
                tenantA, wf.getId(), v1.getId(), adminAPrincipal);
        assertThat(report.valid()).isFalse();
        assertThat(report.errors()).anyMatch(e -> "INVALID_OPERATION_BINDING".equals(e.code()));
    }

    private PublishedTestWorkflow buildAndPublishInventoryCheckWorkflow(String name) {
        setAuth(adminAPrincipal, "WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT",
                "WORKFLOW_VALIDATE", "WORKFLOW_PUBLISH", "OPERATION_CONFIG_MANAGE");
        WorkflowDefinition def = wfDefService.createDraft(tenantA, orgA, null, name, "R5 test workflow", adminAPrincipal);
        WorkflowVersion v1 = wfDefService.listVersions(tenantA, def.getId()).get(0);

        wfDefService.addPhase(tenantA, def.getId(), v1.getId(), 1,
                NodeType.START, "Start", null, false, "ALL", null, null, null, adminAPrincipal);
        WorkflowPhase opPhase = wfDefService.addPhase(tenantA, def.getId(), v1.getId(), 2,
                NodeType.BUSINESS_OPERATION, "Check Inventory", "Availability check", false, "ALL",
                "{\"workflowNodeId\":\"check-inv-node\"}", null, null, adminAPrincipal);
        WorkflowPhase condPhase = wfDefService.addPhase(tenantA, def.getId(), v1.getId(), 3,
                NodeType.CONDITION, "Shortage Branch", null, false, "ALL", null, null, null, adminAPrincipal);
        WorkflowPhase approvalPhase = wfDefService.addPhase(tenantA, def.getId(), v1.getId(), 4,
                NodeType.APPROVAL, "Manager Approval", null, false, "ALL", null, null, RoleConstants.TENANT_ORG_ADMIN, adminAPrincipal);
        WorkflowPhase endPhase = wfDefService.addPhase(tenantA, def.getId(), v1.getId(), 5,
                NodeType.END, "End", null, false, "ALL", null, null, null, adminAPrincipal);

        wfDefService.addCondition(tenantA, def.getId(), v1.getId(), condPhase.getId(),
                "inventoryAvailable == false", approvalPhase.getId(), endPhase.getId(), adminAPrincipal);

        BusinessOperationBinding binding = bindingService.createOrUpdateBinding(
                adminAPrincipal,
                def.getId(),
                "check-inv-node",
                MfgInventoryAvailabilityHandler.OPERATION_CODE,
                1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.productSku\"},\"requestedQty\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.requestedQty\"}}",
                "{\"inventoryAvailable\":\"sufficientDirect\",\"stockShortageQty\":\"shortageQty\",\"stockAvailableQty\":\"availableQty\"}",
                true
        );

        wfDefService.validateAndPublish(tenantA, def.getId(), adminAPrincipal, "{}");
        return new PublishedTestWorkflow(def.getId(), v1.getId(), opPhase.getId(), binding.getId());
    }

    private UUID createUser(UUID tenantId, UUID orgId, String email, String name) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), name, TenantUserStatus.ACTIVE, Instant.now());
        user.markEmailVerified(Instant.now());
        userRepo.save(user);
        return id;
    }

    private void grantCustomOrgRole(UUID tenantId, UUID userId, String roleCode, String permissionCode) {
        Instant now = Instant.now();
        UUID roleId = UUID.randomUUID();
        roleRepo.save(new Role(roleId, tenantId, orgA, PrincipalScope.TENANT.name(), roleCode, roleCode, "Test role", false, now));
        Permission perm = permissionRepo.findByCode(permissionCode).orElseThrow();
        rolePermissionRepo.save(new RolePermission(UUID.randomUUID(), roleId, perm.getId()));
        TenantUserRole tur = userRoleRepo.save(new TenantUserRole(
                UUID.randomUUID(), tenantId, userId, roleCode, roleId, null, adminAId, now));
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, tur.getId(), adminAId, now));
    }

    private AuthenticatedPrincipal principal(UUID userId, UUID tenantId, UUID orgId, String email, Set<String> roles) {
        return new AuthenticatedPrincipal(userId, PrincipalScope.TENANT, tenantId, orgId, email, roles, 1L, "jti-" + userId);
    }

    private void setAuth(AuthenticatedPrincipal p, String... extraPerms) {
        SecurityContextHolder.getContext().setAuthentication(authToken(p, extraPerms));
    }

    private UsernamePasswordAuthenticationToken authToken(AuthenticatedPrincipal p, String... extraPerms) {
        List<SimpleGrantedAuthority> auths = new ArrayList<>();
        auths.add(new SimpleGrantedAuthority(RoleConstants.SCOPE_TENANT));
        for (String r : p.roles()) {
            auths.add(new SimpleGrantedAuthority("ROLE_" + r));
        }
        for (String perm : extraPerms) {
            auths.add(new SimpleGrantedAuthority(perm));
        }
        return new UsernamePasswordAuthenticationToken(p, null, auths);
    }

    private record PublishedTestWorkflow(UUID definitionId, UUID versionId, UUID opPhaseId, UUID bindingId) {}
}
