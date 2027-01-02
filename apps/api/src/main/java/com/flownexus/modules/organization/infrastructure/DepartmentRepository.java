package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {
    Optional<Department> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Department d WHERE d.id = :id AND d.tenantId = :tenantId")
    Optional<Department> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    List<Department> findByTenantIdAndStatus(UUID tenantId, DepartmentStatus status);
    List<Department> findByTenantId(UUID tenantId);
    boolean existsByTenantIdAndIdAndStatus(UUID tenantId, UUID id, DepartmentStatus status);
    boolean existsByTenantIdAndBusinessUnitIdAndStatus(UUID tenantId, UUID businessUnitId, DepartmentStatus status);
}
