package com.flownexus.modules.workflowdefinition.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.workflowdefinition.domain.*;
import com.flownexus.modules.workflowdefinition.infrastructure.*;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WorkflowDefinitionService — authoring lifecycle, validation, deep-copy versioning,
 * independent capability authorization (WF-DEC-01 Option A), and audit evidence (LLD-04).
 */
@Service
@Transactional
public class WorkflowDefinitionService {

    public static final String PERM_DRAFT_CREATE = "WORKFLOW_DRAFT_CREATE";
    public static final String PERM_DRAFT_EDIT = "WORKFLOW_DRAFT_EDIT";
    public static final String PERM_VALIDATE = "WORKFLOW_VALIDATE";
    public static final String PERM_PUBLISH = "WORKFLOW_PUBLISH";
    public static final String PERM_ARCHIVE = "WORKFLOW_ARCHIVE";

    private final WorkflowDefinitionRepository definitionRepo;
    private final WorkflowVersionRepository versionRepo;
    private final WorkflowPhaseRepository phaseRepo;
    private final WorkflowFormFieldRepository fieldRepo;
    private final WorkflowConditionRepository conditionRepo;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final WorkflowGraphValidator graphValidator;
    private final OrganizationStructureService organizationStructureService;
    private final IdentityUserService identityUserService;
    private final AuditService auditService;

    public WorkflowDefinitionService(
            WorkflowDefinitionRepository definitionRepo,
            WorkflowVersionRepository versionRepo,
            WorkflowPhaseRepository phaseRepo,
            WorkflowFormFieldRepository fieldRepo,
            WorkflowConditionRepository conditionRepo,
            AuthorizationEvaluator authorizationEvaluator,
            WorkflowGraphValidator graphValidator,
            OrganizationStructureService organizationStructureService,
            IdentityUserService identityUserService,
            AuditService auditService
    ) {
        this.definitionRepo = definitionRepo;
        this.versionRepo = versionRepo;
        this.phaseRepo = phaseRepo;
        this.fieldRepo = fieldRepo;
        this.conditionRepo = conditionRepo;
        this.authorizationEvaluator = authorizationEvaluator;
        this.graphValidator = graphValidator;
        this.organizationStructureService = organizationStructureService;
        this.identityUserService = identityUserService;
        this.auditService = auditService;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CREATE DRAFT (WF-DEC-01 Option A: requires WORKFLOW_DRAFT_CREATE)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition createDraft(
            UUID tenantId, UUID organizationId, UUID departmentId,
            String name, String description, AuthenticatedPrincipal actor
    ) {
        return createDraft(tenantId, organizationId, departmentId, name, description, null, actor);
    }

    public WorkflowDefinition createDraft(
            UUID tenantId, UUID organizationId, UUID departmentId,
            String name, String description, String category, AuthenticatedPrincipal actor
    ) {
        requirePermission(actor, PERM_DRAFT_CREATE, tenantId, departmentId, null);
        if (departmentId != null) {
            validateActiveDepartment(tenantId, departmentId);
        }
        WorkflowDefinition def = createDraft(tenantId, organizationId, departmentId, name, description, actor.actorId());
        if (category != null && !category.isBlank()) {
            def.setCategory(category.trim());
            def = definitionRepo.save(def);
        }
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_DRAFT_CREATED", "WORKFLOW_DESIGNER_API", def.getName());
        return def;
    }

    public WorkflowDefinition createDraft(UUID tenantId, UUID organizationId, UUID departmentId,
                                          String name, String description, UUID createdBy) {
        WorkflowDefinition def = new WorkflowDefinition(
                tenantId, organizationId, departmentId, name, description, createdBy);
        def = definitionRepo.save(def);
        WorkflowVersion v1 = new WorkflowVersion(tenantId, def.getId(), 1);
        versionRepo.save(v1);
        return def;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // EDIT DRAFT METADATA (requires WORKFLOW_DRAFT_EDIT)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition editDraft(
            UUID tenantId, UUID definitionId,
            String name, String description, UUID departmentId,
            AuthenticatedPrincipal actor
    ) {
        return editDraft(tenantId, definitionId, name, description, departmentId, null, actor);
    }

    public WorkflowDefinition editDraft(
            UUID tenantId, UUID definitionId,
            String name, String description, UUID departmentId, String category,
            AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        if (departmentId != null && !departmentId.equals(def.getDepartmentId())) {
            requirePermission(actor, PERM_DRAFT_EDIT, tenantId, departmentId, def.getId());
            validateActiveDepartment(tenantId, departmentId);
        }
        def.updateDraft(name, description, departmentId, category != null ? category.trim() : def.getCategory());
        WorkflowDefinition saved = definitionRepo.save(def);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", saved.getId().toString(), "WORKFLOW_DRAFT_UPDATED", "WORKFLOW_DESIGNER_API", saved.getName());
        return saved;
    }

    public WorkflowDefinition editDraft(UUID tenantId, UUID definitionId,
                                        String name, String description, UUID departmentId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        def.updateDraft(name, description, departmentId);
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // VALIDATE (Dry-Run — requires independent WORKFLOW_VALIDATE permission)
    // ─────────────────────────────────────────────────────────────────────────
    @Transactional
    public WorkflowGraphValidator.ValidationReport validateDraft(
            UUID tenantId, UUID definitionId, UUID versionId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_VALIDATE, tenantId, def.getDepartmentId(), def.getId());
        WorkflowVersion version = requireVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowGraphValidator.ValidationReport report = runGraphValidation(tenantId, version.getId());
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_VALIDATED", "WORKFLOW_DESIGNER_API",
                "version=" + version.getVersionNumber() + ",valid=" + report.valid());
        return report;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PUBLISH (requires WORKFLOW_PUBLISH)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition validateAndPublish(
            UUID tenantId, UUID definitionId, AuthenticatedPrincipal actor, String definitionJson
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_PUBLISH, tenantId, def.getDepartmentId(), def.getId());
        WorkflowDefinition published = validateAndPublish(tenantId, definitionId, actor.actorId(), definitionJson);
        auditService.recordTenantEvent(tenantId, published.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", published.getId().toString(), "WORKFLOW_PUBLISHED", "WORKFLOW_DESIGNER_API",
                "publishedVersionId=" + published.getCurrentPublishedVersionId());
        return published;
    }

    public WorkflowDefinition validateAndPublish(UUID tenantId, UUID definitionId,
                                                 UUID publishedBy, String definitionJson) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        if (def.getStatus() == WorkflowDefinitionStatus.ARCHIVED) {
            throw new IllegalStateException("Cannot publish an ARCHIVED workflow definition.");
        }

        WorkflowVersion draftVersion = versionRepo
                .findAllByWorkflowDefinitionIdAndTenantId(definitionId, tenantId)
                .stream()
                .filter(v -> v.getStatus() == WorkflowVersionStatus.DRAFT)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No DRAFT version found to publish."));

        WorkflowGraphValidator.ValidationReport report = runGraphValidation(tenantId, draftVersion.getId());
        if (!report.valid()) {
            String firstMsg = report.errors().get(0).message();
            throw new IllegalStateException(firstMsg);
        }

        draftVersion.publish(publishedBy, definitionJson);
        versionRepo.save(draftVersion);

        def.markPublished(draftVersion.getId());
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ARCHIVE (requires WORKFLOW_ARCHIVE)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowDefinition archive(UUID tenantId, UUID definitionId, AuthenticatedPrincipal actor) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_ARCHIVE, tenantId, def.getDepartmentId(), def.getId());
        def.archive();
        WorkflowDefinition saved = definitionRepo.save(def);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", saved.getId().toString(), "WORKFLOW_ARCHIVED", "WORKFLOW_DESIGNER_API", saved.getName());
        return saved;
    }

    public WorkflowDefinition archive(UUID tenantId, UUID definitionId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        def.archive();
        return definitionRepo.save(def);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // NEW DRAFT FROM PUBLISHED — DEEP-COPY + REMAPPING (WF-DEC-03 APPROVED)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowVersion createNewDraftFromPublished(
            UUID tenantId, UUID definitionId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_CREATE, tenantId, def.getDepartmentId(), def.getId());
        WorkflowVersion newDraft = createNewDraftFromPublished(tenantId, definitionId);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_NEW_VERSION_CREATED", "WORKFLOW_DESIGNER_API",
                "version=" + newDraft.getVersionNumber());
        return newDraft;
    }

    public WorkflowVersion createNewDraftFromPublished(UUID tenantId, UUID definitionId) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        if (def.getStatus() != WorkflowDefinitionStatus.PUBLISHED) {
            throw new IllegalStateException("Can only create a new draft from a PUBLISHED definition.");
        }

        boolean draftExists = versionRepo
                .findAllByWorkflowDefinitionIdAndTenantId(definitionId, tenantId)
                .stream()
                .anyMatch(v -> v.getStatus() == WorkflowVersionStatus.DRAFT);
        if (draftExists) {
            throw new IllegalStateException("A DRAFT version already exists for this workflow.");
        }

        WorkflowVersion latestPublished = versionRepo
                .findTopByWorkflowDefinitionIdAndTenantIdOrderByVersionNumberDesc(definitionId, tenantId)
                .orElseThrow(() -> new IllegalStateException("No published version found."));

        int nextVersion = latestPublished.getVersionNumber() + 1;
        WorkflowVersion newDraft = versionRepo.save(new WorkflowVersion(tenantId, definitionId, nextVersion));

        // WF-DEC-03: Deep-copy phases, conditions, and form fields with oldToNewPhaseId remapping
        UUID sourceVersionId = def.getCurrentPublishedVersionId() != null
                ? def.getCurrentPublishedVersionId()
                : latestPublished.getId();

        List<WorkflowPhase> oldPhases = phaseRepo
                .findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(sourceVersionId, tenantId);
        Map<UUID, UUID> oldToNewPhaseId = new HashMap<>();

        for (WorkflowPhase oldPhase : oldPhases) {
            String clonedConfig = oldPhase.getConfigJson();
            if (oldPhase.getNodeType() == NodeType.BUSINESS_OPERATION
                    && (clonedConfig == null || !clonedConfig.contains("workflowNodeId"))) {
                clonedConfig = "{\"workflowNodeId\":\"" + oldPhase.getId() + "\"}";
            }
            WorkflowPhase cloned = new WorkflowPhase(
                    tenantId, newDraft.getId(), oldPhase.getPhaseOrder(), oldPhase.getNodeType(),
                    oldPhase.getName(), clonedConfig,
                    oldPhase.getTargetDepartmentId(), oldPhase.getTargetRoleCode());
            cloned.update(oldPhase.getPhaseOrder(), oldPhase.getNodeType(), oldPhase.getName(),
                    oldPhase.getDescription(), oldPhase.isOptionalStage(), oldPhase.getApprovalRule(),
                    clonedConfig, oldPhase.getTargetDepartmentId(), oldPhase.getTargetRoleCode());
            cloned = phaseRepo.save(cloned);
            oldToNewPhaseId.put(oldPhase.getId(), cloned.getId());
        }

        List<WorkflowCondition> oldConditions = conditionRepo
                .findAllByWorkflowVersionIdAndTenantId(sourceVersionId, tenantId);
        for (WorkflowCondition oldCond : oldConditions) {
            UUID newPhaseId = oldToNewPhaseId.get(oldCond.getPhaseId());
            UUID newTrueId = oldToNewPhaseId.get(oldCond.getTruePhaseId());
            UUID newFalseId = oldToNewPhaseId.get(oldCond.getFalsePhaseId());
            if (newPhaseId != null && newTrueId != null && newFalseId != null) {
                conditionRepo.save(new WorkflowCondition(
                        tenantId, newDraft.getId(), newPhaseId, oldCond.getExpression(), newTrueId, newFalseId));
            }
        }

        List<WorkflowFormField> oldFields = fieldRepo
                .findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(sourceVersionId, tenantId);
        for (WorkflowFormField oldField : oldFields) {
            UUID newPhaseId = oldToNewPhaseId.get(oldField.getPhaseId());
            if (newPhaseId != null) {
                WorkflowFormField clonedField = new WorkflowFormField(
                        tenantId, newDraft.getId(), newPhaseId, oldField.getFieldKey(),
                        oldField.getFieldType(), oldField.getLabel(), oldField.getHelpText(),
                        oldField.isRequired(), oldField.getValidationJson(), oldField.getOptionsJson(),
                        oldField.getDefaultValue(), oldField.getFieldOrder());
                clonedField.setVisibilityJson(oldField.getVisibilityJson());
                fieldRepo.save(clonedField);
            }
        }

        return newDraft;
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
        return requireVersionInDefinition(tenantId, definitionId, versionId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PHASE CRUD & REORDER (requires WORKFLOW_DRAFT_EDIT on DRAFT version)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowPhase addPhase(
            UUID tenantId, UUID definitionId, UUID versionId, int phaseOrder,
            NodeType nodeType, String name, String description, boolean optionalStage,
            String approvalRule, String configJson, UUID targetDepartmentId, String targetRoleCode,
            AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        WorkflowVersion version = requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        validatePhaseTargetDeptAndRole(tenantId, targetDepartmentId, targetRoleCode);
        WorkflowPhase phase = new WorkflowPhase(tenantId, version.getId(), phaseOrder,
                nodeType, name, configJson, targetDepartmentId, targetRoleCode);
        phase.update(phaseOrder, nodeType, name, description, optionalStage, approvalRule, configJson, targetDepartmentId, targetRoleCode);
        WorkflowPhase saved = phaseRepo.save(phase);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_PHASE_MODIFIED", "WORKFLOW_DESIGNER_API", "ADD:" + saved.getId());
        return saved;
    }

    public WorkflowPhase addPhase(UUID tenantId, UUID versionId, int phaseOrder,
                                  NodeType nodeType, String name, String configJson,
                                  UUID targetDepartmentId, String targetRoleCode) {
        WorkflowVersion version = requireDraftVersion(tenantId, versionId);
        WorkflowPhase phase = new WorkflowPhase(tenantId, version.getId(), phaseOrder,
                nodeType, name, configJson, targetDepartmentId, targetRoleCode);
        return phaseRepo.save(phase);
    }

    public WorkflowPhase updatePhase(
            UUID tenantId, UUID definitionId, UUID versionId, UUID phaseId,
            int phaseOrder, NodeType nodeType, String name, String description, boolean optionalStage,
            String approvalRule, String configJson, UUID targetDepartmentId, String targetRoleCode,
            AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        validatePhaseTargetDeptAndRole(tenantId, targetDepartmentId, targetRoleCode);
        WorkflowPhase phase = phaseRepo.findByIdAndTenantId(phaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowPhase not found: " + phaseId));
        phase.update(phaseOrder, nodeType, name, description, optionalStage, approvalRule, configJson, targetDepartmentId, targetRoleCode);
        WorkflowPhase saved = phaseRepo.save(phase);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_PHASE_MODIFIED", "WORKFLOW_DESIGNER_API", "UPDATE:" + saved.getId());
        return saved;
    }

    public void deletePhase(
            UUID tenantId, UUID definitionId, UUID versionId, UUID phaseId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowPhase phase = phaseRepo.findByIdAndTenantId(phaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowPhase not found: " + phaseId));

        // Remove dependent conditions & fields on this phase cleanly
        for (WorkflowCondition c : conditionRepo.findAllByWorkflowVersionIdAndTenantId(versionId, tenantId)) {
            if (phaseId.equals(c.getPhaseId()) || phaseId.equals(c.getTruePhaseId()) || phaseId.equals(c.getFalsePhaseId())) {
                conditionRepo.delete(c);
            }
        }
        fieldRepo.deleteAllByPhaseIdAndTenantId(phaseId, tenantId);
        phaseRepo.delete(phase);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_PHASE_MODIFIED", "WORKFLOW_DESIGNER_API", "DELETE:" + phaseId);
    }

    public List<WorkflowPhase> reorderPhases(
            UUID tenantId, UUID definitionId, UUID versionId, List<UUID> orderedPhaseIds, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        List<WorkflowPhase> existing = phaseRepo.findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(versionId, tenantId);
        Map<UUID, WorkflowPhase> byId = new HashMap<>();
        for (WorkflowPhase p : existing) {
            byId.put(p.getId(), p);
        }
        int order = 1;
        for (UUID pid : orderedPhaseIds) {
            WorkflowPhase p = byId.get(pid);
            if (p == null) {
                throw new ResourceNotFoundException("WorkflowPhase not found in draft version: " + pid);
            }
            p.setPhaseOrder(order++);
            phaseRepo.save(p);
        }
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_PHASE_MODIFIED", "WORKFLOW_DESIGNER_API", "REORDER");
        return phaseRepo.findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(versionId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowPhase> listPhases(UUID tenantId, UUID versionId) {
        return phaseRepo.findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(versionId, tenantId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CONDITION CRUD (requires WORKFLOW_DRAFT_EDIT on DRAFT version)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowCondition addCondition(
            UUID tenantId, UUID definitionId, UUID versionId, UUID phaseId,
            String expression, UUID truePhaseId, UUID falsePhaseId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        validateConditionTargetsInVersion(tenantId, versionId, phaseId, truePhaseId, falsePhaseId);
        WorkflowCondition saved = conditionRepo.save(
                new WorkflowCondition(tenantId, versionId, phaseId, expression, truePhaseId, falsePhaseId));
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_CONDITION_MODIFIED", "WORKFLOW_DESIGNER_API", "ADD:" + saved.getId());
        return saved;
    }

    public WorkflowCondition addCondition(UUID tenantId, UUID versionId, UUID phaseId,
                                          String expression, UUID truePhaseId, UUID falsePhaseId) {
        WorkflowVersion version = requireDraftVersion(tenantId, versionId);
        WorkflowCondition condition = new WorkflowCondition(
                tenantId, version.getId(), phaseId, expression, truePhaseId, falsePhaseId);
        return conditionRepo.save(condition);
    }

    public WorkflowCondition updateCondition(
            UUID tenantId, UUID definitionId, UUID versionId, UUID conditionId,
            String expression, UUID truePhaseId, UUID falsePhaseId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowCondition cond = conditionRepo.findByIdAndTenantId(conditionId, tenantId)
                .filter(c -> versionId.equals(c.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowCondition not found: " + conditionId));
        validateConditionTargetsInVersion(tenantId, versionId, cond.getPhaseId(), truePhaseId, falsePhaseId);
        cond.update(expression, truePhaseId, falsePhaseId);
        WorkflowCondition saved = conditionRepo.save(cond);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_CONDITION_MODIFIED", "WORKFLOW_DESIGNER_API", "UPDATE:" + saved.getId());
        return saved;
    }

    public void deleteCondition(
            UUID tenantId, UUID definitionId, UUID versionId, UUID conditionId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowCondition cond = conditionRepo.findByIdAndTenantId(conditionId, tenantId)
                .filter(c -> versionId.equals(c.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowCondition not found: " + conditionId));
        conditionRepo.delete(cond);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_CONDITION_MODIFIED", "WORKFLOW_DESIGNER_API", "DELETE:" + conditionId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowCondition> listConditionsForVersion(UUID tenantId, UUID definitionId, UUID versionId) {
        requireVersionInDefinition(tenantId, definitionId, versionId);
        return conditionRepo.findAllByWorkflowVersionIdAndTenantId(versionId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowCondition> listConditionsForPhase(UUID tenantId, UUID phaseId) {
        return conditionRepo.findAllByPhaseIdAndTenantId(phaseId, tenantId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // FORM FIELD CRUD & REORDER (requires WORKFLOW_DRAFT_EDIT on DRAFT version)
    // ─────────────────────────────────────────────────────────────────────────
    public WorkflowFormField addFormField(
            UUID tenantId, UUID definitionId, UUID versionId, UUID phaseId,
            String fieldKey, FieldType fieldType, String label, String helpText,
            boolean required, String validationJson, String optionsJson,
            String visibilityJson, String defaultValue, int fieldOrder, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        phaseRepo.findByIdAndTenantId(phaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowPhase not found in version: " + phaseId));
        WorkflowFormField field = new WorkflowFormField(
                tenantId, versionId, phaseId, fieldKey, fieldType, label,
                helpText, required, validationJson, optionsJson, defaultValue, fieldOrder);
        field.setVisibilityJson(visibilityJson);
        WorkflowFormField saved = fieldRepo.save(field);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_FORM_FIELD_MODIFIED", "WORKFLOW_DESIGNER_API", "ADD:" + saved.getId());
        return saved;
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

    public WorkflowFormField updateFormField(
            UUID tenantId, UUID definitionId, UUID versionId, UUID fieldId, UUID phaseId,
            String fieldKey, FieldType fieldType, String label, String helpText,
            boolean required, String validationJson, String optionsJson,
            String visibilityJson, String defaultValue, int fieldOrder, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowFormField field = fieldRepo.findByIdAndTenantId(fieldId, tenantId)
                .filter(f -> versionId.equals(f.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowFormField not found: " + fieldId));
        UUID targetPhaseId = phaseId != null ? phaseId : field.getPhaseId();
        field.update(targetPhaseId, fieldKey, fieldType, label, helpText, required,
                validationJson, optionsJson, visibilityJson, defaultValue, fieldOrder);
        WorkflowFormField saved = fieldRepo.save(field);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_FORM_FIELD_MODIFIED", "WORKFLOW_DESIGNER_API", "UPDATE:" + saved.getId());
        return saved;
    }

    public void deleteFormField(
            UUID tenantId, UUID definitionId, UUID versionId, UUID fieldId, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        WorkflowFormField field = fieldRepo.findByIdAndTenantId(fieldId, tenantId)
                .filter(f -> versionId.equals(f.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowFormField not found: " + fieldId));
        fieldRepo.delete(field);
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_FORM_FIELD_MODIFIED", "WORKFLOW_DESIGNER_API", "DELETE:" + fieldId);
    }

    public List<WorkflowFormField> reorderFormFields(
            UUID tenantId, UUID definitionId, UUID versionId, List<UUID> orderedFieldIds, AuthenticatedPrincipal actor
    ) {
        WorkflowDefinition def = requireDefinition(tenantId, definitionId);
        requirePermission(actor, PERM_DRAFT_EDIT, tenantId, def.getDepartmentId(), def.getId());
        requireDraftVersionInDefinition(tenantId, definitionId, versionId);
        List<WorkflowFormField> existing = fieldRepo.findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(versionId, tenantId);
        Map<UUID, WorkflowFormField> byId = new HashMap<>();
        for (WorkflowFormField f : existing) {
            byId.put(f.getId(), f);
        }
        int order = 1;
        for (UUID fid : orderedFieldIds) {
            WorkflowFormField f = byId.get(fid);
            if (f == null) {
                throw new ResourceNotFoundException("WorkflowFormField not found in draft version: " + fid);
            }
            f.setFieldOrder(order++);
            fieldRepo.save(f);
        }
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "WorkflowDefinition", def.getId().toString(), "WORKFLOW_FORM_FIELD_MODIFIED", "WORKFLOW_DESIGNER_API", "REORDER");
        return fieldRepo.findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(versionId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowFormField> listFormFields(UUID tenantId, UUID versionId) {
        return fieldRepo.findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(versionId, tenantId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // HELPERS
    // ─────────────────────────────────────────────────────────────────────────
    private WorkflowGraphValidator.ValidationReport runGraphValidation(UUID tenantId, UUID versionId) {
        WorkflowVersion version = versionRepo.findByIdAndTenantId(versionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowVersion not found: " + versionId));
        List<WorkflowPhase> phases = phaseRepo.findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(versionId, tenantId);
        List<WorkflowCondition> conditions = conditionRepo.findAllByWorkflowVersionIdAndTenantId(versionId, tenantId);
        List<WorkflowFormField> fields = fieldRepo.findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(versionId, tenantId);
        return graphValidator.validate(tenantId, version.getWorkflowDefinitionId(), versionId, phases, conditions, fields);
    }

    private void requirePermission(
            AuthenticatedPrincipal actor, String permissionCode, UUID tenantId, UUID departmentId, UUID definitionId
    ) {
        if (actor == null || !actor.isTenant()) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        ResourceTargetDescriptor target = definitionId != null
                ? ResourceTargetDescriptor.forResource(tenantId, "WORKFLOW_DEFINITION", definitionId, departmentId)
                : (departmentId != null
                        ? ResourceTargetDescriptor.forDepartment(tenantId, departmentId)
                        : ResourceTargetDescriptor.forOrganization(tenantId));
        if (!authorizationEvaluator.hasAccess(actor, permissionCode, target)) {
            throw new AccessDeniedException("Missing required workflow permission: " + permissionCode);
        }
    }

    private void validateActiveDepartment(UUID tenantId, UUID departmentId) {
        Department dept = organizationStructureService.getDepartment(tenantId, departmentId);
        if (dept.getStatus() != DepartmentStatus.ACTIVE) {
            throw new IllegalStateException("Target department is not ACTIVE: " + dept.getName());
        }
    }

    private void validatePhaseTargetDeptAndRole(UUID tenantId, UUID targetDepartmentId, String targetRoleCode) {
        if (targetDepartmentId != null) {
            validateActiveDepartment(tenantId, targetDepartmentId);
        }
        if (targetRoleCode != null && !targetRoleCode.isBlank()) {
            identityUserService.findTenantRoleByCode(tenantId, targetRoleCode)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid role code for organization: " + targetRoleCode));
        }
    }

    private void validateConditionTargetsInVersion(
            UUID tenantId, UUID versionId, UUID phaseId, UUID truePhaseId, UUID falsePhaseId
    ) {
        phaseRepo.findByIdAndTenantId(phaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("Condition phase not found in version: " + phaseId));
        phaseRepo.findByIdAndTenantId(truePhaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("True target phase not found in version: " + truePhaseId));
        phaseRepo.findByIdAndTenantId(falsePhaseId, tenantId)
                .filter(p -> versionId.equals(p.getWorkflowVersionId()))
                .orElseThrow(() -> new ResourceNotFoundException("False target phase not found in version: " + falsePhaseId));
    }

    private WorkflowDefinition requireDefinition(UUID tenantId, UUID definitionId) {
        return definitionRepo.findByIdAndTenantId(definitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowDefinition not found: " + definitionId));
    }

    private WorkflowVersion requireVersionInDefinition(UUID tenantId, UUID definitionId, UUID versionId) {
        requireDefinition(tenantId, definitionId);
        return versionRepo.findByIdAndTenantId(versionId, tenantId)
                .filter(v -> definitionId.equals(v.getWorkflowDefinitionId()))
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowVersion not found: " + versionId));
    }

    private WorkflowVersion requireDraftVersionInDefinition(UUID tenantId, UUID definitionId, UUID versionId) {
        WorkflowVersion version = requireVersionInDefinition(tenantId, definitionId, versionId);
        if (version.getStatus() != WorkflowVersionStatus.DRAFT) {
            throw new IllegalStateException("Cannot modify a PUBLISHED workflow version. Create a new draft first.");
        }
        return version;
    }

    private WorkflowVersion requireDraftVersion(UUID tenantId, UUID versionId) {
        WorkflowVersion version = versionRepo.findByIdAndTenantId(versionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowVersion not found: " + versionId));
        if (version.getStatus() != WorkflowVersionStatus.DRAFT) {
            throw new IllegalStateException("Cannot modify a PUBLISHED workflow version. Create a new draft first.");
        }
        return version;
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
