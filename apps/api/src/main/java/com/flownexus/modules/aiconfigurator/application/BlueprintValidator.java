package com.flownexus.modules.aiconfigurator.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.sharedkernel.operations.OperationCatalogPort;
import com.flownexus.sharedkernel.operations.OperationExecutionMode;
import com.flownexus.sharedkernel.operations.OperationSummary;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Deterministic backend validator for AI-generated OrganizationBlueprintV1 payloads.
 * Never treats a successful Gemini API response as proof of valid configuration.
 */
@Component
public class BlueprintValidator {

    private static final Pattern ROLE_CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,63}$");
    private static final Set<String> VALID_NODE_TYPES = Set.of(
            "START", "FORM", "HUMAN_TASK", "APPROVAL",
            "CONDITION", "PARALLEL_SPLIT", "JOIN", "BUSINESS_OPERATION", "END"
    );
    private static final Set<String> BUILTIN_TENANT_ROLES = Set.of(
            "ROLE_TENANT_ORG_ADMIN", "ROLE_TENANT_DEPT_MANAGER", "ROLE_TENANT_EMPLOYEE"
    );
    private static final Set<String> PRIVILEGED_PERMISSIONS = Set.of(
            "RBAC_ROLE_MANAGE", "ORG_EMPLOYEE_MANAGE", "OPERATION_CONFIG_MANAGE"
    );

    private final ObjectMapper objectMapper;
    private final OperationCatalogPort operationCatalogPort;

    public BlueprintValidator(ObjectMapper objectMapper, OperationCatalogPort operationCatalogPort) {
        this.objectMapper = objectMapper;
        this.operationCatalogPort = operationCatalogPort;
    }

    public ValidationResult validate(String proposalJson, AuthenticatedPrincipal actor) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (proposalJson == null || proposalJson.isBlank()) {
            return new ValidationResult(false, List.of("EMPTY_BLUEPRINT: Blueprint JSON is empty."), warnings);
        }

        OrganizationBlueprintV1 bp;
        try {
            bp = objectMapper.readValue(proposalJson, OrganizationBlueprintV1.class);
        } catch (Exception ex) {
            return new ValidationResult(false, List.of("INVALID_JSON_SCHEMA: " + ex.getMessage()), warnings);
        }

        if (bp.reportingLineCandidates() != null && !bp.reportingLineCandidates().isEmpty()) {
            errors.add("OS_DEC_09_REPORTING_HIERARCHY_DEFERRED: Reporting-line candidates cannot be approved or applied.");
        }

        boolean hasStructure = bp.organizationStructure() != null
                && bp.organizationStructure().departments() != null
                && !bp.organizationStructure().departments().isEmpty();
        boolean hasWorkflows = bp.workflows() != null && !bp.workflows().isEmpty();
        boolean hasDashboards = bp.dashboards() != null && !bp.dashboards().isEmpty();
        if (!hasStructure && !hasWorkflows && !hasDashboards) {
            errors.add("EMPTY_PROPOSAL: At least one of organizationStructure, workflows, or dashboards is required.");
        }

        // Validate departments & parent hierarchy (no circular parent links)
        Map<String, String> parentByDeptLower = new HashMap<>();
        Set<String> deptNamesLower = new HashSet<>();
        if (bp.organizationStructure() != null && bp.organizationStructure().departments() != null) {
            for (var dept : bp.organizationStructure().departments()) {
                if (dept.name() == null || dept.name().isBlank()) {
                    errors.add("INVALID_DEPARTMENT: Department name cannot be blank.");
                    continue;
                }
                String key = dept.name().trim().toLowerCase(Locale.ROOT);
                if (!deptNamesLower.add(key)) {
                    errors.add("DUPLICATE_DEPARTMENT: Duplicate department '" + dept.name().trim() + "'.");
                }
                if (dept.parentDepartmentName() != null && !dept.parentDepartmentName().isBlank()) {
                    parentByDeptLower.put(key, dept.parentDepartmentName().trim().toLowerCase(Locale.ROOT));
                }
            }
            for (var entry : parentByDeptLower.entrySet()) {
                if (!deptNamesLower.contains(entry.getValue())) {
                    warnings.add("MISSING_PARENT_DEPARTMENT: Parent '" + entry.getValue()
                            + "' for '" + entry.getKey() + "' is not defined in blueprint.");
                } else if (hasCycle(entry.getKey(), parentByDeptLower)) {
                    errors.add("CIRCULAR_DEPARTMENT_HIERARCHY: Cycle detected involving '" + entry.getKey() + "'.");
                }
            }
        }

        // Validate communication relationships
        if (bp.communicationRelationships() != null) {
            for (var rel : bp.communicationRelationships()) {
                if (rel.fromDepartment() == null || rel.toDepartment() == null) {
                    errors.add("INVALID_COMMUNICATION_EDGE: fromDepartment and toDepartment are required.");
                    continue;
                }
                if (!deptNamesLower.isEmpty()) {
                    if (!deptNamesLower.contains(rel.fromDepartment().trim().toLowerCase(Locale.ROOT))) {
                        warnings.add("UNKNOWN_HANDOFF_SOURCE: '" + rel.fromDepartment() + "' not in blueprint departments.");
                    }
                    if (!deptNamesLower.contains(rel.toDepartment().trim().toLowerCase(Locale.ROOT))) {
                        warnings.add("UNKNOWN_HANDOFF_TARGET: '" + rel.toDepartment() + "' not in blueprint departments.");
                    }
                }
            }
        }

        // Validate roles & permissions
        Set<String> customRoleCodes = new HashSet<>();
        if (bp.roles() != null) {
            for (var role : bp.roles()) {
                if (role.roleCode() == null || !ROLE_CODE_PATTERN.matcher(role.roleCode().trim().toUpperCase(Locale.ROOT)).matches()) {
                    errors.add("INVALID_ROLE_CODE: Role code '" + role.roleCode() + "' must match ^[A-Z][A-Z0-9_]{1,63}$.");
                    continue;
                }
                String code = role.roleCode().trim().toUpperCase(Locale.ROOT);
                customRoleCodes.add(code);
                if (role.recommendedPermissions() != null) {
                    for (String perm : role.recommendedPermissions()) {
                        if (perm != null && PRIVILEGED_PERMISSIONS.contains(perm.trim().toUpperCase(Locale.ROOT))) {
                            warnings.add("PRIVILEGED_PERMISSION_SKIPPED: '" + perm
                                    + "' on role '" + code + "' will not be auto-granted.");
                        }
                    }
                }
            }
        }

        // Validate workflows & capability references
        if (bp.workflows() != null) {
            for (var wf : bp.workflows()) {
                if (wf.name() == null || wf.name().isBlank()) {
                    errors.add("INVALID_WORKFLOW: Workflow name is required.");
                    continue;
                }
                if (wf.phases() == null || wf.phases().isEmpty()) {
                    errors.add("EMPTY_WORKFLOW: Workflow '" + wf.name() + "' must define phases.");
                    continue;
                }
                boolean hasStart = false;
                boolean hasEnd = false;
                for (var phase : wf.phases()) {
                    String nt = phase.nodeType() == null ? "" : phase.nodeType().trim().toUpperCase(Locale.ROOT);
                    if (!VALID_NODE_TYPES.contains(nt)) {
                        errors.add("INVALID_NODE_TYPE: '" + phase.nodeType() + "' in workflow '" + wf.name() + "'.");
                    }
                    if ("START".equals(nt)) hasStart = true;
                    if ("END".equals(nt)) hasEnd = true;

                    if (phase.targetRoleCode() != null && !phase.targetRoleCode().isBlank()) {
                        String rc = phase.targetRoleCode().trim().toUpperCase(Locale.ROOT);
                        if (!BUILTIN_TENANT_ROLES.contains(rc) && !customRoleCodes.contains(rc)) {
                            warnings.add("UNDECLARED_ROLE_REFERENCE: Role '" + rc
                                    + "' in workflow '" + wf.name() + "' is not in built-in or blueprint roles.");
                        }
                    }
                    if ("BUSINESS_OPERATION".equals(nt)) {
                        if (phase.operationCode() == null || phase.operationCode().isBlank()) {
                            errors.add("MISSING_OPERATION_CODE: BUSINESS_OPERATION phase '" + phase.name()
                                    + "' must reference an authorized operationCode.");
                        } else if (actor != null && operationCatalogPort != null) {
                            Optional<OperationSummary> opOpt = operationCatalogPort.findEnabledAndAuthorized(
                                    actor, phase.operationCode().trim());
                            if (opOpt.isEmpty()) {
                                errors.add("UNAUTHORIZED_OR_DISABLED_OPERATION: Operation '" + phase.operationCode()
                                        + "' is not enabled and authorized for this tenant.");
                            } else if (opOpt.get().executionMode() != OperationExecutionMode.READ_ONLY) {
                                errors.add("UNSUPPORTED_OPERATION_MODE: Operation '" + phase.operationCode()
                                        + "' is not READ_ONLY.");
                            }
                        }
                    }
                }
                if (!hasStart) {
                    errors.add("MISSING_START_NODE: Workflow '" + wf.name() + "' requires a START phase.");
                }
                if (!hasEnd) {
                    errors.add("MISSING_END_NODE: Workflow '" + wf.name() + "' requires an END phase.");
                }
            }
        }

        return new ValidationResult(errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings));
    }

    private static boolean hasCycle(String start, Map<String, String> parentMap) {
        Set<String> seen = new HashSet<>();
        String cur = start;
        while (cur != null) {
            if (!seen.add(cur)) {
                return true;
            }
            cur = parentMap.get(cur);
        }
        return false;
    }

    public record ValidationResult(boolean valid, List<String> errors, List<String> warnings) {}
}
