package com.flownexus.modules.reportingexport.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.reportingexport.domain.*;
import com.flownexus.modules.reportingexport.infrastructure.*;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReportingService {

    private final ReportDefinitionRepository defRepo;
    private final ReportExportJobRepository jobRepo;
    private final ReportExecutionLogRepository execLogRepo;
    private final ReportScheduleRepository scheduleRepo;
    private final ReportQueryService queryService;
    private final ReportArtifactStorage artifactStorage;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ReportingService(
            ReportDefinitionRepository defRepo,
            ReportExportJobRepository jobRepo,
            ReportExecutionLogRepository execLogRepo,
            ReportScheduleRepository scheduleRepo,
            ReportQueryService queryService,
            ReportArtifactStorage artifactStorage,
            AuditService auditService,
            ObjectMapper objectMapper) {
        this.defRepo = defRepo;
        this.jobRepo = jobRepo;
        this.execLogRepo = execLogRepo;
        this.scheduleRepo = scheduleRepo;
        this.queryService = queryService;
        this.artifactStorage = artifactStorage;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    // ─── Report Definitions ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ReportDefinition> listDefinitions(UUID tenantId, boolean includeArchived) {
        return includeArchived
                ? defRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId)
                : defRepo.findAllByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, "ACTIVE");
    }

    @Transactional
    public ReportDefinition createDefinition(
            UUID tenantId, UUID organizationId, String reportKey, String name, String description,
            String dataSource, List<String> columns, Map<String, String> defaultFilters,
            String sortField, String sortDirection, String groupByField,
            String outputFormat, String visibilityScope, UUID actorId, String actorRole) {

        ReportCatalog.CatalogReport spec = ReportCatalog.findByDataSource(dataSource)
                .orElseThrow(() -> new IllegalArgumentException("Unsupported dataSource: " + dataSource));
        if (spec.platformOnly()) {
            throw new AccessDeniedException("Platform data sources cannot be added as tenant report definitions.");
        }
        List<String> validCols = queryService.resolveColumns(spec, columns);
        Map<String, String> validFilters = queryService.validateFilters(spec, defaultFilters);

        if (defRepo.findByTenantIdAndReportKey(tenantId, reportKey.trim().toUpperCase()).isPresent()) {
            throw new IllegalStateException("Report key already exists: " + reportKey);
        }

        ReportDefinition def = defRepo.save(new ReportDefinition(
                tenantId, organizationId, reportKey, name, description,
                spec.category(), spec.dataSource(), toJson(validCols), toJson(validFilters),
                sortField, sortDirection, groupByField, outputFormat, visibilityScope, actorId));

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "REPORT_DEFINITION", def.getId().toString(), "CREATE", "API", def.getReportKey());
        return def;
    }

    @Transactional
    public ReportDefinition updateDefinition(
            UUID tenantId, UUID organizationId, UUID definitionId, String name, String description,
            List<String> columns, Map<String, String> defaultFilters, String sortField,
            String sortDirection, String groupByField, String outputFormat, String visibilityScope,
            UUID actorId, String actorRole) {

        ReportDefinition def = defRepo.findByIdAndTenantId(definitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReportDefinition not found: " + definitionId));
        String ds = def.getDataSource();
        ReportCatalog.CatalogReport spec = ReportCatalog.findByDataSource(ds)
                .orElseThrow(() -> new IllegalStateException("Catalog spec missing for " + ds));
        List<String> validCols = (columns == null || columns.isEmpty()) ? null : queryService.resolveColumns(spec, columns);
        Map<String, String> validFilters = defaultFilters == null ? null : queryService.validateFilters(spec, defaultFilters);

        def.update(name, description,
                validCols != null ? toJson(validCols) : null,
                validFilters != null ? toJson(validFilters) : null,
                sortField, sortDirection, groupByField, outputFormat, visibilityScope);
        def = defRepo.save(def);

        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "REPORT_DEFINITION", def.getId().toString(), "UPDATE", "API", def.getReportKey());
        return def;
    }

    @Transactional
    public ReportDefinition archiveDefinition(UUID tenantId, UUID organizationId, UUID definitionId,
                                              UUID actorId, String actorRole) {
        ReportDefinition def = defRepo.findByIdAndTenantId(definitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReportDefinition not found: " + definitionId));
        def.archive();
        def = defRepo.save(def);
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "REPORT_DEFINITION", def.getId().toString(), "ARCHIVE", "API", def.getReportKey());
        return def;
    }

    // ─── Report Execution (Preview + Execution Log) ─────────────────────────

    @Transactional
    public ReportQueryService.QueryResult executePreview(
            UUID tenantId, UUID organizationId, UUID actorId, Set<String> actorRoles,
            String reportKey, List<String> columns, Map<String, String> filters,
            String sortField, String sortDirection, String groupByField, int page, int size) {

        long start = System.currentTimeMillis();
        ResolvedReport resolved = resolveReportSpec(tenantId, reportKey);
        try {
            ReportQueryService.QueryResult res = queryService.executeTenantQuery(
                    tenantId, actorId, actorRoles, resolved.spec(),
                    columns != null && !columns.isEmpty() ? columns : resolved.defaultCols(),
                    filters, sortField, sortDirection, groupByField, page, size, false);

            long ms = System.currentTimeMillis() - start;
            execLogRepo.save(new ReportExecutionLog(
                    tenantId, resolved.reportKey(), resolved.spec().category(), actorId,
                    toJson(filters), res.totalRows(), ms, "SUCCESS", null));
            auditService.recordTenantEvent(tenantId, organizationId, actorId, primaryRole(actorRoles),
                    "REPORT_EXECUTION", resolved.reportKey(), "EXECUTE", "API", "rows=" + res.totalRows());
            return res;
        } catch (RuntimeException ex) {
            long ms = System.currentTimeMillis() - start;
            execLogRepo.save(new ReportExecutionLog(
                    tenantId, resolved.reportKey(), resolved.spec().category(), actorId,
                    toJson(filters), 0L, ms, "FAILED", ex.getMessage()));
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<ReportExecutionLog> listExecutionLogs(UUID tenantId) {
        return execLogRepo.findTop50ByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    // ─── Asynchronous Export Jobs ───────────────────────────────────────────

    @Transactional
    public ReportExportJob createExportJob(
            UUID tenantId, UUID organizationId, UUID actorId, Set<String> actorRoles,
            String reportKey, String outputFormat, Map<String, String> filters, String idempotencyKey) {

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<ReportExportJob> existing = jobRepo.findByTenantIdAndRequestedByAndIdempotencyKey(
                    tenantId, actorId, idempotencyKey.trim());
            if (existing.isPresent()) {
                return existing.get();
            }
        }

        ResolvedReport resolved = resolveReportSpec(tenantId, reportKey);
        String fmt = (outputFormat == null || outputFormat.isBlank()) ? "CSV" : outputFormat.trim().toUpperCase();
        if (!Set.of("CSV", "XLSX", "PDF").contains(fmt)) {
            throw new IllegalArgumentException("Unsupported export format: " + outputFormat);
        }
        Map<String, String> validFilters = queryService.validateFilters(resolved.spec(), filters);

        String rolesCsv = (actorRoles == null || actorRoles.isEmpty())
                ? RoleConstants.TENANT_EMPLOYEE
                : String.join(",", actorRoles);
        ReportExportJob job = jobRepo.save(new ReportExportJob(
                tenantId, organizationId, resolved.definitionId(), resolved.reportKey(),
                resolved.spec().category(), fmt, toJson(validFilters), idempotencyKey, actorId, rolesCsv));

        auditService.recordTenantEvent(tenantId, organizationId, actorId, primaryRole(actorRoles),
                "REPORT_EXPORT_JOB", job.getId().toString(), "CREATE", "API",
                resolved.reportKey() + " (" + fmt + ")");
        return job;
    }

    @Transactional(readOnly = true)
    public List<ReportExportJob> listExportJobs(UUID tenantId, UUID actorId, Set<String> actorRoles) {
        if (actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN)) {
            return jobRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
        }
        return jobRepo.findAllByTenantIdAndRequestedByOrderByCreatedAtDesc(tenantId, actorId);
    }

    @Transactional(readOnly = true)
    public ReportExportJob getAuthorizedExportJob(UUID tenantId, UUID actorId, Set<String> actorRoles, UUID jobId) {
        ReportExportJob job = jobRepo.findByIdAndTenantId(jobId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReportExportJob not found: " + jobId));
        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin && !actorId.equals(job.getRequestedBy())) {
            throw new AccessDeniedException("You are not authorized to access this export job.");
        }
        return job;
    }

    @Transactional
    public DownloadPayload downloadExportArtifact(UUID tenantId, UUID organizationId, UUID actorId,
                                                  Set<String> actorRoles, UUID jobId) {
        ReportExportJob job = getAuthorizedExportJob(tenantId, actorId, actorRoles, jobId);
        if (!"COMPLETED".equals(job.getStatus()) || job.getStorageKey() == null) {
            throw new IllegalStateException("Export job is not completed: " + job.getStatus());
        }
        if (job.getExpiresAt() != null && job.getExpiresAt().isBefore(Instant.now())) {
            job.markExpired();
            jobRepo.save(job);
            throw new IllegalStateException("Export artifact has expired.");
        }
        byte[] bytes = artifactStorage.load(job.getStorageKey());
        auditService.recordTenantEvent(tenantId, organizationId, actorId, primaryRole(actorRoles),
                "REPORT_EXPORT_JOB", job.getId().toString(), "DOWNLOAD", "API", job.getFileName());
        return new DownloadPayload(job.getFileName(), job.getContentType(), bytes);
    }

    // ─── Worker Tx Boundaries (Claim -> Render Outside Tx -> Ack) ────────────

    @Transactional
    public List<ReportExportJob> claimPendingJobs(String workerId, int batchSize, long leaseSeconds) {
        List<ReportExportJob> jobs = jobRepo.findPendingForClaim(PageRequest.of(0, Math.max(1, batchSize)));
        Instant leaseExpiry = Instant.now().plusSeconds(Math.max(10L, leaseSeconds));
        for (ReportExportJob job : jobs) {
            job.claim(workerId, leaseExpiry);
            jobRepo.save(job);
        }
        return jobs;
    }

    @Transactional
    public void markJobCompleted(UUID jobId, long rowCount, String fileName, String contentType,
                                 long byteSize, String storageKey) {
        jobRepo.findById(jobId).ifPresent(job -> {
            job.markCompleted(rowCount, fileName, contentType, byteSize, storageKey,
                    Instant.now().plus(24, ChronoUnit.HOURS));
            jobRepo.save(job);
        });
    }

    @Transactional
    public void markJobFailed(UUID jobId, String reason) {
        jobRepo.findById(jobId).ifPresent(job -> {
            job.markFailedOrRetry(reason);
            jobRepo.save(job);
        });
    }

    @Transactional
    public int reclaimExpiredLeases() {
        List<ReportExportJob> expired = jobRepo.findExpiredProcessingJobs(Instant.now());
        for (ReportExportJob job : expired) {
            job.markFailedOrRetry("Worker lease expired");
            jobRepo.save(job);
        }
        return expired.size();
    }

    @Transactional
    public int cleanupExpiredArtifacts() {
        List<ReportExportJob> expired = jobRepo.findExpiredCompletedArtifacts(Instant.now());
        for (ReportExportJob job : expired) {
            artifactStorage.deleteQuietly(job.getStorageKey());
            job.markExpired();
            jobRepo.save(job);
        }
        return expired.size();
    }

    // ─── Scheduled Reports ──────────────────────────────────────────────────

    @Transactional
    public ReportSchedule createSchedule(UUID tenantId, UUID organizationId, UUID reportDefinitionId,
                                         String frequency, String timezone, String outputFormat,
                                         List<String> recipientEmails, UUID actorId, String actorRole) {
        ReportDefinition def = defRepo.findByIdAndTenantId(reportDefinitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReportDefinition not found: " + reportDefinitionId));
        if (recipientEmails == null || recipientEmails.isEmpty()) {
            throw new IllegalArgumentException("At least one recipient email is required.");
        }
        Instant nextRun = computeNextRun(frequency);
        ReportSchedule sched = scheduleRepo.save(new ReportSchedule(
                tenantId, def.getId(), frequency, timezone, outputFormat, toJson(recipientEmails), actorId, nextRun));
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "REPORT_SCHEDULE", sched.getId().toString(), "CREATE", "API", def.getReportKey());
        return sched;
    }

    @Transactional(readOnly = true)
    public List<ReportSchedule> listSchedules(UUID tenantId) {
        return scheduleRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional
    public ReportSchedule setScheduleActive(UUID tenantId, UUID organizationId, UUID scheduleId,
                                            boolean active, UUID actorId, String actorRole) {
        ReportSchedule sched = scheduleRepo.findByIdAndTenantId(scheduleId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReportSchedule not found: " + scheduleId));
        sched.setActive(active);
        sched = scheduleRepo.save(sched);
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "REPORT_SCHEDULE", sched.getId().toString(), active ? "ACTIVATE" : "DEACTIVATE", "API", null);
        return sched;
    }

    @Transactional(readOnly = true)
    public List<ReportSchedule> findDueSchedules() {
        return scheduleRepo.findAllByActiveTrueAndNextRunAtBefore(Instant.now());
    }

    @Transactional
    public void recordScheduleRun(UUID scheduleId, String status, String error, String frequency) {
        scheduleRepo.findById(scheduleId).ifPresent(sched -> {
            sched.markRun(status, error, computeNextRun(frequency));
            scheduleRepo.save(sched);
        });
    }

    // ─── Helpers ────────────────────────────────────────────────────────────

    public ResolvedReport resolveReportSpec(UUID tenantId, String reportKey) {
        Optional<ReportCatalog.CatalogReport> builtIn = ReportCatalog.findByKey(reportKey);
        if (builtIn.isPresent()) {
            return new ResolvedReport(null, builtIn.get().reportKey(), builtIn.get(), builtIn.get().defaultColumns());
        }
        ReportDefinition def = defRepo.findByTenantIdAndReportKey(tenantId, reportKey.trim().toUpperCase())
                .orElseThrow(() -> new ResourceNotFoundException("Report not found: " + reportKey));
        if (!"ACTIVE".equals(def.getStatus())) {
            throw new IllegalStateException("Report definition is archived: " + reportKey);
        }
        ReportCatalog.CatalogReport spec = ReportCatalog.findByDataSource(def.getDataSource())
                .orElseThrow(() -> new IllegalStateException("Unsupported dataSource: " + def.getDataSource()));
        List<String> cols = fromJsonList(def.getColumnsJson());
        return new ResolvedReport(def.getId(), def.getReportKey(), spec, cols);
    }

    public Map<String, String> parseFiltersJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    public List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            throw new IllegalStateException("JSON serialization failed", ex);
        }
    }

    private static Instant computeNextRun(String frequency) {
        return switch (frequency.trim().toUpperCase()) {
            case "WEEKLY" -> Instant.now().plus(7, ChronoUnit.DAYS);
            case "MONTHLY" -> Instant.now().plus(30, ChronoUnit.DAYS);
            default -> Instant.now().plus(1, ChronoUnit.DAYS);
        };
    }

    private static String primaryRole(Set<String> roles) {
        if (roles == null || roles.isEmpty()) return RoleConstants.TENANT_EMPLOYEE;
        return roles.iterator().next();
    }

    public record ResolvedReport(UUID definitionId, String reportKey, ReportCatalog.CatalogReport spec, List<String> defaultCols) {}
    public record DownloadPayload(String fileName, String contentType, byte[] bytes) {}
}
