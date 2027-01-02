package com.flownexus.modules.operationregistry.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationBinding;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationBindingRepository;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationConfigRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionLookupService;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Manages declarative workflow-node-to-business-operation bindings and bridges workflowruntime
 * safely into OperationExecutionService via OperationBindingPort (R5).
 */
@Service
public class OperationBindingService implements OperationBindingPort {

    public static final String PERM_BINDING_MANAGE = "OPERATION_CONFIG_MANAGE";
    public static final UUID WORKFLOW_SYSTEM_EXECUTOR_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final BusinessOperationBindingRepository bindingRepo;
    private final BusinessOperationConfigRepository configRepo;
    private final OperationRegistryCatalog catalog;
    private final OperationMappingService mappingService;
    private final OperationExecutionService executionService;
    private final WorkflowDefinitionLookupService workflowDefinitionLookupService;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final OrganizationStatusPort organizationStatusPort;
    private final TenantPrincipalLookupPort principalLookupPort;
    private final AuditService auditService;

    public OperationBindingService(
            BusinessOperationBindingRepository bindingRepo,
            BusinessOperationConfigRepository configRepo,
            OperationRegistryCatalog catalog,
            OperationMappingService mappingService,
            OperationExecutionService executionService,
            WorkflowDefinitionLookupService workflowDefinitionLookupService,
            AuthorizationEvaluator authorizationEvaluator,
            OrganizationStatusPort organizationStatusPort,
            TenantPrincipalLookupPort principalLookupPort,
            AuditService auditService
    ) {
        this.bindingRepo = bindingRepo;
        this.configRepo = configRepo;
        this.catalog = catalog;
        this.mappingService = mappingService;
        this.executionService = executionService;
        this.workflowDefinitionLookupService = workflowDefinitionLookupService;
        this.authorizationEvaluator = authorizationEvaluator;
        this.organizationStatusPort = organizationStatusPort;
        this.principalLookupPort = principalLookupPort;
        this.auditService = auditService;
    }

    @Transactional
    public BusinessOperationBinding createOrUpdateBinding(
            AuthenticatedPrincipal actor,
            UUID workflowDefinitionId,
            String workflowNodeId,
            String operationCode,
            int contractVersion,
            String inputMappingJson,
            String outputMappingJson,
            boolean enabled
    ) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        authorizationEvaluator.requireAccess(
                actor, PERM_BINDING_MANAGE, ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        if (!organizationStatusPort.isOrganizationActive(actor.tenantId())) {
            throw new IllegalStateException("Organization is not active");
        }

        String cleanNodeId = normalizeNodeId(workflowNodeId);
        WorkflowDefinition wfDef = workflowDefinitionLookupService.requireDefinition(actor.tenantId(), workflowDefinitionId);

        BusinessOperationHandler handler = catalog.requireHandler(operationCode);
        BusinessOperationDescriptor desc = handler.descriptor();
        validateDescriptorAllowedForWorkflowBinding(desc, contractVersion);
        mappingService.validateAndParseInputMapping(desc.inputSchema(), inputMappingJson);
        mappingService.validateAndParseOutputMapping(desc.outputSchema(), outputMappingJson);

        Instant now = Instant.now();
        Optional<BusinessOperationBinding> existingOpt = bindingRepo
                .findByTenantIdAndWorkflowDefinitionIdAndWorkflowNodeId(
                        actor.tenantId(), wfDef.getId(), cleanNodeId);

        BusinessOperationBinding saved;
        String auditAction;
        if (existingOpt.isPresent()) {
            BusinessOperationBinding existing = existingOpt.get();
            existing.update(
                    desc.operationCode(),
                    contractVersion,
                    inputMappingJson,
                    outputMappingJson,
                    enabled,
                    actor.actorId(),
                    now
            );
            saved = bindingRepo.save(existing);
            auditAction = enabled ? "OPERATION_BINDING_UPDATED" : "OPERATION_BINDING_DISABLED";
        } else {
            BusinessOperationBinding created = new BusinessOperationBinding(
                    actor.tenantId(),
                    wfDef.getOrganizationId(),
                    wfDef.getId(),
                    cleanNodeId,
                    desc.operationCode(),
                    contractVersion,
                    inputMappingJson,
                    outputMappingJson,
                    enabled,
                    actor.actorId(),
                    now
            );
            saved = bindingRepo.save(created);
            auditAction = "OPERATION_BINDING_CREATED";
        }

        auditService.recordTenantEvent(
                actor.tenantId(),
                wfDef.getOrganizationId(),
                actor.actorId(),
                primaryRole(actor),
                "BusinessOperationBinding",
                saved.getId().toString(),
                auditAction,
                "OPERATION_BINDING_API",
                "wf=" + wfDef.getId() + ",node=" + cleanNodeId + ",op=" + desc.operationCode()
        );
        return saved;
    }

    @Transactional
    public BusinessOperationBinding setBindingEnabled(
            AuthenticatedPrincipal actor,
            UUID bindingId,
            boolean enabled
    ) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        authorizationEvaluator.requireAccess(
                actor, PERM_BINDING_MANAGE, ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        BusinessOperationBinding binding = bindingRepo.findByIdAndTenantId(bindingId, actor.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Operation binding not found: " + bindingId));

        binding.update(
                binding.getOperationCode(),
                binding.getContractVersion(),
                binding.getInputMappingJson(),
                binding.getOutputMappingJson(),
                enabled,
                actor.actorId(),
                Instant.now()
        );
        BusinessOperationBinding saved = bindingRepo.save(binding);
        auditService.recordTenantEvent(
                actor.tenantId(),
                binding.getOrganizationId(),
                actor.actorId(),
                primaryRole(actor),
                "BusinessOperationBinding",
                saved.getId().toString(),
                enabled ? "OPERATION_BINDING_ENABLED" : "OPERATION_BINDING_DISABLED",
                "OPERATION_BINDING_API",
                "node=" + binding.getWorkflowNodeId() + ",op=" + binding.getOperationCode()
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<BusinessOperationBinding> listBindings(AuthenticatedPrincipal actor, UUID workflowDefinitionId) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        authorizationEvaluator.requireAccess(
                actor, PERM_BINDING_MANAGE, ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        if (workflowDefinitionId != null) {
            workflowDefinitionLookupService.requireDefinition(actor.tenantId(), workflowDefinitionId);
            return bindingRepo.findAllByTenantIdAndWorkflowDefinitionId(actor.tenantId(), workflowDefinitionId);
        }
        return bindingRepo.findAllByTenantId(actor.tenantId());
    }

    @Transactional(readOnly = true)
    public BusinessOperationBinding getBinding(AuthenticatedPrincipal actor, UUID bindingId) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        authorizationEvaluator.requireAccess(
                actor, PERM_BINDING_MANAGE, ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        return bindingRepo.findByIdAndTenantId(bindingId, actor.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Operation binding not found: " + bindingId));
    }

    // ─── OperationBindingPort SPI Implementation ─────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkflowOperationBindingSummary> findBinding(
            UUID tenantId, UUID workflowDefinitionId, String workflowNodeId
    ) {
        if (tenantId == null || workflowDefinitionId == null || workflowNodeId == null || workflowNodeId.isBlank()) {
            return Optional.empty();
        }
        return bindingRepo.findByTenantIdAndWorkflowDefinitionIdAndWorkflowNodeId(
                        tenantId, workflowDefinitionId, workflowNodeId.trim())
                .map(b -> new WorkflowOperationBindingSummary(
                        b.getId(),
                        b.getTenantId(),
                        b.getOrganizationId(),
                        b.getWorkflowDefinitionId(),
                        b.getWorkflowNodeId(),
                        b.getOperationCode(),
                        b.getContractVersion(),
                        b.getInputMappingJson(),
                        b.getOutputMappingJson(),
                        b.isEnabled()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> validateBindingForNode(
            UUID tenantId, UUID organizationId, UUID workflowDefinitionId, String workflowNodeId
    ) {
        List<String> errors = new ArrayList<>();
        if (workflowNodeId == null || workflowNodeId.isBlank()) {
            errors.add("Workflow operation node is missing a binding node identifier.");
            return errors;
        }
        Optional<BusinessOperationBinding> bindingOpt = bindingRepo
                .findByTenantIdAndWorkflowDefinitionIdAndWorkflowNodeId(
                        tenantId, workflowDefinitionId, workflowNodeId.trim());
        if (bindingOpt.isEmpty()) {
            errors.add("No business operation binding exists for workflow node '" + workflowNodeId + "'.");
            return errors;
        }
        BusinessOperationBinding binding = bindingOpt.get();
        if (!tenantId.equals(binding.getTenantId())
                || (organizationId != null && !organizationId.equals(binding.getOrganizationId()))
                || !workflowDefinitionId.equals(binding.getWorkflowDefinitionId())) {
            errors.add("Business operation binding ownership mismatch for node '" + workflowNodeId + "'.");
            return errors;
        }
        if (!binding.isEnabled()) {
            errors.add("Business operation binding for node '" + workflowNodeId + "' is disabled.");
        }
        try {
            BusinessOperationDescriptor desc = catalog.requireHandler(binding.getOperationCode()).descriptor();
            validateDescriptorAllowedForWorkflowBinding(desc, binding.getContractVersion());
            mappingService.validateAndParseInputMapping(desc.inputSchema(), binding.getInputMappingJson());
            mappingService.validateAndParseOutputMapping(desc.outputSchema(), binding.getOutputMappingJson());
            boolean tenantEnabled = configRepo
                    .findByTenantIdAndOperationCode(tenantId, desc.operationCode())
                    .map(BusinessOperationConfig::isEnabled)
                    .orElse(false);
            if (!tenantEnabled) {
                errors.add("Bound operation " + desc.operationCode() + " is not enabled for this organization.");
            }
        } catch (RuntimeException ex) {
            errors.add(ex.getMessage());
        }
        return errors;
    }

    @Override
    public WorkflowOperationInvocationOutcome executeBoundOperation(WorkflowOperationInvocationRequest request) {
        if (!organizationStatusPort.isOrganizationActive(request.tenantId())) {
            throw new IllegalStateException("Organization is not active");
        }

        BusinessOperationBinding binding = bindingRepo
                .findByTenantIdAndWorkflowDefinitionIdAndWorkflowNodeId(
                        request.tenantId(), request.workflowDefinitionId(), request.workflowNodeId().trim())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Operation binding not found for workflow node: " + request.workflowNodeId()));

        if (!request.tenantId().equals(binding.getTenantId())
                || !request.organizationId().equals(binding.getOrganizationId())
                || !request.workflowDefinitionId().equals(binding.getWorkflowDefinitionId())
                || !request.workflowNodeId().trim().equals(binding.getWorkflowNodeId())) {
            throw new AccessDeniedException("Operation binding ownership verification failed");
        }
        if (!binding.isEnabled()) {
            throw new IllegalStateException("Operation binding for node " + binding.getWorkflowNodeId() + " is disabled");
        }

        BusinessOperationDescriptor desc = catalog.requireHandler(binding.getOperationCode()).descriptor();
        validateDescriptorAllowedForWorkflowBinding(desc, binding.getContractVersion());

        AuthenticatedPrincipal initiatorPrincipal = principalLookupPort
                .loadActiveTenantPrincipal(request.tenantId(), request.workflowInitiatorId())
                .orElseThrow(() -> new AccessDeniedException(
                        "Workflow initiator is missing or no longer active in this organization"));

        UUID approverId = (request.triggeredByActorId() != null
                && !request.triggeredByActorId().equals(request.workflowInitiatorId()))
                ? request.triggeredByActorId()
                : null;
        OperationExecutionIdentities identities = new OperationExecutionIdentities(
                request.workflowInitiatorId(),
                approverId,
                WORKFLOW_SYSTEM_EXECUTOR_ID
        );

        Map<String, Object> mappedInput = mappingService.resolveInputs(
                desc.inputSchema(), binding.getInputMappingJson(), request.workflowVariables());

        String deterministicKey = buildIdempotencyKey(request);

        OperationExecutionService.ExecutionOutcome outcome = executionService.executeForWorkflow(
                initiatorPrincipal,
                identities,
                binding.getOperationCode(),
                binding.getContractVersion(),
                mappedInput,
                deterministicKey
        );

        Map<String, Object> mappedOutputs = outcome.success()
                ? mappingService.mapOutputs(desc.outputSchema(), binding.getOutputMappingJson(), outcome.output())
                : Map.of();

        return new WorkflowOperationInvocationOutcome(
                binding.getId(),
                outcome.executionId(),
                outcome.operationCode(),
                outcome.contractVersion(),
                outcome.success(),
                outcome.replayed(),
                outcome.errorCode(),
                outcome.errorMessage(),
                mappedOutputs,
                outcome.completedAt() != null ? outcome.completedAt() : Instant.now()
        );
    }

    public static String buildIdempotencyKey(WorkflowOperationInvocationRequest request) {
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            String clean = request.idempotencyKey().trim();
            if (clean.length() > 128) {
                throw new IllegalArgumentException("Idempotency key must not exceed 128 characters");
            }
            return clean;
        }
        String key = "wf:"
                + compactUuid(request.workflowInstanceId())
                + ":"
                + compactUuid(request.workflowPhaseId())
                + ":s"
                + request.executionSequence();
        if (key.length() > 128) {
            return key.substring(0, 128);
        }
        return key;
    }

    private static String compactUuid(UUID id) {
        return id.toString().replace("-", "");
    }

    private static void validateDescriptorAllowedForWorkflowBinding(
            BusinessOperationDescriptor desc, int expectedContractVersion
    ) {
        if (desc.executionMode() != OperationExecutionMode.READ_ONLY) {
            throw new IllegalStateException(
                    "Workflow operation bindings only support READ_ONLY operations in current phase; rejected "
                            + desc.operationCode() + " (" + desc.executionMode() + ")");
        }
        if (desc.approvalRequirement() != ApprovalRequirement.NONE) {
            throw new IllegalStateException(
                    "Approval-gated operation " + desc.operationCode() + " cannot be bound directly in R5");
        }
        if (desc.contractVersion() != expectedContractVersion) {
            throw new IllegalArgumentException(
                    "Contract version mismatch for " + desc.operationCode()
                            + ": expected v" + desc.contractVersion() + ", requested v" + expectedContractVersion);
        }
    }

    private static String normalizeNodeId(String workflowNodeId) {
        if (workflowNodeId == null || workflowNodeId.isBlank()) {
            throw new IllegalArgumentException("workflowNodeId is required");
        }
        String trimmed = workflowNodeId.trim();
        if (trimmed.length() > 128) {
            throw new IllegalArgumentException("workflowNodeId must not exceed 128 characters");
        }
        return trimmed;
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles() == null || actor.roles().isEmpty()
                ? RoleConstants.TENANT_ORG_ADMIN
                : actor.roles().iterator().next();
    }
}
