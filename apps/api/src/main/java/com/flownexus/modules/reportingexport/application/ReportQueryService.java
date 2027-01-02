package com.flownexus.modules.reportingexport.application;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.domain.*;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.application.StructureCatalogService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaTracker;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Parameterized, allowlisted report query engine (P-5).
 * Enforces tenant isolation, organizational scope, filter validation, and bounded limits.
 */
@Service
public class ReportQueryService {

    public static final int MAX_PREVIEW_SIZE = 100;
    public static final int MAX_EXPORT_ROWS = 5_000;

    private final IdentityUserService identityService;
    private final OrganizationStructureService orgService;
    private final StructureCatalogService catalogService;
    private final WorkflowRuntimeService workflowRuntimeService;
    private final SlaService slaService;
    private final ManufacturingService manufacturingService;
    private final PlatformOrganizationService platformOrgService;

    public ReportQueryService(
            IdentityUserService identityService,
            OrganizationStructureService orgService,
            StructureCatalogService catalogService,
            WorkflowRuntimeService workflowRuntimeService,
            SlaService slaService,
            ManufacturingService manufacturingService,
            PlatformOrganizationService platformOrgService) {
        this.identityService = identityService;
        this.orgService = orgService;
        this.catalogService = catalogService;
        this.workflowRuntimeService = workflowRuntimeService;
        this.slaService = slaService;
        this.manufacturingService = manufacturingService;
        this.platformOrgService = platformOrgService;
    }

    public record QueryResult(
            String reportKey,
            String reportName,
            String category,
            List<String> columns,
            List<Map<String, Object>> rows,
            long totalRows,
            Map<String, Long> groupSummary
    ) {}

    @Transactional(readOnly = true)
    public QueryResult executeTenantQuery(
            UUID tenantId,
            UUID actorId,
            Set<String> actorRoles,
            ReportCatalog.CatalogReport spec,
            List<String> requestedColumns,
            Map<String, String> filters,
            String sortField,
            String sortDirection,
            String groupByField,
            int page,
            int size,
            boolean forExport) {

        if (spec.platformOnly()) {
            throw new AccessDeniedException("Tenant users cannot execute platform-only reports.");
        }

        Map<String, String> safeFilters = validateFilters(spec, filters);
        List<String> columns = resolveColumns(spec, requestedColumns);
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_DEPT_MANAGER);
        List<UUID> authorizedDepts = isOrgAdmin ? List.of() : identityService.findAuthorizedDepartmentIds(tenantId, actorId);

        if (!isOrgAdmin && safeFilters.containsKey("departmentId")) {
            UUID reqDept = UUID.fromString(safeFilters.get("departmentId"));
            if (!authorizedDepts.contains(reqDept)) {
                throw new AccessDeniedException("Department outside authorized scope.");
            }
        }

        List<Map<String, Object>> allRows = switch (spec.dataSource()) {
            case "ORG_EMPLOYEES" -> queryEmployees(tenantId, actorId, isOrgAdmin, isDeptManager, authorizedDepts, safeFilters);
            case "ORG_DEPARTMENTS" -> queryDepartments(tenantId, isOrgAdmin, authorizedDepts, safeFilters);
            case "ORG_UNITS" -> queryOrgUnits(tenantId, safeFilters);
            case "WORKFLOW_INSTANCES" -> queryWorkflowInstances(tenantId, actorId, isOrgAdmin, isDeptManager, safeFilters);
            case "WORKFLOW_TASKS", "APPROVAL_TASKS" -> queryWorkflowTasks(tenantId, actorId, isOrgAdmin, isDeptManager, authorizedDepts, safeFilters);
            case "SLA_TRACKERS" -> querySlaTrackers(tenantId, safeFilters);
            case "MFG_SALES_ORDERS" -> queryMfgSalesOrders(tenantId, safeFilters);
            case "MFG_WORK_ORDERS" -> queryMfgWorkOrders(tenantId, isOrgAdmin, authorizedDepts, safeFilters);
            case "MFG_INVENTORY" -> queryMfgInventory(tenantId, safeFilters);
            case "MFG_FG_LOTS" -> queryMfgFinishedGoods(tenantId, safeFilters);
            case "MFG_RECONCILIATION" -> queryMfgReconciliation(tenantId);
            default -> throw new IllegalArgumentException("Unsupported data source: " + spec.dataSource());
        };

        return finalizeResult(spec, columns, allRows, sortField, sortDirection, groupByField, page, size, forExport);
    }

    @Transactional(readOnly = true)
    public QueryResult executePlatformQuery(
            Set<String> actorRoles,
            ReportCatalog.CatalogReport spec,
            List<String> requestedColumns,
            Map<String, String> filters,
            String sortField,
            String sortDirection,
            String groupByField,
            int page,
            int size,
            boolean forExport) {

        if (actorRoles == null || !actorRoles.contains(RoleConstants.PLATFORM_SUPER_ADMIN)) {
            throw new AccessDeniedException("Platform Super Admin authority required.");
        }
        if (!spec.platformOnly()) {
            throw new AccessDeniedException("Platform scope cannot execute tenant-internal reports directly.");
        }
        Map<String, String> safeFilters = validateFilters(spec, filters);
        List<String> columns = resolveColumns(spec, requestedColumns);
        String statusFilter = safeFilters.get("status");

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Organization org : platformOrgService.listAllOrganizations()) {
            if (statusFilter != null && !org.getStatus().name().equalsIgnoreCase(statusFilter)) {
                continue;
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("orgCode", org.getOrgCode());
            r.put("name", org.getName());
            r.put("industry", org.getIndustry());
            r.put("country", org.getCountry());
            r.put("status", org.getStatus().name());
            r.put("createdAt", org.getCreatedAt().toString());
            rows.add(r);
        }

        return finalizeResult(spec, columns, rows, sortField, sortDirection, groupByField, page, size, forExport);
    }

    // ─── Data Source Implementations ────────────────────────────────────────

    private List<Map<String, Object>> queryEmployees(UUID tenantId, UUID actorId, boolean isOrgAdmin,
                                                     boolean isDeptManager, List<UUID> authorizedDepts,
                                                     Map<String, String> filters) {
        List<TenantUser> users;
        if (isOrgAdmin) {
            users = identityService.listByTenantId(tenantId);
        } else if (isDeptManager && !authorizedDepts.isEmpty()) {
            users = identityService.listByTenantIdAndDepartmentIds(tenantId, authorizedDepts);
        } else {
            users = identityService.findByIdAndTenantId(actorId, tenantId).map(List::of).orElse(List.of());
        }

        String statusFilter = filters.get("status");
        String deptFilter = filters.get("departmentId");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (TenantUser u : users) {
            if (statusFilter != null && !u.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            if (deptFilter != null && (u.getPrimaryDepartmentId() == null || !deptFilter.equals(u.getPrimaryDepartmentId().toString()))) continue;
            if (!inDateRange(u.getCreatedAt(), from, to)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", u.getId().toString());
            r.put("userCode", u.getUserCode());
            r.put("displayName", u.getDisplayName());
            r.put("email", u.getNormalizedEmail());
            r.put("status", u.getStatus().name());
            r.put("primaryDepartmentId", str(u.getPrimaryDepartmentId()));
            r.put("primaryTeamId", str(u.getPrimaryTeamId()));
            r.put("designationId", str(u.getDesignationId()));
            r.put("emailVerified", u.isEmailVerified());
            r.put("createdAt", u.getCreatedAt().toString());
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryDepartments(UUID tenantId, boolean isOrgAdmin,
                                                       List<UUID> authorizedDepts, Map<String, String> filters) {
        List<Department> depts = orgService.listDepartments(tenantId);
        List<TenantUser> users = identityService.listByTenantId(tenantId);
        Map<UUID, Long> counts = new HashMap<>();
        for (TenantUser u : users) {
            if (u.getPrimaryDepartmentId() != null) {
                counts.merge(u.getPrimaryDepartmentId(), 1L, Long::sum);
            }
        }
        String statusFilter = filters.get("status");
        String deptFilter = filters.get("departmentId");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Department d : depts) {
            if (!isOrgAdmin && !authorizedDepts.contains(d.getId())) continue;
            if (statusFilter != null && !d.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            if (deptFilter != null && !deptFilter.equals(d.getId().toString())) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("departmentId", d.getId().toString());
            r.put("name", d.getName());
            r.put("status", d.getStatus().name());
            r.put("businessUnitId", str(d.getBusinessUnitId()));
            r.put("employeeCount", counts.getOrDefault(d.getId(), 0L));
            r.put("createdAt", d.getCreatedAt().toString());
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryOrgUnits(UUID tenantId, Map<String, String> filters) {
        String statusFilter = filters.get("status");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var bu : catalogService.listBusinessUnits(tenantId, true)) {
            if (statusFilter != null && !bu.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            rows.add(unitRow(bu.getId(), "BUSINESS_UNIT", bu.getCode(), bu.getName(), bu.getStatus().name(), bu.getCreatedAt()));
        }
        for (var br : catalogService.listBranches(tenantId, true)) {
            if (statusFilter != null && !br.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            rows.add(unitRow(br.getId(), "BRANCH", br.getCode(), br.getName(), br.getStatus().name(), br.getCreatedAt()));
        }
        for (var loc : catalogService.listLocations(tenantId, true, null)) {
            if (statusFilter != null && !loc.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            rows.add(unitRow(loc.getId(), "LOCATION", loc.getCode(), loc.getName(), loc.getStatus().name(), loc.getCreatedAt()));
        }
        return rows;
    }

    private static Map<String, Object> unitRow(UUID id, String type, String code, String name, String status, Instant createdAt) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id.toString());
        r.put("unitType", type);
        r.put("code", code);
        r.put("name", name);
        r.put("status", status);
        r.put("createdAt", createdAt.toString());
        return r;
    }

    private List<Map<String, Object>> queryWorkflowInstances(UUID tenantId, UUID actorId, boolean isOrgAdmin,
                                                             boolean isDeptManager, Map<String, String> filters) {
        List<WorkflowInstance> instances = (isOrgAdmin || isDeptManager)
                ? workflowRuntimeService.listAllInstancesForTelemetry(tenantId)
                : workflowRuntimeService.listInstances(tenantId, actorId, Set.of(RoleConstants.TENANT_EMPLOYEE));

        String statusFilter = filters.get("status");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (WorkflowInstance wi : instances) {
            if (statusFilter != null && !wi.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            if (!inDateRange(wi.getCreatedAt(), from, to)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("instanceId", wi.getId().toString());
            r.put("definitionId", wi.getWorkflowDefinitionId().toString());
            r.put("status", wi.getStatus().name());
            r.put("requesterId", wi.getRequesterId().toString());
            r.put("currentPhaseId", str(wi.getCurrentPhaseId()));
            r.put("createdAt", wi.getCreatedAt().toString());
            r.put("completedAt", wi.getCompletedAt() != null ? wi.getCompletedAt().toString() : "");
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryWorkflowTasks(UUID tenantId, UUID actorId, boolean isOrgAdmin,
                                                         boolean isDeptManager, List<UUID> authorizedDepts,
                                                         Map<String, String> filters) {
        List<WorkflowTask> tasks = workflowRuntimeService.listAllTasksForTelemetry(tenantId);
        String statusFilter = filters.get("status");
        String deptFilter = filters.get("departmentId");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (WorkflowTask t : tasks) {
            if (!isOrgAdmin) {
                if (isDeptManager) {
                    if (t.getTargetDepartmentId() == null || !authorizedDepts.contains(t.getTargetDepartmentId())) continue;
                } else if (!actorId.equals(t.getAssigneeId())) {
                    continue;
                }
            }
            if (statusFilter != null && !t.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            if (deptFilter != null && (t.getTargetDepartmentId() == null || !deptFilter.equals(t.getTargetDepartmentId().toString()))) continue;
            if (!inDateRange(t.getCreatedAt(), from, to)) continue;

            long turnaroundMinutes = (t.getCompletedAt() != null)
                    ? Duration.between(t.getCreatedAt(), t.getCompletedAt()).toMinutes() : 0L;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("taskId", t.getId().toString());
            r.put("instanceId", t.getInstanceId().toString());
            r.put("status", t.getStatus().name());
            r.put("targetDepartmentId", str(t.getTargetDepartmentId()));
            r.put("targetRoleCode", t.getTargetRoleCode() != null ? t.getTargetRoleCode() : "");
            r.put("assigneeId", str(t.getAssigneeId()));
            r.put("turnaroundMinutes", turnaroundMinutes);
            r.put("createdAt", t.getCreatedAt().toString());
            r.put("completedAt", t.getCompletedAt() != null ? t.getCompletedAt().toString() : "");
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> querySlaTrackers(UUID tenantId, Map<String, String> filters) {
        String statusFilter = filters.get("status");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SlaTracker tr : slaService.listTrackers(tenantId)) {
            if (statusFilter != null && !tr.getStatus().name().equalsIgnoreCase(statusFilter)) continue;
            if (!inDateRange(tr.getStartedAt(), from, to)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("trackerId", tr.getId().toString());
            r.put("instanceId", tr.getInstanceId().toString());
            r.put("taskId", tr.getTaskId().toString());
            r.put("status", tr.getStatus().name());
            r.put("breachedAt", tr.getBreachedAt() != null ? tr.getBreachedAt().toString() : "");
            r.put("startedAt", tr.getStartedAt().toString());
            r.put("dueAt", tr.getDueAt().toString());
            r.put("completedAt", tr.getCompletedAt() != null ? tr.getCompletedAt().toString() : "");
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryMfgSalesOrders(UUID tenantId, Map<String, String> filters) {
        Map<UUID, MfgOrderSaga> sagaByOrder = new HashMap<>();
        for (MfgOrderSaga s : manufacturingService.listSagas(tenantId)) {
            sagaByOrder.put(s.getSalesOrderId(), s);
        }
        String statusFilter = filters.get("status");
        String prodFilter = filters.get("productId");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (MfgSalesOrder o : manufacturingService.listSalesOrders(tenantId)) {
            if (statusFilter != null && !o.getStatus().equalsIgnoreCase(statusFilter)) continue;
            if (prodFilter != null && !prodFilter.equals(o.getProductId().toString())) continue;
            if (!inDateRange(o.getCreatedAt(), from, to)) continue;
            MfgOrderSaga saga = sagaByOrder.get(o.getId());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("orderId", o.getId().toString());
            r.put("orderNumber", o.getOrderNumber());
            r.put("customerName", o.getCustomerName());
            r.put("productId", o.getProductId().toString());
            r.put("orderedQty", o.getOrderedQty());
            r.put("dispatchedQty", o.getDispatchedQty());
            r.put("orderStatus", o.getStatus());
            r.put("sagaState", saga != null ? saga.getState() : "");
            r.put("createdAt", o.getCreatedAt().toString());
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryMfgWorkOrders(UUID tenantId, boolean isOrgAdmin,
                                                         List<UUID> authorizedDepts, Map<String, String> filters) {
        String statusFilter = filters.get("status");
        String deptFilter = filters.get("departmentId");
        String prodFilter = filters.get("productId");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (MfgWorkOrder wo : manufacturingService.listWorkOrders(tenantId)) {
            if (!isOrgAdmin && wo.getDepartmentId() != null && !authorizedDepts.contains(wo.getDepartmentId())) continue;
            if (statusFilter != null && !wo.getStatus().equalsIgnoreCase(statusFilter)) continue;
            if (deptFilter != null && (wo.getDepartmentId() == null || !deptFilter.equals(wo.getDepartmentId().toString()))) continue;
            if (prodFilter != null && !prodFilter.equals(wo.getProductId().toString())) continue;
            if (!inDateRange(wo.getCreatedAt(), from, to)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("workOrderId", wo.getId().toString());
            r.put("salesOrderId", wo.getSalesOrderId().toString());
            r.put("productId", wo.getProductId().toString());
            r.put("departmentId", str(wo.getDepartmentId()));
            r.put("targetQty", wo.getTargetQty());
            r.put("completedQty", wo.getCompletedQty());
            r.put("rework", wo.isRework());
            r.put("status", wo.getStatus());
            r.put("createdAt", wo.getCreatedAt().toString());
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryMfgInventory(UUID tenantId, Map<String, String> filters) {
        Map<UUID, MfgInventoryLedger> ledgerByProd = new HashMap<>();
        for (MfgInventoryLedger l : manufacturingService.listInventory(tenantId)) {
            ledgerByProd.put(l.getProductId(), l);
        }
        String skuFilter = filters.get("sku");
        String prodFilter = filters.get("productId");

        List<Map<String, Object>> rows = new ArrayList<>();
        for (MfgProduct p : manufacturingService.listProducts(tenantId)) {
            if (skuFilter != null && !p.getSku().equalsIgnoreCase(skuFilter)) continue;
            if (prodFilter != null && !prodFilter.equals(p.getId().toString())) continue;
            MfgInventoryLedger l = ledgerByProd.get(p.getId());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("productId", p.getId().toString());
            r.put("sku", p.getSku());
            r.put("name", p.getName());
            r.put("productType", p.getProductType());
            r.put("uomCode", p.getUomCode());
            r.put("availableQty", l != null ? l.getAvailableQty() : 0L);
            r.put("reservedQty", l != null ? l.getReservedQty() : 0L);
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryMfgFinishedGoods(UUID tenantId, Map<String, String> filters) {
        String statusFilter = filters.get("status");
        String prodFilter = filters.get("productId");
        Instant from = parseInstant(filters.get("dateFrom"));
        Instant to = parseInstant(filters.get("dateTo"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (MfgFinishedGoodsLot f : manufacturingService.listFinishedGoodsLots(tenantId)) {
            if (statusFilter != null && !f.getStatus().equalsIgnoreCase(statusFilter)) continue;
            if (prodFilter != null && !prodFilter.equals(f.getProductId().toString())) continue;
            if (!inDateRange(f.getCreatedAt(), from, to)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("lotId", f.getId().toString());
            r.put("lotNumber", f.getLotNumber());
            r.put("productId", f.getProductId().toString());
            r.put("availableQty", f.getAvailableQty());
            r.put("dispatchedQty", f.getDispatchedQty());
            r.put("status", f.getStatus());
            r.put("createdAt", f.getCreatedAt().toString());
            rows.add(r);
        }
        return rows;
    }

    private List<Map<String, Object>> queryMfgReconciliation(UUID tenantId) {
        var rep = manufacturingService.reconcile(tenantId);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("balanced", rep.balanced());
        r.put("ledgerCount", rep.ledgerCount());
        r.put("mismatchCount", rep.mismatches().size());
        r.put("mismatches", String.join("; ", rep.mismatches()));
        return List.of(r);
    }

    // ─── Validation, Projection, Sorting, Grouping, Pagination ──────────────

    public Map<String, String> validateFilters(ReportCatalog.CatalogReport spec, Map<String, String> filters) {
        if (filters == null || filters.isEmpty()) return Map.of();
        Map<String, String> clean = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : filters.entrySet()) {
            if (e.getValue() == null || e.getValue().isBlank()) continue;
            if (!spec.allowedFilters().contains(e.getKey())) {
                throw new IllegalArgumentException("Filter not allowed for report " + spec.reportKey() + ": " + e.getKey());
            }
            if ("departmentId".equals(e.getKey()) || "productId".equals(e.getKey())) {
                UUID.fromString(e.getValue().trim());
            }
            if ("dateFrom".equals(e.getKey()) || "dateTo".equals(e.getKey())) {
                Instant.parse(e.getValue().trim());
            }
            clean.put(e.getKey(), e.getValue().trim());
        }
        return clean;
    }

    public List<String> resolveColumns(ReportCatalog.CatalogReport spec, List<String> requestedColumns) {
        if (requestedColumns == null || requestedColumns.isEmpty()) {
            return spec.defaultColumns();
        }
        for (String col : requestedColumns) {
            if (!spec.allowedColumns().contains(col)) {
                throw new IllegalArgumentException("Column not allowed for report " + spec.reportKey() + ": " + col);
            }
        }
        return List.copyOf(requestedColumns);
    }

    private QueryResult finalizeResult(ReportCatalog.CatalogReport spec, List<String> columns,
                                       List<Map<String, Object>> rawRows, String sortField,
                                       String sortDirection, String groupByField,
                                       int page, int size, boolean forExport) {
        String effectiveSort = (sortField != null && !sortField.isBlank()) ? sortField : spec.defaultSortField();
        if (effectiveSort != null && !spec.allowedColumns().contains(effectiveSort)) {
            throw new IllegalArgumentException("Invalid sortField: " + effectiveSort);
        }
        boolean desc = !"ASC".equalsIgnoreCase(sortDirection);
        if (effectiveSort != null) {
            rawRows.sort((a, b) -> {
                String va = String.valueOf(a.getOrDefault(effectiveSort, ""));
                String vb = String.valueOf(b.getOrDefault(effectiveSort, ""));
                return desc ? vb.compareTo(va) : va.compareTo(vb);
            });
        }

        Map<String, Long> groupSummary = new LinkedHashMap<>();
        if (groupByField != null && !groupByField.isBlank()) {
            if (!spec.allowedColumns().contains(groupByField)) {
                throw new IllegalArgumentException("Invalid groupByField: " + groupByField);
            }
            for (Map<String, Object> row : rawRows) {
                String key = String.valueOf(row.getOrDefault(groupByField, "N/A"));
                groupSummary.merge(key, 1L, Long::sum);
            }
        }

        long total = rawRows.size();
        int safePage = Math.max(0, page);
        int safeSize = forExport ? MAX_EXPORT_ROWS : Math.min(Math.max(1, size), MAX_PREVIEW_SIZE);
        int fromIdx = Math.min(safePage * safeSize, rawRows.size());
        int toIdx = Math.min(fromIdx + safeSize, rawRows.size());

        List<Map<String, Object>> projected = new ArrayList<>();
        for (Map<String, Object> row : rawRows.subList(fromIdx, toIdx)) {
            Map<String, Object> p = new LinkedHashMap<>();
            for (String col : columns) {
                p.put(col, row.getOrDefault(col, ""));
            }
            projected.add(p);
        }

        return new QueryResult(spec.reportKey(), spec.name(), spec.category(), columns, projected, total, groupSummary);
    }

    private static Instant parseInstant(String val) {
        return (val == null || val.isBlank()) ? null : Instant.parse(val);
    }

    private static boolean inDateRange(Instant ts, Instant from, Instant to) {
        if (ts == null) return true;
        if (from != null && ts.isBefore(from)) return false;
        if (to != null && ts.isAfter(to)) return false;
        return true;
    }

    private static String str(UUID id) {
        return id != null ? id.toString() : "";
    }
}
