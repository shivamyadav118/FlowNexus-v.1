package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.DesignationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DesignationRepository extends JpaRepository<Designation, UUID> {

    Optional<Designation> findByTenantIdAndId(UUID tenantId, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Designation d WHERE d.tenantId = :tenantId AND d.id = :id")
    Optional<Designation> findByTenantIdAndIdForUpdate(@Param("tenantId") UUID tenantId, @Param("id") UUID id);

    Page<Designation> findByTenantId(UUID tenantId, Pageable pageable);

    Page<Designation> findByTenantIdAndStatus(UUID tenantId, DesignationStatus status, Pageable pageable);

    boolean existsByTenantIdAndStatus(UUID tenantId, DesignationStatus status);
}
