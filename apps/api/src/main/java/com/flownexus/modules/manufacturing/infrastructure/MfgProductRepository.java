package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgProductRepository extends JpaRepository<MfgProduct, UUID> {
    List<MfgProduct> findAllByTenantIdOrderBySkuAsc(UUID tenantId);
    Optional<MfgProduct> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<MfgProduct> findByTenantIdAndSku(UUID tenantId, String sku);
}
