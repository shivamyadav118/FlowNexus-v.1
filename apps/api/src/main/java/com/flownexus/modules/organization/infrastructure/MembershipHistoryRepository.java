package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.MembershipHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipHistoryRepository extends JpaRepository<MembershipHistory, UUID> {

    @Query("SELECT m FROM MembershipHistory m WHERE m.tenantId = :tenantId AND m.userId = :userId AND m.validTo IS NULL")
    Optional<MembershipHistory> findCurrentByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<MembershipHistory> findByTenantIdAndUserIdOrderByValidFromDesc(UUID tenantId, UUID userId);

    Page<MembershipHistory> findByTenantIdAndUserIdOrderByValidFromDesc(UUID tenantId, UUID userId, Pageable pageable);
}
