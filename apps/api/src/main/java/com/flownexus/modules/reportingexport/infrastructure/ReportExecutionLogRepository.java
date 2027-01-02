package com.flownexus.modules.reportingexport.infrastructure;

import com.flownexus.modules.reportingexport.domain.ReportExecutionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface ReportExecutionLogRepository extends JpaRepository<ReportExecutionLog, UUID> {
    List<ReportExecutionLog> findTop50ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
