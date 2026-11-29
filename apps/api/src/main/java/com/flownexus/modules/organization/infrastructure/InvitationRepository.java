package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {
    Optional<Invitation> findByTokenHash(String tokenHash);
    Optional<Invitation> findByTenantIdAndNormalizedEmailAndStatus(UUID tenantId, String normalizedEmail, InvitationStatus status);
    List<Invitation> findByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
}
