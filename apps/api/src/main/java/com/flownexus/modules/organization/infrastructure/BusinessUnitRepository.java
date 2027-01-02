package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.BusinessUnitStatus;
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
public interface BusinessUnitRepository extends JpaRepository<BusinessUnit, UUID> {

    List<BusinessUnit> findByTenantIdOrderByNameAsc(UUID tenantId);

    List<BusinessUnit> findByTenantIdAndStatusOrderByNameAsc(UUID tenantId, BusinessUnitStatus status);

    Optional<BusinessUnit> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BusinessUnit b WHERE b.id = :id AND b.tenantId = :tenantId")
    Optional<BusinessUnit> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
