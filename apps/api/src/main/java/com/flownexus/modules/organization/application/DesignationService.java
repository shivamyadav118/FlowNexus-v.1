package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.CoreSecurityConfigChangedEvent;
import com.flownexus.sharedkernel.security.EmployeeDesignationPort;
import com.flownexus.sharedkernel.security.EmployeeDesignationSnapshot;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class DesignationService {

    private final DesignationRepository designationRepository;
    private final EmployeeDesignationHistoryRepository historyRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final InvitationRepository invitationRepository;
    private final EmployeeDesignationPort employeeDesignationPort;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public DesignationService(
            DesignationRepository designationRepository,
            EmployeeDesignationHistoryRepository historyRepository,
            OrganizationSettingsRepository settingsRepository,
            InvitationRepository invitationRepository,
            EmployeeDesignationPort employeeDesignationPort,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.designationRepository = designationRepository;
        this.historyRepository = historyRepository;
        this.settingsRepository = settingsRepository;
        this.invitationRepository = invitationRepository;
        this.employeeDesignationPort = employeeDesignationPort;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public Page<Designation> listDesignations(UUID tenantId, boolean includeArchived, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        PageRequest pageable = PageRequest.of(
                safePage,
                safeSize,
                Sort.by(Sort.Order.asc("levelOrder"), Sort.Order.asc("name"), Sort.Order.asc("id"))
        );
        if (includeArchived) {
            return designationRepository.findByTenantId(tenantId, pageable);
        }
        return designationRepository.findByTenantIdAndStatus(tenantId, DesignationStatus.ACTIVE, pageable);
    }

    @Transactional(readOnly = true)
    public Designation getDesignation(UUID tenantId, UUID id) {
        return designationRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Designation not found"));
    }

    @Transactional
    public Designation createDesignation(
            UUID tenantId,
            UUID organizationId,
            String code,
            String name,
            String description,
            int levelOrder,
            AuthenticatedPrincipal actor
    ) {
        requireDesignationEnabledLocked(tenantId);
        Instant now = Instant.now();
        Designation created = designationRepository.save(new Designation(
                UUID.randomUUID(), tenantId, code, name, description, levelOrder, now
        ));
        auditService.recordTenantEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Designation", created.getId().toString(), "DESIGNATION_CREATED", "DESIGNATION_API", created.getCode()
        );
        eventPublisher.publishEvent(new CoreSecurityConfigChangedEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor), "DESIGNATION_CREATED:" + created.getCode()
        ));
        return created;
    }

    @Transactional
    public Designation updateDesignation(
            UUID tenantId,
            UUID organizationId,
            UUID id,
            String name,
            String description,
            int levelOrder,
            AuthenticatedPrincipal actor
    ) {
        requireDesignationEnabledLocked(tenantId);
        Designation designation = designationRepository.findByTenantIdAndIdForUpdate(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Designation not found"));
        designation.updateDetails(name, description, levelOrder, Instant.now());
        Designation saved = designationRepository.save(designation);
        auditService.recordTenantEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Designation", saved.getId().toString(), "DESIGNATION_UPDATED", "DESIGNATION_API", saved.getCode()
        );
        eventPublisher.publishEvent(new CoreSecurityConfigChangedEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor), "DESIGNATION_UPDATED:" + saved.getCode()
        ));
        return saved;
    }

    @Transactional
    public Designation archiveDesignation(
            UUID tenantId,
            UUID organizationId,
            UUID id,
            String reason,
            AuthenticatedPrincipal actor
    ) {
        requireDesignationEnabledLocked(tenantId);
        Designation designation = designationRepository.findByTenantIdAndIdForUpdate(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Designation not found"));
        if (!designation.isActive()) {
            throw new IllegalStateException("Designation is already archived");
        }
        if (employeeDesignationPort.existsActiveEmployeeWithDesignation(tenantId, id)) {
            throw new IllegalStateException("Cannot archive designation currently assigned to active employees");
        }
        if (invitationRepository.existsByTenantIdAndDesignationIdAndStatus(tenantId, id, InvitationStatus.PENDING)) {
            throw new IllegalStateException("Cannot archive designation referenced by pending invitations");
        }
        designation.archive(Instant.now());
        Designation saved = designationRepository.save(designation);
        auditService.recordTenantEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Designation", saved.getId().toString(), "DESIGNATION_ARCHIVED", "DESIGNATION_API", reason
        );
        eventPublisher.publishEvent(new CoreSecurityConfigChangedEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor), "DESIGNATION_ARCHIVED:" + saved.getCode()
        ));
        return saved;
    }

    @Transactional
    public EmployeeDesignationSnapshot assignEmployeeDesignation(
            UUID tenantId,
            UUID organizationId,
            UUID targetUserId,
            UUID targetDesignationId,
            String reason,
            AuthenticatedPrincipal actor
    ) {
        // Stage 1: Non-locking read of employee snapshot
        EmployeeDesignationSnapshot initial = employeeDesignationPort.readEmployeeDesignationSnapshot(tenantId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin) {
            if (initial.primaryDepartmentId() == null) {
                throw new AccessDeniedException("Employee has no department scope for manager designation update");
            }
            authorizationEvaluator.requireAccess(
                    actor,
                    "DEPT_EMPLOYEE_MANAGE",
                    ResourceTargetDescriptor.forDepartment(tenantId, initial.primaryDepartmentId())
            );
        }

        // Stage 2: Lock OrganizationSettings first when assigning/changing to a non-null designation
        if (targetDesignationId != null) {
            requireDesignationEnabledLocked(tenantId);
        }

        // Stage 3: Collect, sort ascending by UUID, and lock all non-null Designation rows
        TreeSet<UUID> designationIdsToLock = new TreeSet<>();
        if (initial.currentDesignationId() != null) {
            designationIdsToLock.add(initial.currentDesignationId());
        }
        if (targetDesignationId != null) {
            designationIdsToLock.add(targetDesignationId);
        }

        Designation targetDesignation = null;
        for (UUID desigId : designationIdsToLock) {
            Optional<Designation> lockedDesig = designationRepository.findByTenantIdAndIdForUpdate(tenantId, desigId);
            if (desigId.equals(targetDesignationId)) {
                targetDesignation = lockedDesig.orElseThrow(() -> new ResourceNotFoundException("Designation not found"));
            }
        }
        if (targetDesignation != null && !targetDesignation.isActive()) {
            throw new IllegalStateException("Archived designation cannot be assigned");
        }

        // Stage 4: Lock TenantUser after Designation locks
        EmployeeDesignationSnapshot locked = employeeDesignationPort.lockEmployeeForDesignationUpdate(tenantId, targetUserId);

        // Stage 5 & 6: Revalidate snapshot
        if (!Objects.equals(initial.currentDesignationId(), locked.currentDesignationId())) {
            throw new IllegalStateException("Employee designation changed concurrently; please retry request");
        }
        if (!locked.active()) {
            throw new IllegalStateException("Cannot update designation for a deactivated employee");
        }

        // No-op if unchanged
        if (Objects.equals(locked.currentDesignationId(), targetDesignationId)) {
            return locked;
        }

        // Stage 7: Atomic pointer + monotonic history update
        Optional<EmployeeDesignationHistory> openOpt = historyRepository.findByTenantIdAndUserIdAndValidToIsNull(tenantId, targetUserId);
        Instant effectiveNow = EmployeeDesignationHistory.computeEffectiveNow(
                Instant.now(),
                openOpt.map(EmployeeDesignationHistory::getValidFrom).orElse(null)
        );
        if (openOpt.isPresent()) {
            EmployeeDesignationHistory open = openOpt.get();
            open.close(effectiveNow);
            // Flush closing UPDATE before inserting the next open row to satisfy uq_emp_desig_history_current on PostgreSQL.
            historyRepository.saveAndFlush(open);
        }

        EmployeeDesignationHistory next = historyRepository.save(new EmployeeDesignationHistory(
                UUID.randomUUID(),
                tenantId,
                targetUserId,
                targetDesignationId,
                effectiveNow,
                actor.actorId(),
                reason
        ));

        employeeDesignationPort.applyDesignationPointer(tenantId, targetUserId, targetDesignationId, effectiveNow);

        String action = targetDesignationId == null
                ? "EMPLOYEE_DESIGNATION_CLEARED"
                : (locked.currentDesignationId() == null ? "EMPLOYEE_DESIGNATION_ASSIGNED" : "EMPLOYEE_DESIGNATION_CHANGED");
        String detail = "historyId=" + next.getId()
                + ",prev=" + locked.currentDesignationId()
                + ",next=" + targetDesignationId;
        auditService.recordTenantEvent(
                tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "TenantUser", targetUserId.toString(), action, "DESIGNATION_API", detail
        );

        return new EmployeeDesignationSnapshot(
                locked.userId(),
                locked.tenantId(),
                locked.primaryDepartmentId(),
                targetDesignationId,
                locked.active()
        );
    }

    @Transactional(readOnly = true)
    public Page<EmployeeDesignationHistory> getEmployeeDesignationHistory(
            UUID tenantId,
            UUID targetUserId,
            int page,
            int size,
            AuthenticatedPrincipal actor
    ) {
        EmployeeDesignationSnapshot target = employeeDesignationPort.readEmployeeDesignationSnapshot(tenantId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isSelf = actor.actorId().equals(targetUserId);
        if (!isOrgAdmin && !isSelf) {
            if (target.primaryDepartmentId() == null) {
                throw new AccessDeniedException("Access denied to employee designation history");
            }
            authorizationEvaluator.requireAccess(
                    actor,
                    "DEPT_EMPLOYEE_MANAGE",
                    ResourceTargetDescriptor.forDepartment(tenantId, target.primaryDepartmentId())
            );
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        return historyRepository.findByTenantIdAndUserId(
                tenantId,
                targetUserId,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("validFrom"), Sort.Order.desc("id")))
        );
    }

    private OrganizationSettings requireDesignationEnabledLocked(UUID tenantId) {
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseThrow(() -> new IllegalStateException("Designation management is not enabled for this organization"));
        if (!settings.isDesignationEnabled()) {
            throw new IllegalStateException("Designation management is not enabled for this organization");
        }
        return settings;
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
