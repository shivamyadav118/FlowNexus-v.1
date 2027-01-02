package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Location;
import com.flownexus.modules.organization.domain.LocationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LocationRepository extends JpaRepository<Location, UUID> {

    List<Location> findByTenantIdOrderByNameAsc(UUID tenantId);

    List<Location> findByTenantIdAndStatusOrderByNameAsc(UUID tenantId, LocationStatus status);

    List<Location> findByTenantIdAndBranchIdAndStatusOrderByNameAsc(UUID tenantId, UUID branchId, LocationStatus status);

    Optional<Location> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Location l WHERE l.id = :id AND l.tenantId = :tenantId")
    Optional<Location> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    boolean existsByTenantIdAndBranchIdAndStatus(UUID tenantId, UUID branchId, LocationStatus status);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
