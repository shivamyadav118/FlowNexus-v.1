package com.flownexus.modules.platform.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class PlatformOrganizationService {

    private final OrganizationRepository organizationRepository;
    private final PlatformAccountRepository platformAccountRepository;
    private final PlatformRoleAssignmentRepository roleAssignmentRepository;
    private final AuditService auditService;
    private final WorkflowRuntimeService workflowRuntimeService;

    public PlatformOrganizationService(
            OrganizationRepository organizationRepository,
            PlatformAccountRepository platformAccountRepository,
            PlatformRoleAssignmentRepository roleAssignmentRepository,
            AuditService auditService,
            WorkflowRuntimeService workflowRuntimeService
    ) {
        this.organizationRepository = organizationRepository;
        this.platformAccountRepository = platformAccountRepository;
        this.roleAssignmentRepository = roleAssignmentRepository;
        this.auditService = auditService;
        this.workflowRuntimeService = workflowRuntimeService;
    }

    @Transactional(readOnly = true)
    public boolean isOrganizationActive(UUID tenantId) {
        return organizationRepository.findByTenantId(tenantId)
                .map(Organization::isActive)
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Optional<Organization> findByTenantId(UUID tenantId) {
        return organizationRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<PlatformAccount> findActiveAccountByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return platformAccountRepository.findByNormalizedEmail(normalized)
                .filter(PlatformAccount::isActive);
    }

    @Transactional(readOnly = true)
    public List<String> getAccountRoles(UUID platformAccountId) {
        return roleAssignmentRepository.findByPlatformAccountId(platformAccountId).stream()
                .map(PlatformRoleAssignment::getRoleCode)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Organization> listAllOrganizations() {
        return organizationRepository.findAll();
    }

    @Transactional
    public Organization createOrganization(String name, AuthenticatedPrincipal actor) {
        Instant now = Instant.now();
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Organization org = organizationRepository.save(
                new Organization(orgId, tenantId, name.trim(), OrganizationStatus.ACTIVE, now)
        );
        auditService.recordPlatformEvent(
                tenantId,
                orgId,
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "Organization",
                orgId.toString(),
                "ORGANIZATION_CREATED",
                "PLATFORM_API",
                null
        );
        return org;
    }

    @Transactional
    public Organization suspendOrganization(UUID tenantId, String reason, AuthenticatedPrincipal actor) {
        Organization org = organizationRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        org.suspend(Instant.now());
        Organization saved = organizationRepository.save(org);
        workflowRuntimeService.pauseActiveInstancesForTenant(saved.getTenantId());
        auditService.recordPlatformEvent(
                saved.getTenantId(),
                saved.getId(),
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "Organization",
                saved.getId().toString(),
                "ORGANIZATION_SUSPENDED",
                "PLATFORM_API",
                reason
        );
        return saved;
    }

    @Transactional
    public Organization activateOrganization(UUID tenantId, String reason, AuthenticatedPrincipal actor) {
        Organization org = organizationRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        org.activate(Instant.now());
        Organization saved = organizationRepository.save(org);
        auditService.recordPlatformEvent(
                saved.getTenantId(),
                saved.getId(),
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "Organization",
                saved.getId().toString(),
                "ORGANIZATION_ACTIVATED",
                "PLATFORM_API",
                reason
        );
        return saved;
    }
}
