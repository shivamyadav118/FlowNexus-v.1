package com.flownexus.modules.organization.api;

import com.flownexus.modules.organization.application.StructureCatalogService;
import com.flownexus.modules.organization.domain.Branch;
import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.Location;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class StructureCatalogController {

    private final StructureCatalogService service;

    public StructureCatalogController(StructureCatalogService service) {
        this.service = service;
    }

    // ── Business Units ───────────────────────────────────────────────────────

    @GetMapping("/business-units")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<BusinessUnitResponse> listBusinessUnits(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return service.listBusinessUnits(TenantContext.requireTenantId(), includeArchived)
                .stream().map(BusinessUnitResponse::from).toList();
    }

    @GetMapping("/business-units/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public BusinessUnitResponse getBusinessUnit(@PathVariable UUID id) {
        return BusinessUnitResponse.from(service.getBusinessUnit(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/business-units")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BusinessUnitResponse createBusinessUnit(@Valid @RequestBody CatalogCreateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BusinessUnitResponse.from(service.createBusinessUnit(
                principal.tenantId(), principal.organizationId(), req.code(), req.name(), req.description(), principal));
    }

    @PatchMapping("/business-units/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BusinessUnitResponse updateBusinessUnit(@PathVariable UUID id, @RequestBody CatalogUpdateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BusinessUnitResponse.from(service.updateBusinessUnit(
                principal.tenantId(), id, req.name(), req.description(), principal));
    }

    @PostMapping("/business-units/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BusinessUnitResponse archiveBusinessUnit(@PathVariable UUID id, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BusinessUnitResponse.from(service.archiveBusinessUnit(
                principal.tenantId(), id, req == null ? null : req.reason(), principal));
    }

    // ── Branches ─────────────────────────────────────────────────────────────

    @GetMapping("/branches")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<BranchResponse> listBranches(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return service.listBranches(TenantContext.requireTenantId(), includeArchived)
                .stream().map(BranchResponse::from).toList();
    }

    @GetMapping("/branches/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public BranchResponse getBranch(@PathVariable UUID id) {
        return BranchResponse.from(service.getBranch(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/branches")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BranchResponse createBranch(@Valid @RequestBody CatalogCreateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BranchResponse.from(service.createBranch(
                principal.tenantId(), principal.organizationId(), req.code(), req.name(), req.description(), principal));
    }

    @PatchMapping("/branches/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BranchResponse updateBranch(@PathVariable UUID id, @RequestBody CatalogUpdateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BranchResponse.from(service.updateBranch(
                principal.tenantId(), id, req.name(), req.description(), principal));
    }

    @PostMapping("/branches/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BranchResponse archiveBranch(@PathVariable UUID id, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BranchResponse.from(service.archiveBranch(
                principal.tenantId(), id, req == null ? null : req.reason(), principal));
    }

    // ── Locations ────────────────────────────────────────────────────────────

    @GetMapping("/locations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<LocationResponse> listLocations(
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(required = false) UUID branchId
    ) {
        return service.listLocations(TenantContext.requireTenantId(), includeArchived, branchId)
                .stream().map(LocationResponse::from).toList();
    }

    @GetMapping("/locations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public LocationResponse getLocation(@PathVariable UUID id) {
        return LocationResponse.from(service.getLocation(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public LocationResponse createLocation(@Valid @RequestBody LocationCreateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return LocationResponse.from(service.createLocation(
                principal.tenantId(), principal.organizationId(), req.branchId(), req.code(), req.name(),
                req.description(), req.addressLine(), req.city(), req.stateRegion(), req.country(),
                req.timezone(), principal));
    }

    @PatchMapping("/locations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public LocationResponse updateLocation(@PathVariable UUID id, @RequestBody LocationUpdateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return LocationResponse.from(service.updateLocation(
                principal.tenantId(), id, req.branchId(), Boolean.TRUE.equals(req.updateBranch()),
                req.name(), req.description(), req.addressLine(), req.city(), req.stateRegion(),
                req.country(), req.timezone(), principal));
    }

    @PostMapping("/locations/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public LocationResponse archiveLocation(@PathVariable UUID id, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return LocationResponse.from(service.archiveLocation(
                principal.tenantId(), id, req == null ? null : req.reason(), principal));
    }

    // ── Department-Location M:N ──────────────────────────────────────────────

    @GetMapping("/departments/{id}/locations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<LocationResponse> listDepartmentLocations(@PathVariable UUID id) {
        return service.listDepartmentLocations(TenantContext.requireTenantId(), id)
                .stream().map(LocationResponse::from).toList();
    }

    @PutMapping("/departments/{id}/locations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<LocationResponse> replaceDepartmentLocations(@PathVariable UUID id, @RequestBody DepartmentLocationsRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.replaceDepartmentLocations(principal.tenantId(), id, req.locationIds(), principal)
                .stream().map(LocationResponse::from).toList();
    }

    // ── DTOs ─────────────────────────────────────────────────────────────────

    public record CatalogCreateRequest(@NotBlank String code, @NotBlank String name, String description) {}
    public record CatalogUpdateRequest(String name, String description) {}
    public record ReasonRequest(String reason) {}
    public record LocationCreateRequest(
            UUID branchId, @NotBlank String code, @NotBlank String name, String description,
            String addressLine, String city, String stateRegion, String country, String timezone
    ) {}
    public record LocationUpdateRequest(
            UUID branchId, Boolean updateBranch, String name, String description,
            String addressLine, String city, String stateRegion, String country, String timezone
    ) {}
    public record DepartmentLocationsRequest(List<UUID> locationIds) {}

    public record BusinessUnitResponse(UUID id, UUID tenantId, String code, String name, String description, String status, Instant createdAt, Instant updatedAt) {
        static BusinessUnitResponse from(BusinessUnit b) {
            return new BusinessUnitResponse(b.getId(), b.getTenantId(), b.getCode(), b.getName(), b.getDescription(), b.getStatus().name(), b.getCreatedAt(), b.getUpdatedAt());
        }
    }

    public record BranchResponse(UUID id, UUID tenantId, String code, String name, String description, String status, Instant createdAt, Instant updatedAt) {
        static BranchResponse from(Branch b) {
            return new BranchResponse(b.getId(), b.getTenantId(), b.getCode(), b.getName(), b.getDescription(), b.getStatus().name(), b.getCreatedAt(), b.getUpdatedAt());
        }
    }

    public record LocationResponse(UUID id, UUID tenantId, UUID branchId, String code, String name, String description, String addressLine, String city, String stateRegion, String country, String timezone, String status) {
        public static LocationResponse from(Location l) {
            return new LocationResponse(l.getId(), l.getTenantId(), l.getBranchId(), l.getCode(), l.getName(), l.getDescription(), l.getAddressLine(), l.getCity(), l.getStateRegion(), l.getCountry(), l.getTimezone(), l.getStatus().name());
        }
    }
}
