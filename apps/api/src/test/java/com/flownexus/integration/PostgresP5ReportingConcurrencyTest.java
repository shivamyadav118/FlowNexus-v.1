package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.reportingexport.application.ReportExportWorker;
import com.flownexus.modules.reportingexport.application.ReportingService;
import com.flownexus.modules.reportingexport.domain.ReportExportJob;
import com.flownexus.modules.reportingexport.infrastructure.ReportExportJobRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
class PostgresP5ReportingConcurrencyTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ReportingService reportingService;
    @Autowired private ReportExportWorker exportWorker;
    @Autowired private ReportExportJobRepository jobRepo;

    @Test
    void concurrentExportJobClaimingAndProcessingOnPostgres16() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "PG P5 " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));
        Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantId, orgId, "pg-p5-" + tenantId.toString().substring(0, 6) + "@p5.test", "Admin@12345!");
        UUID actorId = userRepo.findByTenantId(tenantId).get(0).getId();
        UUID roleId = userRoleRepo.findByTenantIdAndUserId(tenantId, actorId).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, roleId, actorId, Instant.now()));

        List<UUID> jobIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ReportExportJob job = reportingService.createExportJob(
                    tenantId, orgId, actorId, Set.of(RoleConstants.TENANT_ORG_ADMIN),
                    "ORG_DEPARTMENT_SUMMARY", "PDF", Map.of(), "pg-p5-" + tenantId + "-" + i);
            jobIds.add(job.getId());
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return exportWorker.processPendingBatch();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return exportWorker.processPendingBatch();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            f1.get(20, TimeUnit.SECONDS);
            f2.get(20, TimeUnit.SECONDS);

            for (UUID jobId : jobIds) {
                ReportExportJob done = jobRepo.findByIdAndTenantId(jobId, tenantId).orElseThrow();
                assertThat(done.getStatus()).isEqualTo("COMPLETED");
                assertThat(done.getFileName()).endsWith(".pdf");
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
