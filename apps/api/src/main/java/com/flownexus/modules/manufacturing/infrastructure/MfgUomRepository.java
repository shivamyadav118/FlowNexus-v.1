package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgUom;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgUomRepository extends JpaRepository<MfgUom, UUID> {
    List<MfgUom> findAllByTenantIdOrderByCodeAsc(UUID tenantId);
    Optional<MfgUom> findByTenantIdAndCode(UUID tenantId, String code);
}
