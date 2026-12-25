package com.flownexus.modules.organization.api;

import com.flownexus.modules.organization.application.DesignationService;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.sharedkernel.security.EmployeeDesignationSnapshot;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DesignationController {

    private final DesignationService designationService;

    public DesignationController(DesignationService designationService) {
        this.designationService = designationService;
    }

    @GetMapping("/designations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public Page<DesignationResponse> listDesignations(
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        return designationService.listDesignations(TenantContext.requireTenantId(), includeArchived, page, size)
                .map(DesignationResponse::from);
    }

    @GetMapping("/designations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public DesignationResponse getDesignation(@PathVariable UUID id) {
        return DesignationResponse.from(designationService.getDesignation(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/designations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DesignationResponse createDesignation(@Valid @RequestBody CreateDesignationRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DesignationResponse.from(designationService.createDesignation(
                principal.tenantId(),
                principal.organizationId(),
                req.code(),
                req.name(),
                req.description(),
                req.levelOrder(),
                principal
        ));
    }

    @PatchMapping("/designations/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DesignationResponse updateDesignation(@PathVariable UUID id, @Valid @RequestBody UpdateDesignationRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DesignationResponse.from(designationService.updateDesignation(
                principal.tenantId(),
                principal.organizationId(),
                id,
                req.name(),
                req.description(),
                req.levelOrder(),
                principal
        ));
    }

    @PostMapping("/designations/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DesignationResponse archiveDesignation(@PathVariable UUID id, @RequestBody(required = false) ArchiveRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DesignationResponse.from(designationService.archiveDesignation(
                principal.tenantId(),
                principal.organizationId(),
                id,
                req == null ? null : req.reason(),
                principal
        ));
    }

    @PutMapping("/employees/{userId}/designation")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public EmployeeDesignationResponse assignEmployeeDesignation(
            @PathVariable UUID userId,
            @RequestBody(required = false) AssignDesignationRequest req
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        UUID designationId = req == null ? null : req.designationId();
        String reason = req == null ? null : req.reason();
        return EmployeeDesignationResponse.from(designationService.assignEmployeeDesignation(
                principal.tenantId(),
                principal.organizationId(),
                userId,
                designationId,
                reason,
                principal
        ));
    }

    @GetMapping("/employees/{userId}/designation-history")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public Page<DesignationHistoryResponse> getEmployeeDesignationHistory(
            @PathVariable UUID userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return designationService.getEmployeeDesignationHistory(principal.tenantId(), userId, page, size, principal)
                .map(DesignationHistoryResponse::from);
    }

    public record CreateDesignationRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @Min(0) int levelOrder
    ) {}

    public record UpdateDesignationRequest(
            @NotBlank String name,
            String description,
            @Min(0) int levelOrder
    ) {}

    public record ArchiveRequest(String reason) {}

    public record AssignDesignationRequest(UUID designationId, String reason) {}

    public record DesignationResponse(
            UUID id,
            UUID tenantId,
            String code,
            String name,
            String description,
            int levelOrder,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
        static DesignationResponse from(Designation d) {
            return new DesignationResponse(
                    d.getId(), d.getTenantId(), d.getCode(), d.getName(),
                    d.getDescription(), d.getLevelOrder(), d.getStatus().name(),
                    d.getCreatedAt(), d.getUpdatedAt()
            );
        }
    }

    public record EmployeeDesignationResponse(
            UUID userId,
            UUID tenantId,
            UUID designationId,
            boolean active
    ) {
        static EmployeeDesignationResponse from(EmployeeDesignationSnapshot s) {
            return new EmployeeDesignationResponse(s.userId(), s.tenantId(), s.currentDesignationId(), s.active());
        }
    }

    public record DesignationHistoryResponse(
            UUID id,
            UUID userId,
            UUID designationId,
            Instant validFrom,
            Instant validTo,
            UUID changedBy,
            String reason
    ) {
        static DesignationHistoryResponse from(EmployeeDesignationHistory h) {
            return new DesignationHistoryResponse(
                    h.getId(), h.getUserId(), h.getDesignationId(),
                    h.getValidFrom(), h.getValidTo(), h.getChangedBy(), h.getReason()
            );
        }
    }
}
