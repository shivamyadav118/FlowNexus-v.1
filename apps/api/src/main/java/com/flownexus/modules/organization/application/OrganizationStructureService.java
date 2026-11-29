package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.domain.TeamStatus;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class OrganizationStructureService {

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final AuditService auditService;

    public OrganizationStructureService(
            DepartmentRepository departmentRepository,
            TeamRepository teamRepository,
            OrganizationSettingsRepository settingsRepository,
            AuditService auditService
    ) {
        this.departmentRepository = departmentRepository;
        this.teamRepository = teamRepository;
        this.settingsRepository = settingsRepository;
        this.auditService = auditService;
    }

    // ── Department CRUD ──────────────────────────────────────────────────────

    @Transactional
    public Department createDepartment(UUID tenantId, UUID organizationId, String name, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        Department dept = departmentRepository.save(new Department(UUID.randomUUID(), tenantId, organizationId, name.trim(), now));
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Department", dept.getId().toString(), "DEPARTMENT_CREATED", "ORGANIZATION_API", null);
        return dept;
    }

    @Transactional
    public Department renameDepartment(UUID tenantId, UUID departmentId, String name, AuthenticatedPrincipal actor) {
        Department dept = requireDept(tenantId, departmentId);
        if (!dept.isActive()) throw new IllegalStateException("Cannot rename an archived department");
        dept.rename(name.trim(), Instant.now());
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
        Department dept = requireDept(tenantId, departmentId);
        if (!dept.isActive()) throw new IllegalStateException("Cannot create a team in an archived department");
        Instant now = Instant.now();
        Team team = teamRepository.save(new Team(UUID.randomUUID(), tenantId, departmentId, name.trim(), now));
        auditService.recordTenantEvent(tenantId, dept.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Team", team.getId().toString(), "TEAM_CREATED", "ORGANIZATION_API", null);
        return team;
    }

    @Transactional
    public Team renameTeam(UUID tenantId, UUID departmentId, UUID teamId, String name, AuthenticatedPrincipal actor) {
        Team team = requireTeam(tenantId, teamId, departmentId);
        if (!team.isActive()) throw new IllegalStateException("Cannot rename an archived team");
        team.rename(name.trim(), Instant.now());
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
        auditService.recordTenantEvent(tenantId, requireDept(tenantId, departmentId).getOrganizationId(),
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
    public OrganizationSettings updateSettings(UUID tenantId, UUID organizationId, int invitationExpiryHours, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        OrganizationSettings settings = settingsRepository.findByTenantId(tenantId)
                .orElse(new OrganizationSettings(tenantId, organizationId, 72, now));
        settings.updateInvitationExpiryHours(invitationExpiryHours, now);
        OrganizationSettings saved = settingsRepository.save(settings);
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "OrganizationSettings", tenantId.toString(), "SETTINGS_UPDATED", "ORGANIZATION_API", null);
        return saved;
    }

    @Transactional(readOnly = true)
    public OrganizationSettings getSettings(UUID tenantId, UUID organizationId) {
        return settingsRepository.findByTenantId(tenantId)
                .orElse(new OrganizationSettings(tenantId, organizationId, 72, Instant.now()));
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
