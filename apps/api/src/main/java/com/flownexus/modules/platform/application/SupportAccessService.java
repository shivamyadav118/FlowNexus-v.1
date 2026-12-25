package com.flownexus.modules.platform.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.platform.domain.*;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.SupportAccessSessionRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
public class SupportAccessService {

    private static final int MAX_HOURS = 4;

    private final SupportAccessSessionRepository sessionRepo;
    private final OrganizationRepository organizationRepo;
    private final AuditService auditService;

    public SupportAccessService(SupportAccessSessionRepository sessionRepo,
                                OrganizationRepository organizationRepo,
                                AuditService auditService) {
        this.sessionRepo = sessionRepo;
        this.organizationRepo = organizationRepo;
        this.auditService = auditService;
    }

    public SupportAccessSession requestNormalAccess(UUID tenantId, UUID platformActorId,
                                                    String reason, int durationHours) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reason is required.");
        }
        int cappedHours = Math.min(Math.max(durationHours, 1), MAX_HOURS);
        Organization org = organizationRepo.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found for tenant: " + tenantId));

        SupportAccessSession session = sessionRepo.save(new SupportAccessSession(
                org.getTenantId(), org.getId(), platformActorId,
                SupportAccessMode.NORMAL_READ_ONLY, SupportAccessStatus.PENDING_ORG_APPROVAL,
                reason.trim(), null, Instant.now().plus(cappedHours, ChronoUnit.HOURS)));

        auditService.recordPlatformEvent(org.getTenantId(), org.getId(), platformActorId,
                RoleConstants.PLATFORM_SUPER_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "SUPPORT_ACCESS_REQUESTED", "PLATFORM_API", reason);
        return session;
    }

    public SupportAccessSession activateEmergencyAccess(UUID tenantId, UUID platformActorId,
                                                        String incidentReference, String reason, int durationHours) {
        if (incidentReference == null || incidentReference.isBlank() || reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Emergency support access requires both incidentReference and reason.");
        }
        int cappedHours = Math.min(Math.max(durationHours, 1), MAX_HOURS);
        Organization org = organizationRepo.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found for tenant: " + tenantId));

        SupportAccessSession session = sessionRepo.save(new SupportAccessSession(
                org.getTenantId(), org.getId(), platformActorId,
                SupportAccessMode.EMERGENCY, SupportAccessStatus.ACTIVE,
                reason.trim(), incidentReference.trim(), Instant.now().plus(cappedHours, ChronoUnit.HOURS)));

        auditService.recordPlatformEvent(org.getTenantId(), org.getId(), platformActorId,
                RoleConstants.PLATFORM_SUPER_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "EMERGENCY_SUPPORT_ACCESS_ACTIVATED", "PLATFORM_API", incidentReference + ": " + reason);
        auditService.recordTenantEvent(org.getTenantId(), org.getId(), platformActorId,
                RoleConstants.PLATFORM_SUPER_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "EMERGENCY_SUPPORT_ACCESS_ACTIVATED", "PLATFORM_API", incidentReference + ": " + reason);
        return session;
    }

    public SupportAccessSession approveByOrgAdmin(UUID tenantId, UUID sessionId, UUID orgAdminId) {
        SupportAccessSession session = sessionRepo.findByIdAndTenantId(sessionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Support session not found: " + sessionId));
        session.approveByOrgAdmin(orgAdminId);
        session = sessionRepo.save(session);

        auditService.recordTenantEvent(tenantId, session.getOrganizationId(), orgAdminId,
                RoleConstants.TENANT_ORG_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "SUPPORT_ACCESS_APPROVED", "TENANT_API", null);
        return session;
    }

    public SupportAccessSession revokeByOrgAdmin(UUID tenantId, UUID sessionId, UUID orgAdminId) {
        SupportAccessSession session = sessionRepo.findByIdAndTenantId(sessionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Support session not found: " + sessionId));
        session.revoke();
        session = sessionRepo.save(session);

        auditService.recordTenantEvent(tenantId, session.getOrganizationId(), orgAdminId,
                RoleConstants.TENANT_ORG_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "SUPPORT_ACCESS_REVOKED", "TENANT_API", null);
        return session;
    }

    public SupportAccessSession markAuditReviewed(UUID sessionId, UUID reviewerId) {
        SupportAccessSession session = sessionRepo.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Support session not found: " + sessionId));
        session.markAuditReviewed(reviewerId);
        return sessionRepo.save(session);
    }

    public Map<String, Object> readTenantSummaryUnderSupportSession(UUID sessionId, UUID platformActorId) {
        SupportAccessSession session = sessionRepo.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Support session not found: " + sessionId));
        if (!session.getRequestedByPlatformAccountId().equals(platformActorId)) {
            throw new AccessDeniedException("Support session belongs to a different platform account.");
        }
        if (!session.isUsableAt(Instant.now())) {
            throw new AccessDeniedException("Support session is not active or has expired.");
        }
        Organization org = organizationRepo.findByTenantId(session.getTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found."));

        auditService.recordPlatformEvent(org.getTenantId(), org.getId(), platformActorId,
                RoleConstants.PLATFORM_SUPER_ADMIN, "SUPPORT_ACCESS", session.getId().toString(),
                "SUPPORT_ACCESS_READ", "PLATFORM_API", "Read-only tenant summary");

        return Map.of(
                "sessionId", session.getId().toString(),
                "tenantId", org.getTenantId().toString(),
                "organizationName", org.getName(),
                "organizationStatus", org.getStatus().name(),
                "accessMode", session.getAccessMode().name()
        );
    }

    @Transactional(readOnly = true)
    public List<SupportAccessSession> listForTenant(UUID tenantId) {
        return sessionRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<SupportAccessSession> listActiveSessions() {
        return sessionRepo.findAllByStatus(SupportAccessStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<SupportAccessSession> listAllSessions() {
        return sessionRepo.findAllByOrderByCreatedAtDesc();
    }
}
