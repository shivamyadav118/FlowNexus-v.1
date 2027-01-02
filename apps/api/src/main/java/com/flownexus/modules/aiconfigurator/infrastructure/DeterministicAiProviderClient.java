package com.flownexus.modules.aiconfigurator.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic structured extractor/generator for offline testing and fallback.
 * Parses keywords (departments, business units, workflows, reporting lines) into canonical proposal JSON.
 */
@Component
public class DeterministicAiProviderClient implements AiProviderClient {

    private final ObjectMapper objectMapper;

    public DeterministicAiProviderClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public AiGenerationResult generateProposal(String prompt, String documentContent) {
        String text = documentContent == null ? "" : documentContent;
        List<Map<String, Object>> departments = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.toLowerCase().startsWith("department:")) {
                String deptName = trimmed.substring("department:".length()).trim();
                if (!deptName.isEmpty()) {
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("name", deptName);
                    d.put("description", "Extracted department for " + deptName);
                    d.put("responsibilities", List.of(deptName + " operations and compliance"));
                    d.put("rationale", "Identified from organization document");
                    d.put("teamNames", List.of(deptName + " Core Team"));
                    departments.add(d);
                }
            }
        }
        if (departments.isEmpty()) {
            departments.add(Map.of(
                    "name", "Operations",
                    "description", "Core operations department",
                    "responsibilities", List.of("Operational execution"),
                    "rationale", "Default fallback department",
                    "teamNames", List.of("Core Operations")
            ));
        }

        List<String> reportingLineCandidates = new ArrayList<>();
        if (text.toLowerCase().contains("reports to") || text.toLowerCase().contains("manager_user_id")) {
            reportingLineCandidates.add("Detected reporting-line candidate (blocked from publication by OS-DEC-09)");
        }

        String primaryDept = String.valueOf(departments.get(0).get("name"));
        String secondaryDept = departments.size() > 1 ? String.valueOf(departments.get(1).get("name")) : primaryDept;
        boolean hasInventoryContext = text.toLowerCase().contains("inventory") && text.toLowerCase().contains("procurement");

        List<Map<String, Object>> phases = new ArrayList<>();
        phases.add(Map.of("sequenceOrder", 1, "nodeType", "START", "name", "Start"));
        if (hasInventoryContext) {
            phases.add(Map.of(
                    "sequenceOrder", 2,
                    "nodeType", "BUSINESS_OPERATION",
                    "name", "Check Material Availability",
                    "targetDepartmentName", "Inventory",
                    "operationCode", "MFG_INVENTORY_AVAILABILITY_CHECK"
            ));
            phases.add(Map.of(
                    "sequenceOrder", 3,
                    "nodeType", "APPROVAL",
                    "name", "Procurement Review",
                    "targetDepartmentName", "Procurement",
                    "targetRoleCode", "ROLE_TENANT_DEPT_MANAGER",
                    "approvalRule", "ALL"
            ));
            phases.add(Map.of("sequenceOrder", 4, "nodeType", "END", "name", "Complete"));
        } else {
            phases.add(Map.of(
                    "sequenceOrder", 2,
                    "nodeType", "APPROVAL",
                    "name", "Department Review",
                    "targetDepartmentName", primaryDept,
                    "targetRoleCode", "ROLE_TENANT_DEPT_MANAGER",
                    "approvalRule", "ALL"
            ));
            phases.add(Map.of("sequenceOrder", 3, "nodeType", "END", "name", "Complete"));
        }

        Map<String, Object> proposal = new LinkedHashMap<>();
        proposal.put("schemaVersion", "1.0");
        proposal.put("assistantSummary", "Generated OrganizationBlueprintV1 with " + departments.size() + " department(s) for human review.");
        proposal.put("organizationDetails", Map.of(
                "organizationType", hasInventoryContext ? "Manufacturing" : "Enterprise",
                "operationalSummary", "Configurable multi-department organization blueprint",
                "industryNotes", "Deterministic structured extraction"
        ));
        proposal.put("organizationStructure", Map.of(
                "businessUnits", List.of(),
                "branches", List.of(),
                "locations", List.of(),
                "departments", departments
        ));
        proposal.put("roles", List.of(Map.of(
                "roleCode", "OPERATIONS_COORDINATOR",
                "name", "Operations Coordinator",
                "departmentName", primaryDept,
                "responsibilities", List.of("Coordinate cross-department requests"),
                "recommendedPermissions", List.of("MFG_INVENTORY_READ"),
                "rationale", "Least-privilege operational coordination role"
        )));
        proposal.put("communicationRelationships", List.of(Map.of(
                "fromDepartment", primaryDept,
                "toDepartment", secondaryDept,
                "handoffType", "APPROVAL_HANDOFF",
                "purpose", "Cross-department operational handoff"
        )));
        proposal.put("workflows", List.of(Map.of(
                "name", hasInventoryContext ? "Inventory to Procurement Replenishment" : "Standard Approval Workflow",
                "description", "AI-proposed draft workflow requiring human review (AI-WF-DEC-01)",
                "category", "OPERATIONS",
                "rationale", "Derived from uploaded organization requirements",
                "phases", phases
        )));
        proposal.put("dashboards", List.of(Map.of(
                "dashboardName", "AI Operations Overview",
                "widgets", List.of(Map.of("widgetType", "WORKFLOW_KPI", "title", "Active Requests", "positionOrder", 1))
        )));
        proposal.put("assumptions", List.of("Approval SLAs and exact employee role assignments require admin review."));
        proposal.put("warnings", List.of());
        proposal.put("sourceReferences", List.of(Map.of(
                "sourceType", "DOCUMENT",
                "referenceId", "uploaded-document",
                "excerpt", "Extracted from tenant-provided requirements"
        )));
        proposal.put("reportingLineCandidates", reportingLineCandidates);

        try {
            String json = objectMapper.writeValueAsString(proposal);
            int promptTokens = Math.max(10, text.length() / 4);
            int completionTokens = Math.max(20, json.length() / 4);
            return new AiGenerationResult(
                    "DETERMINISTIC_LOCAL",
                    "flownexus-extractor-v1",
                    json,
                    promptTokens,
                    completionTokens,
                    new BigDecimal("0.000500")
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize AI proposal JSON", ex);
        }
    }
}
