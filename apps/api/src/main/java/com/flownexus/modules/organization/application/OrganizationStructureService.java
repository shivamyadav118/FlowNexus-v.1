package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.BusinessUnitStatus;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.Location;
import com.flownexus.modules.organization.domain.LocationStatus;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.domain.TeamStatus;
import com.flownexus.modules.organization.infrastructure.BusinessUnitRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.LocationRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.CoreSecurityConfigChangedEvent;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class OrganizationStructureService {

    private static final Object EVENT_DEDUP_RESOURCE_KEY = new Object();

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final DesignationRepository designationRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final BusinessUnitRepository businessUnitRepository;
    private final LocationRepository locationRepository;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;

    public OrganizationStructureService(
            DepartmentRepository departmentRepository,
            TeamRepository teamRepository,
            DesignationRepository designationRepository,
            OrganizationSettingsRepository settingsRepository,
            BusinessUnitRepository businessUnitRepository,
            LocationRepository locationRepository,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService
    ) {
        this.departmentRepository = departmentRepository;
        this.teamRepository = teamRepository;
        this.designationRepository = designationRepository;
        this.settingsRepository = settingsRepository;
        this.businessUnitRepository = businessUnitRepository;
        this.locationRepository = locationRepository;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
    }

    // ── Department CRUD ──────────────────────────────────────────────────────

    @Transactional
    public Department createDepartment(UUID tenantId, UUID organizationId, String name, AuthenticatedPrincipal actor) {
        return createDepartment(tenantId, organizationId, name, null, actor);
    }

    @Transactional
    public Department createDepartment(UUID tenantId, UUID organizationId, String name, UUID businessUnitId, AuthenticatedPrincipal actor) {
        if (businessUnitId != null) {
            BusinessUnit bu = businessUnitRepository.findByIdAndTenantIdForUpdate(businessUnitId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Business Unit not found"));
            if (bu.getStatus() != BusinessUnitStatus.ACTIVE) {
                throw new IllegalStateException("Cannot attach Department to an archived Business Unit.");
            }
        }
        Instant now = Instant.now();
        Department entity = new Department(UUID.randomUUID(), tenantId, organizationId, name.trim(), now);
        entity.updateBusinessUnit(businessUnitId, now);
        Department dept = departmentRepository.save(entity);
        invalidateCoreApprovalIfNeeded(tenantId, organizationId, actor, "DEPARTMENT_CREATED");
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Department", dept.getId().toString(), "DEPARTMENT_CREATED", "ORGANIZATION_API", null);
        return dept;
    }

    @Transactional
    public Department renameDepartment(UUID tenantId, UUID departmentId, String name, AuthenticatedPrincipal actor) {
        return updateDepartment(tenantId, departmentId, name, null, false, actor);
    }

    @Transactional
    public Department updateDepartment(UUID tenantId, UUID departmentId, String name, UUID businessUnitId, boolean updateBusinessUnit, AuthenticatedPrincipal actor) {
        Department dept = requireDept(tenantId, departmentId);
        ResourceTargetDescriptor target = ResourceTargetDescriptor.forDepartment(tenantId, departmentId);
        boolean authorized = authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", target)
                || authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", target);
        if (!authorized) {
            throw new AccessDeniedException("Access denied to rename department " + departmentId);
        }
        if (!dept.isActive()) throw new IllegalStateException("Cannot rename an archived department");
        Instant now = Instant.now();
        if (name != null && !name.isBlank()) {
            dept.rename(name.trim(), now);
        }
        if (updateBusinessUnit) {
            if (businessUnitId != null) {
                BusinessUnit bu = businessUnitRepository.findByIdAndTenantIdForUpdate(businessUnitId, tenantId)
                        .orElseThrow(() -> new ResourceNotFoundException("Business Unit not found"));
                if (bu.getStatus() != BusinessUnitStatus.ACTIVE) {
                    throw new IllegalStateException("Cannot attach Department to an archived Business Unit.");
                }
            }
            dept.updateBusinessUnit(businessUnitId, now);
        }
        Department saved = departmentRepository.save(dept);
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Department", saved.getId().toString(), "DEPARTMENT_RENAMED", "ORGANIZATION_API", null);
        return saved;
    }

    /**
     * Archive a department. Per HLD: active work must be completed or reassigned
     * before archive is finalized — here we enforce no active teams remain.
     */
    @Transactional
    public Department archiveDepartment(UUID tenantId, UUID departmentId, String reason, AuthenticatedPrincipal actor) {
        Department dept = requireDept(tenantId, departmentId);
        if (!dept.isActive()) throw new IllegalStateException("Department is already archived");
        boolean hasActiveTeams = teamRepository.findByTenantIdAndDepartmentId(tenantId, departmentId)
                .stream().anyMatch(Team::isActive);
        if (hasActiveTeams) {
            throw new IllegalStateException("Archive all teams in this department before archiving the department");
        }
        dept.archive(Instant.now());
        Department saved = departmentRepository.save(dept);
        invalidateCoreApprovalIfNeeded(tenantId, saved.getOrganizationId(), actor, "DEPARTMENT_ARCHIVED");
        auditService.recordTenantEvent(tenantId, saved.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Department", saved.getId().toString(), "DEPARTMENT_ARCHIVED", "ORGANIZATION_API", reason);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Department> listDepartments(UUID tenantId) {
        return departmentRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<Department> listActiveDepartments(UUID tenantId) {
        return departmentRepository.findByTenantIdAndStatus(tenantId, DepartmentStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Department getDepartment(UUID tenantId, UUID departmentId) {
        return requireDept(tenantId, departmentId);
    }

    // ── Team CRUD ────────────────────────────────────────────────────────────

    @Transactional
    public Team createTeam(UUID tenantId, UUID departmentId, String name, AuthenticatedPrincipal actor) {
        return createTeam(tenantId, departmentId, name, null, actor);
    }

    @Transactional
    public Team createTeam(UUID tenantId, UUID departmentId, String name, UUID locationId, AuthenticatedPrincipal actor) {
        Department dept = requireDept(tenantId, departmentId);
        if (!dept.isActive()) throw new IllegalStateException("Cannot create a team in an archived department");
        if (locationId != null) {
            Location loc = locationRepository.findByIdAndTenantIdForUpdate(locationId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Location not found"));
            if (loc.getStatus() != LocationStatus.ACTIVE) {
                throw new IllegalStateException("Cannot attach Team to an archived Location.");
            }
        }
        Instant now = Instant.now();
        Team teamEntity = new Team(UUID.randomUUID(), tenantId, departmentId, name.trim(), now);
        teamEntity.updateLocation(locationId, now);
        Team team = teamRepository.save(teamEntity);
        invalidateCoreApprovalIfNeeded(tenantId, dept.getOrganizationId(), actor, "TEAM_CREATED");
        auditService.recordTenantEvent(tenantId, dept.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Team", team.getId().toString(), "TEAM_CREATED", "ORGANIZATION_API", null);
        return team;
    }

    @Transactional
    public Team renameTeam(UUID tenantId, UUID departmentId, UUID teamId, String name, AuthenticatedPrincipal actor) {
        return updateTeam(tenantId, departmentId, teamId, name, null, false, actor);
    }

    @Transactional
    public Team updateTeam(UUID tenantId, UUID departmentId, UUID teamId, String name, UUID locationId, boolean updateLocation, AuthenticatedPrincipal actor) {
        Team team = requireTeam(tenantId, teamId, departmentId);
        if (!team.isActive()) throw new IllegalStateException("Cannot rename an archived team");
        Instant now = Instant.now();
        if (name != null && !name.isBlank()) {
            team.rename(name.trim(), now);
        }
        if (updateLocation) {
            if (locationId != null) {
                Location loc = locationRepository.findByIdAndTenantIdForUpdate(locationId, tenantId)
                        .orElseThrow(() -> new ResourceNotFoundException("Location not found"));
                if (loc.getStatus() != LocationStatus.ACTIVE) {
                    throw new IllegalStateException("Cannot attach Team to an archived Location.");
                }
            }
            team.updateLocation(locationId, now);
        }
        Team saved = teamRepository.save(team);
        auditService.recordTenantEvent(tenantId, requireDept(tenantId, departmentId).getOrganizationId(),
                actor.actorId(), primaryRole(actor), "Team", saved.getId().toString(), "TEAM_RENAMED", "ORGANIZATION_API", null);
        return saved;
    }

    @Transactional
    public Team archiveTeam(UUID tenantId, UUID departmentId, UUID teamId, String reason, AuthenticatedPrincipal actor) {
        Team team = requireTeam(tenantId, teamId, departmentId);
        if (!team.isActive()) throw new IllegalStateException("Team is already archived");
        team.archive(Instant.now());
        Team saved = teamRepository.save(team);
        UUID orgId = requireDept(tenantId, departmentId).getOrganizationId();
        invalidateCoreApprovalIfNeeded(tenantId, orgId, actor, "TEAM_ARCHIVED");
        auditService.recordTenantEvent(tenantId, orgId,
                actor.actorId(), primaryRole(actor), "Team", saved.getId().toString(), "TEAM_ARCHIVED", "ORGANIZATION_API", reason);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Team> listActiveTeamsByDepartment(UUID tenantId, UUID departmentId) {
        requireDept(tenantId, departmentId); // validates tenant scope
        return teamRepository.findByTenantIdAndDepartmentIdAndStatus(tenantId, departmentId, TeamStatus.ACTIVE);
    }

    // ── Organization Settings ────────────────────────────────────────────────

    @Transactional
    public OrganizationSettings initializeSettings(UUID tenantId, UUID organizationId, int invitationExpiryHours) {
        if (invitationExpiryHours < 1 || invitationExpiryHours > 720) {
            throw new IllegalArgumentException("Invitation expiry hours must be between 1 and 720");
        }
        Instant now = Instant.now();
        return settingsRepository.findByTenantId(tenantId)
                .orElseGet(() -> settingsRepository.save(
                        new OrganizationSettings(tenantId, organizationId, invitationExpiryHours, now)
                ));
    }

    @Transactional
    public OrganizationSettings updateSettings(
            UUID tenantId,
            UUID organizationId,
            Integer invitationExpiryHours,
            Boolean designationEnabled,
            AuthenticatedPrincipal actor
    ) {
        Instant now = Instant.now();
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseGet(() -> settingsRepository.save(new OrganizationSettings(tenantId, organizationId, 72, now)));
        if (invitationExpiryHours != null) {
            settings.updateInvitationExpiryHours(invitationExpiryHours, now);
        }
        boolean invalidated = false;
        if (designationEnabled != null) {
            invalidated = settings.toggleDesignationEnabled(designationEnabled, now);
        }
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "SETTINGS_UPDATED", "ORGANIZATION_API", null);
        if (invalidated) {
            auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                    "OrganizationSettings", tenantId.toString(), "CORE_CONFIG_APPROVAL_INVALIDATED", "ORGANIZATION_API",
                    "DESIGNATION_ENABLED_CHANGED");
        }
        return saved;
    }

    @Transactional
    public OrganizationSettings updateSettings(UUID tenantId, UUID organizationId, int invitationExpiryHours, AuthenticatedPrincipal actor) {
        return updateSettings(tenantId, organizationId, Integer.valueOf(invitationExpiryHours), null, actor);
    }

    @Transactional(readOnly = true)
    public OrganizationSettings getSettings(UUID tenantId, UUID organizationId) {
        return settingsRepository.findByTenantId(tenantId)
                .orElse(new OrganizationSettings(tenantId, organizationId, 72, Instant.now()));
    }

    @Transactional(readOnly = true)
    public OrganizationSettings getCoreConfiguration(UUID tenantId, UUID organizationId) {
        return getSettings(tenantId, organizationId);
    }

    @Transactional
    public OrganizationSettings updateCoreConfiguration(
            UUID tenantId,
            UUID organizationId,
            boolean orgStructureConfigured,
            boolean employeeDesignationConfigured,
            boolean rolesConfigured,
            boolean permissionsConfigured,
            boolean accessScopesConfigured,
            AuthenticatedPrincipal actor
    ) {
        Instant now = Instant.now();
        if (orgStructureConfigured
                && departmentRepository.findByTenantIdAndStatus(tenantId, DepartmentStatus.ACTIVE).isEmpty()) {
            throw new IllegalStateException(
                    "At least one active department must exist before marking Organization Structure as configured"
            );
        }
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElse(new OrganizationSettings(tenantId, organizationId, 72, now));
        if (employeeDesignationConfigured
                && settings.isDesignationEnabled()
                && !designationRepository.existsByTenantIdAndStatus(tenantId, DesignationStatus.ACTIVE)) {
            throw new IllegalStateException(
                    "At least one active designation must exist before marking Employee/Designation Structure as configured when designation management is enabled"
            );
        }
        settings.updateCoreChecklist(
                orgStructureConfigured,
                employeeDesignationConfigured,
                rolesConfigured,
                permissionsConfigured,
                accessScopesConfigured,
                now
        );
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "CORE_CONFIG_UPDATED", "ORGANIZATION_API", null);
        return saved;
    }

    @Transactional
    public OrganizationSettings submitCoreConfiguration(UUID tenantId, UUID organizationId, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseThrow(() -> new IllegalStateException("Core configuration has not been started"));
        settings.submitForApproval(now);
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "CORE_CONFIG_SUBMITTED", "ORGANIZATION_API",
                "VERSION:" + saved.getCoreConfigSubmittedVersion());
        return saved;
    }

    @Transactional
    public OrganizationSettings approveCoreConfiguration(UUID tenantId, UUID organizationId, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseThrow(() -> new IllegalStateException("Core configuration has not been started"));
        settings.approveCoreConfiguration(actor.actorId(), now);
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "CORE_CONFIG_APPROVED", "ORGANIZATION_API",
                "APPROVED_BY:" + actor.actorId());
        return saved;
    }

    @Transactional
    public OrganizationSettings rejectCoreConfiguration(UUID tenantId, UUID organizationId, String reason, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseThrow(() -> new IllegalStateException("Core configuration has not been started"));
        settings.rejectCoreConfiguration(reason, now);
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "CORE_CONFIG_REJECTED", "ORGANIZATION_API", reason);
        return saved;
    }

    @EventListener
    @Transactional
    public void onCoreSecurityConfigChanged(CoreSecurityConfigChangedEvent event) {
        if (!markEventProcessedInTransaction(event.eventId())) {
            return;
        }
        settingsRepository.findByTenantIdForUpdate(event.tenantId()).ifPresent(settings -> {
            if (settings.invalidateOnConfigChange(event.changeType(), Instant.now())) {
                settingsRepository.save(settings);
                auditService.recordTenantEvent(
                        event.tenantId(),
                        event.organizationId(),
                        event.actorId(),
                        event.actorRole(),
                        "OrganizationSettings",
                        event.tenantId().toString(),
                        "CORE_CONFIG_APPROVAL_INVALIDATED",
                        "ORGANIZATION_API",
                        event.changeType()
                );
            } else {
                settingsRepository.save(settings);
            }
        });
    }

    private void invalidateCoreApprovalIfNeeded(UUID tenantId, UUID organizationId, AuthenticatedPrincipal actor, String changeType) {
        settingsRepository.findByTenantIdForUpdate(tenantId).ifPresent(settings -> {
            if (settings.invalidateOnConfigChange(changeType, Instant.now())) {
                settingsRepository.save(settings);
                auditService.recordTenantEvent(
                        tenantId,
                        organizationId,
                        actor.actorId(),
                        primaryRole(actor),
                        "OrganizationSettings",
                        tenantId.toString(),
                        "CORE_CONFIG_APPROVAL_INVALIDATED",
                        "ORGANIZATION_API",
                        changeType
                );
            } else {
                settingsRepository.save(settings);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private boolean markEventProcessedInTransaction(UUID eventId) {
        if (eventId == null || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return true;
        }
        Set<UUID> seen = (Set<UUID>) TransactionSynchronizationManager.getResource(EVENT_DEDUP_RESOURCE_KEY);
        if (seen == null) {
            seen = new HashSet<>();
            TransactionSynchronizationManager.bindResource(EVENT_DEDUP_RESOURCE_KEY, seen);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(EVENT_DEDUP_RESOURCE_KEY);
                }
            });
        }
        return seen.add(eventId);
    }

    // ── Internal helpers ─────────────────────────────────────────────────────

    private Department requireDept(UUID tenantId, UUID departmentId) {
        return departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found"));
    }

    private Team requireTeam(UUID tenantId, UUID teamId, UUID departmentId) {
        Team team = teamRepository.findByIdAndTenantId(teamId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found"));
        if (!team.getDepartmentId().equals(departmentId)) {
            throw new ResourceNotFoundException("Team not found");
        }
        return team;
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
