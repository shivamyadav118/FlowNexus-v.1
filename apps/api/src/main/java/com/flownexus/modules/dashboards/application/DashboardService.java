package com.flownexus.modules.dashboards.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.modules.billing.application.BillingService;
import com.flownexus.modules.billing.domain.BillingInvoice;
import com.flownexus.modules.billing.domain.BillingStatus;
import com.flownexus.modules.billing.domain.OrganizationSubscription;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.application.SupportAccessService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.SupportAccessStatus;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowPhase;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.TaskStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final PlatformOrganizationService platformOrgService;
    private final SupportAccessService supportAccessService;
    private final IdentityUserService identityUserService;
    private final OrganizationStructureService orgStructureService;
    private final WorkflowDefinitionService workflowDefinitionService;
    private final WorkflowRuntimeService runtimeService;
    private final SlaService slaService;
    private final NotificationService notificationService;
    private final BillingService billingService;
    private final AuditService auditService;

    public DashboardService(PlatformOrganizationService platformOrgService,
                            SupportAccessService supportAccessService,
                            IdentityUserService identityUserService,
                            OrganizationStructureService orgStructureService,
                            WorkflowDefinitionService workflowDefinitionService,
                            WorkflowRuntimeService runtimeService,
                            SlaService slaService,
                            NotificationService notificationService,
                            BillingService billingService,
                            AuditService auditService) {
        this.platformOrgService = platformOrgService;
        this.supportAccessService = supportAccessService;
        this.identityUserService = identityUserService;
        this.orgStructureService = orgStructureService;
        this.workflowDefinitionService = workflowDefinitionService;
        this.runtimeService = runtimeService;
        this.slaService = slaService;
        this.notificationService = notificationService;
        this.billingService = billingService;
        this.auditService = auditService;
    }

    public Map<String, Object> getSuperAdminSummary() {
        List<Organization> orgs = platformOrgService.listAllOrganizations();
        long pendingOrgs = orgs.stream().filter(o -> o.getStatus() == OrganizationStatus.PENDING_ACTIVATION).count();
        long activeOrgs = orgs.stream().filter(o -> o.getStatus() == OrganizationStatus.ACTIVE).count();
        long suspendedOrgs = orgs.stream().filter(o -> o.getStatus() == OrganizationStatus.SUSPENDED).count();
        long activeSupportSessions = supportAccessService.listActiveSessions().size();
        return Map.of(
                "totalOrganizations", orgs.size(),
                "pendingActivationOrganizations", pendingOrgs,
                "activeOrganizations", activeOrgs,
                "suspendedOrganizations", suspendedOrgs,
                "activeSupportSessions", activeSupportSessions
        );
    }

    public Map<String, Object> getOrgAdminSummary(UUID tenantId, UUID adminId) {
        long activeEmployees = identityUserService.listByTenantId(tenantId).stream()
                .filter(u -> u.getStatus() == TenantUserStatus.ACTIVE).count();
        long activeDepartments = orgStructureService.listDepartments(tenantId).stream()
                .filter(d -> d.getStatus() == DepartmentStatus.ACTIVE).count();
        List<WorkflowInstance> instances = runtimeService.listInstances(tenantId, adminId,
                Set.of(com.flownexus.sharedkernel.security.RoleConstants.TENANT_ORG_ADMIN));
        long executed = instances.stream().filter(i -> i.getStatus() != InstanceStatus.DRAFT).count();
        long pendingApprovals = instances.stream().filter(i -> i.getStatus() == InstanceStatus.IN_PROGRESS).count();
        long pausedCount = instances.stream().filter(WorkflowInstance::isPausedDuringSuspension).count();

        return Map.of(
                "totalEmployees", activeEmployees,
                "departments", activeDepartments,
                "workflowsExecuted", executed,
                "pendingApprovals", pendingApprovals,
                "pausedInstances", pausedCount
        );
    }

    public Map<String, Object> getDeptManagerSummary(UUID tenantId, UUID managerId) {
        List<UUID> deptIds = identityUserService.findAuthorizedDepartmentIds(tenantId, managerId);
        if (deptIds.isEmpty()) {
            throw new org.springframework.security.access.AccessDeniedException("No authorized department scope for department manager dashboard");
        }
        UUID deptId = deptIds.get(0);
        List<WorkflowTask> queued = deptIds.stream()
                .flatMap(d -> runtimeService.listQueuedTasks(tenantId, d, null).stream())
                .toList();
        long breachedSlas = slaService.listTrackers(tenantId).stream()
                .filter(t -> t.getStatus() == SlaStatus.BREACHED).count();
        return Map.of(
                "departmentId", deptId.toString(),
                "queuedTasks", queued.size(),
                "slaBreachedCount", breachedSlas
        );
    }

    public Map<String, Object> getEmployeeSummary(UUID tenantId, UUID employeeId) {
        List<WorkflowInstance> mine = runtimeService.listInstances(tenantId, employeeId,
                Set.of(com.flownexus.sharedkernel.security.RoleConstants.TENANT_EMPLOYEE));
        long drafts = mine.stream().filter(i -> i.getStatus() == InstanceStatus.DRAFT).count();
        long inProgress = mine.stream().filter(i -> i.getStatus() == InstanceStatus.IN_PROGRESS).count();
        long completed = mine.stream().filter(i -> i.getStatus() == InstanceStatus.COMPLETED).count();
        long unreadNotifications = notificationService.listForUser(tenantId, employeeId).stream()
                .filter(n -> n.getReadAt() == null).count();

        return Map.of(
                "myDrafts", drafts,
                "myInProgress", inProgress,
                "myCompleted", completed,
                "unreadNotifications", unreadNotifications
        );
    }

    /**
     * Aggregated non-confidential management & operational telemetry for a single organization,
     * accessible exclusively by Platform Super Admins. Never exposes internal workflow payloads,
     * form data, task comments, or employee PII.
     */
    public Map<String, Object> getOrganizationManagementOverview(UUID idOrTenantId) {
        Organization org = platformOrgService.findByIdOrTenantId(idOrTenantId);
        UUID tenantId = org.getTenantId();

        // 1. Billing & Subscription
        OrganizationSubscription sub = billingService.findByTenantId(tenantId).orElse(null);
        List<BillingInvoice> invoices = billingService.listInvoicesForTenant(tenantId);
        Map<String, Object> billingMap = new LinkedHashMap<>();
        billingMap.put("planCode", sub != null ? sub.getPlanCode() : "UNCONFIGURED");
        billingMap.put("billingStatus", sub != null ? sub.getBillingStatus().name() : BillingStatus.PENDING_COMMERCIAL_MODEL.name());
        billingMap.put("externalCustomerRef", sub != null ? sub.getExternalCustomerRef() : null);
        billingMap.put("updatedAt", sub != null ? sub.getUpdatedAt() : null);
        billingMap.put("invoiceCount", invoices.size());
        if (!invoices.isEmpty()) {
            BillingInvoice latest = invoices.get(0);
            Map<String, Object> latestMap = new LinkedHashMap<>();
            latestMap.put("invoiceNumber", latest.getInvoiceNumber());
            latestMap.put("status", latest.getStatus());
            latestMap.put("currency", latest.getCurrency());
            latestMap.put("periodStart", latest.getPeriodStart());
            latestMap.put("periodEnd", latest.getPeriodEnd());
            billingMap.put("latestInvoice", latestMap);
        } else {
            billingMap.put("latestInvoice", null);
        }

        // 2. API / Platform Telemetry (aggregated audit activity counts, no internal payloads)
        Instant now = Instant.now();
        Instant dayAgo = now.minus(24, ChronoUnit.HOURS);
        Instant weekAgo = now.minus(7, ChronoUnit.DAYS);
        List<AuditEvent> tenantEvents = auditService.findTenantEvents(tenantId);
        long eventsLast24h = tenantEvents.stream().filter(e -> e.getOccurredAt() != null && !e.getOccurredAt().isBefore(dayAgo)).count();
        long eventsLast7d = tenantEvents.stream().filter(e -> e.getOccurredAt() != null && !e.getOccurredAt().isBefore(weekAgo)).count();
        long activeSupportSessions = supportAccessService.listForTenant(tenantId).stream()
                .filter(s -> s.getStatus() == SupportAccessStatus.ACTIVE).count();

        Map<String, Object> apiUsageMap = new LinkedHashMap<>();
        apiUsageMap.put("totalAuditEvents", tenantEvents.size());
        apiUsageMap.put("eventsLast24h", eventsLast24h);
        apiUsageMap.put("eventsLast7d", eventsLast7d);
        apiUsageMap.put("activeSupportSessions", activeSupportSessions);

        // 3. Users summary (counts only, no PII)
        List<TenantUser> users = identityUserService.listByTenantId(tenantId);
        long activeUsers = users.stream().filter(u -> u.getStatus() == TenantUserStatus.ACTIVE).count();
        long invitedUsers = users.stream().filter(u -> u.getStatus() == TenantUserStatus.INVITED).count();
        long deactivatedUsers = users.stream().filter(u -> u.getStatus() == TenantUserStatus.DEACTIVATED).count();

        Map<String, Object> usersMap = new LinkedHashMap<>();
        usersMap.put("totalUsers", users.size());
        usersMap.put("activeUsers", activeUsers);
        usersMap.put("invitedUsers", invitedUsers);
        usersMap.put("deactivatedUsers", deactivatedUsers);

        // 4. Workflows summary (open vs closed counts only)
        List<WorkflowInstance> instances = runtimeService.listAllInstancesForTelemetry(tenantId);
        long draftInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.DRAFT).count();
        long inProgressInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.IN_PROGRESS).count();
        long sentBackInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.SENT_BACK).count();
        long completedInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.COMPLETED).count();
        long rejectedInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.REJECTED).count();
        long cancelledInstances = instances.stream().filter(i -> i.getStatus() == InstanceStatus.CANCELLED).count();
        long pausedInstances = instances.stream().filter(WorkflowInstance::isPausedDuringSuspension).count();
        long openInstances = inProgressInstances + sentBackInstances;
        long closedInstances = completedInstances + rejectedInstances + cancelledInstances;
        long slaBreachedCount = slaService.listTrackers(tenantId).stream()
                .filter(t -> t.getStatus() == SlaStatus.BREACHED).count();

        Map<String, Object> workflowsMap = new LinkedHashMap<>();
        workflowsMap.put("totalInstances", instances.size());
        workflowsMap.put("draftInstances", draftInstances);
        workflowsMap.put("openInstances", openInstances);
        workflowsMap.put("inProgressInstances", inProgressInstances);
        workflowsMap.put("sentBackInstances", sentBackInstances);
        workflowsMap.put("closedInstances", closedInstances);
        workflowsMap.put("completedInstances", completedInstances);
        workflowsMap.put("rejectedInstances", rejectedInstances);
        workflowsMap.put("cancelledInstances", cancelledInstances);
        workflowsMap.put("pausedInstances", pausedInstances);
        workflowsMap.put("slaBreachedCount", slaBreachedCount);

        // 5. Departments & per-department workload
        List<Department> departments = orgStructureService.listDepartments(tenantId);
        List<WorkflowTask> tasks = runtimeService.listAllTasksForTelemetry(tenantId);
        List<Map<String, Object>> deptItems = departments.stream().map(dept -> {
            UUID deptId = dept.getId();
            long deptUsers = users.stream().filter(u -> deptId.equals(u.getPrimaryDepartmentId()) && u.getStatus() == TenantUserStatus.ACTIVE).count();
            List<WorkflowTask> deptTasks = tasks.stream().filter(t -> deptId.equals(t.getTargetDepartmentId())).toList();
            long queued = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.QUEUED).count();
            long claimed = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.CLAIMED).count();
            long sentBack = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.SENT_BACK).count();
            long completed = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count();
            long rejected = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.REJECTED).count();
            long cancelled = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.CANCELLED).count();
            long openTasks = queued + claimed;
            long closedTasks = completed + rejected + cancelled;

            Map<String, Object> dMap = new LinkedHashMap<>();
            dMap.put("departmentId", deptId);
            dMap.put("departmentName", dept.getName());
            dMap.put("status", dept.getStatus().name());
            dMap.put("activeUsers", deptUsers);
            dMap.put("openTasks", openTasks);
            dMap.put("queuedTasks", queued);
            dMap.put("claimedTasks", claimed);
            dMap.put("sentBackTasks", sentBack);
            dMap.put("closedTasks", closedTasks);
            dMap.put("completedTasks", completed);
            dMap.put("rejectedTasks", rejected);
            dMap.put("totalTasks", deptTasks.size());
            return dMap;
        }).toList();

        long activeDepts = departments.stream().filter(d -> d.getStatus() == DepartmentStatus.ACTIVE).count();
        long archivedDepts = departments.stream().filter(d -> d.getStatus() == DepartmentStatus.ARCHIVED).count();

        Map<String, Object> departmentsSummary = new LinkedHashMap<>();
        departmentsSummary.put("totalDepartments", departments.size());
        departmentsSummary.put("activeDepartments", activeDepts);
        departmentsSummary.put("archivedDepartments", archivedDepts);
        departmentsSummary.put("items", deptItems);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("organizationId", org.getId());
        result.put("tenantId", tenantId);
        result.put("orgCode", org.getOrgCode());
        result.put("name", org.getName());
        result.put("status", org.getStatus().name());
        result.put("billing", billingMap);
        result.put("apiUsage", apiUsageMap);
        result.put("users", usersMap);
        result.put("workflows", workflowsMap);
        result.put("departments", departmentsSummary);
        return result;
    }

    /**
     * Department Portal data: teams, department employees with their active/completed task counts,
     * remaining workload tasks, and associated workflows.
     */
    public Map<String, Object> getDepartmentPortal(UUID tenantId, UUID actorId, Set<String> actorRoles, UUID departmentId) {
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin) {
            List<UUID> authorized = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (!authorized.contains(departmentId)) {
                throw new AccessDeniedException("You do not have access to this department portal.");
            }
        }

        Department dept = orgStructureService.getDepartment(tenantId, departmentId);
        List<Team> teams = orgStructureService.listActiveTeamsByDepartment(tenantId, departmentId);

        List<TenantUser> allUsers = identityUserService.listByTenantId(tenantId);
        Map<UUID, String> userNames = allUsers.stream()
                .collect(Collectors.toMap(TenantUser::getId, TenantUser::getDisplayName, (a, b) -> a));
        List<TenantUser> deptEmployees = allUsers.stream()
                .filter(u -> departmentId.equals(u.getPrimaryDepartmentId()))
                .toList();

        List<WorkflowTask> deptTasks = runtimeService.listAllTasksForTelemetry(tenantId).stream()
                .filter(t -> departmentId.equals(t.getTargetDepartmentId()))
                .toList();

        long queued = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.QUEUED).count();
        long claimed = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.CLAIMED).count();
        long sentBack = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.SENT_BACK).count();
        long completed = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count();
        long rejected = deptTasks.stream().filter(t -> t.getStatus() == TaskStatus.REJECTED).count();

        List<Map<String, Object>> employeeRows = deptEmployees.stream().map(emp -> {
            List<WorkflowTask> empTasks = deptTasks.stream()
                    .filter(t -> emp.getId().equals(t.getAssigneeId()))
                    .toList();
            long empOpen = empTasks.stream()
                    .filter(t -> t.getStatus() == TaskStatus.CLAIMED || t.getStatus() == TaskStatus.QUEUED || t.getStatus() == TaskStatus.SENT_BACK)
                    .count();
            long empDone = empTasks.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count();
            WorkflowTask currentTask = empTasks.stream()
                    .filter(t -> t.getStatus() == TaskStatus.CLAIMED)
                    .findFirst()
                    .orElse(null);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", emp.getId());
            m.put("userCode", emp.getUserCode());
            m.put("displayName", emp.getDisplayName());
            m.put("email", emp.getNormalizedEmail());
            m.put("status", emp.getStatus().name());
            m.put("teamId", emp.getPrimaryTeamId());
            m.put("designationId", emp.getDesignationId());
            m.put("openTasksCount", empOpen);
            m.put("completedTasksCount", empDone);
            m.put("currentTaskStatus", currentTask != null ? currentTask.getStatus().name() : null);
            m.put("currentInstanceId", currentTask != null ? currentTask.getInstanceId() : null);
            return m;
        }).toList();

        List<Map<String, Object>> taskRows = deptTasks.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("instanceId", t.getInstanceId());
            m.put("status", t.getStatus().name());
            m.put("targetRoleCode", t.getTargetRoleCode());
            m.put("assigneeId", t.getAssigneeId());
            m.put("assigneeName", t.getAssigneeId() != null ? userNames.getOrDefault(t.getAssigneeId(), "Assigned") : null);
            m.put("createdAt", t.getCreatedAt());
            m.put("claimedAt", t.getClaimedAt());
            m.put("completedAt", t.getCompletedAt());
            return m;
        }).toList();

        List<WorkflowDefinition> allWorkflows = workflowDefinitionService.listByTenant(tenantId);
        List<Map<String, Object>> deptWorkflows = allWorkflows.stream().filter(wf -> {
            if (departmentId.equals(wf.getDepartmentId())) {
                return true;
            }
            if (wf.getCurrentPublishedVersionId() != null) {
                List<WorkflowPhase> phases = workflowDefinitionService.listPhases(tenantId, wf.getCurrentPublishedVersionId());
                return phases.stream().anyMatch(p -> departmentId.equals(p.getTargetDepartmentId()));
            }
            return false;
        }).map(wf -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", wf.getId());
            m.put("name", wf.getName());
            m.put("description", wf.getDescription());
            m.put("status", wf.getStatus().name());
            m.put("departmentId", wf.getDepartmentId());
            m.put("currentPublishedVersionId", wf.getCurrentPublishedVersionId());
            m.put("createdAt", wf.getCreatedAt());
            return m;
        }).toList();

        Map<String, Object> deptMap = new LinkedHashMap<>();
        deptMap.put("id", dept.getId());
        deptMap.put("name", dept.getName());
        deptMap.put("status", dept.getStatus().name());
        deptMap.put("createdAt", dept.getCreatedAt());
        deptMap.put("updatedAt", dept.getUpdatedAt());

        List<Map<String, Object>> teamRows = teams.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("name", t.getName());
            m.put("status", t.getStatus().name());
            return m;
        }).toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalEmployees", deptEmployees.size());
        summary.put("activeEmployees", deptEmployees.stream().filter(u -> u.getStatus() == TenantUserStatus.ACTIVE).count());
        summary.put("totalTasks", deptTasks.size());
        summary.put("queuedTasks", queued);
        summary.put("claimedTasks", claimed);
        summary.put("sentBackTasks", sentBack);
        summary.put("remainingTasks", queued + claimed + sentBack);
        summary.put("completedTasks", completed);
        summary.put("rejectedTasks", rejected);
        summary.put("workflowsCount", deptWorkflows.size());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("department", deptMap);
        result.put("teams", teamRows);
        result.put("summary", summary);
        result.put("employees", employeeRows);
        result.put("tasks", taskRows);
        result.put("workflows", deptWorkflows);
        return result;
    }

    /**
     * Employee Detail & Performance Portal: real workflow counts, active/completed tasks,
     * average completion time, and tracked 30-day activity/attendance days from audit telemetry.
     */
    public Map<String, Object> getEmployeePortal(UUID tenantId, UUID actorId, Set<String> actorRoles, UUID employeeId) {
        TenantUser emp = identityUserService.findByIdAndTenantId(employeeId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found in organization"));

        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin && !actorId.equals(employeeId)) {
            List<UUID> authorized = identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);
            if (emp.getPrimaryDepartmentId() == null || !authorized.contains(emp.getPrimaryDepartmentId())) {
                throw new AccessDeniedException("You do not have access to this employee's portal.");
            }
        }

        List<WorkflowInstance> allInstances = runtimeService.listAllInstancesForTelemetry(tenantId);
        List<WorkflowInstance> requestedInstances = allInstances.stream()
                .filter(i -> employeeId.equals(i.getRequesterId()))
                .toList();

        List<WorkflowTask> assignedTasks = runtimeService.listAllTasksForTelemetry(tenantId).stream()
                .filter(t -> employeeId.equals(t.getAssigneeId()))
                .toList();

        List<WorkflowTask> activeTasks = assignedTasks.stream()
                .filter(t -> t.getStatus() == TaskStatus.CLAIMED || t.getStatus() == TaskStatus.QUEUED || t.getStatus() == TaskStatus.SENT_BACK)
                .toList();
        List<WorkflowTask> completedTasks = assignedTasks.stream()
                .filter(t -> t.getStatus() == TaskStatus.COMPLETED)
                .toList();
        long rejectedTasksCount = assignedTasks.stream()
                .filter(t -> t.getStatus() == TaskStatus.REJECTED)
                .count();

        List<Long> completionDurationsMin = completedTasks.stream()
                .filter(t -> t.getClaimedAt() != null && t.getCompletedAt() != null)
                .map(t -> Math.max(0L, ChronoUnit.MINUTES.between(t.getClaimedAt(), t.getCompletedAt())))
                .toList();
        Double avgCompletionMinutes = completionDurationsMin.isEmpty()
                ? null
                : completionDurationsMin.stream().mapToLong(Long::longValue).average().orElse(0.0);

        Instant now = Instant.now();
        Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
        List<AuditEvent> employeeEvents = auditService.findTenantScopedEvents(tenantId).stream()
                .filter(e -> employeeId.equals(e.getActorId()))
                .toList();
        long activeDaysLast30 = employeeEvents.stream()
                .map(AuditEvent::getOccurredAt)
                .filter(Objects::nonNull)
                .filter(ts -> !ts.isBefore(thirtyDaysAgo))
                .map(ts -> LocalDate.ofInstant(ts, ZoneOffset.UTC))
                .distinct()
                .count();
        Instant lastActiveAt = employeeEvents.stream()
                .map(AuditEvent::getOccurredAt)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);

        Map<String, Object> empMap = new LinkedHashMap<>();
        empMap.put("id", emp.getId());
        empMap.put("userCode", emp.getUserCode());
        empMap.put("displayName", emp.getDisplayName());
        empMap.put("email", emp.getNormalizedEmail());
        empMap.put("status", emp.getStatus().name());
        empMap.put("primaryDepartmentId", emp.getPrimaryDepartmentId());
        empMap.put("primaryTeamId", emp.getPrimaryTeamId());
        empMap.put("designationId", emp.getDesignationId());
        empMap.put("emailVerified", emp.isEmailVerified());
        empMap.put("createdAt", emp.getCreatedAt());
        empMap.put("updatedAt", emp.getUpdatedAt());

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("workflowsRequested", requestedInstances.size());
        metrics.put("workflowsCompleted", requestedInstances.stream().filter(i -> i.getStatus() == InstanceStatus.COMPLETED).count());
        metrics.put("workflowsInProgress", requestedInstances.stream().filter(i -> i.getStatus() == InstanceStatus.IN_PROGRESS || i.getStatus() == InstanceStatus.SENT_BACK).count());
        metrics.put("tasksAssignedTotal", assignedTasks.size());
        metrics.put("tasksActive", activeTasks.size());
        metrics.put("tasksCompleted", completedTasks.size());
        metrics.put("tasksRejected", rejectedTasksCount);
        metrics.put("avgCompletionMinutes", avgCompletionMinutes);
        metrics.put("activeDaysLast30", activeDaysLast30);
        metrics.put("lastActiveAt", lastActiveAt);
        metrics.put("totalTrackedEvents", employeeEvents.size());

        List<Map<String, Object>> currentTaskRows = activeTasks.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("instanceId", t.getInstanceId());
            m.put("targetDepartmentId", t.getTargetDepartmentId());
            m.put("targetRoleCode", t.getTargetRoleCode());
            m.put("status", t.getStatus().name());
            m.put("claimedAt", t.getClaimedAt());
            m.put("createdAt", t.getCreatedAt());
            return m;
        }).toList();

        List<Map<String, Object>> recentCompletedRows = completedTasks.stream().limit(10).map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("instanceId", t.getInstanceId());
            m.put("status", t.getStatus().name());
            m.put("claimedAt", t.getClaimedAt());
            m.put("completedAt", t.getCompletedAt());
            return m;
        }).toList();

        List<Map<String, Object>> recentActivityRows = employeeEvents.stream().limit(15).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("action", e.getAction());
            m.put("entityType", e.getEntityType());
            m.put("occurredAt", e.getOccurredAt());
            return m;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("employee", empMap);
        result.put("metrics", metrics);
        result.put("currentTasks", currentTaskRows);
        result.put("recentCompletedTasks", recentCompletedRows);
        result.put("recentActivity", recentActivityRows);
        return result;
    }

    /**
     * Real 7-day Department / Task Completion Performance Series (Phase 2 Cleanup).
     * Aggregates daily WorkflowTask created vs completed counts in the organization's timezone,
     * scoped to authorized departments when called by a Dept Manager.
     */
    public Map<String, Object> getDepartmentPerformanceSeries(UUID tenantId, UUID actorId, Set<String> actorRoles) {
        String tzId = platformOrgService.findByTenantId(tenantId)
                .map(Organization::getTimezone)
                .filter(tz -> tz != null && !tz.isBlank())
                .orElse("UTC");
        java.time.ZoneId zone;
        try {
            zone = java.time.ZoneId.of(tzId);
        } catch (Exception ex) {
            zone = ZoneOffset.UTC;
        }

        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        List<UUID> authorizedDepts = isOrgAdmin
                ? List.of()
                : identityUserService.findAuthorizedDepartmentIds(tenantId, actorId);

        List<WorkflowTask> tasks = runtimeService.listAllTasksForTelemetry(tenantId).stream()
                .filter(t -> isOrgAdmin || (t.getTargetDepartmentId() != null && authorizedDepts.contains(t.getTargetDepartmentId())))
                .toList();

        LocalDate today = LocalDate.now(zone);
        List<LocalDate> window = new java.util.ArrayList<>(7);
        for (int i = 6; i >= 0; i--) {
            window.add(today.minusDays(i));
        }

        Map<LocalDate, Long> createdByDay = new LinkedHashMap<>();
        Map<LocalDate, Long> completedByDay = new LinkedHashMap<>();
        for (LocalDate d : window) {
            createdByDay.put(d, 0L);
            completedByDay.put(d, 0L);
        }

        for (WorkflowTask t : tasks) {
            if (t.getCreatedAt() != null) {
                LocalDate cd = t.getCreatedAt().atZone(zone).toLocalDate();
                if (createdByDay.containsKey(cd)) {
                    createdByDay.put(cd, createdByDay.get(cd) + 1L);
                }
            }
            if (t.getCompletedAt() != null) {
                LocalDate pd = t.getCompletedAt().atZone(zone).toLocalDate();
                if (completedByDay.containsKey(pd)) {
                    completedByDay.put(pd, completedByDay.get(pd) + 1L);
                }
            }
        }

        List<Map<String, Object>> days = new java.util.ArrayList<>(7);
        for (LocalDate d : window) {
            long created = createdByDay.getOrDefault(d, 0L);
            long completed = completedByDay.getOrDefault(d, 0L);
            int rate = (created == 0L && completed == 0L)
                    ? 0
                    : (int) Math.min(100L, Math.round((completed * 100.0) / Math.max(1L, Math.max(created, completed))));
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("date", d.toString());
            pt.put("dayLabel", d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH));
            pt.put("createdCount", created);
            pt.put("completedCount", completed);
            pt.put("completionRate", rate);
            days.add(pt);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("timezone", zone.getId());
        response.put("metricDefinition", "Daily completed WorkflowTasks as % of max(created, completed) in tenant timezone");
        response.put("days", days);
        return response;
    }
}
