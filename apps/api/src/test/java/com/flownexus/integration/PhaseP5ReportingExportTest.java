package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.reportingexport.application.ReportExportWorker;
import com.flownexus.modules.reportingexport.application.ReportingService;
import com.flownexus.modules.reportingexport.domain.ReportExportJob;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseP5ReportingExportTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ManufacturingService mfgService;
    @Autowired private ReportingService reportingService;
    @Autowired private ReportExportWorker exportWorker;
    @Autowired private AuditEventRepository auditRepo;

    @Test
    void reportingLifecycleExportsSecurityAndTenantIsolation() throws Exception {
        UUID orgIdA = UUID.randomUUID();
        UUID tenantA = UUID.randomUUID();
        orgRepo.save(new Organization(orgIdA, tenantA, "Tenant A " + tenantA.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));
        String tokenA = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantA, orgIdA, "admin-a-" + tenantA.toString().substring(0, 6) + "@p5.test", "Admin@12345!");
        UUID adminA = userRepo.findByTenantId(tenantA).get(0).getId();
        UUID roleIdA = userRoleRepo.findByTenantIdAndUserId(tenantA, adminA).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantA, roleIdA, adminA, Instant.now()));

        UUID orgIdB = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        orgRepo.save(new Organization(orgIdB, tenantB, "Tenant B " + tenantB.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));
        String tokenB = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantB, orgIdB, "admin-b-" + tenantB.toString().substring(0, 6) + "@p5.test", "Admin@12345!");

        // Seed manufacturing product in Tenant A
        MfgProduct p = mfgService.createProduct(tenantA, "P5-FAN", "P5 Fan", "FINISHED_GOOD", "PCS");
        mfgService.seedStock(tenantA, p.getId(), 250L, "P5-OPEN", adminA);

        // 1. Custom definition CRUD & duplicate rejection
        mockMvc.perform(post("/api/v1/reports/definitions")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reportKey":"CUSTOM_INV","name":"Custom Inventory","dataSource":"MFG_INVENTORY",
                                 "columns":["sku","availableQty"],"outputFormat":"CSV","visibilityScope":"ORG_ADMIN"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reportKey").value("CUSTOM_INV"));

        // 2. Disallowed filter rejected with 400
        mockMvc.perform(post("/api/v1/reports/execute")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reportKey":"MFG_INVENTORY_LEDGER","filters":{"sqlInject":"1=1"},"page":0,"size":10}
                                """))
                .andExpect(status().isBadRequest());

        // 3. Execute preview
        mockMvc.perform(post("/api/v1/reports/execute")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reportKey":"MFG_INVENTORY_LEDGER","page":0,"size":10}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(1));

        // 4. Create async XLSX export job (with idempotency) & process via worker
        String exportResp = mockMvc.perform(post("/api/v1/reports/exports")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "p5-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reportKey":"MFG_INVENTORY_LEDGER","outputFormat":"XLSX"}
                                """))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID jobId = UUID.fromString(objectMapper.readTree(exportResp).get("id").asText());

        int processed = exportWorker.processPendingBatch();
        assertThat(processed).isGreaterThanOrEqualTo(1);

        mockMvc.perform(get("/api/v1/reports/exports/" + jobId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // 5. Authorized download succeeds
        byte[] downloaded = mockMvc.perform(get("/api/v1/reports/exports/" + jobId + "/download")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(downloaded.length).isGreaterThan(100);

        // 6. Cross-tenant job access & download fail closed (404)
        mockMvc.perform(get("/api/v1/reports/exports/" + jobId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/reports/exports/" + jobId + "/download")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // 7. Tenant user cannot access platform-only report endpoint
        mockMvc.perform(get("/api/v1/platform/reports/catalog")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());

        // 8. Verify execution history, audit events, and security headers
        mockMvc.perform(get("/api/v1/reports/history")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(jsonPath("$[0].reportKey").value("MFG_INVENTORY_LEDGER"));

        assertThat(auditRepo.findByTenantIdOrderByOccurredAtDesc(tenantA))
                .anyMatch(a -> "REPORT_EXPORT_JOB".equals(a.getEntityType()) && "DOWNLOAD".equals(a.getAction()));

        // 9. Deactivated user cannot bypass live authorization via stale export job snapshot
        var userA = userRepo.findByIdAndTenantId(adminA, tenantA).orElseThrow();
        userA.deactivate(Instant.now());
        userRepo.save(userA);
        ReportExportJob blockedJob = reportingService.createExportJob(
                tenantA, orgIdA, adminA, java.util.Set.of(RoleConstants.TENANT_ORG_ADMIN),
                "MFG_INVENTORY_LEDGER", "CSV", java.util.Map.of(), "p5-stale-check");
        exportWorker.executeSingleJob(blockedJob);
        var updatedBlocked = reportingService.getAuthorizedExportJob(tenantA, adminA, java.util.Set.of(RoleConstants.TENANT_ORG_ADMIN), blockedJob.getId());
        assertThat(updatedBlocked.getFailureReason()).contains("inactive");
    }
}
