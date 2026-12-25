package com.flownexus.modules.workflowdefinition.application;

import com.flownexus.modules.workflowdefinition.domain.*;
import com.flownexus.modules.workflowdefinition.infrastructure.*;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * WorkflowDefinitionService — authoring lifecycle only.
 *
 * Rules enforced (HLD §6.2 / Kiro Phase 3):
 * - Any authenticated tenant employee can CREATE a draft.
 * - Only creator, Dept Manager of owning dept, or Org Admin can EDIT/PUBLISH/ARCHIVE.
 * - Published versions are immutable; editing one creates a new DRAFT version.
 * - tenant_id ALWAYS comes from the caller (server-derived from JWT) — never from client input.
 * - Publish validation: at least one phase, END node reachable (presence of END node in list).
 */
@Service
@Transactional
public class WorkflowDefinitionService {

    private final WorkflowDefinitionRepository definitionRepo;
    private final WorkflowVersionRepository    versionRepo;
    private final WorkflowPhaseRepository      phaseRepo;
    private final WorkflowFormFieldRepository  fieldRepo;
    private final WorkflowConditionRepository  conditionRepo;
    private final AuthorizationEvaluator       authorizationEvaluator;

    public WorkflowDefinitionService(WorkflowDefinitionRepository definitionRepo,
                                     WorkflowVersionRepository versionRepo,
                                     WorkflowPhaseRepository phaseRepo,
                                     WorkflowFormFieldRepository fieldRepo,
                                     WorkflowConditionRepository conditionRepo,
                                     AuthorizationEvaluator authorizationEvaluator) {
        this.definitionRepo         = definitionRepo;
        this.versionRepo            = versionRepo;
        this.phaseRepo              = phaseRepo;
        this.fieldRepo              = fieldRepo;
        this.conditionRepo          = conditionRepo;
        this.authorizationEvaluator = authorizationEvaluator;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CREATE DRAFT
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition createDraft(UUID tenantId, UUID organizationId, UUID departmentId,
                                          String name, String description, AuthenticatedPrincipal actor) {
        if (actor == null || !actor.isTenant()) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        return createDraft(tenantId, organizationId, departmentId, name, description, actor.actorId());
    }

    public WorkflowDefinition createDraft(UUID tenantId, UUID organizationId, UUID departmentId,
                                          String name, String description, UUID createdBy) {
        WorkflowDefinition def = new WorkflowDefinition(
                tenantId, organizationId, departmentId, name, description, createdBy);
        def = definitionRepo.save(def);

        // Always create an initial version 1 in DRAFT
        WorkflowVersion v1 = new WorkflowVersion(tenantId, def.getId(), 1);
        versionRepo.save(v1);

        return def;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // EDIT DRAFT (metadata only — phases/fields updated via dedicated endpoints)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition editDraft(UUID tenantId, UUID definitionId,
                                        String name, String description, UUID departmentId,
                                        AuthenticatedPrincipal actor) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requireDefinitionManageAccess(actor, tenantId, def.getDepartmentId(), def.getId(), def.getCreatedBy());
        if (departmentId != null && !departmentId.equals(def.getDepartmentId())) {
            requireDefinitionManageAccess(actor, tenantId, departmentId, def.getId(), def.getCreatedBy());
        }
        def.updateDraft(name, description, departmentId);  // throws if not DRAFT
        return definitionRepo.save(def);
    }

    public WorkflowDefinition editDraft(UUID tenantId, UUID definitionId,
                                         String name, String description, UUID departmentId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        def.updateDraft(name, description, departmentId);  // throws if not DRAFT
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // VALIDATE AND PUBLISH
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition validateAndPublish(UUID tenantId, UUID definitionId,
                                                 AuthenticatedPrincipal actor, String definitionJson) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requireDefinitionManageAccess(actor, tenantId, def.getDepartmentId(), def.getId(), def.getCreatedBy());
        return validateAndPublish(tenantId, definitionId, actor.actorId(), definitionJson);
    }

    public WorkflowDefinition validateAndPublish(UUID tenantId, UUID definitionId,
                                                  UUID publishedBy, String definitionJson) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        if (def.getStatus() == WorkflowDefinitionStatus.ARCHIVED) {
            throw new IllegalStateException("Cannot publish an ARCHIVED workflow definition.");
        }

        // Find the current DRAFT version
        WorkflowVersion draftVersion = versionRepo
                .findAllByWorkflowDefinitionIdAndTenantId(definitionId, tenantId)
                .stream()
                .filter(v -> v.getStatus() == WorkflowVersionStatus.DRAFT)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No DRAFT version found to publish."));

        // Validate: at least one phase must exist
        List<WorkflowPhase> phases = phaseRepo
                .findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(draftVersion.getId(), tenantId);
        if (phases.isEmpty()) {
            throw new IllegalStateException("Workflow must have at least one phase before publishing.");
        }

        // Validate: END node must be reachable (present in phase list)
        boolean hasEnd = phases.stream()
                .anyMatch(p -> p.getNodeType() == NodeType.END);
        if (!hasEnd) {
            throw new IllegalStateException("Workflow must include an END node before publishing.");
        }

        // Publish the version (immutable from this point)
        draftVersion.publish(publishedBy, definitionJson);
        versionRepo.save(draftVersion);

        // Update definition status and pin to this published version
        def.markPublished(draftVersion.getId());
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ARCHIVE
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition archive(UUID tenantId, UUID definitionId, AuthenticatedPrincipal actor) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requireDefinitionManageAccess(actor, tenantId, def.getDepartmentId(), def.getId(), def.getCreatedBy());
        def.archive();
        return definitionRepo.save(def);
    }

    public WorkflowDefinition archive(UUID tenantId, UUID definitionId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        def.archive();
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CREATE NEW DRAFT FROM PUBLISHED  (original published version unchanged)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowVersion createNewDraftFromPublished(UUID tenantId, UUID definitionId, AuthenticatedPrincipal actor) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requireDefinitionManageAccess(actor, tenantId, def.getDepartmentId(), def.getId(), def.getCreatedBy());
        return createNewDraftFromPublished(tenantId, definitionId);
    }

    public WorkflowVersion createNewDraftFromPublished(UUID tenantId, UUID definitionId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        if (def.getStatus() != WorkflowDefinitionStatus.PUBLISHED) {
            throw new IllegalStateException("Can only create a new draft from a PUBLISHED definition.");
        }

        // Check no existing DRAFT version
        boolean draftExists = versionRepo
                .findAllByWorkflowDefinitionIdAndTenantId(definitionId, tenantId)
                .stream()
                .anyMatch(v -> v.getStatus() == WorkflowVersionStatus.DRAFT);
        if (draftExists) {
            throw new IllegalStateException("A DRAFT version already exists for this workflow.");
        }

        // Bump version number
        int nextVersion = versionRepo
                .findTopByWorkflowDefinitionIdAndTenantIdOrderByVersionNumberDesc(definitionId, tenantId)
                .map(v -> v.getVersionNumber() + 1)
                .orElse(2);

        WorkflowVersion newDraft = new WorkflowVersion(tenantId, definitionId, nextVersion);
        return versionRepo.save(newDraft);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // READ
    // ─────────────────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public WorkflowDefinition getDefinition(UUID tenantId, UUID definitionId) {
        return requireDefinition(tenantId, definitionId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinition> listByTenant(UUID tenantId) {
        return definitionRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinition> listByStatus(UUID tenantId, WorkflowDefinitionStatus status) {
        return definitionRepo.findAllByTenantIdAndStatus(tenantId, status);
    }

    @Transactional(readOnly = true)
    public List<WorkflowVersion> listVersions(UUID tenantId, UUID definitionId) {
        requireDefinition(tenantId, definitionId);
        return versionRepo.findAllByWorkflowDefinitionIdAndTenantId(definitionId, tenantId);
    }

    @Transactional(readOnly = true)
    public WorkflowVersion getVersion(UUID tenantId, UUID definitionId, UUID versionId) {
        requireDefinition(tenantId, definitionId);
        return versionRepo.findByIdAndTenantId(versionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "WorkflowVersion not found: " + versionId));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PHASE MANAGEMENT (attached to a DRAFT version only)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowPhase addPhase(UUID tenantId, UUID versionId, int phaseOrder,
                                   NodeType nodeType, String name, String configJson,
                                   UUID targetDepartmentId, String targetRoleCode) {
        WorkflowVersion version = requireDraftVersion(tenantId, versionId);
        WorkflowPhase phase = new WorkflowPhase(tenantId, version.getId(), phaseOrder,
                nodeType, name, configJson, targetDepartmentId, targetRoleCode);
        return phaseRepo.save(phase);
    }

    @Transactional(readOnly = true)
    public List<WorkflowPhase> listPhases(UUID tenantId, UUID versionId) {
        return phaseRepo.findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(versionId, tenantId);
    }

    public WorkflowCondition addCondition(UUID tenantId, UUID versionId, UUID phaseId,
                                          String expression, UUID truePhaseId, UUID falsePhaseId) {
        WorkflowVersion version = requireDraftVersion(tenantId, versionId);
        WorkflowCondition condition = new WorkflowCondition(
                tenantId, version.getId(), phaseId, expression, truePhaseId, falsePhaseId);
        return conditionRepo.save(condition);
    }

    @Transactional(readOnly = true)
    public List<WorkflowCondition> listConditionsForPhase(UUID tenantId, UUID phaseId) {
        return conditionRepo.findAllByPhaseIdAndTenantId(phaseId, tenantId);
    }

    public WorkflowFormField addFormField(UUID tenantId, UUID versionId, UUID phaseId,
                                          String fieldKey, FieldType fieldType, String label,
                                          String helpText, boolean required, String validationJson,
                                          String optionsJson, String defaultValue, int fieldOrder) {
        WorkflowVersion version = requireDraftVersion(tenantId, versionId);
        WorkflowFormField field = new WorkflowFormField(
                tenantId, version.getId(), phaseId, fieldKey, fieldType, label,
                helpText, required, validationJson, optionsJson, defaultValue, fieldOrder);
        return fieldRepo.save(field);
    }

    @Transactional(readOnly = true)
    public List<WorkflowFormField> listFormFields(UUID tenantId, UUID versionId) {
        return fieldRepo.findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(versionId, tenantId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // HELPER
    // ─────────────────────────────────────────────────────────────────────────
    private void requireDefinitionManageAccess(AuthenticatedPrincipal actor, UUID tenantId, UUID departmentId, UUID definitionId, UUID createdBy) {
        if (actor == null) {
            throw new AccessDeniedException("Authentication required");
        }
        if (createdBy != null && createdBy.equals(actor.actorId())) {
            return;
        }
        ResourceTargetDescriptor target = definitionId != null
                ? ResourceTargetDescriptor.forResource(tenantId, "WORKFLOW_DEFINITION", definitionId, departmentId)
                : (departmentId != null
                        ? ResourceTargetDescriptor.forDepartment(tenantId, departmentId)
                        : ResourceTargetDescriptor.forOrganization(tenantId));
        boolean allowed = authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", target)
                || authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", target);
        if (!allowed) {
            throw new AccessDeniedException("Insufficient authorization to manage workflow definition");
        }
    }
    private WorkflowDefinition requireDefinition(UUID tenantId, UUID definitionId) {
        return definitionRepo.findByIdAndTenantId(definitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "WorkflowDefinition not found: " + definitionId));
    }

    private WorkflowVersion requireDraftVersion(UUID tenantId, UUID versionId) {
        WorkflowVersion version = versionRepo.findByIdAndTenantId(versionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "WorkflowVersion not found: " + versionId));
        if (version.getStatus() != WorkflowVersionStatus.DRAFT) {
            throw new IllegalStateException(
                    "Cannot modify a PUBLISHED workflow version. Create a new draft first.");
        }
        return version;
    }
}
