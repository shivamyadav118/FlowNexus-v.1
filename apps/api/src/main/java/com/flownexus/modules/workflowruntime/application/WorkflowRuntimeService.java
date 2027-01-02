package com.flownexus.modules.workflowruntime.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.domain.FieldType;
import com.flownexus.modules.workflowdefinition.domain.NodeType;
import com.flownexus.modules.workflowdefinition.domain.WorkflowCondition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinitionStatus;
import com.flownexus.modules.workflowdefinition.domain.WorkflowFormField;
import com.flownexus.modules.workflowdefinition.domain.WorkflowPhase;
import com.flownexus.modules.workflowruntime.domain.*;
import com.flownexus.modules.workflowruntime.infrastructure.TaskReassignmentHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowParallelBranchRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.OperationBindingPort;
import com.flownexus.sharedkernel.operations.WorkflowOperationInvocationOutcome;
import com.flownexus.sharedkernel.operations.WorkflowOperationInvocationRequest;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
@Transactional
public class WorkflowRuntimeService {

    private final WorkflowInstanceRepository instanceRepo;
    private final WorkflowTaskRepository taskRepo;
    private final WorkflowInstanceHistoryRepository historyRepo;
    private final TaskReassignmentHistoryRepository reassignmentHistoryRepo;
    private final WorkflowParallelBranchRepository branchRepo;
    private final WorkflowDefinitionService definitionService;
    private final ConditionEvaluator conditionEvaluator;
    private final IdentityUserService identityUserService;
    private final AuditService auditService;
    private final SlaService slaService;
    private final NotificationService notificationService;
    private final ObjectProvider<OperationBindingPort> operationBindingPortProvider;
    private final ObjectMapper objectMapper;

    public WorkflowRuntimeService(WorkflowInstanceRepository instanceRepo,
                                  WorkflowTaskRepository taskRepo,
                                  WorkflowInstanceHistoryRepository historyRepo,
                                  TaskReassignmentHistoryRepository reassignmentHistoryRepo,
                                  WorkflowParallelBranchRepository branchRepo,
                                  WorkflowDefinitionService definitionService,
                                  ConditionEvaluator conditionEvaluator,
                                  IdentityUserService identityUserService,
                                  AuditService auditService,
                                  SlaService slaService,
                                  NotificationService notificationService,
                                  ObjectProvider<OperationBindingPort> operationBindingPortProvider,
                                  ObjectMapper objectMapper) {
        this.instanceRepo = instanceRepo;
        this.taskRepo = taskRepo;
        this.historyRepo = historyRepo;
        this.reassignmentHistoryRepo = reassignmentHistoryRepo;
        this.branchRepo = branchRepo;
        this.definitionService = definitionService;
        this.conditionEvaluator = conditionEvaluator;
        this.identityUserService = identityUserService;
        this.auditService = auditService;
        this.slaService = slaService;
        this.notificationService = notificationService;
        this.operationBindingPortProvider = operationBindingPortProvider;
        this.objectMapper = objectMapper;
    }

    public WorkflowInstance createDraft(UUID tenantId, UUID organizationId,
                                        UUID workflowDefinitionId, UUID requesterId,
                                        String formDataJson) {
        WorkflowDefinition def = definitionService.getDefinition(tenantId, workflowDefinitionId);
        if (def.getStatus() != WorkflowDefinitionStatus.PUBLISHED) {
            throw new IllegalStateException("Can only start instances from a PUBLISHED workflow definition.");
        }
        WorkflowInstance instance = new WorkflowInstance(
                tenantId, organizationId, workflowDefinitionId, requesterId, formDataJson);
        instance = instanceRepo.save(instance);

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), null, requesterId, "DRAFT_CREATED", null));
        return instance;
    }

    public WorkflowInstance updateDraft(UUID tenantId, UUID instanceId, UUID actorId, String formDataJson) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        if (!instance.getRequesterId().equals(actorId)) {
            throw new AccessDeniedException("Only the requester can edit this draft.");
        }
        instance.updateDraft(formDataJson);
        instance = instanceRepo.save(instance);
        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), null, actorId, "DRAFT_UPDATED", null));
        return instance;
    }

    public WorkflowInstance submit(UUID tenantId, UUID organizationId, UUID instanceId,
                                   UUID actorId, String actorRole, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<WorkflowInstance> existing = instanceRepo
                    .findByTenantIdAndRequesterIdAndIdempotencyKey(tenantId, actorId, idempotencyKey.trim());
            if (existing.isPresent()) {
                return existing.get();
            }
        }

        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        if (!instance.getRequesterId().equals(actorId)) {
            throw new AccessDeniedException("Only the requester can submit this instance.");
        }

        WorkflowDefinition def = definitionService.getDefinition(tenantId, instance.getWorkflowDefinitionId());
        if (def.getStatus() != WorkflowDefinitionStatus.PUBLISHED || def.getCurrentPublishedVersionId() == null) {
            throw new IllegalStateException("Workflow definition must be PUBLISHED to submit.");
        }

        UUID pinnedVersionId = def.getCurrentPublishedVersionId();
        validateFormData(tenantId, pinnedVersionId, instance.getFormDataJson());
        List<WorkflowPhase> phases = definitionService.listPhases(tenantId, pinnedVersionId);

        String cleanKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        instance.submit(pinnedVersionId, null, cleanKey);
        instance = instanceRepo.save(instance);

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), null, actorId, "SUBMITTED", null));

        // Enter the first non-START/non-FORM phase
        Optional<WorkflowPhase> firstNode = phases.stream()
                .filter(p -> p.getNodeType() != NodeType.START && p.getNodeType() != NodeType.FORM)
                .findFirst();

        if (firstNode.isPresent()) {
            enterPhase(tenantId, instance, phases, firstNode.get(), actorId);
        } else {
            instance.complete();
            instance = instanceRepo.save(instance);
            historyRepo.save(new WorkflowInstanceHistory(
                    tenantId, instance.getId(), null, actorId, "COMPLETED", "No approval phases; auto-completed."));
        }

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "WORKFLOW_INSTANCE", instance.getId().toString(), "SUBMIT", "API", null);
        return instance;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ROLE QUEUES: ATOMIC CLAIM & DEPT MANAGER REASSIGNMENT (Phase 5)
    // ─────────────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<WorkflowTask> listQueuedTasks(UUID tenantId, UUID departmentId, String roleCode) {
        if (departmentId != null) {
            return taskRepo.findAllByTenantIdAndStatusAndTargetDepartmentId(tenantId, TaskStatus.QUEUED, departmentId);
        }
        if (roleCode != null && !roleCode.isBlank()) {
            return taskRepo.findAllByTenantIdAndStatusAndTargetRoleCode(tenantId, TaskStatus.QUEUED, roleCode);
        }
        return taskRepo.findAllByTenantIdAndStatus(tenantId, TaskStatus.QUEUED);
    }

    public List<WorkflowTask> listQueuedTasks(UUID tenantId, UUID actorId, Set<String> actorRoles,
                                            UUID departmentId, String roleCode) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER);
        List<UUID> authorizedDepts = isOrgAdmin
                ? List.of()
                : identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);

        if (!isOrgAdmin && departmentId != null && !authorizedDepts.contains(departmentId)) {
            throw new AccessDeniedException("Cannot query queued tasks for another department.");
        }
        if (!isOrgAdmin && departmentId == null && authorizedDepts.isEmpty()) {
            return List.of();
        }

        return taskRepo.findAllByTenantIdAndStatus(tenantId, TaskStatus.QUEUED).stream()
                .filter(t -> {
                    if (departmentId != null) {
                        return departmentId.equals(t.getTargetDepartmentId());
                    }
                    if (!isOrgAdmin) {
                        return t.getTargetDepartmentId() == null || authorizedDepts.contains(t.getTargetDepartmentId());
                    }
                    return true;
                })
                .filter(t -> roleCode == null || roleCode.isBlank() || roleCode.equals(t.getTargetRoleCode()))
                .filter(t -> {
                    if (isOrgAdmin || isDeptManager || t.getTargetRoleCode() == null || t.getTargetRoleCode().isBlank()) {
                        return true;
                    }
                    if (actorRoles == null || !actorRoles.contains(t.getTargetRoleCode())) {
                        return false;
                    }
                    if (t.getTargetDepartmentId() != null) {
                        return identityUserService.hasActiveRoleInDepartmentOrOrg(
                                tenantId, actorId, t.getTargetRoleCode(), t.getTargetDepartmentId());
                    }
                    return true;
                })
                .toList();
    }

    public WorkflowTask claimTask(UUID tenantId, UUID organizationId, UUID taskId,
                                  UUID actorId, String actorRole) {
        return claimTask(tenantId, organizationId, taskId, actorId,
                actorRole == null ? Set.of() : Set.of(actorRole));
    }

    public WorkflowTask claimTask(UUID tenantId, UUID organizationId, UUID taskId,
                                  UUID actorId, Set<String> actorRoles) {
        // Ensure task exists and belongs to tenant (non-disclosing 404 otherwise)
        WorkflowTask existing = taskRepo.findByIdAndTenantId(taskId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowTask not found: " + taskId));

        verifyQueueEligibility(tenantId, existing, actorId, actorRoles);

        int updated = taskRepo.claimQueuedTask(taskId, tenantId, actorId, Instant.now());
        if (updated == 0) {
            throw new IllegalStateException("Task is already claimed or no longer queued: " + taskId);
        }

        WorkflowTask claimed = taskRepo.findByIdAndTenantId(taskId, tenantId).orElseThrow();
        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, existing.getInstanceId(), taskId, actorId, "CLAIMED", null));
        auditService.recordTenantEvent(tenantId, organizationId, actorId, primaryRole(actorRoles),
                "WORKFLOW_TASK", taskId.toString(), "CLAIM", "API", null);
        return claimed;
    }

    public WorkflowTask reassignTask(UUID tenantId, UUID organizationId, UUID taskId,
                                     UUID actorId, Set<String> actorRoles, UUID newAssigneeId) {
        return reassignTask(tenantId, organizationId, taskId, actorId, actorRoles, newAssigneeId, null);
    }

    public WorkflowTask reassignTask(UUID tenantId, UUID organizationId, UUID taskId,
                                     UUID actorId, Set<String> actorRoles, UUID newAssigneeId, String reason) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (!isOrgAdmin && !isDeptManager) {
            throw new AccessDeniedException("Only Org Admin or Dept Manager can reassign tasks.");
        }

        WorkflowTask task = taskRepo.findByIdAndTenantId(taskId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowTask not found: " + taskId));

        if (!isOrgAdmin) {
            List<UUID> authorizedDepts = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (task.getTargetDepartmentId() == null || !authorizedDepts.contains(task.getTargetDepartmentId())) {
                throw new AccessDeniedException("Dept Manager can only reassign tasks in their own department.");
            }
        }
        if (!task.isOpen()) {
            throw new IllegalStateException("Only open tasks can be reassigned.");
        }

        // Verify new assignee belongs to the same tenant
        identityUserService.findByIdAndTenantId(newAssigneeId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Target assignee not found: " + newAssigneeId));

        UUID previousAssigneeId = task.getAssigneeId();
        task.reassign(newAssigneeId); // preserves originalClaimantId
        task = taskRepo.save(task);

        reassignmentHistoryRepo.save(new TaskReassignmentHistory(
                UUID.randomUUID(),
                tenantId,
                organizationId,
                taskId,
                previousAssigneeId,
                newAssigneeId,
                actorId,
                reason,
                Instant.now()
        ));

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, task.getInstanceId(), taskId, actorId, "REASSIGNED",
                "Reassigned to " + newAssigneeId));
        auditService.recordTenantEvent(tenantId, organizationId, actorId,
                isOrgAdmin ? RoleConstants.TENANT_ORG_ADMIN : RoleConstants.TENANT_DEPT_MANAGER,
                "WORKFLOW_TASK", taskId.toString(), "REASSIGN", "API", "To " + newAssigneeId);
        return task;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // TASK DECISIONS: APPROVE, REJECT, SEND-BACK, RESUBMIT, CANCEL
    // ─────────────────────────────────────────────────────────────────────────

    public WorkflowInstance approveTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                        UUID taskId, UUID actorId, String actorRole, String comment) {
        return approveTask(tenantId, organizationId, instanceId, taskId, actorId,
                actorRole == null ? Set.of() : Set.of(actorRole), comment);
    }

    public WorkflowInstance approveTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                        UUID taskId, UUID actorId, Set<String> actorRoles, String comment) {
        WorkflowInstance instance = instanceRepo.findByIdAndTenantIdForUpdate(instanceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowInstance not found: " + instanceId));
        if (instance.getStatus() != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Instance is not IN_PROGRESS.");
        }
        WorkflowTask task = requireTask(tenantId, instanceId, taskId);
        verifyTaskActionAuthorization(tenantId, task, actorId, actorRoles, false);
        if (instance.getStatus() != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only IN_PROGRESS instances can be rejected.");
        }
        String actorRole = primaryRole(actorRoles);
        task.complete(actorId, comment);
        taskRepo.save(task);
        slaService.completeTaskSla(tenantId, taskId);

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), task.getId(), actorId, "APPROVED", comment));

        List<WorkflowPhase> phases = definitionService.listPhases(tenantId, instance.getWorkflowVersionId());

        // Parallel branch handling (ALL vs ANY_ONE join — WF-DEC-02 APPROVED)
        if (task.getBranchId() != null) {
            WorkflowParallelBranch branch = branchRepo
                    .findByInstanceIdAndBranchIdAndTenantId(instanceId, task.getBranchId(), tenantId)
                    .orElseThrow(() -> new IllegalStateException("Parallel branch record missing: " + task.getBranchId()));
            branch.markCompleted();
            branchRepo.save(branch);

            boolean anyOneRule = phases.stream()
                    .filter(p -> p.getId().equals(branch.getSplitPhaseId())
                            || (branch.getJoinPhaseId() != null && p.getId().equals(branch.getJoinPhaseId())))
                    .anyMatch(p -> "ANY_ONE".equalsIgnoreCase(p.getApprovalRule()));

            if (anyOneRule) {
                List<WorkflowParallelBranch> allSplitBranches = branchRepo
                        .findAllByInstanceIdAndSplitPhaseIdAndTenantId(instanceId, branch.getSplitPhaseId(), tenantId);
                java.util.Set<String> cancelledBranchIds = new java.util.HashSet<>();
                for (WorkflowParallelBranch sb : allSplitBranches) {
                    if (!sb.getBranchId().equals(branch.getBranchId()) && sb.getStatus() == BranchStatus.OPEN) {
                        sb.cancel();
                        branchRepo.save(sb);
                        cancelledBranchIds.add(sb.getBranchId());
                    }
                }
                if (!cancelledBranchIds.isEmpty()) {
                    for (WorkflowTask openTask : taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
                        if (openTask.isOpen() && openTask.getBranchId() != null
                                && cancelledBranchIds.contains(openTask.getBranchId())) {
                            openTask.cancel();
                            taskRepo.save(openTask);
                            slaService.completeTaskSla(tenantId, openTask.getId());
                            historyRepo.save(new WorkflowInstanceHistory(
                                    tenantId, instance.getId(), openTask.getId(), actorId,
                                    "AUTO_CANCELLED_ANY_ONE", "Cancelled after first approval in ANY_ONE stage"));
                        }
                    }
                }
            } else {
                long remainingOpen = branchRepo.countByInstanceIdAndSplitPhaseIdAndTenantIdAndStatus(
                        instanceId, branch.getSplitPhaseId(), tenantId, BranchStatus.OPEN);
                if (remainingOpen > 0) {
                    auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                            "WORKFLOW_TASK", task.getId().toString(), "APPROVE", "API", comment);
                    return instanceRepo.save(instance);
                }
            }

            // Stage complete -> advance past JOIN phase
            UUID pivotId = branch.getJoinPhaseId() != null ? branch.getJoinPhaseId() : task.getPhaseId();
            Optional<WorkflowPhase> afterJoin = findNextSequentialPhase(tenantId, phases, pivotId);
            if (afterJoin.isPresent()) {
                enterPhase(tenantId, instance, phases, afterJoin.get(), actorId);
            } else {
                instance.complete();
                instance = instanceRepo.save(instance);
                historyRepo.save(new WorkflowInstanceHistory(
                        tenantId, instance.getId(), null, actorId, "COMPLETED", null));
                notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), null,
                        "INSTANCE_COMPLETED", "Workflow Completed", "Your workflow instance has completed.");
                recordWorkflowOutcomeOutbox(tenantId, instance, "APPROVED", null);
            }
        } else {
            Optional<WorkflowPhase> nextPhase = findNextSequentialPhase(tenantId, phases, task.getPhaseId());
            if (nextPhase.isPresent()) {
                enterPhase(tenantId, instance, phases, nextPhase.get(), actorId);
            } else {
                instance.complete();
                instance = instanceRepo.save(instance);
                historyRepo.save(new WorkflowInstanceHistory(
                        tenantId, instance.getId(), null, actorId, "COMPLETED", null));
                notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), null,
                        "INSTANCE_COMPLETED", "Workflow Completed", "Your workflow instance has completed.");
                recordWorkflowOutcomeOutbox(tenantId, instance, "APPROVED", null);
            }
        }

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "WORKFLOW_TASK", task.getId().toString(), "APPROVE", "API", comment);
        return instance;
    }

    public WorkflowInstance rejectTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                       UUID taskId, UUID actorId, String actorRole,
                                       String reasonCode, String explanation) {
        return rejectTask(tenantId, organizationId, instanceId, taskId, actorId,
                actorRole == null ? Set.of() : Set.of(actorRole), reasonCode, explanation);
    }

    public WorkflowInstance rejectTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                       UUID taskId, UUID actorId, Set<String> actorRoles,
                                       String reasonCode, String explanation) {
        WorkflowInstance instance = instanceRepo.findByIdAndTenantIdForUpdate(instanceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowInstance not found: " + instanceId));
        WorkflowTask task = requireTask(tenantId, instanceId, taskId);
        verifyTaskActionAuthorization(tenantId, task, actorId, actorRoles, false);
        if (instance.getStatus() != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only IN_PROGRESS instances can be rejected.");
        }
        String actorRole = primaryRole(actorRoles);

        instance.reject(reasonCode, explanation);
        task.reject(actorId, explanation != null ? explanation : reasonCode);
        taskRepo.save(task);

        // Immediately cancel all other open tasks (including sibling parallel branches)
        for (WorkflowTask other : taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
            if (!other.getId().equals(taskId) && other.isOpen()) {
                other.cancel();
                taskRepo.save(other);
            }
        }
        for (WorkflowParallelBranch b : branchRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
            if (b.getStatus() == BranchStatus.OPEN) {
                b.cancel();
                branchRepo.save(b);
            }
        }

        instance = instanceRepo.save(instance);
        slaService.completeInstanceSlas(tenantId, instanceId);
        String msg = (reasonCode != null ? reasonCode : "") +
                (explanation != null ? (reasonCode != null ? ": " : "") + explanation : "");
        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), task.getId(), actorId, "REJECTED", msg));

        notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), task.getId(),
                "INSTANCE_REJECTED", "Workflow Rejected", "Your workflow instance was rejected: " + msg);
        recordWorkflowOutcomeOutbox(tenantId, instance, "REJECTED", msg);
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "WORKFLOW_INSTANCE", instance.getId().toString(), "REJECT", "API", msg);
        return instance;
    }

    public WorkflowInstance sendBackTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                         UUID taskId, UUID actorId, String actorRole,
                                         String sentBackFieldsJson, String comment) {
        return sendBackTask(tenantId, organizationId, instanceId, taskId, actorId,
                actorRole == null ? Set.of() : Set.of(actorRole), sentBackFieldsJson, comment);
    }

    public WorkflowInstance sendBackTask(UUID tenantId, UUID organizationId, UUID instanceId,
                                         UUID taskId, UUID actorId, Set<String> actorRoles,
                                         String sentBackFieldsJson, String comment) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        WorkflowTask task = requireTask(tenantId, instanceId, taskId);
        verifyTaskActionAuthorization(tenantId, task, actorId, actorRoles, true);
        String actorRole = primaryRole(actorRoles);

        instance.sendBack(sentBackFieldsJson);
        task.sendBack(actorId, comment);
        taskRepo.save(task);
        instance = instanceRepo.save(instance);

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), task.getId(), actorId, "SENT_BACK", comment));

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "WORKFLOW_INSTANCE", instance.getId().toString(), "SEND_BACK", "API", comment);
        return instance;
    }

    public WorkflowInstance resubmit(UUID tenantId, UUID organizationId, UUID instanceId,
                                     UUID actorId, String actorRole, String updatedFormDataJson) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        if (!instance.getRequesterId().equals(actorId)) {
            throw new AccessDeniedException("Only the requester can resubmit a sent-back instance.");
        }
        String effectiveFormData = updatedFormDataJson != null ? updatedFormDataJson : instance.getFormDataJson();
        validateFormData(tenantId, instance.getWorkflowVersionId(), effectiveFormData);
        instance.resubmit(updatedFormDataJson);
        instance = instanceRepo.save(instance);

        UUID phaseId = instance.getCurrentPhaseId();
        List<WorkflowPhase> phases = definitionService.listPhases(tenantId, instance.getWorkflowVersionId());
        WorkflowPhase currentPhase = phases.stream()
                .filter(p -> p.getId().equals(phaseId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Current phase not found on pinned version."));

        WorkflowTask reopened = taskRepo.save(new WorkflowTask(
                tenantId, instance.getId(), currentPhase.getId(),
                currentPhase.getTargetDepartmentId(), currentPhase.getTargetRoleCode()));
        slaService.startTaskSla(tenantId, instance.getOrganizationId(),
                instance.getId(), reopened.getId(), currentPhase.getId(), Instant.now());

        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), reopened.getId(), actorId, "RESUBMITTED", null));

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "WORKFLOW_INSTANCE", instance.getId().toString(), "RESUBMIT", "API", null);
        return instance;
    }

    public WorkflowInstance cancelInstance(UUID tenantId, UUID organizationId, UUID instanceId,
                                           UUID actorId, Set<String> actorRoles,
                                           String category, String explanation) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        boolean isRequester = instance.getRequesterId().equals(actorId);
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isRequester && !isOrgAdmin) {
            throw new AccessDeniedException("Only the requester or Org Admin can cancel this instance.");
        }

        instance.cancel(category, explanation);
        for (WorkflowTask t : taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
            t.cancel();
            taskRepo.save(t);
        }
        for (WorkflowParallelBranch b : branchRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
            b.cancel();
            branchRepo.save(b);
        }
        instance = instanceRepo.save(instance);

        String msg = category + ": " + explanation;
        historyRepo.save(new WorkflowInstanceHistory(
                tenantId, instance.getId(), null, actorId, "CANCELLED", msg));

        notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), null,
                "INSTANCE_CANCELLED", "Workflow Cancelled", "Your workflow instance was cancelled: " + msg);
        recordWorkflowOutcomeOutbox(tenantId, instance, "CANCELLED", msg);
        auditService.recordTenantEvent(tenantId, organizationId, actorId,
                isOrgAdmin ? RoleConstants.TENANT_ORG_ADMIN : RoleConstants.TENANT_EMPLOYEE,
                "WORKFLOW_INSTANCE", instance.getId().toString(), "CANCEL", "API", msg);
        return instance;
    }

    @Transactional(readOnly = true)
    public WorkflowInstance getInstance(UUID tenantId, UUID instanceId) {
        return requireInstance(tenantId, instanceId);
    }

    @Transactional(readOnly = true)
    public WorkflowInstance getInstance(UUID tenantId, UUID instanceId, UUID actorId, Set<String> actorRoles) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        verifyInstanceVisibility(tenantId, instance, actorId, actorRoles);
        return instance;
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstance> listInstances(UUID tenantId, UUID requesterId, Set<String> actorRoles) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (isOrgAdmin) {
            return instanceRepo.findAllByTenantId(tenantId);
        }
        boolean isDeptManager = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (isDeptManager) {
            List<UUID> authorizedDepts = identityUserService.findAuthorizedDepartmentIds(tenantId, requesterId);
            if (!authorizedDepts.isEmpty()) {
                return instanceRepo.findAllVisibleToDeptManager(tenantId, requesterId, authorizedDepts.get(0));
            }
        }
        // Default: employee — own instances only
        return instanceRepo.findAllByTenantIdAndRequesterId(tenantId, requesterId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTask> listTasks(UUID tenantId, UUID instanceId) {
        requireInstance(tenantId, instanceId);
        return taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTask> listTasks(UUID tenantId, UUID instanceId, UUID actorId, Set<String> actorRoles) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        verifyInstanceVisibility(tenantId, instance, actorId, actorRoles);
        return taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstanceHistory> listHistory(UUID tenantId, UUID instanceId) {
        requireInstance(tenantId, instanceId);
        return historyRepo.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instanceId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstanceHistory> listHistory(UUID tenantId, UUID instanceId, UUID actorId, Set<String> actorRoles) {
        WorkflowInstance instance = requireInstance(tenantId, instanceId);
        verifyInstanceVisibility(tenantId, instance, actorId, actorRoles);
        return historyRepo.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instanceId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstance> listAllInstancesForTelemetry(UUID tenantId) {
        return instanceRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTask> listAllTasksForTelemetry(UUID tenantId) {
        return taskRepo.findAllByTenantId(tenantId);
    }

    private void verifyInstanceVisibility(UUID tenantId, WorkflowInstance instance, UUID actorId, Set<String> actorRoles) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (isOrgAdmin || instance.getRequesterId().equals(actorId)) {
            return;
        }
        List<WorkflowTask> tasks = taskRepo.findAllByInstanceIdAndTenantId(instance.getId(), tenantId);
        if (tasks.stream().anyMatch(t -> actorId.equals(t.getAssigneeId()))) {
            return;
        }
        boolean isDeptManager = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (isDeptManager) {
            List<UUID> authorizedDepts = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (tasks.stream().anyMatch(t -> t.getTargetDepartmentId() != null && authorizedDepts.contains(t.getTargetDepartmentId()))) {
                return;
            }
        }
        throw new AccessDeniedException("You do not have permission to view this workflow instance.");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ORG SUSPENSION & REACTIVATION RECOVERY (Phase 7)
    // ─────────────────────────────────────────────────────────────────────────

    public int pauseActiveInstancesForTenant(UUID tenantId) {
        Instant now = Instant.now();
        int count = 0;
        for (WorkflowInstance inst : instanceRepo.findAllByTenantId(tenantId)) {
            if ((inst.getStatus() == InstanceStatus.IN_PROGRESS || inst.getStatus() == InstanceStatus.SENT_BACK)
                    && !inst.isPausedDuringSuspension()) {
                inst.pauseForSuspension(now);
                instanceRepo.save(inst);
                historyRepo.save(new WorkflowInstanceHistory(
                        tenantId, inst.getId(), null, inst.getRequesterId(), "PAUSED_ORG_SUSPENSION",
                        "Paused due to organization suspension; SLA clock continues."));
                count++;
            }
        }
        return count;
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstance> listPausedInstances(UUID tenantId) {
        return instanceRepo.findAllByTenantId(tenantId).stream()
                .filter(WorkflowInstance::isPausedDuringSuspension)
                .toList();
    }

    public WorkflowInstance resolvePausedInstance(UUID tenantId, UUID organizationId, UUID instanceId,
                                                  UUID adminActorId, String resolution) {
        WorkflowInstance paused = requireInstance(tenantId, instanceId);
        if (!paused.isPausedDuringSuspension()) {
            throw new IllegalStateException("Instance is not paused from suspension.");
        }
        if ("RESUME".equalsIgnoreCase(resolution)) {
            paused.resumeAfterSuspension(Instant.now());
            paused = instanceRepo.save(paused);
            historyRepo.save(new WorkflowInstanceHistory(
                    tenantId, paused.getId(), null, adminActorId, "RESUMED_AFTER_SUSPENSION", null));
            auditService.recordTenantEvent(tenantId, organizationId, adminActorId, RoleConstants.TENANT_ORG_ADMIN,
                    "WORKFLOW_INSTANCE", paused.getId().toString(), "RESUME_SUSPENDED", "API", null);
            return paused;
        }
        if ("RESTART_EXPIRED".equalsIgnoreCase(resolution)) {
            paused.resumeAfterSuspension(Instant.now());
            paused.cancel("SUSPENSION_EXPIRED", "Expired during org suspension; restarted as linked instance.");
            for (WorkflowTask t : taskRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
                t.cancel();
                taskRepo.save(t);
            }
            instanceRepo.save(paused);

            WorkflowInstance restarted = new WorkflowInstance(
                    tenantId, organizationId, paused.getWorkflowDefinitionId(),
                    paused.getRequesterId(), paused.getFormDataJson());
            restarted.setLinkedPreviousInstanceId(paused.getId());
            restarted = instanceRepo.save(restarted);
            restarted = submit(tenantId, organizationId, restarted.getId(),
                    paused.getRequesterId(), RoleConstants.TENANT_ORG_ADMIN, null);
            auditService.recordTenantEvent(tenantId, organizationId, adminActorId, RoleConstants.TENANT_ORG_ADMIN,
                    "WORKFLOW_INSTANCE", restarted.getId().toString(), "RESTART_EXPIRED", "API",
                    "Linked to " + paused.getId());
            return restarted;
        }
        throw new IllegalArgumentException("Unsupported resolution: " + resolution + " (expected RESUME or RESTART_EXPIRED)");
    }

    /**
     * Retries or resumes execution of an IN_PROGRESS workflow instance whose current phase
     * is a BUSINESS_OPERATION node (safe for both authorized user invocation and background retry).
     * Never elevates permissions: OperationBindingService revalidates the original initiator identity.
     */
    public WorkflowInstance retryOperationNode(UUID tenantId, UUID instanceId, UUID triggeredByActorId) {
        WorkflowInstance instance = instanceRepo.findByIdAndTenantIdForUpdate(instanceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowInstance not found: " + instanceId));
        if (instance.getStatus() != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only IN_PROGRESS workflow instances can execute operation nodes.");
        }
        if (instance.isPausedDuringSuspension()) {
            throw new IllegalStateException("Cannot execute operation node while workflow instance is paused for org suspension.");
        }
        UUID currentPhaseId = instance.getCurrentPhaseId();
        if (currentPhaseId == null) {
            throw new IllegalStateException("Workflow instance has no active current phase.");
        }
        List<WorkflowPhase> phases = definitionService.listPhases(tenantId, instance.getWorkflowVersionId());
        WorkflowPhase phase = phases.stream()
                .filter(p -> p.getId().equals(currentPhaseId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Current phase not found on pinned version."));
        if (phase.getNodeType() != NodeType.BUSINESS_OPERATION) {
            throw new IllegalStateException("Current workflow phase is not a BUSINESS_OPERATION node.");
        }
        executeBusinessOperationPhase(tenantId, instance, phases, phase, triggeredByActorId);
        return instance;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ROUTING ENGINE HELPERS (Linear, Condition, Parallel Split/Join, Business Ops)
    // ─────────────────────────────────────────────────────────────────────────

    private void enterPhase(UUID tenantId, WorkflowInstance instance, List<WorkflowPhase> phases,
                            WorkflowPhase phase, UUID actorId) {
        switch (phase.getNodeType()) {
            case HUMAN_TASK, APPROVAL -> {
                instance.advanceToPhase(phase.getId());
                instanceRepo.save(instance);
                WorkflowTask created = taskRepo.save(new WorkflowTask(
                        tenantId, instance.getId(), phase.getId(),
                        phase.getTargetDepartmentId(), phase.getTargetRoleCode()));
                slaService.startTaskSla(tenantId, instance.getOrganizationId(),
                        instance.getId(), created.getId(), phase.getId(), Instant.now());
                notificationService.recordOutboxEvent(tenantId, "WORKFLOW_TASK", created.getId(),
                        "TASK_QUEUED", "{\"instanceId\":\"" + instance.getId() + "\"}");
            }
            case CONDITION -> {
                List<WorkflowCondition> conds = definitionService.listConditionsForPhase(tenantId, phase.getId());
                if (conds.isEmpty()) {
                    throw new IllegalStateException("CONDITION phase has no configured condition: " + phase.getId());
                }
                WorkflowCondition cond = conds.get(0);
                boolean matched = conditionEvaluator.evaluate(
                        cond.getExpression(), instance.getFormDataJson(), instance.getExecutionVariablesJson());
                UUID nextId = matched ? cond.getTruePhaseId() : cond.getFalsePhaseId();
                WorkflowPhase target = phases.stream()
                        .filter(p -> p.getId().equals(nextId))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("Condition target phase not found: " + nextId));
                enterPhase(tenantId, instance, phases, target, actorId);
            }
            case BUSINESS_OPERATION -> executeBusinessOperationPhase(tenantId, instance, phases, phase, actorId);
            case PARALLEL_SPLIT -> {
                List<WorkflowPhase> branchPhases = new ArrayList<>();
                UUID joinPhaseId = null;
                boolean insideSplit = false;
                for (WorkflowPhase p : phases) {
                    if (insideSplit) {
                        if (p.getNodeType() == NodeType.JOIN) {
                            joinPhaseId = p.getId();
                            break;
                        }
                        if (p.getNodeType() == NodeType.HUMAN_TASK || p.getNodeType() == NodeType.APPROVAL) {
                            branchPhases.add(p);
                        }
                    }
                    if (p.getId().equals(phase.getId())) {
                        insideSplit = true;
                    }
                }
                if (branchPhases.isEmpty()) {
                    throw new IllegalStateException("PARALLEL_SPLIT has no branch tasks before JOIN.");
                }
                instance.advanceToPhase(phase.getId());
                instanceRepo.save(instance);
                int idx = 1;
                for (WorkflowPhase bp : branchPhases) {
                    String branchId = "branch-" + (idx++);
                    branchRepo.save(new WorkflowParallelBranch(
                            tenantId, instance.getId(), phase.getId(), joinPhaseId, branchId, bp.getId()));
                    WorkflowTask created = taskRepo.save(new WorkflowTask(
                            tenantId, instance.getId(), bp.getId(),
                            bp.getTargetDepartmentId(), bp.getTargetRoleCode(), branchId));
                    slaService.startTaskSla(tenantId, instance.getOrganizationId(),
                            instance.getId(), created.getId(), bp.getId(), Instant.now());
                }
            }
            case END -> {
                instance.complete();
                instanceRepo.save(instance);
                slaService.completeInstanceSlas(tenantId, instance.getId());
                historyRepo.save(new WorkflowInstanceHistory(
                        tenantId, instance.getId(), null, actorId, "COMPLETED", null));
                notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), null,
                        "INSTANCE_COMPLETED", "Workflow Completed", "Your workflow instance has completed.");
                recordWorkflowOutcomeOutbox(tenantId, instance, "APPROVED", null);
            }
            default -> {
                Optional<WorkflowPhase> next = findNextSequentialPhase(tenantId, phases, phase.getId());
                if (next.isPresent()) {
                    enterPhase(tenantId, instance, phases, next.get(), actorId);
                } else {
                    instance.complete();
                    instanceRepo.save(instance);
                }
            }
        }
    }

    private void executeBusinessOperationPhase(
            UUID tenantId,
            WorkflowInstance instance,
            List<WorkflowPhase> phases,
            WorkflowPhase phase,
            UUID triggeredByActorId
    ) {
        instance.advanceToPhase(phase.getId());
        instanceRepo.save(instance);

        String workflowNodeId = resolveWorkflowNodeId(phase);
        Map<String, Object> mergedVariables = mergeWorkflowVariables(
                instance.getFormDataJson(), instance.getExecutionVariablesJson());
        List<Map<String, Object>> evaluations = parseEvaluationList(instance.getOperationEvaluationsJson());
        int executionSequence = (int) evaluations.stream()
                .filter(e -> phase.getId().toString().equals(e.get("phaseId")))
                .count() + 1;

        WorkflowOperationInvocationOutcome outcome = operationBindingPortProvider.getObject().executeBoundOperation(
                new WorkflowOperationInvocationRequest(
                        tenantId,
                        instance.getOrganizationId(),
                        instance.getWorkflowDefinitionId(),
                        instance.getWorkflowVersionId(),
                        instance.getId(),
                        phase.getId(),
                        workflowNodeId,
                        instance.getRequesterId(),
                        triggeredByActorId,
                        executionSequence,
                        null,
                        mergedVariables
                )
        );

        if (!outcome.success()) {
            String msg = outcome.errorMessage() != null
                    ? outcome.errorMessage()
                    : ("Business operation " + outcome.operationCode() + " failed");
            if ("NOT_FOUND".equals(outcome.errorCode())) {
                throw new ResourceNotFoundException(msg);
            }
            if ("VALIDATION_ERROR".equals(outcome.errorCode())) {
                throw new IllegalArgumentException(msg);
            }
            throw new IllegalStateException(msg);
        }

        Map<String, Object> currentExecVars = parseJsonMap(instance.getExecutionVariablesJson());
        for (var entry : outcome.mappedOutputs().entrySet()) {
            putNestedVariable(currentExecVars, entry.getKey(), entry.getValue());
        }

        Map<String, Object> evalRecord = new LinkedHashMap<>();
        evalRecord.put("phaseId", phase.getId().toString());
        evalRecord.put("workflowNodeId", workflowNodeId);
        evalRecord.put("bindingId", outcome.bindingId().toString());
        evalRecord.put("executionId", outcome.executionId().toString());
        evalRecord.put("operationCode", outcome.operationCode());
        evalRecord.put("contractVersion", outcome.contractVersion());
        evalRecord.put("executionMode", "READ_ONLY");
        evalRecord.put("reservationCreated", false);
        evalRecord.put("idempotentReplay", outcome.idempotentReplay());
        evalRecord.put("evaluatedAt", outcome.evaluatedAt().toString());
        evalRecord.put("mappedVariables", List.copyOf(outcome.mappedOutputs().keySet()));
        evaluations.add(evalRecord);

        instance.updateExecutionVariables(serializeJson(currentExecVars), serializeJson(evaluations));
        instanceRepo.save(instance);

        UUID historyActor = triggeredByActorId != null ? triggeredByActorId : instance.getRequesterId();
        historyRepo.save(new WorkflowInstanceHistory(
                tenantId,
                instance.getId(),
                null,
                historyActor,
                "OPERATION_EXECUTED",
                outcome.operationCode() + " v" + outcome.contractVersion()
                        + " executionId=" + outcome.executionId()
                        + " evaluatedAt=" + outcome.evaluatedAt()
                        + " replay=" + outcome.idempotentReplay()
        ));
        auditService.recordTenantEvent(
                tenantId,
                instance.getOrganizationId(),
                historyActor,
                RoleConstants.TENANT_EMPLOYEE,
                "WORKFLOW_INSTANCE",
                instance.getId().toString(),
                "WORKFLOW_OPERATION_EXECUTED",
                "WORKFLOW_RUNTIME",
                "op=" + outcome.operationCode() + ",node=" + workflowNodeId + ",exec=" + outcome.executionId()
        );

        Optional<WorkflowPhase> next = findNextSequentialPhase(tenantId, phases, phase.getId());
        if (next.isPresent()) {
            enterPhase(tenantId, instance, phases, next.get(), triggeredByActorId);
        } else {
            instance.complete();
            instanceRepo.save(instance);
            slaService.completeInstanceSlas(tenantId, instance.getId());
            historyRepo.save(new WorkflowInstanceHistory(
                    tenantId, instance.getId(), null, historyActor, "COMPLETED", null));
            notificationService.notifyUser(tenantId, instance.getRequesterId(), instance.getId(), null,
                    "INSTANCE_COMPLETED", "Workflow Completed", "Your workflow instance has completed.");
            recordWorkflowOutcomeOutbox(tenantId, instance, "APPROVED", null);
        }
    }

    private String resolveWorkflowNodeId(WorkflowPhase phase) {
        String cfg = phase.getConfigJson();
        if (cfg != null && !cfg.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(cfg);
                if (root != null && root.hasNonNull("workflowNodeId")) {
                    String explicit = root.get("workflowNodeId").asText("").trim();
                    if (!explicit.isEmpty()) {
                        return explicit;
                    }
                }
            } catch (Exception ignored) {
                // Fall back to phase UUID below
            }
        }
        return phase.getId().toString();
    }

    private Map<String, Object> mergeWorkflowVariables(String formDataJson, String executionVariablesJson) {
        Map<String, Object> merged = new LinkedHashMap<>(parseJsonMap(formDataJson));
        merged.putAll(parseJsonMap(executionVariablesJson));
        return Collections.unmodifiableMap(merged);
    }

    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid workflow variable JSON payload", ex);
        }
    }

    private List<Map<String, Object>> parseEvaluationList(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return parsed == null ? new ArrayList<>() : new ArrayList<>(parsed);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid operation evaluations JSON payload", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private void putNestedVariable(Map<String, Object> root, String keyPath, Object value) {
        if (!keyPath.contains(".")) {
            root.put(keyPath, value);
            return;
        }
        String[] parts = keyPath.split("\\.");
        Map<String, Object> current = root;
        for (int i = 0; i < parts.length - 1; i++) {
            Object existing = current.get(parts[i]);
            if (existing instanceof Map<?, ?> existingMap) {
                Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) existingMap);
                current.put(parts[i], copy);
                current = copy;
            } else {
                Map<String, Object> child = new LinkedHashMap<>();
                current.put(parts[i], child);
                current = child;
            }
        }
        current.put(parts[parts.length - 1], value);
    }

    private String serializeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize workflow execution variables", ex);
        }
    }

    private Optional<WorkflowPhase> findNextSequentialPhase(UUID tenantId, List<WorkflowPhase> orderedPhases,
                                                            UUID currentPhaseId) {
        // Collect all phases that are explicit branch targets of CONDITION nodes so we don't fall through into sibling branches
        Set<UUID> conditionBranchTargets = new HashSet<>();
        for (WorkflowPhase p : orderedPhases) {
            if (p.getNodeType() == NodeType.CONDITION) {
                for (WorkflowCondition c : definitionService.listConditionsForPhase(tenantId, p.getId())) {
                    conditionBranchTargets.add(c.getTruePhaseId());
                    conditionBranchTargets.add(c.getFalsePhaseId());
                }
            }
        }

        boolean passedCurrent = false;
        for (WorkflowPhase p : orderedPhases) {
            if (passedCurrent) {
                if (p.getNodeType() == NodeType.END) {
                    return Optional.of(p);
                }
                if (conditionBranchTargets.contains(p.getId())) {
                    // Sibling branch of a condition we didn't take — skip it
                    continue;
                }
                if (p.getNodeType() != NodeType.START && p.getNodeType() != NodeType.FORM && p.getNodeType() != NodeType.JOIN) {
                    return Optional.of(p);
                }
            }
            if (p.getId().equals(currentPhaseId)) {
                passedCurrent = true;
            }
        }
        return Optional.empty();
    }

    private WorkflowInstance requireInstance(UUID tenantId, UUID instanceId) {
        return instanceRepo.findByIdAndTenantId(instanceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowInstance not found: " + instanceId));
    }

    private WorkflowTask requireTask(UUID tenantId, UUID instanceId, UUID taskId) {
        WorkflowTask task = taskRepo.findByIdAndTenantId(taskId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowTask not found: " + taskId));
        if (!task.getInstanceId().equals(instanceId)) {
            throw new ResourceNotFoundException("WorkflowTask not found in instance: " + taskId);
        }
        return task;
    }

    private void validateFormData(UUID tenantId, UUID versionId, String formDataJson) {
        if (versionId == null) {
            return;
        }
        List<WorkflowFormField> fields = definitionService.listFormFields(tenantId, versionId);
        if (fields.isEmpty()) {
            return;
        }
        Map<String, Object> data;
        try {
            if (formDataJson == null || formDataJson.isBlank()) {
                data = Map.of();
            } else {
                data = objectMapper.readValue(formDataJson, new TypeReference<>() {});
            }
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid formDataJson payload");
        }
        for (WorkflowFormField field : fields) {
            Object rawVal = data.get(field.getFieldKey());
            boolean missing = rawVal == null || (rawVal instanceof String s && s.isBlank());
            if (field.isRequired() && missing) {
                throw new IllegalArgumentException("Missing required form field: " + field.getFieldKey());
            }
            if (!missing) {
                validateFieldType(field, rawVal);
            }
        }
    }

    private void validateFieldType(WorkflowFormField field, Object rawVal) {
        if (field.getFieldType() == FieldType.number || field.getFieldType() == FieldType.amount) {
            if (!(rawVal instanceof Number)) {
                try {
                    new java.math.BigDecimal(rawVal.toString().trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Field must be a number: " + field.getFieldKey());
                }
            }
        } else if (field.getFieldType() == FieldType.date) {
            String s = rawVal.toString().trim();
            try {
                java.time.LocalDate.parse(s);
            } catch (Exception e1) {
                try {
                    Instant.parse(s);
                } catch (Exception e2) {
                    throw new IllegalArgumentException("Field must be a valid ISO date: " + field.getFieldKey());
                }
            }
        } else if (field.getFieldType() == FieldType.dropdown
                && field.getOptionsJson() != null && !field.getOptionsJson().isBlank()) {
            try {
                List<String> allowed = objectMapper.readValue(field.getOptionsJson(), new TypeReference<>() {});
                if (!allowed.isEmpty() && !allowed.contains(rawVal.toString())) {
                    throw new IllegalArgumentException("Invalid option for field: " + field.getFieldKey());
                }
            } catch (IllegalArgumentException ex) {
                throw ex;
            } catch (Exception ignored) {
                // Non-array optionsJson metadata; skip strict option match
            }
        }
    }

    private void verifyQueueEligibility(UUID tenantId, WorkflowTask task, UUID actorId, Set<String> actorRoles) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (isOrgAdmin) {
            return;
        }
        if (task.getTargetDepartmentId() != null) {
            List<UUID> authorizedDepts = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (!authorizedDepts.contains(task.getTargetDepartmentId())) {
                throw new AccessDeniedException("User does not belong to the target department queue.");
            }
        }
        if (task.getTargetRoleCode() != null && !task.getTargetRoleCode().isBlank()) {
            if (actorRoles == null || !actorRoles.contains(task.getTargetRoleCode())) {
                throw new AccessDeniedException("User does not hold the required queue role: " + task.getTargetRoleCode());
            }
            if (task.getTargetDepartmentId() != null
                    && !identityUserService.hasActiveRoleInDepartmentOrOrg(
                    tenantId, actorId, task.getTargetRoleCode(), task.getTargetDepartmentId())) {
                throw new AccessDeniedException("User does not hold the required queue role in the target department: "
                        + task.getTargetRoleCode());
            }
        }
    }

    private void verifyTaskActionAuthorization(UUID tenantId, WorkflowTask task, UUID actorId,
                                               Set<String> actorRoles, boolean allowDeptManagerOverride) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (isOrgAdmin) {
            return;
        }
        if (allowDeptManagerOverride && actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER)) {
            if (task.getTargetDepartmentId() == null) {
                return;
            }
            List<UUID> authorizedDepts = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (authorizedDepts.contains(task.getTargetDepartmentId())) {
                return;
            }
        }
        if (task.getAssigneeId() != null) {
            if (!task.getAssigneeId().equals(actorId)) {
                throw new AccessDeniedException("Task is assigned to another user.");
            }
            return;
        }
        verifyQueueEligibility(tenantId, task, actorId, actorRoles);
    }

    private void recordWorkflowOutcomeOutbox(UUID tenantId, WorkflowInstance instance, String outcome, String detail) {
        String safeDetail = detail == null ? "" : detail.replace("\"", "'");
        String payload = "{\"instanceId\":\"" + instance.getId()
                + "\",\"outcome\":\"" + outcome
                + "\",\"detail\":\"" + safeDetail + "\"}";
        notificationService.recordOutboxEvent(
                tenantId,
                com.flownexus.modules.workflowruntime.api.WorkflowOutcomeEvent.AGGREGATE_TYPE,
                instance.getId(),
                com.flownexus.modules.workflowruntime.api.WorkflowOutcomeEvent.EVENT_TYPE,
                payload
        );
    }

    private static String primaryRole(Set<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return RoleConstants.TENANT_EMPLOYEE;
        }
        return roles.iterator().next();
    }
}
