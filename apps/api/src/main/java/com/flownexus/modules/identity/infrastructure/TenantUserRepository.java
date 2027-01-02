package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Tenant-scoped user repository: all lookups require tenantId to prevent cross-tenant IDOR.
 */
public interface TenantUserRepository extends JpaRepository<TenantUser, UUID> {

    Optional<TenantUser> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM TenantUser u WHERE u.id = :id AND u.tenantId = :tenantId")
    Optional<TenantUser> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    Optional<TenantUser> findByTenantIdAndNormalizedEmail(UUID tenantId, String normalizedEmail);

    Optional<TenantUser> findByTenantIdAndUserCode(UUID tenantId, String userCode);

    List<TenantUser> findByTenantId(UUID tenantId);

    List<TenantUser> findByTenantIdAndPrimaryDepartmentIdIn(UUID tenantId, List<UUID> departmentIds);

    boolean existsByTenantIdAndDesignationIdAndStatus(UUID tenantId, UUID designationId, TenantUserStatus status);

    boolean existsByUserCode(String userCode);
}
