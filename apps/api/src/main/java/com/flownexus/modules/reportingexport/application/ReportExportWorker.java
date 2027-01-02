package com.flownexus.modules.reportingexport.application;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.reportingexport.domain.ReportExportJob;
import com.flownexus.modules.reportingexport.domain.ReportSchedule;
import com.flownexus.sharedkernel.mail.EmailDispatchService;
import com.flownexus.sharedkernel.mail.EmailRequest;
import com.flownexus.sharedkernel.security.RoleConstants;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asynchronous Export Job Worker (P-5):
 * 1. Tx A: Claim PENDING jobs with PESSIMISTIC_WRITE + lease.
 * 2. Outside DB Tx: Query, render (CSV/XLSX/PDF), and store artifact on bounded pool.
 * 3. Tx B: Acknowledge COMPLETED or retry / FAILED.
 */
@Component
public class ReportExportWorker {

    private static final Logger log = LoggerFactory.getLogger(ReportExportWorker.class);

    private final ReportingService reportingService;
    private final ReportQueryService queryService;
    private final ReportExportRenderer renderer;
    private final ReportArtifactStorage storage;
    private final EmailDispatchService emailDispatchService;
    private final IdentityUserService identityService;
    private final ExecutorService workerPool;
    private final String workerId;
    private final boolean workerEnabled;
    private final boolean scheduleEnabled;
    private final int batchSize;
    private final long leaseSeconds;

    public ReportExportWorker(
            ReportingService reportingService,
            ReportQueryService queryService,
            ReportExportRenderer renderer,
            ReportArtifactStorage storage,
            EmailDispatchService emailDispatchService,
            IdentityUserService identityService,
            @Value("${flownexus.reports.worker-enabled:true}") boolean workerEnabled,
            @Value("${flownexus.reports.schedule-enabled:true}") boolean scheduleEnabled,
            @Value("${flownexus.reports.batch-size:5}") int batchSize,
            @Value("${flownexus.reports.lease-seconds:120}") long leaseSeconds,
            @Value("${flownexus.reports.worker-threads:2}") int workerThreads) {
        this.reportingService = reportingService;
        this.queryService = queryService;
        this.renderer = renderer;
        this.storage = storage;
        this.emailDispatchService = emailDispatchService;
        this.identityService = identityService;
        this.workerEnabled = workerEnabled;
        this.scheduleEnabled = scheduleEnabled;
        this.batchSize = Math.max(1, batchSize);
        this.leaseSeconds = Math.max(10L, leaseSeconds);
        this.workerId = "report-worker-" + UUID.randomUUID().toString().substring(0, 8);
        this.workerPool = Executors.newFixedThreadPool(Math.max(1, workerThreads));
    }

    @Scheduled(fixedDelayString = "${flownexus.reports.poll-interval-ms:5000}")
    public void scheduledPoll() {
        if (!workerEnabled) return;
        processPendingBatch();
    }

    @Scheduled(fixedDelayString = "${flownexus.reports.cleanup-interval-ms:60000}")
    public void scheduledMaintenance() {
        if (!workerEnabled) return;
        reportingService.reclaimExpiredLeases();
        reportingService.cleanupExpiredArtifacts();
    }

    @Scheduled(fixedDelayString = "${flownexus.reports.schedule-poll-interval-ms:60000}")
    public void scheduledSchedules() {
        if (!workerEnabled || !scheduleEnabled) return;
        processDueSchedules();
    }

    public int processPendingBatch() {
        List<ReportExportJob> claimed = reportingService.claimPendingJobs(workerId, batchSize, leaseSeconds);
        if (claimed.isEmpty()) return 0;

        List<CompletableFuture<Void>> futures = claimed.stream()
                .map(job -> CompletableFuture.runAsync(() -> executeSingleJob(job), workerPool))
                .toList();
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        return claimed.size();
    }

    public void executeSingleJob(ReportExportJob job) {
        try {
            var resolved = reportingService.resolveReportSpec(job.getTenantId(), job.getReportKey());
            Map<String, String> filters = reportingService.parseFiltersJson(job.getFiltersJson());
            // Re-validate live requester status & active roles (prevents stale snapshot privilege bypass)
            Set<String> liveRoles = identityService.findActiveRoleCodesForUser(job.getTenantId(), job.getRequestedBy());
            if (liveRoles.isEmpty()) {
                reportingService.markJobFailed(job.getId(), "Requester account is inactive or has no active roles.");
                return;
            }
            ReportQueryService.QueryResult result = queryService.executeTenantQuery(
                    job.getTenantId(),
                    job.getRequestedBy(),
                    liveRoles,
                    resolved.spec(),
                    resolved.defaultCols(),
                    filters,
                    null,
                    "DESC",
                    null,
                    0,
                    ReportQueryService.MAX_EXPORT_ROWS,
                    true);

            var rendered = renderer.render(job.getOutputFormat(), result,
                    "Tenant " + job.getTenantId(), job.getFiltersJson());
            String storageKey = storage.store(job.getTenantId(), job.getId(), rendered.extension(), rendered.bytes());
            String fileName = job.getReportKey().toLowerCase() + "-" + job.getId().toString().substring(0, 8)
                    + "." + rendered.extension();

            reportingService.markJobCompleted(
                    job.getId(), result.totalRows(), fileName, rendered.contentType(),
                    rendered.bytes().length, storageKey);
        } catch (Exception ex) {
            log.warn("Report export job {} failed: {}", job.getId(), ex.getMessage());
            reportingService.markJobFailed(job.getId(), ex.getMessage());
        }
    }

    public int processDueSchedules() {
        List<ReportSchedule> due = reportingService.findDueSchedules();
        int count = 0;
        for (ReportSchedule s : due) {
            try {
                var defList = reportingService.listDefinitions(s.getTenantId(), false);
                var defOpt = defList.stream().filter(d -> d.getId().equals(s.getReportDefinitionId())).findFirst();
                if (defOpt.isPresent()) {
                    var def = defOpt.get();
                    ReportExportJob job = reportingService.createExportJob(
                            s.getTenantId(), def.getOrganizationId(), s.getOwnerId(),
                            Set.of(RoleConstants.TENANT_ORG_ADMIN), def.getReportKey(),
                            s.getOutputFormat(), Map.of(), "sched-" + s.getId() + "-" + System.currentTimeMillis());
                    executeSingleJob(job);
                    for (String email : reportingService.fromJsonList(s.getRecipientEmailsJson())) {
                        emailDispatchService.dispatch(new EmailRequest(
                                UUID.randomUUID(),
                                "SCHEDULED_REPORT",
                                email,
                                email,
                                "FlowNexus Scheduled Report: " + def.getName(),
                                "<p>Your scheduled report <b>" + def.getName() + "</b> is ready. Job ID: " + job.getId() + "</p>",
                                "Your scheduled report " + def.getName() + " is ready. Job ID: " + job.getId()
                        ));
                    }
                    reportingService.recordScheduleRun(s.getId(), "SUCCESS", null, s.getFrequency());
                    count++;
                }
            } catch (Exception ex) {
                reportingService.recordScheduleRun(s.getId(), "FAILED", ex.getMessage(), s.getFrequency());
            }
        }
        return count;
    }

    @PreDestroy
    public void shutdown() {
        workerPool.shutdown();
        try {
            if (!workerPool.awaitTermination(5, TimeUnit.SECONDS)) {
                workerPool.shutdownNow();
            }
        } catch (InterruptedException ex) {
            workerPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
