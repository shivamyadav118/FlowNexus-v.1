package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.domain.TeamStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamRepository extends JpaRepository<Team, UUID> {
    Optional<Team> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Team t WHERE t.id = :id AND t.tenantId = :tenantId")
    Optional<Team> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    List<Team> findByTenantIdAndDepartmentIdAndStatus(UUID tenantId, UUID departmentId, TeamStatus status);
    List<Team> findByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
    boolean existsByTenantIdAndDepartmentIdAndIdAndStatus(UUID tenantId, UUID departmentId, UUID id, TeamStatus status);
    boolean existsByTenantIdAndLocationIdAndStatus(UUID tenantId, UUID locationId, TeamStatus status);
}
