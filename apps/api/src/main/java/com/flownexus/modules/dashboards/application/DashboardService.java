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
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.application.SupportAccessService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.SupportAccessStatus;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.TaskStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final PlatformOrganizationService platformOrgService;
    private final SupportAccessService supportAccessService;
    private final IdentityUserService identityUserService;
    private final OrganizationStructureService orgStructureService;
    private final WorkflowRuntimeService runtimeService;
    private final SlaService slaService;
    private final NotificationService notificationService;
    private final BillingService billingService;
    private final AuditService auditService;

    public DashboardService(PlatformOrganizationService platformOrgService,
                            SupportAccessService supportAccessService,
                            IdentityUserService identityUserService,
                            OrganizationStructureService orgStructureService,
                            WorkflowRuntimeService runtimeService,
                            SlaService slaService,
                            NotificationService notificationService,
                            BillingService billingService,
                            AuditService auditService) {
        this.platformOrgService = platformOrgService;
        this.supportAccessService = supportAccessService;
        this.identityUserService = identityUserService;
        this.orgStructureService = orgStructureService;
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
}
