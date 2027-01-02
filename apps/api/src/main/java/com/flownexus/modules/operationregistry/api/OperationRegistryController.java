package com.flownexus.modules.operationregistry.api;

import com.flownexus.modules.operationregistry.application.OperationBindingService;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.operationregistry.application.OperationExecutionService;
import com.flownexus.modules.operationregistry.application.OperationRegistryCatalog;
import com.flownexus.modules.operationregistry.domain.BusinessOperationBinding;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.ApprovalRequirement;
import com.flownexus.sharedkernel.operations.OperationSummary;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/operations")
public class OperationRegistryController {

    private final OperationRegistryCatalog catalog;
    private final OperationConfigurationService configurationService;
    private final OperationExecutionService executionService;
    private final OperationBindingService bindingService;

    public OperationRegistryController(
            OperationRegistryCatalog catalog,
            OperationConfigurationService configurationService,
            OperationExecutionService executionService,
            OperationBindingService bindingService
    ) {
        this.catalog = catalog;
        this.configurationService = configurationService;
        this.executionService = executionService;
        this.bindingService = bindingService;
    }

    // ─── Admin Catalog & Configuration (Separated from AI / Employee Discovery) ───

    @GetMapping("/admin/registry")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public List<OperationRegistryCatalog.AdminOperationCatalogEntry> listAdminCatalog() {
        return catalog.listAdminCatalog(TenantContext.requireTenantPrincipal());
    }

    @GetMapping("/admin/registry/{operationCode}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public OperationRegistryCatalog.AdminOperationCatalogEntry getAdminOperation(@PathVariable String operationCode) {
        return catalog.getAdminOperation(TenantContext.requireTenantPrincipal(), operationCode);
    }

    @PutMapping("/admin/registry/{operationCode}/config")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public TenantOperationConfigResponse configureOperation(
            @PathVariable String operationCode,
            @Valid @RequestBody ConfigureOperationRequest req
    ) {
        BusinessOperationConfig saved = configurationService.configure(
                TenantContext.requireTenantPrincipal(),
                operationCode,
                req.enabled(),
                req.approvalOverride(),
                req.pinnedContractVersion(),
                req.config()
        );
        return TenantOperationConfigResponse.from(saved);
    }

    // ─── Authorized AI / Employee Discovery Catalog (Only Enabled + Authorized) ────

    @GetMapping("/catalog")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_REGISTRY_READ')")
    public List<OperationSummary> listEnabledAndAuthorizedCatalog() {
        return catalog.listEnabledAndAuthorized(TenantContext.requireTenantPrincipal());
    }

    @GetMapping("/catalog/{operationCode}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_REGISTRY_READ')")
    public OperationSummary getEnabledAndAuthorizedOperation(@PathVariable String operationCode) {
        return catalog.findEnabledAndAuthorized(TenantContext.requireTenantPrincipal(), operationCode)
                .orElseThrow(() -> new ResourceNotFoundException("Operation not available: " + operationCode));
    }

    // ─── Separate Execution Endpoint ────────────────────────────────────────────────

    @PostMapping("/{operationCode}/execute")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public OperationExecutionService.ExecutionOutcome execute(
            @PathVariable String operationCode,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) Map<String, Object> payload
    ) {
        return executionService.executeSync(
                TenantContext.requireTenantPrincipal(),
                operationCode,
                payload,
                idempotencyKey
        );
    }

    // ─── Workflow Operation Bindings Admin CRUD (R5) ───────────────────────────────

    @PostMapping("/admin/bindings")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public WorkflowOperationBindingResponse upsertBinding(
            @Valid @RequestBody UpsertBindingRequest req
    ) {
        BusinessOperationBinding saved = bindingService.createOrUpdateBinding(
                TenantContext.requireTenantPrincipal(),
                req.workflowDefinitionId(),
                req.workflowNodeId(),
                req.operationCode(),
                req.contractVersion(),
                req.inputMappingJson(),
                req.outputMappingJson(),
                req.enabled() == null || req.enabled()
        );
        return WorkflowOperationBindingResponse.from(saved);
    }

    @GetMapping("/admin/bindings")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public List<WorkflowOperationBindingResponse> listBindings(
            @RequestParam(required = false) UUID workflowDefinitionId
    ) {
        return bindingService.listBindings(TenantContext.requireTenantPrincipal(), workflowDefinitionId)
                .stream()
                .map(WorkflowOperationBindingResponse::from)
                .toList();
    }

    @GetMapping("/admin/bindings/{bindingId}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public WorkflowOperationBindingResponse getBinding(@PathVariable UUID bindingId) {
        return WorkflowOperationBindingResponse.from(
                bindingService.getBinding(TenantContext.requireTenantPrincipal(), bindingId));
    }

    @PatchMapping("/admin/bindings/{bindingId}/status")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_CONFIG_MANAGE')")
    public WorkflowOperationBindingResponse toggleBindingStatus(
            @PathVariable UUID bindingId,
            @Valid @RequestBody BindingStatusRequest req
    ) {
        return WorkflowOperationBindingResponse.from(
                bindingService.setBindingEnabled(TenantContext.requireTenantPrincipal(), bindingId, req.enabled()));
    }

    public record UpsertBindingRequest(
            @NotNull UUID workflowDefinitionId,
            @NotNull String workflowNodeId,
            @NotNull String operationCode,
            @NotNull Integer contractVersion,
            @NotNull String inputMappingJson,
            String outputMappingJson,
            Boolean enabled
    ) {}

    public record BindingStatusRequest(@NotNull Boolean enabled) {}

    public record WorkflowOperationBindingResponse(
            UUID id,
            UUID tenantId,
            UUID organizationId,
            UUID workflowDefinitionId,
            String workflowNodeId,
            String operationCode,
            int contractVersion,
            String inputMappingJson,
            String outputMappingJson,
            boolean enabled,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static WorkflowOperationBindingResponse from(BusinessOperationBinding b) {
            return new WorkflowOperationBindingResponse(
                    b.getId(),
                    b.getTenantId(),
                    b.getOrganizationId(),
                    b.getWorkflowDefinitionId(),
                    b.getWorkflowNodeId(),
                    b.getOperationCode(),
                    b.getContractVersion(),
                    b.getInputMappingJson(),
                    b.getOutputMappingJson(),
                    b.isEnabled(),
                    b.getVersion(),
                    b.getCreatedAt(),
                    b.getUpdatedAt()
            );
        }
    }

    public record ConfigureOperationRequest(
            @NotNull Boolean enabled,
            ApprovalRequirement approvalOverride,
            Integer pinnedContractVersion,
            Map<String, Object> config
    ) {}

    public record TenantOperationConfigResponse(
            UUID id,
            UUID tenantId,
            String operationCode,
            boolean enabled,
            ApprovalRequirement approvalOverride,
            Integer pinnedContractVersion,
            Instant updatedAt
    ) {
        static TenantOperationConfigResponse from(BusinessOperationConfig c) {
            return new TenantOperationConfigResponse(
                    c.getId(),
                    c.getTenantId(),
                    c.getOperationCode(),
                    c.isEnabled(),
                    c.getApprovalOverride(),
                    c.getPinnedContractVersion(),
                    c.getUpdatedAt()
            );
        }
    }
}
