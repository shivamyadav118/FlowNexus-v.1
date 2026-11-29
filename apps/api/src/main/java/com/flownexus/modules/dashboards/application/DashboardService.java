package com.flownexus.modules.dashboards.application;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.application.SupportAccessService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public DashboardService(PlatformOrganizationService platformOrgService,
                            SupportAccessService supportAccessService,
                            IdentityUserService identityUserService,
                            OrganizationStructureService orgStructureService,
                            WorkflowRuntimeService runtimeService,
                            SlaService slaService,
                            NotificationService notificationService) {
        this.platformOrgService = platformOrgService;
        this.supportAccessService = supportAccessService;
        this.identityUserService = identityUserService;
        this.orgStructureService = orgStructureService;
        this.runtimeService = runtimeService;
        this.slaService = slaService;
        this.notificationService = notificationService;
    }

    public Map<String, Object> getSuperAdminSummary() {
        List<Organization> orgs = platformOrgService.listAllOrganizations();
        long activeOrgs = orgs.stream().filter(o -> o.getStatus() == OrganizationStatus.ACTIVE).count();
        long suspendedOrgs = orgs.stream().filter(o -> o.getStatus() == OrganizationStatus.SUSPENDED).count();
        long activeSupportSessions = supportAccessService.listActiveSessions().size();
        return Map.of(
                "totalOrganizations", orgs.size(),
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
        UUID deptId = identityUserService.findByIdAndTenantId(managerId, tenantId)
                .map(TenantUser::getPrimaryDepartmentId)
                .orElse(null);
        List<WorkflowTask> queued = runtimeService.listQueuedTasks(tenantId, deptId, null);
        long breachedSlas = slaService.listTrackers(tenantId).stream()
                .filter(t -> t.getStatus() == SlaStatus.BREACHED).count();
        return Map.of(
                "departmentId", deptId != null ? deptId.toString() : "",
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
}
