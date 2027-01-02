package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.DepartmentLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DepartmentLocationRepository extends JpaRepository<DepartmentLocation, UUID> {

    List<DepartmentLocation> findByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);

    boolean existsByTenantIdAndDepartmentIdAndLocationId(UUID tenantId, UUID departmentId, UUID locationId);

    boolean existsByTenantIdAndLocationId(UUID tenantId, UUID locationId);

    void deleteByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
}
