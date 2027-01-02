package com.flownexus.integration;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.manufacturing.infrastructure.MfgStockReservationRepository;
import com.flownexus.modules.operationregistry.application.OperationBindingService;
import com.flownexus.modules.operationregistry.application.OperationConfigurationService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationBinding;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationBindingRepository;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationExecutionRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowdefinition.application.WorkflowDefinitionService;
import com.flownexus.modules.workflowdefinition.domain.NodeType;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowPhase;
import com.flownexus.modules.workflowdefinition.domain.WorkflowVersion;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.sharedkernel.operations.OperationBindingPort;
import com.flownexus.sharedkernel.operations.WorkflowOperationInvocationOutcome;
import com.flownexus.sharedkernel.operations.WorkflowOperationInvocationRequest;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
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
 * R5 PostgreSQL 16.14 Verification:
 * - Flyway V31 + V32 (uq_biz_op_bind_enabled_pg, composite FK uq_wf_def_tenant_id, chk_wf_phase_node_type)
 * - Cross-tenant composite FK enforcement at DB level
 * - Concurrent workflow-bound operation execution idempotency safety
 * - Zero stock reservations during workflow availability checks
 */
@SpringBootTest
@ActiveProfiles("postgres")
class PostgresV31WorkflowOperationBindingTest {

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private ManufacturingService mfgService;
    @Autowired private MfgStockReservationRepository reservationRepo;
    @Autowired private OperationConfigurationService configService;
    @Autowired private OperationBindingService bindingService;
    @Autowired private OperationBindingPort bindingPort;
    @Autowired private BusinessOperationBindingRepository bindingRepo;
    @Autowired private BusinessOperationExecutionRepository executionRepo;
    @Autowired private WorkflowDefinitionService wfDefService;
    @Autowired private WorkflowRuntimeService wfRuntimeService;

    @Test
    void verifiesV31AndV32ConstraintsWorkflowExecutionAndConcurrentIdempotencyOnPostgres16() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            assertThat(conn.getMetaData().getDatabaseProductName()).containsIgnoringCase("PostgreSQL");
            assertThat(conn.getMetaData().getDatabaseMajorVersion()).isGreaterThanOrEqualTo(16);
        }

        List<String> pgIndexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename = 'business_operation_bindings'",
                String.class);
        assertThat(pgIndexes).contains("uq_biz_op_bind_enabled_pg");

        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantA = UUID.randomUUID();
        UUID orgA = UUID.randomUUID();
        orgRepo.save(new Organization(orgA, tenantA, "PG R5 A " + uniq, OrganizationStatus.ACTIVE, now));

        UUID tenantB = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        orgRepo.save(new Organization(orgB, tenantB, "PG R5 B " + uniq, OrganizationStatus.ACTIVE, now));

        UUID adminAId = UUID.randomUUID();
        String adminEmail = "pg-r5-admin-" + uniq + "@org.local";
        TenantUser adminA = new TenantUser(adminAId, tenantA, orgA, adminEmail,
                passwordEncoder.encode("Pass123!"), "PG R5 Admin", TenantUserStatus.ACTIVE, now);
        adminA.markEmailVerified(now);
        userRepo.save(adminA);
        identityUserService.assignRole(tenantA, adminAId, RoleConstants.TENANT_ORG_ADMIN, null, null);

        AuthenticatedPrincipal adminPrincipal = new AuthenticatedPrincipal(
                adminAId, PrincipalScope.TENANT, tenantA, orgA, adminEmail, Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "pg-r5");

        runWithPrincipal(adminPrincipal, () -> {
            configService.configure(
                    adminPrincipal, MfgInventoryAvailabilityHandler.OPERATION_CODE, true, null, 1, Map.of());
            return null;
        });

        mfgService.createUom(tenantA, "PCS", "Pieces");
        MfgProduct motor = mfgService.createProduct(tenantA, "PG-MTR-01", "PG Motor", "FINISHED_GOOD", "PCS", 10L);
        mfgService.seedStock(tenantA, motor.getId(), 12L, "PG-R5-SEED", adminAId);

        WorkflowDefinition wfDef = runWithPrincipal(adminPrincipal, () -> wfDefService.createDraft(
                tenantA, orgA, null, "PG Inventory Check " + uniq, "R5 PG workflow", adminPrincipal));
        WorkflowVersion v1 = wfDefService.listVersions(tenantA, wfDef.getId()).get(0);

        WorkflowPhase start = runWithPrincipal(adminPrincipal, () -> wfDefService.addPhase(
                tenantA, wfDef.getId(), v1.getId(), 1,
                NodeType.START, "Start", null, false, "ALL", null, null, null, adminPrincipal));
        WorkflowPhase opPhase = runWithPrincipal(adminPrincipal, () -> wfDefService.addPhase(
                tenantA, wfDef.getId(), v1.getId(), 2,
                NodeType.BUSINESS_OPERATION, "Check Stock", "Inventory availability", false, "ALL",
                "{\"workflowNodeId\":\"check-stock\"}", null, null, adminPrincipal));
        WorkflowPhase end = runWithPrincipal(adminPrincipal, () -> wfDefService.addPhase(
                tenantA, wfDef.getId(), v1.getId(), 3,
                NodeType.END, "End", null, false, "ALL", null, null, null, adminPrincipal));
        assertThat(start).isNotNull();
        assertThat(end).isNotNull();

        BusinessOperationBinding binding = runWithPrincipal(adminPrincipal, () -> bindingService.createOrUpdateBinding(
                adminPrincipal,
                wfDef.getId(),
                "check-stock",
                MfgInventoryAvailabilityHandler.OPERATION_CODE,
                1,
                "{\"sku\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.productSku\"},\"requestedQty\":{\"source\":\"WORKFLOW_VARIABLE\",\"path\":\"order.requestedQty\"}}",
                "{\"inventoryAvailable\":\"sufficientDirect\",\"stockShortageQty\":\"shortageQty\",\"stockAvailableQty\":\"availableQty\"}",
                true
        ));
        assertThat(binding.getVersion()).isGreaterThanOrEqualTo(0L);

        // Cross-tenant composite FK rejection at DB level: tenantB cannot bind to tenantA workflow_definition_id
        assertThatThrownBy(() -> bindingRepo.saveAndFlush(new BusinessOperationBinding(
                tenantB, orgB, wfDef.getId(), "check-stock",
                MfgInventoryAvailabilityHandler.OPERATION_CODE, 1,
                binding.getInputMappingJson(), binding.getOutputMappingJson(), true, adminAId, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);

        runWithPrincipal(adminPrincipal, () -> wfDefService.validateAndPublish(
                tenantA, wfDef.getId(), adminPrincipal, "{}"));

        // Execute full workflow synchronously as authorized initiator
        WorkflowInstance draft = wfRuntimeService.createDraft(
                tenantA, orgA, wfDef.getId(), adminAId,
                "{\"order\":{\"productSku\":\"PG-MTR-01\",\"requestedQty\":20}}");
        WorkflowInstance completed = runWithPrincipal(adminPrincipal, () ->
                wfRuntimeService.submit(tenantA, orgA, draft.getId(), adminAId, RoleConstants.TENANT_ORG_ADMIN, "pg-wf-" + uniq));

        assertThat(completed.getStatus()).isEqualTo(InstanceStatus.COMPLETED);
        assertThat(completed.getExecutionVariablesJson()).contains("\"inventoryAvailable\":false");
        assertThat(completed.getExecutionVariablesJson()).contains("\"stockShortageQty\":8");
        assertThat(completed.getOperationEvaluationsJson()).contains("\"reservationCreated\":false");
        assertThat(reservationRepo.findAll()).noneMatch(r -> tenantA.equals(r.getTenantId()));

        // Concurrent replay of same workflow node execution idempotency key on PostgreSQL 16
        UUID concInstId = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<WorkflowOperationInvocationOutcome> task = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return bindingPort.executeBoundOperation(new WorkflowOperationInvocationRequest(
                        tenantA, orgA, wfDef.getId(), v1.getId(), concInstId, opPhase.getId(), "check-stock",
                        adminAId, adminAId, 1, null,
                        Map.of("order", Map.of("productSku", "PG-MTR-01", "requestedQty", 5))
                ));
            };
            Future<WorkflowOperationInvocationOutcome> f1 = pool.submit(task);
            Future<WorkflowOperationInvocationOutcome> f2 = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            WorkflowOperationInvocationOutcome o1 = f1.get(15, TimeUnit.SECONDS);
            WorkflowOperationInvocationOutcome o2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(o1.success()).isTrue();
            assertThat(o2.success()).isTrue();
            assertThat(o1.executionId()).isEqualTo(o2.executionId());
            assertThat(o1.idempotentReplay() || o2.idempotentReplay()).isTrue();
        } finally {
            pool.shutdownNow();
        }

        String expectedConcKey = "wf:" + concInstId.toString().replace("-", "")
                + ":" + opPhase.getId().toString().replace("-", "") + ":s1";
        assertThat(executionRepo.findByTenantIdAndOperationCodeAndIdempotencyKey(
                tenantA, MfgInventoryAvailabilityHandler.OPERATION_CODE, expectedConcKey)).isPresent();
    }

    private <T> T runWithPrincipal(AuthenticatedPrincipal p, Callable<T> fn) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, List.of()));
        try {
            return fn.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
