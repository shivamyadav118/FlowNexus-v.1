package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {
    Optional<Department> findByIdAndTenantId(UUID id, UUID tenantId);
    List<Department> findByTenantIdAndStatus(UUID tenantId, DepartmentStatus status);
    List<Department> findByTenantId(UUID tenantId);
    boolean existsByTenantIdAndIdAndStatus(UUID tenantId, UUID id, DepartmentStatus status);
}
