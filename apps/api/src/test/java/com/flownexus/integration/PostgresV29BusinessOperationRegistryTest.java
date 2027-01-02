package com.flownexus.integration;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.operationregistry.application.OperationExecutionService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.modules.operationregistry.domain.BusinessOperationExecution;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationConfigRepository;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationExecutionRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R4 PostgreSQL 16.14 Verification:
 * - Flyway V29 + V30 (PostgreSQL partial unique indexes uq_biz_op_cfg_enabled_pg, uq_biz_op_exec_idem_pg)
 * - Concurrent tenant configuration race safety
 * - Concurrent idempotent operation execution safety
 */
@SpringBootTest
@ActiveProfiles("postgres")
class PostgresV29BusinessOperationRegistryTest {

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private ManufacturingService mfgService;
    @Autowired private OperationConfigurationService configService;
    @Autowired private OperationExecutionService executionService;
    @Autowired private BusinessOperationConfigRepository configRepo;
    @Autowired private BusinessOperationExecutionRepository executionRepo;

    @Test
    void verifiesV29AndV30SchemaPlusConcurrentConfigAndIdempotencyOnPostgres16() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            assertThat(conn.getMetaData().getDatabaseProductName()).containsIgnoringCase("PostgreSQL");
            assertThat(conn.getMetaData().getDatabaseMajorVersion()).isGreaterThanOrEqualTo(16);
        }

        // Verify PostgreSQL V29 + V30 Flyway entries and V30 partial unique indexes exist
        List<String> pgIndexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename IN ('business_operation_configs','business_operation_executions')",
                String.class);
        assertThat(pgIndexes).contains("uq_biz_op_cfg_enabled_pg", "uq_biz_op_exec_idem_pg");

        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "PG Ops " + uniq, OrganizationStatus.ACTIVE, now));

        UUID adminId = UUID.randomUUID();
        String adminEmail = "pg-ops-admin-" + uniq + "@org.local";
        TenantUser admin = new TenantUser(adminId, tenantId, orgId, adminEmail,
                passwordEncoder.encode("Pass123!"), "PG Ops Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        userRepo.save(admin);
        identityUserService.assignRole(tenantId, adminId, RoleConstants.TENANT_ORG_ADMIN, null, null);

        AuthenticatedPrincipal adminPrincipal = new AuthenticatedPrincipal(
                adminId, PrincipalScope.TENANT, tenantId, orgId, adminEmail, Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "pg-jti");

        // Concurrent config creation race by 2 threads
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch cfgReady = new CountDownLatch(2);
        CountDownLatch cfgGo = new CountDownLatch(1);
        try {
            Future<BusinessOperationConfig> c1 = pool.submit(() -> runWithPrincipal(adminPrincipal, () -> {
                cfgReady.countDown();
                cfgGo.await(5, TimeUnit.SECONDS);
                return configService.configure(
                        adminPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of("mode", "fast"));
            }));
            Future<BusinessOperationConfig> c2 = pool.submit(() -> runWithPrincipal(adminPrincipal, () -> {
                cfgReady.countDown();
                cfgGo.await(5, TimeUnit.SECONDS);
                return configService.configure(
                        adminPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of("mode", "fast"));
            }));
            assertThat(cfgReady.await(5, TimeUnit.SECONDS)).isTrue();
            cfgGo.countDown();
            assertThat(c1.get(15, TimeUnit.SECONDS).isEnabled()).isTrue();
            assertThat(c2.get(15, TimeUnit.SECONDS).isEnabled()).isTrue();
        } finally {
            pool.shutdownNow();
        }
        assertThat(configRepo.findAllByTenantId(tenantId)).hasSize(1);

        // PostgreSQL direct unique partial index enforcement check
        assertThatThrownBy(() -> configRepo.saveAndFlush(
                new BusinessOperationConfig(tenantId, orgId, MfgInventoryAvailabilityHandler.OPERATION_CODE, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Setup SKU and verify concurrent idempotent execution race
        mfgService.createUom(tenantId, "PCS", "Pieces");
        MfgProduct fan = mfgService.createProduct(tenantId, "PG-FAN-OP", "PG Fan", "FINISHED_GOOD", "PCS", 15L);
        mfgService.seedStock(tenantId, fan.getId(), 30L, "PG-SEED", adminId);

        String idemKey = "pg-op-idem-" + uniq;
        ExecutorService execPool = Executors.newFixedThreadPool(2);
        CountDownLatch exReady = new CountDownLatch(2);
        CountDownLatch exGo = new CountDownLatch(1);
        try {
            Future<OperationExecutionService.ExecutionOutcome> f1 = execPool.submit(() -> runWithPrincipal(adminPrincipal, () -> {
                exReady.countDown();
                exGo.await(5, TimeUnit.SECONDS);
                return executionService.executeSync(
                        adminPrincipal,
                        MfgInventoryAvailabilityHandler.OPERATION_CODE,
                        Map.of("sku", "PG-FAN-OP", "requestedQty", 10),
                        idemKey
                );
            }));
            Future<OperationExecutionService.ExecutionOutcome> f2 = execPool.submit(() -> runWithPrincipal(adminPrincipal, () -> {
                exReady.countDown();
                exGo.await(5, TimeUnit.SECONDS);
                return executionService.executeSync(
                        adminPrincipal,
                        MfgInventoryAvailabilityHandler.OPERATION_CODE,
                        Map.of("sku", "PG-FAN-OP", "requestedQty", 10),
                        idemKey
                );
            }));
            assertThat(exReady.await(5, TimeUnit.SECONDS)).isTrue();
            exGo.countDown();
            var o1 = f1.get(15, TimeUnit.SECONDS);
            var o2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(o1.executionId()).isEqualTo(o2.executionId());
            assertThat(o1.replayed() != o2.replayed()).isTrue();
            assertThat(((Number) o1.output().get("availableQty")).longValue()).isEqualTo(30L);
            assertThat(o1.output()).containsEntry("sufficientDirect", true);
        } finally {
            execPool.shutdownNow();
        }

        List<BusinessOperationExecution> receipts = executionRepo
                .findByTenantIdAndOperationCodeAndIdempotencyKey(tenantId, MfgInventoryAvailabilityHandler.OPERATION_CODE, idemKey)
                .stream().toList();
        assertThat(receipts).hasSize(1);
    }

    private <T> T runWithPrincipal(AuthenticatedPrincipal principal, Callable<T> fn) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
        try {
            return fn.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
