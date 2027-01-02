package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.Branch;
import com.flownexus.modules.organization.domain.BranchStatus;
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
public interface BranchRepository extends JpaRepository<Branch, UUID> {

    List<Branch> findByTenantIdOrderByNameAsc(UUID tenantId);

    List<Branch> findByTenantIdAndStatusOrderByNameAsc(UUID tenantId, BranchStatus status);

    Optional<Branch> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Branch b WHERE b.id = :id AND b.tenantId = :tenantId")
    Optional<Branch> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
