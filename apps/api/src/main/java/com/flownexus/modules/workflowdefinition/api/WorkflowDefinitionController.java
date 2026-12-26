package com.flownexus.modules.workflowdefinition.api;

import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.application.WorkflowGraphValidator;
import com.flownexus.modules.workflowdefinition.domain.*;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * WorkflowDefinitionController — REST surface for LLD-04 Workflow Designer & Publisher.
 * All tenant_id values are derived from the JWT principal — never from client input.
 * Fine-grained independent permissions (WORKFLOW_DRAFT_CREATE, WORKFLOW_DRAFT_EDIT,
 * WORKFLOW_VALIDATE, WORKFLOW_PUBLISH, WORKFLOW_ARCHIVE) are enforced in WorkflowDefinitionService.
 */
@RestController
@RequestMapping("/api/workflows")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class WorkflowDefinitionController {

    private final WorkflowDefinitionService service;

    public WorkflowDefinitionController(WorkflowDefinitionService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<WorkflowDefinition> createDraft(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestBody CreateDraftRequest req) {
        WorkflowDefinition def = service.createDraft(
                principal.tenantId(),
                principal.organizationId(),
                req.departmentId(),
                req.name(),
                req.description(),
                req.category(),
                principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(def);
    }

    @GetMapping
    public ResponseEntity<List<WorkflowDefinition>> list(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status) {
        if (status != null) {
            WorkflowDefinitionStatus st = WorkflowDefinitionStatus.valueOf(status.toUpperCase());
            return ResponseEntity.ok(service.listByStatus(principal.tenantId(), st));
        }
        return ResponseEntity.ok(service.listByTenant(principal.tenantId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<WorkflowDefinition> get(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.getDefinition(principal.tenantId(), id));
    }

    @GetMapping("/{id}/versions")
    public ResponseEntity<List<WorkflowVersion>> listVersions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.listVersions(principal.tenantId(), id));
    }

    @GetMapping("/{id}/versions/{versionId}")
    public ResponseEntity<WorkflowVersion> getVersion(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.getVersion(principal.tenantId(), id, versionId));
    }

    @PutMapping("/{id}/draft")
    public ResponseEntity<WorkflowDefinition> editDraft(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestBody EditDraftRequest req) {
        return ResponseEntity.ok(
                service.editDraft(principal.tenantId(), id, req.name(), req.description(),
                        req.departmentId(), req.category(), principal));
    }

    @PostMapping("/{id}/versions/{versionId}/validate")
    public ResponseEntity<WorkflowGraphValidator.ValidationReport> validateDraft(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.validateDraft(principal.tenantId(), id, versionId, principal));
    }

    @PostMapping("/{id}/publish")
    public ResponseEntity<WorkflowDefinition> publish(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) PublishRequest req) {
        String defJson = req != null ? req.definitionJson() : null;
        return ResponseEntity.ok(
                service.validateAndPublish(principal.tenantId(), id, principal, defJson));
    }

    @PostMapping("/{id}/archive")
    public ResponseEntity<WorkflowDefinition> archive(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.archive(principal.tenantId(), id, principal));
    }

    @PostMapping("/{id}/new-draft")
    public ResponseEntity<WorkflowVersion> newDraftFromPublished(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createNewDraftFromPublished(principal.tenantId(), id, principal));
    }

    // ─── Phases CRUD & Reorder ───────────────────────────────────────────────

    @PostMapping("/{id}/versions/{versionId}/phases")
    public ResponseEntity<WorkflowPhase> addPhase(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody PhaseRequest req) {
        WorkflowPhase phase = service.addPhase(
                principal.tenantId(), id, versionId, req.phaseOrder(), req.nodeType(),
                req.name(), req.description(), req.optionalStage() != null && req.optionalStage(),
                req.approvalRule(), req.configJson(), req.targetDepartmentId(), req.targetRoleCode(), principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(phase);
    }

    @PutMapping("/{id}/versions/{versionId}/phases/{phaseId}")
    public ResponseEntity<WorkflowPhase> updatePhase(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID phaseId,
            @RequestBody PhaseRequest req) {
        return ResponseEntity.ok(service.updatePhase(
                principal.tenantId(), id, versionId, phaseId, req.phaseOrder(), req.nodeType(),
                req.name(), req.description(), req.optionalStage() != null && req.optionalStage(),
                req.approvalRule(), req.configJson(), req.targetDepartmentId(), req.targetRoleCode(), principal));
    }

    @DeleteMapping("/{id}/versions/{versionId}/phases/{phaseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePhase(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID phaseId) {
        service.deletePhase(principal.tenantId(), id, versionId, phaseId, principal);
    }

    @PutMapping("/{id}/versions/{versionId}/phases/reorder")
    public ResponseEntity<List<WorkflowPhase>> reorderPhases(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody ReorderPhasesRequest req) {
        return ResponseEntity.ok(service.reorderPhases(
                principal.tenantId(), id, versionId, req.orderedPhaseIds(), principal));
    }

    @GetMapping("/{id}/versions/{versionId}/phases")
    public ResponseEntity<List<WorkflowPhase>> listPhases(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        service.getVersion(principal.tenantId(), id, versionId);
        return ResponseEntity.ok(service.listPhases(principal.tenantId(), versionId));
    }

    // ─── Conditions CRUD ─────────────────────────────────────────────────────

    @GetMapping("/{id}/versions/{versionId}/conditions")
    public ResponseEntity<List<WorkflowCondition>> listConditions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.listConditionsForVersion(principal.tenantId(), id, versionId));
    }

    @PostMapping("/{id}/versions/{versionId}/conditions")
    public ResponseEntity<WorkflowCondition> addCondition(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody AddConditionRequest req) {
        WorkflowCondition cond = service.addCondition(
                principal.tenantId(), id, versionId, req.phaseId(),
                req.expression(), req.truePhaseId(), req.falsePhaseId(), principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(cond);
    }

    @PutMapping("/{id}/versions/{versionId}/conditions/{conditionId}")
    public ResponseEntity<WorkflowCondition> updateCondition(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID conditionId,
            @RequestBody UpdateConditionRequest req) {
        return ResponseEntity.ok(service.updateCondition(
                principal.tenantId(), id, versionId, conditionId,
                req.expression(), req.truePhaseId(), req.falsePhaseId(), principal));
    }

    @DeleteMapping("/{id}/versions/{versionId}/conditions/{conditionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCondition(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID conditionId) {
        service.deleteCondition(principal.tenantId(), id, versionId, conditionId, principal);
    }

    // ─── Form Fields CRUD & Reorder ──────────────────────────────────────────

    @PostMapping("/{id}/versions/{versionId}/fields")
    public ResponseEntity<WorkflowFormField> addFormField(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody FormFieldRequest req) {
        WorkflowFormField field = service.addFormField(
                principal.tenantId(), id, versionId, req.phaseId(),
                req.fieldKey(), req.fieldType(), req.label(),
                req.helpText(), req.required(), req.validationJson(),
                req.optionsJson(), req.visibilityJson(), req.defaultValue(), req.fieldOrder(), principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(field);
    }

    @PutMapping("/{id}/versions/{versionId}/fields/{fieldId}")
    public ResponseEntity<WorkflowFormField> updateFormField(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID fieldId,
            @RequestBody FormFieldRequest req) {
        return ResponseEntity.ok(service.updateFormField(
                principal.tenantId(), id, versionId, fieldId, req.phaseId(),
                req.fieldKey(), req.fieldType(), req.label(),
                req.helpText(), req.required(), req.validationJson(),
                req.optionsJson(), req.visibilityJson(), req.defaultValue(), req.fieldOrder(), principal));
    }

    @DeleteMapping("/{id}/versions/{versionId}/fields/{fieldId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFormField(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @PathVariable UUID fieldId) {
        service.deleteFormField(principal.tenantId(), id, versionId, fieldId, principal);
    }

    @PutMapping("/{id}/versions/{versionId}/fields/reorder")
    public ResponseEntity<List<WorkflowFormField>> reorderFormFields(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody ReorderFieldsRequest req) {
        return ResponseEntity.ok(service.reorderFormFields(
                principal.tenantId(), id, versionId, req.orderedFieldIds(), principal));
    }

    @GetMapping("/{id}/versions/{versionId}/fields")
    public ResponseEntity<List<WorkflowFormField>> listFormFields(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        service.getVersion(principal.tenantId(), id, versionId);
        return ResponseEntity.ok(service.listFormFields(principal.tenantId(), versionId));
    }

    // ─── Request Records ─────────────────────────────────────────────────────

    public record CreateDraftRequest(String name, String description, UUID departmentId, String category) {}

    public record EditDraftRequest(String name, String description, UUID departmentId, String category) {}

    public record PublishRequest(String definitionJson) {}

    public record PhaseRequest(
            int phaseOrder,
            NodeType nodeType,
            String name,
            String description,
            Boolean optionalStage,
            String approvalRule,
            String configJson,
            UUID targetDepartmentId,
            String targetRoleCode
    ) {}

    public record ReorderPhasesRequest(List<UUID> orderedPhaseIds) {}

    public record AddConditionRequest(UUID phaseId, String expression, UUID truePhaseId, UUID falsePhaseId) {}

    public record UpdateConditionRequest(String expression, UUID truePhaseId, UUID falsePhaseId) {}

    public record FormFieldRequest(
            UUID phaseId,
            String fieldKey,
            FieldType fieldType,
            String label,
            String helpText,
            boolean required,
            String validationJson,
            String optionsJson,
            String visibilityJson,
            String defaultValue,
            int fieldOrder
    ) {}

    public record ReorderFieldsRequest(List<UUID> orderedFieldIds) {}
}
