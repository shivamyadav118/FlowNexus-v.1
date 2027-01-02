package com.flownexus.modules.reportingexport.infrastructure;

import com.flownexus.modules.reportingexport.domain.ReportExportJob;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReportExportJobRepository extends JpaRepository<ReportExportJob, UUID> {
    List<ReportExportJob> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    List<ReportExportJob> findAllByTenantIdAndRequestedByOrderByCreatedAtDesc(UUID tenantId, UUID requestedBy);
    Optional<ReportExportJob> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<ReportExportJob> findByTenantIdAndRequestedByAndIdempotencyKey(UUID tenantId, UUID requestedBy, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM ReportExportJob j WHERE j.status = 'PENDING' ORDER BY j.createdAt ASC")
    List<ReportExportJob> findPendingForClaim(Pageable pageable);

    @Query("SELECT j FROM ReportExportJob j WHERE j.status = 'PROCESSING' AND j.leaseExpiresAt < :now")
    List<ReportExportJob> findExpiredProcessingJobs(@Param("now") Instant now);

    @Query("SELECT j FROM ReportExportJob j WHERE j.status = 'COMPLETED' AND j.expiresAt < :now")
    List<ReportExportJob> findExpiredCompletedArtifacts(@Param("now") Instant now);
}
