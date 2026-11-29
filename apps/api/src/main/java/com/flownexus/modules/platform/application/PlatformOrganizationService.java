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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class PlatformOrganizationService {

    private static final Logger log = LoggerFactory.getLogger(PlatformOrganizationService.class);
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 3;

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
    public Optional<Organization> findActiveOrganizationByCode(String orgCode) {
        if (orgCode == null || orgCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = orgCode.trim().toUpperCase(Locale.ROOT);
        return organizationRepository.findByOrgCode(normalized)
                .filter(Organization::isActive);
    }

    @Transactional(readOnly = true)
    public Optional<PlatformAccount> findActiveAccountById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        return platformAccountRepository.findById(id)
                .filter(PlatformAccount::isActive);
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
        Organization org = persistWithOrgCodeRetry(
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

    private Organization persistWithOrgCodeRetry(Organization org) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            try {
                return organizationRepository.saveAndFlush(org);
            } catch (DataIntegrityViolationException ex) {
                String msg = ex.getMessage();
                boolean isCodeCollision = msg != null && msg.toLowerCase(Locale.ROOT).contains("uq_organizations_org_code");
                if (isCodeCollision && attempt < MAX_CODE_GENERATION_ATTEMPTS - 1) {
                    log.warn("org_code collision on attempt {}; regenerating", attempt + 1);
                    org.regenerateOrgCode();
                } else {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Failed to generate unique org_code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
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
