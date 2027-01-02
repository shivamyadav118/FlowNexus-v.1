package com.flownexus.modules.reportingexport.infrastructure;

import com.flownexus.modules.reportingexport.domain.ReportSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReportScheduleRepository extends JpaRepository<ReportSchedule, UUID> {
    List<ReportSchedule> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<ReportSchedule> findByIdAndTenantId(UUID id, UUID tenantId);
    List<ReportSchedule> findAllByActiveTrueAndNextRunAtBefore(Instant now);
}
