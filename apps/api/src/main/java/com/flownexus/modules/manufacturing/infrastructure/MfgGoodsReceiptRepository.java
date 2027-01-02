package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgGoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface MfgGoodsReceiptRepository extends JpaRepository<MfgGoodsReceipt, UUID> {
    Optional<MfgGoodsReceipt> findByTenantIdAndReceiptReferenceNo(UUID tenantId, String receiptReferenceNo);
}
