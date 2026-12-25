package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EmployeeDesignationHistoryRepository extends JpaRepository<EmployeeDesignationHistory, UUID> {

    Optional<EmployeeDesignationHistory> findByTenantIdAndUserIdAndValidToIsNull(UUID tenantId, UUID userId);

    Page<EmployeeDesignationHistory> findByTenantIdAndUserId(UUID tenantId, UUID userId, Pageable pageable);
}
