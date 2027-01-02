package com.flownexus.modules.workflowdefinition.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.workflowdefinition.domain.FieldType;
import com.flownexus.modules.workflowdefinition.domain.NodeType;
import com.flownexus.modules.workflowdefinition.domain.WorkflowCondition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowFormField;
import com.flownexus.modules.workflowdefinition.domain.WorkflowPhase;
import com.flownexus.sharedkernel.operations.OperationBindingPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates workflow definition graphs (LLD-04) consistently with runtime execution semantics,
 * including cycle-safe traversal for rework/reinspection loops.
 */
@Component
public class WorkflowGraphValidator {

    private static final Pattern CONDITION_EXPR_PATTERN = Pattern.compile(
            "^\\s*([a-zA-Z0-9_.-]+)\\s*(>=|<=|!=|==|>|<)\\s*(-?\\d+(?:\\.\\d+)?|true|false|TRUE|FALSE|\"[^\"]*\"|'[^']*'|[a-zA-Z_][a-zA-Z0-9_.-]*)\\s*$");
    private static final Pattern FIELD_KEY_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final Set<String> VALID_APPROVAL_RULES = Set.of("ALL", "ANY_ONE");

    private final OrganizationStructureService organizationStructureService;
    private final IdentityUserService identityUserService;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<OperationBindingPort> operationBindingPortProvider;

    public WorkflowGraphValidator(
            OrganizationStructureService organizationStructureService,
            IdentityUserService identityUserService,
            ObjectMapper objectMapper
    ) {
        this.organizationStructureService = organizationStructureService;
        this.identityUserService = identityUserService;
        this.objectMapper = objectMapper;
        this.operationBindingPortProvider = null;
    }

    @Autowired
    public WorkflowGraphValidator(
            OrganizationStructureService organizationStructureService,
            IdentityUserService identityUserService,
            ObjectMapper objectMapper,
            ObjectProvider<OperationBindingPort> operationBindingPortProvider
    ) {
        this.organizationStructureService = organizationStructureService;
        this.identityUserService = identityUserService;
        this.objectMapper = objectMapper;
        this.operationBindingPortProvider = operationBindingPortProvider;
    }

    public ValidationReport validate(
            UUID tenantId,
            UUID versionId,
            List<WorkflowPhase> orderedPhases,
            List<WorkflowCondition> conditions,
            List<WorkflowFormField> fields
    ) {
        return validate(tenantId, null, versionId, orderedPhases, conditions, fields);
    }

    public ValidationReport validate(
            UUID tenantId,
            UUID workflowDefinitionId,
            UUID versionId,
            List<WorkflowPhase> orderedPhases,
            List<WorkflowCondition> conditions,
            List<WorkflowFormField> fields
    ) {
        List<ValidationIssue> errors = new ArrayList<>();
        List<ValidationIssue> warnings = new ArrayList<>();

        if (orderedPhases == null || orderedPhases.isEmpty()) {
            errors.add(new ValidationIssue("NO_PHASES", null, "Workflow must have at least one phase before publishing."));
            return new ValidationReport(false, errors, warnings);
        }

        Map<UUID, WorkflowPhase> phaseById = new HashMap<>();
        for (WorkflowPhase p : orderedPhases) {
            phaseById.put(p.getId(), p);
        }

        long startCount = orderedPhases.stream().filter(p -> p.getNodeType() == NodeType.START).count();
        if (startCount == 0) {
            warnings.add(new ValidationIssue("NO_START_NODE", null, "No explicit START node; execution starts at first phase."));
        } else if (startCount > 1) {
            errors.add(new ValidationIssue("MULTIPLE_START_NODES", null, "Workflow cannot have more than one START node."));
        }

        boolean hasEnd = orderedPhases.stream().anyMatch(p -> p.getNodeType() == NodeType.END);
        if (!hasEnd) {
            errors.add(new ValidationIssue("NO_END_NODE", null, "Workflow must include an END node before publishing."));
        }

        // Group conditions by phaseId
        Map<UUID, List<WorkflowCondition>> condsByPhase = new HashMap<>();
        if (conditions != null) {
            for (WorkflowCondition c : conditions) {
                if (!versionId.equals(c.getWorkflowVersionId())) {
                    errors.add(new ValidationIssue("CROSS_VERSION_CONDITION", c.getPhaseId(),
                            "Condition references a different workflow version."));
                    continue;
                }
                condsByPhase.computeIfAbsent(c.getPhaseId(), k -> new ArrayList<>()).add(c);
            }
        }

        // Validate individual phases (departments, roles, conditions, parallel split/join)
        for (int i = 0; i < orderedPhases.size(); i++) {
            WorkflowPhase p = orderedPhases.get(i);
            validatePhase(tenantId, workflowDefinitionId, p, i, orderedPhases, phaseById, condsByPhase, errors);
        }

        // Validate form fields
        validateFormFields(fields, phaseById, errors);

        // Cycle-safe reachability traversal from entry node
        WorkflowPhase entry = orderedPhases.stream()
                .filter(p -> p.getNodeType() == NodeType.START)
                .findFirst()
                .orElse(orderedPhases.get(0));

        Set<UUID> reachable = traverseReachable(entry, orderedPhases, condsByPhase);
        boolean endReachable = orderedPhases.stream()
                .anyMatch(p -> p.getNodeType() == NodeType.END && reachable.contains(p.getId()));
        if (hasEnd && !endReachable) {
            errors.add(new ValidationIssue("END_UNREACHABLE", null, "No END node is reachable from the workflow entry stage."));
        }

        for (WorkflowPhase p : orderedPhases) {
            if (!reachable.contains(p.getId())) {
                errors.add(new ValidationIssue("UNREACHABLE_PHASE", p.getId(),
                        "Phase '" + (p.getName() != null ? p.getName() : p.getNodeType()) + "' is not reachable from entry."));
            }
        }

        return new ValidationReport(errors.isEmpty(), errors, warnings);
    }

    private void validatePhase(
            UUID tenantId,
            UUID workflowDefinitionId,
            WorkflowPhase p,
            int index,
            List<WorkflowPhase> orderedPhases,
            Map<UUID, WorkflowPhase> phaseById,
            Map<UUID, List<WorkflowCondition>> condsByPhase,
            List<ValidationIssue> errors
    ) {
        String rule = p.getApprovalRule() == null ? "ALL" : p.getApprovalRule();
        if (!VALID_APPROVAL_RULES.contains(rule)) {
            errors.add(new ValidationIssue("INVALID_APPROVAL_RULE", p.getId(),
                    "Approval rule must be ALL or ANY_ONE."));
        }

        if (p.getNodeType() == NodeType.HUMAN_TASK || p.getNodeType() == NodeType.APPROVAL) {
            if (p.getTargetDepartmentId() != null) {
                try {
                    Department dept = organizationStructureService.getDepartment(tenantId, p.getTargetDepartmentId());
                    if (dept.getStatus() != DepartmentStatus.ACTIVE) {
                        errors.add(new ValidationIssue("ARCHIVED_DEPARTMENT", p.getId(),
                                "Target department '" + dept.getName() + "' is not ACTIVE."));
                    }
                } catch (RuntimeException ex) {
                    errors.add(new ValidationIssue("INVALID_DEPARTMENT", p.getId(),
                            "Target department does not exist in this organization."));
                }
            }
            if (p.getTargetRoleCode() != null && !p.getTargetRoleCode().isBlank()) {
                if (identityUserService.findTenantRoleByCode(tenantId, p.getTargetRoleCode()).isEmpty()) {
                    errors.add(new ValidationIssue("INVALID_ROLE", p.getId(),
                            "Target role '" + p.getTargetRoleCode() + "' is not valid for this organization."));
                }
            }
        }

        if (p.getNodeType() == NodeType.CONDITION) {
            List<WorkflowCondition> phaseConds = condsByPhase.getOrDefault(p.getId(), List.of());
            if (phaseConds.isEmpty()) {
                errors.add(new ValidationIssue("MISSING_CONDITION", p.getId(),
                        "CONDITION stage '" + p.getName() + "' must define a branching rule."));
            } else {
                for (WorkflowCondition c : phaseConds) {
                    if (c.getExpression() == null || !CONDITION_EXPR_PATTERN.matcher(c.getExpression()).matches()) {
                        errors.add(new ValidationIssue("INVALID_CONDITION_SYNTAX", p.getId(),
                                "Unsupported condition expression syntax: " + c.getExpression()));
                    }
                    if (!phaseById.containsKey(c.getTruePhaseId())) {
                        errors.add(new ValidationIssue("INVALID_CONDITION_TARGET", p.getId(),
                                "True-branch target phase does not belong to this workflow version."));
                    }
                    if (!phaseById.containsKey(c.getFalsePhaseId())) {
                        errors.add(new ValidationIssue("INVALID_CONDITION_TARGET", p.getId(),
                                "False-branch target phase does not belong to this workflow version."));
                    }
                    if (p.getId().equals(c.getTruePhaseId()) || p.getId().equals(c.getFalsePhaseId())) {
                        errors.add(new ValidationIssue("SELF_LOOP_CONDITION", p.getId(),
                                "Condition cannot target itself directly."));
                    }
                }
            }
        }

        if (p.getNodeType() == NodeType.BUSINESS_OPERATION) {
            OperationBindingPort operationBindingPort = operationBindingPortProvider != null
                    ? operationBindingPortProvider.getIfAvailable()
                    : null;
            if (workflowDefinitionId != null && operationBindingPort != null) {
                String nodeId = resolveNodeId(p);
                for (String bindingErr : operationBindingPort.validateBindingForNode(
                        tenantId, null, workflowDefinitionId, nodeId)) {
                    errors.add(new ValidationIssue("INVALID_OPERATION_BINDING", p.getId(), bindingErr));
                }
            }
        }

        if (p.getNodeType() == NodeType.PARALLEL_SPLIT) {
            int branchTasks = 0;
            boolean foundJoin = false;
            for (int j = index + 1; j < orderedPhases.size(); j++) {
                WorkflowPhase next = orderedPhases.get(j);
                if (next.getNodeType() == NodeType.JOIN) {
                    foundJoin = true;
                    break;
                }
                if (next.getNodeType() == NodeType.BUSINESS_OPERATION) {
                    errors.add(new ValidationIssue("UNSUPPORTED_PARALLEL_OPERATION", next.getId(),
                            "BUSINESS_OPERATION stage '" + next.getName()
                                    + "' inside PARALLEL_SPLIT is not supported in current phase."));
                }
                if (next.getNodeType() == NodeType.HUMAN_TASK || next.getNodeType() == NodeType.APPROVAL) {
                    branchTasks++;
                }
            }
            if (!foundJoin) {
                errors.add(new ValidationIssue("MISSING_JOIN", p.getId(),
                        "PARALLEL_SPLIT stage '" + p.getName() + "' requires a matching JOIN stage."));
            }
            if (branchTasks < 1) {
                errors.add(new ValidationIssue("EMPTY_PARALLEL_SPLIT", p.getId(),
                        "PARALLEL_SPLIT stage '" + p.getName() + "' must contain at least one branch task before JOIN."));
            }
        }
    }

    private String resolveNodeId(WorkflowPhase phase) {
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

    private void validateFormFields(
            List<WorkflowFormField> fields,
            Map<UUID, WorkflowPhase> phaseById,
            List<ValidationIssue> errors
    ) {
        if (fields == null || fields.isEmpty()) {
            return;
        }
        Set<String> seenKeys = new HashSet<>();
        for (WorkflowFormField f : fields) {
            if (!phaseById.containsKey(f.getPhaseId())) {
                errors.add(new ValidationIssue("ORPHAN_FORM_FIELD", f.getPhaseId(),
                        "Form field '" + f.getFieldKey() + "' references a missing phase."));
            }
            if (f.getFieldKey() == null || !FIELD_KEY_PATTERN.matcher(f.getFieldKey()).matches()) {
                errors.add(new ValidationIssue("INVALID_FIELD_KEY", f.getPhaseId(),
                        "Invalid fieldKey '" + f.getFieldKey() + "'."));
            } else if (!seenKeys.add(f.getFieldKey())) {
                errors.add(new ValidationIssue("DUPLICATE_FIELD_KEY", f.getPhaseId(),
                        "Duplicate form field key '" + f.getFieldKey() + "' in workflow version."));
            }

            if (f.getFieldType() == FieldType.dropdown || f.getFieldType() == FieldType.multi_select) {
                if (f.getOptionsJson() == null || f.getOptionsJson().isBlank()) {
                    errors.add(new ValidationIssue("MISSING_FIELD_OPTIONS", f.getPhaseId(),
                            "Field '" + f.getFieldKey() + "' requires optionsJson."));
                } else {
                    try {
                        JsonNode node = objectMapper.readTree(f.getOptionsJson());
                        if (!node.isArray() || node.isEmpty()) {
                            errors.add(new ValidationIssue("INVALID_FIELD_OPTIONS", f.getPhaseId(),
                                    "Field '" + f.getFieldKey() + "' optionsJson must be a non-empty JSON array."));
                        }
                    } catch (Exception ex) {
                        errors.add(new ValidationIssue("INVALID_FIELD_OPTIONS", f.getPhaseId(),
                                "Field '" + f.getFieldKey() + "' optionsJson is not valid JSON."));
                    }
                }
            }

            if (f.getVisibilityJson() != null && !f.getVisibilityJson().isBlank()) {
                try {
                    JsonNode vis = objectMapper.readTree(f.getVisibilityJson());
                    if (!vis.hasNonNull("fieldKey") || !vis.hasNonNull("operator")) {
                        errors.add(new ValidationIssue("INVALID_VISIBILITY_JSON", f.getPhaseId(),
                                "Field '" + f.getFieldKey() + "' visibilityJson must include fieldKey and operator."));
                    }
                } catch (Exception ex) {
                    errors.add(new ValidationIssue("INVALID_VISIBILITY_JSON", f.getPhaseId(),
                            "Field '" + f.getFieldKey() + "' visibilityJson is not valid JSON."));
                }
            }
        }
    }

    /**
     * Cycle-safe BFS matching WorkflowRuntimeService sequential + condition + parallel transitions.
     */
    private Set<UUID> traverseReachable(
            WorkflowPhase entry,
            List<WorkflowPhase> orderedPhases,
            Map<UUID, List<WorkflowCondition>> condsByPhase
    ) {
        Set<UUID> conditionTargets = new HashSet<>();
        for (WorkflowPhase p : orderedPhases) {
            if (p.getNodeType() == NodeType.CONDITION) {
                for (WorkflowCondition c : condsByPhase.getOrDefault(p.getId(), List.of())) {
                    conditionTargets.add(c.getTruePhaseId());
                    conditionTargets.add(c.getFalsePhaseId());
                }
            }
        }

        Map<UUID, Integer> indexById = new HashMap<>();
        for (int i = 0; i < orderedPhases.size(); i++) {
            indexById.put(orderedPhases.get(i).getId(), i);
        }

        Set<UUID> visited = new HashSet<>();
        Queue<WorkflowPhase> queue = new ArrayDeque<>();
        visited.add(entry.getId());
        queue.add(entry);

        while (!queue.isEmpty()) {
            WorkflowPhase current = queue.poll();
            if (current.getNodeType() == NodeType.END) {
                continue;
            }
            if (current.getNodeType() == NodeType.CONDITION) {
                for (WorkflowCondition c : condsByPhase.getOrDefault(current.getId(), List.of())) {
                    enqueueIfPresent(c.getTruePhaseId(), indexById, orderedPhases, visited, queue);
                    enqueueIfPresent(c.getFalsePhaseId(), indexById, orderedPhases, visited, queue);
                }
                continue;
            }
            if (current.getNodeType() == NodeType.PARALLEL_SPLIT) {
                int idx = indexById.getOrDefault(current.getId(), -1);
                for (int j = idx + 1; j < orderedPhases.size(); j++) {
                    WorkflowPhase next = orderedPhases.get(j);
                    enqueueIfPresent(next.getId(), indexById, orderedPhases, visited, queue);
                    if (next.getNodeType() == NodeType.JOIN) {
                        break;
                    }
                }
                continue;
            }
            // Sequential transition (mirroring WorkflowRuntimeService.findNextSequentialPhase)
            int idx = indexById.getOrDefault(current.getId(), -1);
            for (int j = idx + 1; j < orderedPhases.size(); j++) {
                WorkflowPhase candidate = orderedPhases.get(j);
                if (candidate.getNodeType() == NodeType.END) {
                    enqueueIfPresent(candidate.getId(), indexById, orderedPhases, visited, queue);
                    break;
                }
                if (conditionTargets.contains(candidate.getId())) {
                    continue;
                }
                if (candidate.getNodeType() != NodeType.START
                        && candidate.getNodeType() != NodeType.FORM
                        && candidate.getNodeType() != NodeType.JOIN) {
                    enqueueIfPresent(candidate.getId(), indexById, orderedPhases, visited, queue);
                    break;
                }
                // Still mark FORM/JOIN as visited when passed through
                visited.add(candidate.getId());
            }
        }
        return visited;
    }

    private void enqueueIfPresent(
            UUID phaseId,
            Map<UUID, Integer> indexById,
            List<WorkflowPhase> orderedPhases,
            Set<UUID> visited,
            Queue<WorkflowPhase> queue
    ) {
        Integer idx = indexById.get(phaseId);
        if (idx != null && visited.add(phaseId)) {
            queue.add(orderedPhases.get(idx));
        }
    }

    public record ValidationIssue(String code, UUID phaseId, String message) {}

    public record ValidationReport(
            boolean valid,
            List<ValidationIssue> errors,
            List<ValidationIssue> warnings
    ) {}
}
