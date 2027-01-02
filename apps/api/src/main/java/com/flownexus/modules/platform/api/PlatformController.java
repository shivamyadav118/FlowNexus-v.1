package com.flownexus.modules.platform.api;

import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.application.PlatformOrganizationService.CreateOrganizationCommand;
import com.flownexus.modules.platform.application.PlatformOrganizationService.CreatedOrganizationResult;
import com.flownexus.modules.platform.application.PlatformOrganizationService.OrganizationDetail;
import com.flownexus.modules.platform.application.PlatformOrganizationService.ResendActivationResult;
import com.flownexus.modules.platform.application.PlatformOrganizationService.UpdateOrganizationProfileCommand;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationActivationToken;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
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

    @GetMapping("/organizations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public Page<OrganizationSummary> listOrganizations(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) OrganizationStatus status,
            @RequestParam(required = false) String industry,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        TenantContext.requirePlatformPrincipal();
        return platformOrganizationService.listOrganizations(search, status, industry, pageable)
                .map(OrganizationSummary::from);
    }

    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public CreatedOrganizationResponse createOrganization(@Valid @RequestBody CreateOrganizationRequest request) {
        var actor = TenantContext.requirePlatformPrincipal();
        CreatedOrganizationResult result = platformOrganizationService.createOrganization(
                new CreateOrganizationCommand(
                        request.name(),
                        request.legalName(),
                        request.industry(),
                        request.country(),
                        request.timezone(),
                        request.contactEmail(),
                        request.adminEmail(),
                        request.adminDisplayName(),
                        request.invitationExpiryHours()
                ),
                actor
        );
        return CreatedOrganizationResponse.from(result);
    }

    @GetMapping("/organizations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public OrganizationDetailResponse getOrganization(@PathVariable UUID id) {
        TenantContext.requirePlatformPrincipal();
        return OrganizationDetailResponse.from(platformOrganizationService.getOrganizationDetail(id));
    }

    @PatchMapping("/organizations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public OrganizationDetailResponse updateOrganizationProfile(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationProfileRequest request
    ) {
        var actor = TenantContext.requirePlatformPrincipal();
        OrganizationDetail detail = platformOrganizationService.updateOrganizationProfile(
                id,
                new UpdateOrganizationProfileCommand(
                        request.name(),
                        request.legalName(),
                        request.industry(),
                        request.country(),
                        request.timezone(),
                        request.contactEmail(),
                        request.adminEmail(),
                        request.adminDisplayName(),
                        request.invitationExpiryHours()
                ),
                actor
        );
        return OrganizationDetailResponse.from(detail);
    }

    @PostMapping("/organizations/{tenantId}/resend-activation")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public ResendActivationResponse resendActivation(@PathVariable UUID tenantId) {
        var actor = TenantContext.requirePlatformPrincipal();
        ResendActivationResult result = platformOrganizationService.resendActivation(tenantId, actor);
        return new ResendActivationResponse(
                result.tenantId(),
                result.organizationId(),
                result.adminEmail(),
                result.expiresAt(),
                result.emailDispatched()
        );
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

    @PostMapping("/organizations/{tenantId}/admin-password")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public AdminPasswordUpdateResponse setPrimaryAdminPassword(
            @PathVariable UUID tenantId,
            @Valid @RequestBody SetAdminPasswordRequest request
    ) {
        var actor = TenantContext.requirePlatformPrincipal();
        var result = platformOrganizationService.setPrimaryAdminPassword(tenantId, request.newPassword(), actor);
        return new AdminPasswordUpdateResponse(
                result.tenantId(),
                result.organizationId(),
                result.adminUserCode(),
                result.adminEmail(),
                result.updatedAt()
        );
    }

    public record CreateOrganizationRequest(
            @NotBlank @Size(max = 255) String name,
            @Size(max = 255) String legalName,
            @Size(max = 120) String industry,
            @Size(max = 100) String country,
            @Size(max = 64) String timezone,
            @Email @Size(max = 255) String contactEmail,
            @NotBlank @Email @Size(max = 255) String adminEmail,
            @NotBlank @Size(max = 200) String adminDisplayName,
            @Min(1) @Max(720) Integer invitationExpiryHours
    ) {}

    public record UpdateOrganizationProfileRequest(
            @Size(max = 255) String name,
            @Size(max = 255) String legalName,
            @Size(max = 120) String industry,
            @Size(max = 100) String country,
            @Size(max = 64) String timezone,
            @Email @Size(max = 255) String contactEmail,
            @Email @Size(max = 255) String adminEmail,
            @Size(max = 200) String adminDisplayName,
            @Min(1) @Max(720) Integer invitationExpiryHours
    ) {}

    public record ReasonRequest(String reason) {}

    public record SetAdminPasswordRequest(@NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record AdminPasswordUpdateResponse(
            UUID tenantId,
            UUID organizationId,
            String adminUserCode,
            String adminEmail,
            Instant updatedAt
    ) {}

    public record OrganizationSummary(
            UUID id,
            UUID tenantId,
            String orgCode,
            String name,
            String legalName,
            String industry,
            String country,
            String timezone,
            String contactEmail,
            String status,
            Instant activatedAt,
            Instant createdAt
    ) {
        static OrganizationSummary from(Organization org) {
            return new OrganizationSummary(
                    org.getId(),
                    org.getTenantId(),
                    org.getOrgCode(),
                    org.getName(),
                    org.getLegalName(),
                    org.getIndustry(),
                    org.getCountry(),
                    org.getTimezone(),
                    org.getContactEmail(),
                    org.getStatus().name(),
                    org.getActivatedAt(),
                    org.getCreatedAt()
            );
        }
    }

    public record CreatedOrganizationResponse(
            UUID id,
            UUID tenantId,
            String orgCode,
            String name,
            String legalName,
            String industry,
            String country,
            String timezone,
            String contactEmail,
            String status,
            int invitationExpiryHours,
            String adminEmail,
            Instant activationExpiresAt,
            boolean emailDispatched,
            Instant createdAt
    ) {
        static CreatedOrganizationResponse from(CreatedOrganizationResult result) {
            Organization org = result.organization();
            return new CreatedOrganizationResponse(
                    org.getId(),
                    org.getTenantId(),
                    org.getOrgCode(),
                    org.getName(),
                    org.getLegalName(),
                    org.getIndustry(),
                    org.getCountry(),
                    org.getTimezone(),
                    org.getContactEmail(),
                    org.getStatus().name(),
                    result.invitationExpiryHours(),
                    result.adminEmail(),
                    result.activationExpiresAt(),
                    result.emailDispatched(),
                    org.getCreatedAt()
            );
        }
    }

    public record ActivationMetadata(
            String adminEmail,
            String adminDisplayName,
            String status,
            Instant expiresAt,
            Instant usedAt,
            Instant createdAt
    ) {
        static ActivationMetadata from(OrganizationActivationToken token) {
            if (token == null) {
                return null;
            }
            return new ActivationMetadata(
                    token.getNormalizedEmail(),
                    token.getDisplayName(),
                    token.getStatus().name(),
                    token.getExpiresAt(),
                    token.getUsedAt(),
                    token.getCreatedAt()
            );
        }
    }

    public record OrganizationDetailResponse(
            UUID id,
            UUID tenantId,
            String orgCode,
            String name,
            String legalName,
            String industry,
            String country,
            String timezone,
            String contactEmail,
            String status,
            int invitationExpiryHours,
            String adminEmail,
            String adminDisplayName,
            String adminUserCode,
            Instant activatedAt,
            Instant createdAt,
            Instant updatedAt,
            ActivationMetadata activation
    ) {
        static OrganizationDetailResponse from(OrganizationDetail detail) {
            Organization org = detail.organization();
            return new OrganizationDetailResponse(
                    org.getId(),
                    org.getTenantId(),
                    org.getOrgCode(),
                    org.getName(),
                    org.getLegalName(),
                    org.getIndustry(),
                    org.getCountry(),
                    org.getTimezone(),
                    org.getContactEmail(),
                    org.getStatus().name(),
                    detail.invitationExpiryHours(),
                    detail.adminEmail(),
                    detail.adminDisplayName(),
                    detail.adminUserCode(),
                    org.getActivatedAt(),
                    org.getCreatedAt(),
                    org.getUpdatedAt(),
                    ActivationMetadata.from(detail.latestActivationToken())
            );
        }
    }

    public record ResendActivationResponse(
            UUID tenantId,
            UUID organizationId,
            String adminEmail,
            Instant expiresAt,
            boolean emailDispatched
    ) {}
}
