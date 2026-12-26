package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.sla.domain.SlaTracker;
import com.flownexus.modules.sla.infrastructure.SlaTrackerRepository;
import com.flownexus.modules.workflowruntime.domain.BranchStatus;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.TaskStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstanceHistory;
import com.flownexus.modules.workflowruntime.domain.WorkflowParallelBranch;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowParallelBranchRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PostgreSQL 16 verification for WF-DEC-02 concurrent ANY_ONE parallel approvals
 * and concurrent ANY_ONE approval vs rejection.
 * Exercises real PostgreSQL row-level locking (findByIdAndTenantIdForUpdate) across
 * two independent threads and transactions.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
class PostgresPhase5AnyOneConcurrencyTest {

    private static final Logger log = LoggerFactory.getLogger(PostgresPhase5AnyOneConcurrencyTest.class);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired WorkflowInstanceRepository instanceRepository;
    @Autowired WorkflowTaskRepository taskRepository;
    @Autowired WorkflowParallelBranchRepository branchRepository;
    @Autowired SlaTrackerRepository slaTrackerRepository;
    @Autowired SlaService slaService;
    @Autowired WorkflowInstanceHistoryRepository historyRepository;

    @Test
    void postgresConcurrentAnyOneApprovalsSerializeWithForUpdateAndCancelSibling() throws Exception {
        verifyPostgres16AndFlyway();

        TestScenario s = setupAnyOneScenario("PgAnyOne");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + s.instId + "/tasks/" + s.legalTaskId + "/approve")
                                .header("Authorization", "Bearer " + s.legalToken))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + s.instId + "/tasks/" + s.securityTaskId + "/approve")
                                .header("Authorization", "Bearer " + s.securityToken))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int s1 = f1.get(15, TimeUnit.SECONDS);
            int s2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);
        } finally {
            shutdownExecutorReliably(pool);
        }

        var inst = instanceRepository.findByIdAndTenantId(s.instId, s.tenantId).orElseThrow();
        assertThat(inst.getStatus()).isEqualTo(InstanceStatus.COMPLETED);

        List<WorkflowTask> persistedTasks = taskRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        assertThat(persistedTasks).hasSize(2);
        WorkflowTask completedTask = persistedTasks.stream()
                .filter(t -> t.getStatus() == TaskStatus.COMPLETED)
                .findFirst().orElseThrow();
        WorkflowTask cancelledTask = persistedTasks.stream()
                .filter(t -> t.getStatus() == TaskStatus.CANCELLED)
                .findFirst().orElseThrow();
        assertThat(completedTask.getId()).isNotEqualTo(cancelledTask.getId());

        List<WorkflowParallelBranch> branches = branchRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        assertThat(branches).hasSize(2);
        assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.COMPLETED).count()).isEqualTo(1);
        assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.CANCELLED).count()).isEqualTo(1);

        List<SlaTracker> trackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        assertThat(trackers).hasSize(2);
        assertThat(trackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.COMPLETED);
            assertThat(tr.getCompletedAt()).isNotNull();
            assertThat(tr.getBreachedAt()).isNull();
        });

        List<WorkflowInstanceHistory> history = historyRepository
                .findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(s.instId, s.tenantId);
        List<WorkflowInstanceHistory> approvedEvents = history.stream()
                .filter(h -> "APPROVED".equals(h.getAction())).toList();
        List<WorkflowInstanceHistory> cancelledEvents = history.stream()
                .filter(h -> "AUTO_CANCELLED_ANY_ONE".equals(h.getAction())).toList();
        assertThat(approvedEvents).hasSize(1);
        assertThat(approvedEvents.get(0).getTaskId()).isEqualTo(completedTask.getId());
        assertThat(cancelledEvents).hasSize(1);
        assertThat(cancelledEvents.get(0).getTaskId()).isEqualTo(cancelledTask.getId());
    }

    @Test
    void postgresConcurrentAnyOneApprovalVsRejectionSerializesCleanly() throws Exception {
        verifyPostgres16AndFlyway();

        TestScenario s = setupAnyOneScenario("PgAnyOneAvR");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> approveFuture = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + s.instId + "/tasks/" + s.legalTaskId + "/approve")
                                .header("Authorization", "Bearer " + s.legalToken))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> rejectFuture = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + s.instId + "/tasks/" + s.securityTaskId + "/reject")
                                .header("Authorization", "Bearer " + s.securityToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of("reasonCode", "PG_RACE_REJECT"))))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int approveStatus = approveFuture.get(15, TimeUnit.SECONDS);
            int rejectStatus = rejectFuture.get(15, TimeUnit.SECONDS);
            assertThat(List.of(approveStatus, rejectStatus)).containsExactlyInAnyOrder(200, 409);
        } finally {
            shutdownExecutorReliably(pool);
        }

        var inst = instanceRepository.findByIdAndTenantId(s.instId, s.tenantId).orElseThrow();
        List<WorkflowTask> persistedTasks = taskRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        List<WorkflowParallelBranch> branches = branchRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        List<SlaTracker> trackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(s.instId, s.tenantId);
        List<WorkflowInstanceHistory> history = historyRepository
                .findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(s.instId, s.tenantId);

        assertThat(persistedTasks).hasSize(2);
        assertThat(branches).hasSize(2);
        assertThat(trackers).hasSize(2);
        assertThat(trackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.COMPLETED);
            assertThat(tr.getCompletedAt()).isNotNull();
            assertThat(tr.getBreachedAt()).isNull();
        });

        if (inst.getStatus() == InstanceStatus.COMPLETED) {
            assertThat(persistedTasks).anySatisfy(t -> {
                assertThat(t.getId()).isEqualTo(s.legalTaskId);
                assertThat(t.getStatus()).isEqualTo(TaskStatus.COMPLETED);
            });
            assertThat(persistedTasks).anySatisfy(t -> {
                assertThat(t.getId()).isEqualTo(s.securityTaskId);
                assertThat(t.getStatus()).isEqualTo(TaskStatus.CANCELLED);
            });
            assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.COMPLETED).count()).isEqualTo(1);
            assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.CANCELLED).count()).isEqualTo(1);
            assertThat(history.stream().filter(h -> "APPROVED".equals(h.getAction())).toList())
                    .singleElement()
                    .satisfies(h -> assertThat(h.getTaskId()).isEqualTo(s.legalTaskId));
            assertThat(history.stream().filter(h -> "AUTO_CANCELLED_ANY_ONE".equals(h.getAction())).toList())
                    .singleElement()
                    .satisfies(h -> assertThat(h.getTaskId()).isEqualTo(s.securityTaskId));
            assertThat(history.stream().filter(h -> "REJECTED".equals(h.getAction())).count()).isZero();
        } else if (inst.getStatus() == InstanceStatus.REJECTED) {
            assertThat(persistedTasks).anySatisfy(t -> {
                assertThat(t.getId()).isEqualTo(s.securityTaskId);
                assertThat(t.getStatus()).isEqualTo(TaskStatus.REJECTED);
            });
            assertThat(persistedTasks).anySatisfy(t -> {
                assertThat(t.getId()).isEqualTo(s.legalTaskId);
                assertThat(t.getStatus()).isEqualTo(TaskStatus.CANCELLED);
            });
            assertThat(branches).allSatisfy(b -> assertThat(b.getStatus()).isEqualTo(BranchStatus.CANCELLED));
            assertThat(history.stream().filter(h -> "REJECTED".equals(h.getAction())).toList())
                    .singleElement()
                    .satisfies(h -> assertThat(h.getTaskId()).isEqualTo(s.securityTaskId));
            assertThat(history.stream().filter(h -> "APPROVED".equals(h.getAction())).count()).isZero();
            assertThat(history.stream().filter(h -> "AUTO_CANCELLED_ANY_ONE".equals(h.getAction())).count()).isZero();
        } else {
            fail("Unexpected terminal instance status: " + inst.getStatus());
        }
    }

    private void verifyPostgres16AndFlyway() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            log.info("PostgresPhase5AnyOneConcurrencyTest JDBC: product={} version={} url={}",
                    meta.getDatabaseProductName(), meta.getDatabaseProductVersion(), meta.getURL());
            assertThat(meta.getDatabaseProductName()).isEqualTo("PostgreSQL");
            assertThat(meta.getDatabaseMajorVersion()).isEqualTo(16);
        }
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank",
                String.class);
        assertThat(versions).contains("18", "19");
    }

    private void shutdownExecutorReliably(ExecutorService pool) throws InterruptedException {
        pool.shutdown();
        if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private TestScenario setupAnyOneScenario(String prefix) throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, prefix + "-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID deptId = UUID.randomUUID();
        departmentRepository.save(new Department(deptId, tenantId, orgId, "Review-" + uniq, now));

        for (String roleCode : List.of("LEGAL", "SECURITY")) {
            roleRepository.save(new Role(UUID.randomUUID(), tenantId, orgId, "TENANT",
                    roleCode, roleCode, roleCode, false, now));
        }

        UUID adminId = createUser(tenantId, orgId, deptId, "pg-admin-" + uniq + "@org.local",
                RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        createUser(tenantId, orgId, deptId, "pg-emp-" + uniq + "@org.local",
                RoleConstants.TENANT_EMPLOYEE, deptId, adminId, now);
        createUser(tenantId, orgId, deptId, "pg-legal-" + uniq + "@org.local",
                "LEGAL", deptId, adminId, now);
        createUser(tenantId, orgId, deptId, "pg-sec-" + uniq + "@org.local",
                "SECURITY", deptId, adminId, now);

        String adminToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, tenantId, "pg-admin-" + uniq + "@org.local", "Pass123!");
        String empToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, tenantId, "pg-emp-" + uniq + "@org.local", "Pass123!");
        String legalToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, tenantId, "pg-legal-" + uniq + "@org.local", "Pass123!");
        String securityToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, tenantId, "pg-sec-" + uniq + "@org.local", "Pass123!");

        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", prefix + " WF " + uniq))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        addPhase(adminToken, defId, verId, 1, "START", "Start", null, null, null);
        addPhase(adminToken, defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null, "ANY_ONE");
        UUID legalPhaseId = addPhase(adminToken, defId, verId, 3, "APPROVAL", "Legal", deptId, "LEGAL", null);
        UUID securityPhaseId = addPhase(adminToken, defId, verId, 4, "APPROVAL", "Security", deptId, "SECURITY", null);
        addPhase(adminToken, defId, verId, 5, "JOIN", "Any Join", null, null, "ANY_ONE");
        addPhase(adminToken, defId, verId, 6, "END", "End", null, null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String instResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + empToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{\"vendor\":\"PgTest\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(instResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + empToken))
                .andExpect(status().isOk());

        String tasksResp = mockMvc.perform(get("/api/instances/" + instId + "/tasks")
                        .header("Authorization", "Bearer " + empToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode tasks = objectMapper.readTree(tasksResp);
        assertThat(tasks).hasSize(2);

        UUID legalTaskId = null;
        UUID securityTaskId = null;
        for (JsonNode t : tasks) {
            if (legalPhaseId.toString().equals(t.get("phaseId").asText())) {
                legalTaskId = UUID.fromString(t.get("id").asText());
            } else if (securityPhaseId.toString().equals(t.get("phaseId").asText())) {
                securityTaskId = UUID.fromString(t.get("id").asText());
            }
        }
        assertThat(legalTaskId).isNotNull();
        assertThat(securityTaskId).isNotNull();

        List<SlaTracker> autoStarted = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(autoStarted).hasSize(2);
        assertThat(autoStarted).allSatisfy(tr -> assertThat(tr.getStatus()).isEqualTo(SlaStatus.ACTIVE));
        assertThat(autoStarted.stream().map(SlaTracker::getTaskId).toList())
                .containsExactlyInAnyOrder(legalTaskId, securityTaskId);

        return new TestScenario(tenantId, instId, legalTaskId, securityTaskId, legalToken, securityToken);
    }

    private record TestScenario(
            UUID tenantId,
            UUID instId,
            UUID legalTaskId,
            UUID securityTaskId,
            String legalToken,
            String securityToken
    ) {}

    private UUID createUser(UUID tenantId, UUID orgId, UUID primaryDeptId, String email,
                            String role, UUID scopeDeptId, UUID grantedBy, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        user.setPrimaryMembership(primaryDeptId, null, now);
        tenantUserRepository.save(user);
        identityUserService.assignRole(tenantId, id, role, scopeDeptId, grantedBy);
        return id;
    }

    private UUID addPhase(String token, UUID defId, UUID verId, int order, String nodeType,
                          String name, UUID targetDeptId, String roleCode, String approvalRule) throws Exception {
        var map = new HashMap<String, Object>();
        map.put("phaseOrder", order);
        map.put("nodeType", nodeType);
        map.put("name", name);
        if (targetDeptId != null) map.put("targetDepartmentId", targetDeptId.toString());
        if (roleCode != null) map.put("targetRoleCode", roleCode);
        if (approvalRule != null) map.put("approvalRule", approvalRule);

        String resp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(map)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }
}
