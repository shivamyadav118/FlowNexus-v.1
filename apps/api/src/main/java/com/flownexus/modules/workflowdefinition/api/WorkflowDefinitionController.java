package com.flownexus.modules.workflowdefinition.api;

import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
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
 * WorkflowDefinitionController — REST surface for workflow authoring.
 *
 * All tenant_id values are derived from the JWT principal — never from client input.
 * Access control at this layer:
 *   - Any authenticated TENANT user can create a draft and list workflows.
 *   - Edit / publish / archive / new-draft require TENANT scope (fine-grained
 *     creator/manager checks are enforced in the service layer for Phase 3 simplicity;
 *     full RBAC guard layer will be added in Phase 7 when dashboards are wired).
 */
@RestController
@RequestMapping("/api/workflows")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class WorkflowDefinitionController {

    private final WorkflowDefinitionService service;

    public WorkflowDefinitionController(WorkflowDefinitionService service) {
        this.service = service;
    }

    // POST /api/workflows — create draft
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
                principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(def);
    }

    // GET /api/workflows — list all (optionally filter by status)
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

    // GET /api/workflows/{id}
    @GetMapping("/{id}")
    public ResponseEntity<WorkflowDefinition> get(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.getDefinition(principal.tenantId(), id));
    }

    // GET /api/workflows/{id}/versions
    @GetMapping("/{id}/versions")
    public ResponseEntity<List<WorkflowVersion>> listVersions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.listVersions(principal.tenantId(), id));
    }

    // GET /api/workflows/{id}/versions/{versionId}
    @GetMapping("/{id}/versions/{versionId}")
    public ResponseEntity<WorkflowVersion> getVersion(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.getVersion(principal.tenantId(), id, versionId));
    }

    // PUT /api/workflows/{id}/draft — edit draft metadata
    @PutMapping("/{id}/draft")
    public ResponseEntity<WorkflowDefinition> editDraft(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestBody EditDraftRequest req) {
        return ResponseEntity.ok(
                service.editDraft(principal.tenantId(), id, req.name(), req.description(), req.departmentId(), principal));
    }

    // POST /api/workflows/{id}/publish
    @PostMapping("/{id}/publish")
    public ResponseEntity<WorkflowDefinition> publish(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestBody(required = false) PublishRequest req) {
        String defJson = req != null ? req.definitionJson() : null;
        return ResponseEntity.ok(
                service.validateAndPublish(principal.tenantId(), id, principal, defJson));
    }

    // POST /api/workflows/{id}/archive
    @PostMapping("/{id}/archive")
    public ResponseEntity<WorkflowDefinition> archive(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.archive(principal.tenantId(), id, principal));
    }

    // POST /api/workflows/{id}/new-draft
    @PostMapping("/{id}/new-draft")
    public ResponseEntity<WorkflowVersion> newDraftFromPublished(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createNewDraftFromPublished(principal.tenantId(), id, principal));
    }

    // POST /api/workflows/{id}/versions/{versionId}/phases — add a phase to a draft version
    @PostMapping("/{id}/versions/{versionId}/phases")
    public ResponseEntity<WorkflowPhase> addPhase(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody AddPhaseRequest req) {
        WorkflowPhase phase = service.addPhase(
                principal.tenantId(), versionId, req.phaseOrder(), req.nodeType(),
                req.name(), req.configJson(), req.targetDepartmentId(), req.targetRoleCode());
        return ResponseEntity.status(HttpStatus.CREATED).body(phase);
    }

    // GET /api/workflows/{id}/versions/{versionId}/phases
    @GetMapping("/{id}/versions/{versionId}/phases")
    public ResponseEntity<List<WorkflowPhase>> listPhases(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.listPhases(principal.tenantId(), versionId));
    }

    // POST /api/workflows/{id}/versions/{versionId}/conditions
    @PostMapping("/{id}/versions/{versionId}/conditions")
    public ResponseEntity<WorkflowCondition> addCondition(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody AddConditionRequest req) {
        WorkflowCondition cond = service.addCondition(
                principal.tenantId(), versionId, req.phaseId(),
                req.expression(), req.truePhaseId(), req.falsePhaseId());
        return ResponseEntity.status(HttpStatus.CREATED).body(cond);
    }

    // POST /api/workflows/{id}/versions/{versionId}/fields
    @PostMapping("/{id}/versions/{versionId}/fields")
    public ResponseEntity<WorkflowFormField> addFormField(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId,
            @RequestBody AddFormFieldRequest req) {
        WorkflowFormField field = service.addFormField(
                principal.tenantId(), versionId, req.phaseId(),
                req.fieldKey(), req.fieldType(), req.label(),
                req.helpText(), req.required(), req.validationJson(),
                req.optionsJson(), req.defaultValue(), req.fieldOrder());
        return ResponseEntity.status(HttpStatus.CREATED).body(field);
    }

    // GET /api/workflows/{id}/versions/{versionId}/fields
    @GetMapping("/{id}/versions/{versionId}/fields")
    public ResponseEntity<List<WorkflowFormField>> listFormFields(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID versionId) {
        return ResponseEntity.ok(service.listFormFields(principal.tenantId(), versionId));
    }

    // ─── Request Records ─────────────────────────────────────────────────────

    public record CreateDraftRequest(String name, String description, UUID departmentId) {}

    public record EditDraftRequest(String name, String description, UUID departmentId) {}

    public record PublishRequest(String definitionJson) {}

    public record AddPhaseRequest(int phaseOrder, NodeType nodeType, String name,
                                   String configJson, UUID targetDepartmentId, String targetRoleCode) {}

    public record AddConditionRequest(UUID phaseId, String expression, UUID truePhaseId, UUID falsePhaseId) {}

    public record AddFormFieldRequest(UUID phaseId, String fieldKey, FieldType fieldType, String label,
                                      String helpText, boolean required, String validationJson,
                                      String optionsJson, String defaultValue, int fieldOrder) {}
}
