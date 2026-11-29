package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.domain.TeamStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamRepository extends JpaRepository<Team, UUID> {
    Optional<Team> findByIdAndTenantId(UUID id, UUID tenantId);
    List<Team> findByTenantIdAndDepartmentIdAndStatus(UUID tenantId, UUID departmentId, TeamStatus status);
    List<Team> findByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
    boolean existsByTenantIdAndDepartmentIdAndIdAndStatus(UUID tenantId, UUID departmentId, UUID id, TeamStatus status);
}
