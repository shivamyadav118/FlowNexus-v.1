package com.flownexus.modules.reportingexport.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Strict server-side allowlist of report data sources, columns, and filters (CR / P-5).
 * Prevents arbitrary SQL execution or unauthorized field querying.
 */
public final class ReportCatalog {

    public record CatalogReport(
            String reportKey,
            String name,
            String description,
            String category,
            String dataSource,
            List<String> defaultColumns,
            Set<String> allowedColumns,
            Set<String> allowedFilters,
            String defaultSortField,
            boolean platformOnly
    ) {}

    private static final Map<String, CatalogReport> REPORTS = new LinkedHashMap<>();

    static {
        register(new CatalogReport(
                "ORG_EMPLOYEE_DIRECTORY",
                "Employee Directory Summary",
                "Tenant employee directory with status, department, and designation pointers (no credentials).",
                "ORGANIZATION",
                "ORG_EMPLOYEES",
                List.of("userCode", "displayName", "email", "status", "primaryDepartmentId", "primaryTeamId", "createdAt"),
                Set.of("id", "userCode", "displayName", "email", "status", "primaryDepartmentId", "primaryTeamId", "designationId", "emailVerified", "createdAt"),
                Set.of("departmentId", "status", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "ORG_DEPARTMENT_SUMMARY",
                "Department-wise Employee & Structure Summary",
                "Active/archived departments with headcount and status.",
                "ORGANIZATION",
                "ORG_DEPARTMENTS",
                List.of("departmentId", "name", "status", "businessUnitId", "employeeCount", "createdAt"),
                Set.of("departmentId", "name", "status", "businessUnitId", "employeeCount", "createdAt"),
                Set.of("departmentId", "status", "dateFrom", "dateTo"),
                "name",
                false
        ));
        register(new CatalogReport(
                "ORG_STRUCTURE_UNITS",
                "Business Units, Branches & Locations Summary",
                "Configurable tenant organizational units across Business Units, Branches, and Locations.",
                "ORGANIZATION",
                "ORG_UNITS",
                List.of("unitType", "code", "name", "status", "createdAt"),
                Set.of("id", "unitType", "code", "name", "status", "createdAt"),
                Set.of("status"),
                "unitType",
                false
        ));
        register(new CatalogReport(
                "WF_EXECUTION_SUMMARY",
                "Workflow Execution & Status Summary",
                "Workflow instances with status, requester, current phase, and completion timestamps.",
                "WORKFLOW",
                "WORKFLOW_INSTANCES",
                List.of("instanceId", "definitionId", "status", "requesterId", "createdAt", "completedAt"),
                Set.of("instanceId", "definitionId", "status", "requesterId", "currentPhaseId", "createdAt", "completedAt"),
                Set.of("status", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "WF_TASK_ASSIGNMENTS",
                "Workflow Task Assignment & Completion",
                "Tasks with department, role queue, assignee, and completion timestamps.",
                "WORKFLOW",
                "WORKFLOW_TASKS",
                List.of("taskId", "instanceId", "status", "targetDepartmentId", "targetRoleCode", "assigneeId", "createdAt", "completedAt"),
                Set.of("taskId", "instanceId", "status", "targetDepartmentId", "targetRoleCode", "assigneeId", "createdAt", "completedAt"),
                Set.of("departmentId", "status", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "APPROVAL_DECISIONS",
                "Pending & Completed Approvals Report",
                "Approval task queue, turnaround time, and decision status.",
                "APPROVAL",
                "APPROVAL_TASKS",
                List.of("taskId", "instanceId", "status", "targetDepartmentId", "targetRoleCode", "assigneeId", "turnaroundMinutes", "createdAt"),
                Set.of("taskId", "instanceId", "status", "targetDepartmentId", "targetRoleCode", "assigneeId", "turnaroundMinutes", "createdAt", "completedAt"),
                Set.of("departmentId", "status", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "SLA_COMPLIANCE_TRACKERS",
                "SLA Compliance & Breach Report",
                "Task SLA trackers showing ON_TRACK, WARNING, BREACHED, and COMPLETED states.",
                "SLA",
                "SLA_TRACKERS",
                List.of("trackerId", "instanceId", "taskId", "status", "breachedAt", "dueAt", "completedAt"),
                Set.of("trackerId", "instanceId", "taskId", "status", "breachedAt", "startedAt", "dueAt", "completedAt"),
                Set.of("status", "dateFrom", "dateTo"),
                "dueAt",
                false
        ));
        register(new CatalogReport(
                "MFG_SALES_ORDERS",
                "Manufacturing Sales Orders & Saga Status",
                "Customer manufacturing orders, ordered vs dispatched quantities, and Saga state.",
                "MANUFACTURING",
                "MFG_SALES_ORDERS",
                List.of("orderNumber", "customerName", "orderedQty", "dispatchedQty", "orderStatus", "sagaState", "createdAt"),
                Set.of("orderId", "orderNumber", "customerName", "productId", "orderedQty", "dispatchedQty", "orderStatus", "sagaState", "createdAt"),
                Set.of("status", "productId", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "MFG_WORK_ORDERS",
                "Production Work Orders Report",
                "Work orders with target vs completed quantities, rework flag, and status.",
                "MANUFACTURING",
                "MFG_WORK_ORDERS",
                List.of("workOrderId", "salesOrderId", "productId", "targetQty", "completedQty", "rework", "status", "createdAt"),
                Set.of("workOrderId", "salesOrderId", "productId", "departmentId", "targetQty", "completedQty", "rework", "status", "createdAt"),
                Set.of("departmentId", "status", "productId", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "MFG_INVENTORY_LEDGER",
                "Inventory & Stock Reservation Summary",
                "Available and reserved stock per SKU.",
                "MANUFACTURING",
                "MFG_INVENTORY",
                List.of("sku", "name", "productType", "availableQty", "reservedQty"),
                Set.of("productId", "sku", "name", "productType", "uomCode", "availableQty", "reservedQty"),
                Set.of("sku", "productId"),
                "sku",
                false
        ));
        register(new CatalogReport(
                "MFG_FINISHED_GOODS_LOTS",
                "Finished Goods Lots & Dispatch Traceability",
                "QC-passed finished goods lots with available and dispatched quantities.",
                "MANUFACTURING",
                "MFG_FG_LOTS",
                List.of("lotNumber", "productId", "availableQty", "dispatchedQty", "status", "createdAt"),
                Set.of("lotId", "lotNumber", "productId", "availableQty", "dispatchedQty", "status", "createdAt"),
                Set.of("status", "productId", "dateFrom", "dateTo"),
                "createdAt",
                false
        ));
        register(new CatalogReport(
                "MFG_RECONCILIATION",
                "Manufacturing Ledger & Dispatch Reconciliation",
                "CR-18 #19 balance verification across inventory ledgers and dispatch orders.",
                "MANUFACTURING",
                "MFG_RECONCILIATION",
                List.of("balanced", "ledgerCount", "mismatchCount", "mismatches"),
                Set.of("balanced", "ledgerCount", "mismatchCount", "mismatches"),
                Set.of(),
                "balanced",
                false
        ));
        register(new CatalogReport(
                "PLATFORM_ORG_AGGREGATE",
                "Platform Organization Aggregate Telemetry",
                "Platform-wide organization counts by status and industry (zero tenant-private data).",
                "PLATFORM",
                "PLATFORM_ORGS",
                List.of("orgCode", "name", "industry", "country", "status", "createdAt"),
                Set.of("orgCode", "name", "industry", "country", "status", "createdAt"),
                Set.of("status"),
                "createdAt",
                true
        ));
    }

    private static void register(CatalogReport report) {
        REPORTS.put(report.reportKey(), report);
    }

    private ReportCatalog() {}

    public static List<CatalogReport> listTenantReports() {
        return REPORTS.values().stream().filter(r -> !r.platformOnly()).toList();
    }

    public static List<CatalogReport> listPlatformReports() {
        return REPORTS.values().stream().filter(CatalogReport::platformOnly).toList();
    }

    public static Optional<CatalogReport> findByKey(String reportKey) {
        if (reportKey == null) return Optional.empty();
        return Optional.ofNullable(REPORTS.get(reportKey.trim().toUpperCase()));
    }

    public static Optional<CatalogReport> findByDataSource(String dataSource) {
        if (dataSource == null) return Optional.empty();
        String norm = dataSource.trim().toUpperCase();
        return REPORTS.values().stream().filter(r -> r.dataSource().equals(norm)).findFirst();
    }
}
