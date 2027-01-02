package com.flownexus.modules.operationregistry.infrastructure;

import com.flownexus.modules.operationregistry.domain.BusinessOperationExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BusinessOperationExecutionRepository extends JpaRepository<BusinessOperationExecution, UUID> {

    Optional<BusinessOperationExecution> findByTenantIdAndOperationCodeAndIdempotencyKey(
            UUID tenantId,
            String operationCode,
            String idempotencyKey
    );
}
