package com.flownexus.modules.reportingexport.infrastructure;

import com.flownexus.modules.reportingexport.domain.ReportDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReportDefinitionRepository extends JpaRepository<ReportDefinition, UUID> {
    List<ReportDefinition> findAllByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, String status);
    List<ReportDefinition> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<ReportDefinition> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<ReportDefinition> findByTenantIdAndReportKey(UUID tenantId, String reportKey);
}
