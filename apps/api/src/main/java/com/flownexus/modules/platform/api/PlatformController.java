package com.flownexus.modules.platform.api;

import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/platform")
public class PlatformController {

    private final PlatformOrganizationService platformOrganizationService;

    public PlatformController(PlatformOrganizationService platformOrganizationService) {
        this.platformOrganizationService = platformOrganizationService;
    }

    @GetMapping("/health")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public Map<String, Object> platformHealth() {
        TenantContext.requirePlatformPrincipal();
        return Map.of("status", "UP", "scope", "PLATFORM");
    }

    @PostMapping("/organizations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public OrganizationSummary createOrganization(@Valid @RequestBody CreateOrganizationRequest request) {
        var actor = TenantContext.requirePlatformPrincipal();
        return OrganizationSummary.from(platformOrganizationService.createOrganization(request.name(), actor));
    }

    @PostMapping("/organizations/{tenantId}/suspend")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public OrganizationSummary suspendOrganization(
            @PathVariable UUID tenantId,
            @RequestBody(required = false) ReasonRequest request
    ) {
        var actor = TenantContext.requirePlatformPrincipal();
        String reason = request == null ? null : request.reason();
        return OrganizationSummary.from(platformOrganizationService.suspendOrganization(tenantId, reason, actor));
    }

    @PostMapping("/organizations/{tenantId}/activate")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public OrganizationSummary activateOrganization(
            @PathVariable UUID tenantId,
            @RequestBody(required = false) ReasonRequest request
    ) {
        var actor = TenantContext.requirePlatformPrincipal();
        String reason = request == null ? null : request.reason();
        return OrganizationSummary.from(platformOrganizationService.activateOrganization(tenantId, reason, actor));
    }

    public record CreateOrganizationRequest(@NotBlank String name) {}

    public record ReasonRequest(String reason) {}

    public record OrganizationSummary(UUID id, UUID tenantId, String orgCode, String name, String status) {
        static OrganizationSummary from(Organization org) {
            return new OrganizationSummary(org.getId(), org.getTenantId(), org.getOrgCode(), org.getName(), org.getStatus().name());
        }
    }
}
