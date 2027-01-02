package com.flownexus.modules.dashboards.api;

import com.flownexus.modules.dashboards.application.DashboardService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/api/platform/dashboard/summary")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> superAdminSummary() {
        return ResponseEntity.ok(service.getSuperAdminSummary());
    }

    @GetMapping("/api/platform/organizations/{id}/management-overview")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> organizationManagementOverview(@PathVariable UUID id) {
        return ResponseEntity.ok(service.getOrganizationManagementOverview(id));
    }

    @GetMapping("/api/dashboard/org-admin")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<Map<String, Object>> orgAdminSummary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.getOrgAdminSummary(principal.tenantId(), principal.actorId()));
    }

    @GetMapping("/api/dashboard/org-admin/performance-series")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and (hasAuthority('ROLE_TENANT_ORG_ADMIN') or hasAuthority('ROLE_TENANT_DEPT_MANAGER'))")
    public ResponseEntity<Map<String, Object>> orgPerformanceSeries(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.getDepartmentPerformanceSeries(
                principal.tenantId(), principal.actorId(), principal.roles()));
    }

    @GetMapping("/api/dashboard/dept-manager")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_DEPT_MANAGER')")
    public ResponseEntity<Map<String, Object>> deptManagerSummary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.getDeptManagerSummary(principal.tenantId(), principal.actorId()));
    }

    @GetMapping("/api/dashboard/employee")
    @PreAuthorize("hasAuthority('SCOPE_TENANT')")
    public ResponseEntity<Map<String, Object>> employeeSummary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.getEmployeeSummary(principal.tenantId(), principal.actorId()));
    }

    @GetMapping("/api/dashboard/departments/{departmentId}/portal")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and (hasAuthority('ROLE_TENANT_ORG_ADMIN') or hasAuthority('ROLE_TENANT_DEPT_MANAGER'))")
    public ResponseEntity<Map<String, Object>> departmentPortal(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID departmentId) {
        return ResponseEntity.ok(service.getDepartmentPortal(
                principal.tenantId(), principal.actorId(), principal.roles(), departmentId));
    }

    @GetMapping("/api/dashboard/employees/{employeeId}/portal")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and (hasAuthority('ROLE_TENANT_ORG_ADMIN') or hasAuthority('ROLE_TENANT_DEPT_MANAGER'))")
    public ResponseEntity<Map<String, Object>> employeePortal(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID employeeId) {
        return ResponseEntity.ok(service.getEmployeePortal(
                principal.tenantId(), principal.actorId(), principal.roles(), employeeId));
    }
}
