package com.flownexus.modules.reportingexport.api;

import com.flownexus.modules.reportingexport.application.ReportCatalog;
import com.flownexus.modules.reportingexport.application.ReportExportRenderer;
import com.flownexus.modules.reportingexport.application.ReportQueryService;
import com.flownexus.modules.reportingexport.application.ReportingService;
import com.flownexus.modules.reportingexport.domain.ReportDefinition;
import com.flownexus.modules.reportingexport.domain.ReportExecutionLog;
import com.flownexus.modules.reportingexport.domain.ReportExportJob;
import com.flownexus.modules.reportingexport.domain.ReportSchedule;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class ReportingController {

    private final ReportingService reportingService;
    private final ReportQueryService queryService;
    private final ReportExportRenderer renderer;

    public ReportingController(
            ReportingService reportingService,
            ReportQueryService queryService,
            ReportExportRenderer renderer) {
        this.reportingService = reportingService;
        this.queryService = queryService;
        this.renderer = renderer;
    }

    // ─── Tenant Catalog & Definitions ───────────────────────────────────────

    @GetMapping("/api/v1/reports/catalog")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ReportCatalog.CatalogReport> listCatalog() {
        return ReportCatalog.listTenantReports();
    }

    @GetMapping("/api/v1/reports/definitions")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ReportDefinitionDto> listDefinitions(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return reportingService.listDefinitions(TenantContext.requireTenantId(), includeArchived)
                .stream().map(ReportDefinitionDto::from).toList();
    }

    @PostMapping("/api/v1/reports/definitions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ReportDefinitionDto createDefinition(@Valid @RequestBody CreateDefinitionRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return ReportDefinitionDto.from(reportingService.createDefinition(
                principal.tenantId(), principal.organizationId(), req.reportKey(), req.name(), req.description(),
                req.dataSource(), req.columns(), req.defaultFilters(), req.sortField(), req.sortDirection(),
                req.groupByField(), req.outputFormat(), req.visibilityScope(),
                principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    @PutMapping("/api/v1/reports/definitions/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ReportDefinitionDto updateDefinition(@PathVariable UUID id, @Valid @RequestBody UpdateDefinitionRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return ReportDefinitionDto.from(reportingService.updateDefinition(
                principal.tenantId(), principal.organizationId(), id, req.name(), req.description(),
                req.columns(), req.defaultFilters(), req.sortField(), req.sortDirection(),
                req.groupByField(), req.outputFormat(), req.visibilityScope(),
                principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    @PostMapping("/api/v1/reports/definitions/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ReportDefinitionDto archiveDefinition(@PathVariable UUID id) {
        var principal = TenantContext.requireTenantPrincipal();
        return ReportDefinitionDto.from(reportingService.archiveDefinition(
                principal.tenantId(), principal.organizationId(), id, principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    // ─── Report Execution & History ─────────────────────────────────────────

    @PostMapping("/api/v1/reports/execute")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public ReportQueryService.QueryResult executePreview(@Valid @RequestBody ExecuteReportRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return reportingService.executePreview(
                principal.tenantId(), principal.organizationId(), principal.actorId(), principal.roles(),
                req.reportKey(), req.columns(), req.filters(), req.sortField(), req.sortDirection(),
                req.groupByField(), req.page(), req.size());
    }

    @GetMapping("/api/v1/reports/history")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ExecutionLogDto> listHistory() {
        return reportingService.listExecutionLogs(TenantContext.requireTenantId())
                .stream().map(ExecutionLogDto::from).toList();
    }

    // ─── Asynchronous Export Jobs & Download ────────────────────────────────

    @PostMapping("/api/v1/reports/exports")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public ExportJobDto createExportJob(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateExportRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return ExportJobDto.from(reportingService.createExportJob(
                principal.tenantId(), principal.organizationId(), principal.actorId(), principal.roles(),
                req.reportKey(), req.outputFormat(), req.filters(), idempotencyKey));
    }

    @GetMapping("/api/v1/reports/exports")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ExportJobDto> listExportJobs() {
        var principal = TenantContext.requireTenantPrincipal();
        return reportingService.listExportJobs(principal.tenantId(), principal.actorId(), principal.roles())
                .stream().map(ExportJobDto::from).toList();
    }

    @GetMapping("/api/v1/reports/exports/{jobId}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public ExportJobDto getExportJob(@PathVariable UUID jobId) {
        var principal = TenantContext.requireTenantPrincipal();
        return ExportJobDto.from(reportingService.getAuthorizedExportJob(
                principal.tenantId(), principal.actorId(), principal.roles(), jobId));
    }

    @GetMapping("/api/v1/reports/exports/{jobId}/download")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public ResponseEntity<byte[]> downloadExport(@PathVariable UUID jobId) {
        var principal = TenantContext.requireTenantPrincipal();
        var payload = reportingService.downloadExportArtifact(
                principal.tenantId(), principal.organizationId(), principal.actorId(), principal.roles(), jobId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + payload.fileName() + "\"")
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .body(payload.bytes());
    }

    // ─── Scheduled Reports ──────────────────────────────────────────────────

    @GetMapping("/api/v1/reports/schedules")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<ScheduleDto> listSchedules() {
        return reportingService.listSchedules(TenantContext.requireTenantId())
                .stream().map(ScheduleDto::from).toList();
    }

    @PostMapping("/api/v1/reports/schedules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ScheduleDto createSchedule(@Valid @RequestBody CreateScheduleRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return ScheduleDto.from(reportingService.createSchedule(
                principal.tenantId(), principal.organizationId(), req.reportDefinitionId(),
                req.frequency(), req.timezone(), req.outputFormat(), req.recipientEmails(),
                principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    // ─── Platform Aggregate Reports (Strictly SCOPE_PLATFORM) ────────────────

    @GetMapping("/api/v1/platform/reports/catalog")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public List<ReportCatalog.CatalogReport> listPlatformCatalog() {
        return ReportCatalog.listPlatformReports();
    }

    @PostMapping("/api/v1/platform/reports/execute")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public ReportQueryService.QueryResult executePlatformReport(@Valid @RequestBody ExecuteReportRequest req) {
        var principal = TenantContext.requirePlatformPrincipal();
        var spec = ReportCatalog.findByKey(req.reportKey())
                .orElseThrow(() -> new IllegalArgumentException("Unknown platform report: " + req.reportKey()));
        return queryService.executePlatformQuery(
                principal.roles(), spec, req.columns(), req.filters(),
                req.sortField(), req.sortDirection(), req.groupByField(), req.page(), req.size(), false);
    }

    @PostMapping("/api/v1/platform/reports/export")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public ResponseEntity<byte[]> exportPlatformReport(@Valid @RequestBody CreateExportRequest req) {
        var principal = TenantContext.requirePlatformPrincipal();
        var spec = ReportCatalog.findByKey(req.reportKey())
                .orElseThrow(() -> new IllegalArgumentException("Unknown platform report: " + req.reportKey()));
        var result = queryService.executePlatformQuery(
                principal.roles(), spec, spec.defaultColumns(), req.filters(),
                null, "DESC", null, 0, ReportQueryService.MAX_EXPORT_ROWS, true);
        var rendered = renderer.render(req.outputFormat(), result, "Platform Control Plane", String.valueOf(req.filters()));
        String filename = spec.reportKey().toLowerCase() + "." + rendered.extension();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType(rendered.contentType()))
                .body(rendered.bytes());
    }

    // ─── DTOs (Zero JPA entity exposure, zero raw storage paths) ────────────

    public record CreateDefinitionRequest(
            @NotBlank String reportKey, @NotBlank String name, String description,
            @NotBlank String dataSource, List<String> columns, Map<String, String> defaultFilters,
            String sortField, String sortDirection, String groupByField,
            String outputFormat, String visibilityScope) {}

    public record UpdateDefinitionRequest(
            String name, String description, List<String> columns, Map<String, String> defaultFilters,
            String sortField, String sortDirection, String groupByField,
            String outputFormat, String visibilityScope) {}

    public record ExecuteReportRequest(
            @NotBlank String reportKey, List<String> columns, Map<String, String> filters,
            String sortField, String sortDirection, String groupByField,
            @Min(0) int page, @Min(1) @Max(100) int size) {
        public ExecuteReportRequest {
            if (size == 0) size = 25;
        }
    }

    public record CreateExportRequest(
            @NotBlank String reportKey, @NotBlank String outputFormat, Map<String, String> filters) {}

    public record CreateScheduleRequest(
            @NotNull UUID reportDefinitionId, @NotBlank String frequency, String timezone,
            @NotBlank String outputFormat, @NotEmpty List<String> recipientEmails) {}

    public record ReportDefinitionDto(
            UUID id, String reportKey, String name, String description, String category,
            String dataSource, String columnsJson, String outputFormat, String visibilityScope,
            String status, Instant createdAt, Instant updatedAt) {
        static ReportDefinitionDto from(ReportDefinition d) {
            return new ReportDefinitionDto(d.getId(), d.getReportKey(), d.getName(), d.getDescription(),
                    d.getCategory(), d.getDataSource(), d.getColumnsJson(), d.getOutputFormat(),
                    d.getVisibilityScope(), d.getStatus(), d.getCreatedAt(), d.getUpdatedAt());
        }
    }

    public record ExportJobDto(
            UUID id, String reportKey, String category, String outputFormat, String status,
            int attemptCount, long rowCount, String fileName, Long byteSize,
            String failureReason, Instant createdAt, Instant completedAt, Instant expiresAt) {
        static ExportJobDto from(ReportExportJob j) {
            return new ExportJobDto(j.getId(), j.getReportKey(), j.getCategory(), j.getOutputFormat(),
                    j.getStatus(), j.getAttemptCount(), j.getRowCount(), j.getFileName(), j.getByteSize(),
                    j.getFailureReason(), j.getCreatedAt(), j.getCompletedAt(), j.getExpiresAt());
        }
    }

    public record ExecutionLogDto(
            UUID id, String reportKey, String category, long rowCount, long durationMs,
            String status, String errorMessage, Instant createdAt) {
        static ExecutionLogDto from(ReportExecutionLog l) {
            return new ExecutionLogDto(l.getId(), l.getReportKey(), l.getCategory(), l.getRowCount(),
                    l.getDurationMs(), l.getStatus(), l.getErrorMessage(), l.getCreatedAt());
        }
    }

    public record ScheduleDto(
            UUID id, UUID reportDefinitionId, String frequency, String timezone, String outputFormat,
            boolean active, Instant lastRunAt, Instant nextRunAt, String lastStatus) {
        static ScheduleDto from(ReportSchedule s) {
            return new ScheduleDto(s.getId(), s.getReportDefinitionId(), s.getFrequency(), s.getTimezone(),
                    s.getOutputFormat(), s.isActive(), s.getLastRunAt(), s.getNextRunAt(), s.getLastStatus());
        }
    }
}
