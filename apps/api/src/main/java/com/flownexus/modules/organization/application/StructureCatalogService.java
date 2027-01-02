package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.organization.domain.Branch;
import com.flownexus.modules.organization.domain.BranchStatus;
import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.BusinessUnitStatus;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentLocation;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.domain.Location;
import com.flownexus.modules.organization.domain.LocationStatus;
import com.flownexus.modules.organization.domain.TeamStatus;
import com.flownexus.modules.organization.infrastructure.BranchRepository;
import com.flownexus.modules.organization.infrastructure.BusinessUnitRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentLocationRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.LocationRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class StructureCatalogService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,63}$");

    private final BusinessUnitRepository buRepo;
    private final BranchRepository branchRepo;
    private final LocationRepository locationRepo;
    private final DepartmentRepository deptRepo;
    private final TeamRepository teamRepo;
    private final DepartmentLocationRepository deptLocRepo;
    private final OrganizationSettingsRepository settingsRepo;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;

    public StructureCatalogService(
            BusinessUnitRepository buRepo,
            BranchRepository branchRepo,
            LocationRepository locationRepo,
            DepartmentRepository deptRepo,
            TeamRepository teamRepo,
            DepartmentLocationRepository deptLocRepo,
            OrganizationSettingsRepository settingsRepo,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService
    ) {
        this.buRepo = buRepo;
        this.branchRepo = branchRepo;
        this.locationRepo = locationRepo;
        this.deptRepo = deptRepo;
        this.teamRepo = teamRepo;
        this.deptLocRepo = deptLocRepo;
        this.settingsRepo = settingsRepo;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
    }

    // ── Business Units ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<BusinessUnit> listBusinessUnits(UUID tenantId, boolean includeArchived) {
        return includeArchived
                ? buRepo.findByTenantIdOrderByNameAsc(tenantId)
                : buRepo.findByTenantIdAndStatusOrderByNameAsc(tenantId, BusinessUnitStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public BusinessUnit getBusinessUnit(UUID tenantId, UUID id) {
        return buRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Business Unit not found"));
    }

    @Transactional
    public BusinessUnit createBusinessUnit(UUID tenantId, UUID orgId, String code, String name, String description, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        String normCode = normalizeCode(code);
        if (buRepo.existsByTenantIdAndCode(tenantId, normCode)) {
            throw new IllegalStateException("Business Unit code already exists: " + normCode);
        }
        BusinessUnit saved = buRepo.save(new BusinessUnit(tenantId, orgId, normCode, requireName(name), trimOrNull(description)));
        auditService.recordTenantEvent(tenantId, orgId, actor.actorId(), primaryRole(actor),
                "BusinessUnit", saved.getId().toString(), "BUSINESS_UNIT_CREATED", "ORG_STRUCTURE_API", saved.getCode());
        return saved;
    }

    @Transactional
    public BusinessUnit updateBusinessUnit(UUID tenantId, UUID id, String name, String description, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        BusinessUnit bu = buRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Business Unit not found"));
        bu.update(name, description);
        BusinessUnit saved = buRepo.save(bu);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "BusinessUnit", saved.getId().toString(), "BUSINESS_UNIT_UPDATED", "ORG_STRUCTURE_API", saved.getName());
        return saved;
    }

    @Transactional
    public BusinessUnit archiveBusinessUnit(UUID tenantId, UUID id, String reason, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        settingsRepo.findByTenantIdForUpdate(tenantId);
        BusinessUnit bu = buRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Business Unit not found"));
        if (deptRepo.existsByTenantIdAndBusinessUnitIdAndStatus(tenantId, id, DepartmentStatus.ACTIVE)) {
            throw new IllegalStateException("Cannot archive Business Unit with active departments.");
        }
        bu.archive(actor.actorId(), trimOrNull(reason));
        BusinessUnit saved = buRepo.save(bu);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "BusinessUnit", saved.getId().toString(), "BUSINESS_UNIT_ARCHIVED", "ORG_STRUCTURE_API", reason);
        return saved;
    }

    // ── Branches ─────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Branch> listBranches(UUID tenantId, boolean includeArchived) {
        return includeArchived
                ? branchRepo.findByTenantIdOrderByNameAsc(tenantId)
                : branchRepo.findByTenantIdAndStatusOrderByNameAsc(tenantId, BranchStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Branch getBranch(UUID tenantId, UUID id) {
        return branchRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
    }

    @Transactional
    public Branch createBranch(UUID tenantId, UUID orgId, String code, String name, String description, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        String normCode = normalizeCode(code);
        if (branchRepo.existsByTenantIdAndCode(tenantId, normCode)) {
            throw new IllegalStateException("Branch code already exists: " + normCode);
        }
        Branch saved = branchRepo.save(new Branch(tenantId, orgId, normCode, requireName(name), trimOrNull(description)));
        auditService.recordTenantEvent(tenantId, orgId, actor.actorId(), primaryRole(actor),
                "Branch", saved.getId().toString(), "BRANCH_CREATED", "ORG_STRUCTURE_API", saved.getCode());
        return saved;
    }

    @Transactional
    public Branch updateBranch(UUID tenantId, UUID id, String name, String description, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        Branch branch = branchRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        branch.update(name, description);
        Branch saved = branchRepo.save(branch);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Branch", saved.getId().toString(), "BRANCH_UPDATED", "ORG_STRUCTURE_API", saved.getName());
        return saved;
    }

    @Transactional
    public Branch archiveBranch(UUID tenantId, UUID id, String reason, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        settingsRepo.findByTenantIdForUpdate(tenantId);
        Branch branch = branchRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        if (locationRepo.existsByTenantIdAndBranchIdAndStatus(tenantId, id, LocationStatus.ACTIVE)) {
            throw new IllegalStateException("Cannot archive Branch with active locations.");
        }
        branch.archive(actor.actorId(), trimOrNull(reason));
        Branch saved = branchRepo.save(branch);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Branch", saved.getId().toString(), "BRANCH_ARCHIVED", "ORG_STRUCTURE_API", reason);
        return saved;
    }

    // ── Locations ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Location> listLocations(UUID tenantId, boolean includeArchived, UUID branchId) {
        if (branchId != null) {
            return locationRepo.findByTenantIdAndBranchIdAndStatusOrderByNameAsc(tenantId, branchId, LocationStatus.ACTIVE);
        }
        return includeArchived
                ? locationRepo.findByTenantIdOrderByNameAsc(tenantId)
                : locationRepo.findByTenantIdAndStatusOrderByNameAsc(tenantId, LocationStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Location getLocation(UUID tenantId, UUID id) {
        return locationRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found"));
    }

    @Transactional
    public Location createLocation(
            UUID tenantId, UUID orgId, UUID branchId, String code, String name, String description,
            String addressLine, String city, String stateRegion, String country, String timezone,
            AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        String normCode = normalizeCode(code);
        if (locationRepo.existsByTenantIdAndCode(tenantId, normCode)) {
            throw new IllegalStateException("Location code already exists: " + normCode);
        }
        if (branchId != null) {
            Branch b = branchRepo.findByIdAndTenantIdForUpdate(branchId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
            if (b.getStatus() != BranchStatus.ACTIVE) {
                throw new IllegalStateException("Cannot attach Location to an archived Branch.");
            }
        }
        Location saved = locationRepo.save(new Location(
                tenantId, orgId, branchId, normCode, requireName(name), trimOrNull(description),
                trimOrNull(addressLine), trimOrNull(city), trimOrNull(stateRegion),
                trimOrNull(country), trimOrNull(timezone)
        ));
        auditService.recordTenantEvent(tenantId, orgId, actor.actorId(), primaryRole(actor),
                "Location", saved.getId().toString(), "LOCATION_CREATED", "ORG_STRUCTURE_API", saved.getCode());
        return saved;
    }

    @Transactional
    public Location updateLocation(
            UUID tenantId, UUID id, UUID branchId, boolean updateBranch, String name, String description,
            String addressLine, String city, String stateRegion, String country, String timezone,
            AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        if (updateBranch && branchId != null) {
            Branch b = branchRepo.findByIdAndTenantIdForUpdate(branchId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
            if (b.getStatus() != BranchStatus.ACTIVE) {
                throw new IllegalStateException("Cannot attach Location to an archived Branch.");
            }
        }
        Location loc = locationRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found"));
        loc.update(branchId, updateBranch, name, description, addressLine, city, stateRegion, country, timezone);
        Location saved = locationRepo.save(loc);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Location", saved.getId().toString(), "LOCATION_UPDATED", "ORG_STRUCTURE_API", saved.getName());
        return saved;
    }

    @Transactional
    public Location archiveLocation(UUID tenantId, UUID id, String reason, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        settingsRepo.findByTenantIdForUpdate(tenantId);
        Location loc = locationRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found"));
        if (teamRepo.existsByTenantIdAndLocationIdAndStatus(tenantId, id, TeamStatus.ACTIVE)) {
            throw new IllegalStateException("Cannot archive Location referenced by active teams.");
        }
        loc.archive(actor.actorId(), trimOrNull(reason));
        Location saved = locationRepo.save(loc);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Location", saved.getId().toString(), "LOCATION_ARCHIVED", "ORG_STRUCTURE_API", reason);
        return saved;
    }

    // ── Department-Location M:N Mapping ──────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Location> listDepartmentLocations(UUID tenantId, UUID departmentId) {
        deptRepo.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found"));
        return deptLocRepo.findByTenantIdAndDepartmentId(tenantId, departmentId).stream()
                .map(dl -> locationRepo.findByIdAndTenantId(dl.getLocationId(), tenantId).orElse(null))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Transactional
    public List<Location> replaceDepartmentLocations(UUID tenantId, UUID departmentId, List<UUID> locationIds, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        Department dept = deptRepo.findByIdAndTenantIdForUpdate(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found"));
        if (!dept.isActive()) {
            throw new IllegalStateException("Cannot update locations for an archived Department.");
        }
        deptLocRepo.deleteByTenantIdAndDepartmentId(tenantId, departmentId);
        if (locationIds != null) {
            for (UUID locId : locationIds.stream().distinct().toList()) {
                Location loc = locationRepo.findByIdAndTenantIdForUpdate(locId, tenantId)
                        .orElseThrow(() -> new ResourceNotFoundException("Location not found: " + locId));
                if (loc.getStatus() != LocationStatus.ACTIVE) {
                    throw new IllegalStateException("Cannot map archived Location: " + loc.getCode());
                }
                deptLocRepo.save(new DepartmentLocation(tenantId, departmentId, locId, actor.actorId()));
            }
        }
        auditService.recordTenantEvent(tenantId, dept.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Department", departmentId.toString(), "DEPARTMENT_LOCATIONS_UPDATED", "ORG_STRUCTURE_API",
                "count=" + (locationIds == null ? 0 : locationIds.size()));
        return listDepartmentLocations(tenantId, departmentId);
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Code is required");
        }
        String norm = code.trim().toUpperCase(Locale.ROOT);
        if (!CODE_PATTERN.matcher(norm).matches()) {
            throw new IllegalArgumentException("Code must match ^[A-Z0-9][A-Z0-9_-]{1,63}$");
        }
        return norm;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }
        return name.trim();
    }

    private static String trimOrNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().stream().findFirst().orElse("ROLE_TENANT_ORG_ADMIN");
    }
}
