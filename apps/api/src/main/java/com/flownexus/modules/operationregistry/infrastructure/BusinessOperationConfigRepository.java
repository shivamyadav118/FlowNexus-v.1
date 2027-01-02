package com.flownexus.modules.operationregistry.infrastructure;

import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BusinessOperationConfigRepository extends JpaRepository<BusinessOperationConfig, UUID> {

    Optional<BusinessOperationConfig> findByTenantIdAndOperationCode(UUID tenantId, String operationCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM BusinessOperationConfig c WHERE c.tenantId = :tenantId AND c.operationCode = :operationCode")
    Optional<BusinessOperationConfig> findByTenantIdAndOperationCodeForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("operationCode") String operationCode
    );

    List<BusinessOperationConfig> findAllByTenantId(UUID tenantId);

    List<BusinessOperationConfig> findAllByTenantIdAndEnabledTrue(UUID tenantId);
}
