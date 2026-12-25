package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {
    record InvitationLockHeader(UUID id, UUID tenantId, UUID organizationId, UUID departmentId, UUID designationId) {}

    @Query("SELECT new com.flownexus.modules.organization.infrastructure.InvitationRepository$InvitationLockHeader(i.id, i.tenantId, i.organizationId, i.departmentId, i.designationId) FROM Invitation i WHERE i.tokenHash = :tokenHash")
    Optional<InvitationLockHeader> findLockHeaderByTokenHash(@Param("tokenHash") String tokenHash);

    @Query("SELECT new com.flownexus.modules.organization.infrastructure.InvitationRepository$InvitationLockHeader(i.id, i.tenantId, i.organizationId, i.departmentId, i.designationId) FROM Invitation i WHERE i.id = :id AND i.tenantId = :tenantId AND i.departmentId = :departmentId")
    Optional<InvitationLockHeader> findLockHeaderByIdAndTenantIdAndDepartmentId(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId,
            @Param("departmentId") UUID departmentId
    );

    Optional<Invitation> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM Invitation i WHERE i.tokenHash = :tokenHash")
    Optional<Invitation> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM Invitation i WHERE i.id = :id AND i.tenantId = :tenantId AND i.departmentId = :departmentId")
    Optional<Invitation> findByIdAndTenantIdAndDepartmentIdForUpdate(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId,
            @Param("departmentId") UUID departmentId
    );

    Optional<Invitation> findByTenantIdAndNormalizedEmailAndStatus(UUID tenantId, String normalizedEmail, InvitationStatus status);
    List<Invitation> findByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
    boolean existsByTenantIdAndDesignationIdAndStatus(UUID tenantId, UUID designationId, InvitationStatus status);
}
