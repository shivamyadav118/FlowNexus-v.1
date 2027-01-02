package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.domain.AuditScope;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.*;
import com.flownexus.modules.identity.infrastructure.*;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgInventoryAvailabilityHandler;
import com.flownexus.modules.manufacturing.domain.MfgInventoryLedger;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.manufacturing.infrastructure.MfgInventoryLedgerRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgPurchaseRequisitionRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgStockReservationRepository;
import com.flownexus.modules.operationregistry.application.OperationExecutionService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationExecution;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationExecutionRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.operations.OperationCatalogPort;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * R4 H2 Integration Tests for Business Operation Registry & Manufacturing Pilot (R1-R3).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BusinessOperationRegistryIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository orgRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired TenantUserRepository userRepo;
    @Autowired RoleRepository roleRepo;
    @Autowired PermissionRepository permissionRepo;
    @Autowired RolePermissionRepository rolePermissionRepo;
    @Autowired TenantUserRoleRepository userRoleRepo;
    @Autowired TenantUserRoleScopeRepository scopeRepo;
    @Autowired IdentityUserService identityUserService;
    @Autowired ManufacturingService mfgService;
    @Autowired MfgInventoryLedgerRepository ledgerRepo;
    @Autowired MfgStockReservationRepository reservationRepo;
    @Autowired MfgPurchaseRequisitionRepository prRepo;
    @Autowired BusinessOperationExecutionRepository executionRepo;
    @Autowired AuditEventRepository auditRepo;
    @Autowired OperationCatalogPort operationCatalogPort;
    @Autowired OperationExecutionService operationExecutionService;

    private UUID tenantA;
    private UUID orgA;
    private UUID tenantB;
    private UUID orgB;
    private UUID deptA;

    private UUID adminAId;
    private UUID empAId;
    private UUID deptMgrAId;
    private UUID warehouseViewerAId;

    private String adminAToken;
    private String empAToken;
    private String deptMgrAToken;
    private String warehouseViewerAToken;
    private String adminBToken;

    private MfgProduct fanA;
    private MfgProduct motorA;
    private MfgProduct bladeA;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantA = UUID.randomUUID();
        orgA = UUID.randomUUID();
        orgRepo.save(new Organization(orgA, tenantA, "RegOrgA-" + uniq, OrganizationStatus.ACTIVE, now));
        deptA = UUID.randomUUID();
        deptRepo.save(new Department(deptA, tenantA, orgA, "Prod-" + uniq, now));

        adminAId = createUser(tenantA, orgA, "reg-admin-a-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        empAId = createUser(tenantA, orgA, "reg-emp-a-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptA, adminAId, now);
        deptMgrAId = createUser(tenantA, orgA, "reg-mgr-a-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, deptA, adminAId, now);

        // Create a custom organization-scoped Warehouse Inventory Reader user (has OPERATION_REGISTRY_READ + MFG_INVENTORY_READ)
        UUID customRoleId = UUID.randomUUID();
        String customRoleCode = "WAREHOUSE_VIEWER_" + uniq.toUpperCase();
        roleRepo.save(new Role(customRoleId, tenantA, orgA, "TENANT", customRoleCode, "Warehouse Viewer", "Org-wide stock reader", false, now));
        Permission regReadPerm = permissionRepo.findByCode("OPERATION_REGISTRY_READ").orElseThrow();
        Permission mfgReadPerm = permissionRepo.findByCode(MfgInventoryAvailabilityHandler.REQUIRED_PERMISSION).orElseThrow();
        rolePermissionRepo.save(new RolePermission(UUID.randomUUID(), customRoleId, regReadPerm.getId()));
        rolePermissionRepo.save(new RolePermission(UUID.randomUUID(), customRoleId, mfgReadPerm.getId()));

        warehouseViewerAId = UUID.randomUUID();
        String viewerEmail = "reg-viewer-a-" + uniq + "@org.local";
        TenantUser viewer = new TenantUser(warehouseViewerAId, tenantA, orgA, viewerEmail,
                passwordEncoder.encode("Pass123!"), "Warehouse Viewer", TenantUserStatus.ACTIVE, now);
        viewer.markEmailVerified(now);
        viewer.setPrimaryMembership(deptA, null, now);
        userRepo.save(viewer);
        TenantUserRole viewerAssignment = userRoleRepo.save(new TenantUserRole(
                UUID.randomUUID(), tenantA, warehouseViewerAId, customRoleCode, customRoleId, null, adminAId, now));
        scopeRepo.save(TenantUserRoleScope.organization(tenantA, viewerAssignment.getId(), adminAId, now));

        // Grant deptMgrA MFG_INVENTORY_READ on a custom dept-scoped role too (still must be denied by ORGANIZATION scope check!)
        UUID deptViewerRoleId = UUID.randomUUID();
        String deptViewerCode = "DEPT_INV_VIEW_" + uniq.toUpperCase();
        roleRepo.save(new Role(deptViewerRoleId, tenantA, orgA, "TENANT", deptViewerCode, "Dept Inv View", "Dept scoped", false, now));
        rolePermissionRepo.save(new RolePermission(UUID.randomUUID(), deptViewerRoleId, mfgReadPerm.getId()));
        TenantUserRole mgrExtraAssign = userRoleRepo.save(new TenantUserRole(
                UUID.randomUUID(), tenantA, deptMgrAId, deptViewerCode, deptViewerRoleId, deptA, adminAId, now));
        scopeRepo.save(TenantUserRoleScope.department(tenantA, mgrExtraAssign.getId(), deptA, adminAId, now));

        adminAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantA, "reg-admin-a-" + uniq + "@org.local", "Pass123!");
        empAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantA, "reg-emp-a-" + uniq + "@org.local", "Pass123!");
        deptMgrAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantA, "reg-mgr-a-" + uniq + "@org.local", "Pass123!");
        warehouseViewerAToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantA, viewerEmail, "Pass123!");

        // Tenant B setup
        tenantB = UUID.randomUUID();
        orgB = UUID.randomUUID();
        orgRepo.save(new Organization(orgB, tenantB, "RegOrgB-" + uniq, OrganizationStatus.ACTIVE, now));
        createUser(tenantB, orgB, "reg-admin-b-" + uniq + "@other.local", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        adminBToken = Phase1TestHelper.loginByEmail(mockMvc, objectMapper, userRepo, tenantB, "reg-admin-b-" + uniq + "@other.local", "Pass123!");

        // Manufacturing catalog & stock in Tenant A
        mfgService.createUom(tenantA, "PCS", "Pieces");
        fanA = mfgService.createProduct(tenantA, "FAN-100", "Ceiling Fan 48in", "FINISHED_GOOD", "PCS", 20L);
        motorA = mfgService.createProduct(tenantA, "MOTOR-01", "BLDC Motor", "RAW_MATERIAL", "PCS", 50L);
        bladeA = mfgService.createProduct(tenantA, "BLADE-01", "Aluminum Blade", "RAW_MATERIAL", "PCS", 100L);
        mfgService.addBomItem(tenantA, fanA.getId(), motorA.getId(), 1L, 1);
        mfgService.addBomItem(tenantA, fanA.getId(), bladeA.getId(), 3L, 1);
        mfgService.seedStock(tenantA, fanA.getId(), 5L, "OPEN-FAN", adminAId);
        mfgService.seedStock(tenantA, motorA.getId(), 40L, "OPEN-MOT", adminAId);
        mfgService.seedStock(tenantA, bladeA.getId(), 300L, "OPEN-BLD", adminAId);
    }

    @Test
    void separatesAdminCatalogFromAiAndEmployeeCatalogWithDefaultDisabled() throws Exception {
        // 1. DEFAULT_DISABLED: Admin sees it with enabled=false in /admin/registry
        mockMvc.perform(get("/api/v1/operations/admin/registry")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].operationCode").value(MfgInventoryAvailabilityHandler.OPERATION_CODE))
                .andExpect(jsonPath("$[0].enabled").value(false));

        // 2. Non-admin cannot access admin registry -> 403
        mockMvc.perform(get("/api/v1/operations/admin/registry")
                        .header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/operations/admin/registry")
                        .header("Authorization", "Bearer " + warehouseViewerAToken))
                .andExpect(status().isForbidden());

        // 3. Disabled operation is invisible in Employee catalog & AI discovery (/api/v1/ai/operations & OperationCatalogPort)
        mockMvc.perform(get("/api/v1/operations/catalog")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/v1/ai/operations")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/v1/operations/catalog/" + MfgInventoryAvailabilityHandler.OPERATION_CODE)
                        .header("Authorization", "Bearer " + warehouseViewerAToken))
                .andExpect(status().isNotFound());

        AuthenticatedPrincipal viewerPrincipal = new AuthenticatedPrincipal(
                warehouseViewerAId, PrincipalScope.TENANT, tenantA, orgA, "viewer", Set.of("WAREHOUSE_VIEWER"), 1L, "t1");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(viewerPrincipal, null, java.util.List.of()));
        try {
            assertThat(operationCatalogPort.listEnabledAndAuthorized(viewerPrincipal)).isEmpty();
        } finally {
            SecurityContextHolder.clearContext();
        }

        // 4. Executing while DEFAULT_DISABLED -> 409 for authorized admin, 403 for unauthorized employee
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":10}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + empAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":10}"))
                .andExpect(status().isForbidden());

        // 5. Org Admin enables the operation
        mockMvc.perform(put("/api/v1/operations/admin/registry/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/config")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        // 6. Now authorized Warehouse Viewer & AI see it, but regular employee & dept-scoped manager STILL do NOT!
        mockMvc.perform(get("/api/v1/operations/catalog")
                        .header("Authorization", "Bearer " + warehouseViewerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].operationCode").value(MfgInventoryAvailabilityHandler.OPERATION_CODE));
        mockMvc.perform(get("/api/v1/ai/operations")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].operationCode").value(MfgInventoryAvailabilityHandler.OPERATION_CODE));

        mockMvc.perform(get("/api/v1/operations/catalog")
                        .header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/v1/operations/catalog")
                        .header("Authorization", "Bearer " + deptMgrAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(viewerPrincipal, null, java.util.List.of()));
        try {
            assertThat(operationCatalogPort.listEnabledAndAuthorized(viewerPrincipal)).hasSize(1);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void pilotExecutionChecksAvailabilityWithoutMutationsEnforcesRbacTenantIsolationAndIdempotency() throws Exception {
        // Enable in Tenant A and Tenant B
        mockMvc.perform(put("/api/v1/operations/admin/registry/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/config")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/operations/admin/registry/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/config")
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk());

        // Authorized custom ORG-scoped viewer executes availability check on FAN-100 for 100 units
        String resBody = mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + warehouseViewerAToken)
                        .header("Idempotency-Key", "avail-fan-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sku", "FAN-100",
                                "requestedQty", 100))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.output.sku").value("FAN-100"))
                .andExpect(jsonPath("$.output.availableQty").value(5))
                .andExpect(jsonPath("$.output.reservedQty").value(0))
                .andExpect(jsonPath("$.output.reorderLevel").value(20))
                .andExpect(jsonPath("$.output.lowStock").value(true))
                .andExpect(jsonPath("$.output.sufficientDirect").value(false))
                .andExpect(jsonPath("$.output.shortageQty").value(95))
                .andExpect(jsonPath("$.output.bomComponentsChecked").value(true))
                .andExpect(jsonPath("$.output.allBomComponentsSufficient").value(false))
                .andReturn().getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(resBody);
        assertThat(json.get("output").get("components")).hasSize(2);

        // ZERO side effects on inventory, reservations, or purchase requisitions
        MfgInventoryLedger fanLedger = ledgerRepo.findByTenantIdAndProductId(tenantA, fanA.getId()).orElseThrow();
        MfgInventoryLedger motorLedger = ledgerRepo.findByTenantIdAndProductId(tenantA, motorA.getId()).orElseThrow();
        assertThat(fanLedger.getAvailableQty()).isEqualTo(5L);
        assertThat(fanLedger.getReservedQty()).isZero();
        assertThat(motorLedger.getAvailableQty()).isEqualTo(40L);
        assertThat(motorLedger.getReservedQty()).isZero();
        assertThat(reservationRepo.findAll().stream().filter(r -> r.getTenantId().equals(tenantA))).isEmpty();
        assertThat(prRepo.findAll().stream().filter(pr -> pr.getTenantId().equals(tenantA))).isEmpty();

        // Idempotent replay with same key & different JSON key order returns stored receipt cleanly
        UUID firstExecutionId = UUID.fromString(json.get("executionId").asText());
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + warehouseViewerAToken)
                        .header("Idempotency-Key", "avail-fan-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedQty\":100,\"sku\":\"FAN-100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionId").value(firstExecutionId.toString()))
                .andExpect(jsonPath("$.replayed").value(true));

        // Same Idempotency-Key with DIFFERENT payload -> 409 Conflict
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + warehouseViewerAToken)
                        .header("Idempotency-Key", "avail-fan-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":200}"))
                .andExpect(status().isConflict());

        // Unauthorized regular employee & dept-scoped manager denied -> 403
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + empAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":10}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + deptMgrAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":10}"))
                .andExpect(status().isForbidden());

        // Cross-tenant productId query from Tenant B -> non-disclosing 404
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fanA.getId().toString(),
                                "requestedQty", 10))))
                .andExpect(status().isNotFound());

        // Invalid input schema (extra unexpected field / qty <= 0) -> 400
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + warehouseViewerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sku", "FAN-100",
                                "requestedQty", 10,
                                "tenantId", tenantB.toString()))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + warehouseViewerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":0}"))
                .andExpect(status().isBadRequest());

        // Unregistered operation code -> 404
        mockMvc.perform(post("/api/v1/operations/DOES_NOT_EXIST/execute")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());

        // Execution identity separation & Audit events verified
        BusinessOperationExecution storedExec = executionRepo
                .findByTenantIdAndOperationCodeAndIdempotencyKey(tenantA, MfgInventoryAvailabilityHandler.OPERATION_CODE, "avail-fan-100")
                .orElseThrow();
        assertThat(storedExec.getRequesterId()).isEqualTo(warehouseViewerAId);
        assertThat(storedExec.getApproverId()).isNull();
        assertThat(storedExec.getSystemExecutorId()).isNull();

        assertThat(auditRepo.findByTenantIdAndScopeOrderByOccurredAtDesc(tenantA, AuditScope.TENANT))
                .extracting(e -> e.getAction())
                .contains("OPERATION_CONFIG_UPDATED", "OPERATION_EXECUTED", "OPERATION_IDEMPOTENT_REPLAY");
    }

    @Test
    void suspendedOrganizationCannotExecuteOrDiscoverEnabledOperations() throws Exception {
        mockMvc.perform(put("/api/v1/operations/admin/registry/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/config")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk());

        // Suspend Tenant A directly
        Organization oa = orgRepo.findByTenantId(tenantA).orElseThrow();
        oa.suspend(Instant.now());
        orgRepo.save(oa);

        // Discovery port & REST filter cleanly on suspended organization
        AuthenticatedPrincipal adminPrincipal = new AuthenticatedPrincipal(
                adminAId, PrincipalScope.TENANT, tenantA, orgA, "admin", Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "t2");
        assertThat(operationCatalogPort.listEnabledAndAuthorized(adminPrincipal)).isEmpty();

        // HTTP filter rejects JWT of suspended organization immediately with 401
        mockMvc.perform(post("/api/v1/operations/" + MfgInventoryAvailabilityHandler.OPERATION_CODE + "/execute")
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"FAN-100\",\"requestedQty\":10}"))
                .andExpect(status().isUnauthorized());

        // Direct service invocation also revalidates active organization status cleanly
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminPrincipal, null, java.util.List.of()));
        try {
            assertThatThrownBy(() -> operationExecutionService.executeSync(
                    adminPrincipal,
                    MfgInventoryAvailabilityHandler.OPERATION_CODE,
                    Map.of("sku", "FAN-100", "requestedQty", 10),
                    null))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Organization is not active");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private UUID createUser(UUID tId, UUID oId, String email, String role, UUID deptId, UUID grantedBy, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tId, oId, email, passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        user.setPrimaryMembership(deptId, null, now);
        userRepo.save(user);
        identityUserService.assignRole(tId, id, role, deptId, grantedBy);
        return id;
    }
}
