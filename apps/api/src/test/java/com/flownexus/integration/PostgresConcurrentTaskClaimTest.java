package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstanceHistory;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 4 Additional Verification — Concurrent Task Claim on real PostgreSQL 16.
 * Uses two independent threads/HTTP-style MockMvc requests backed by separate PostgreSQL
 * connections and transactions from HikariCP.
 * Run against isolated test DB `flownexus_test_pg` with FLOW_NEXUS_RUN_PG_CONCURRENCY=true.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_CONCURRENCY", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus_test_pg",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql",
        "flownexus.security.ip-rate-limit-per-minute=500"
})
class PostgresConcurrentTaskClaimTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired WorkflowTaskRepository taskRepository;
    @Autowired WorkflowInstanceHistoryRepository historyRepository;

    @Test
    void concurrentClaimWithTwoIndependentPostgresTransactionsAllowsExactlyOneWinner() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "PgConcOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID deptId = UUID.randomUUID();
        departmentRepository.save(new Department(deptId, tenantId, orgId, "PgFinance-" + uniq, now));

        UUID emp1Id = createUser(tenantId, orgId, "pgemp1-" + uniq + "@org.local", deptId, now);
        UUID emp2Id = createUser(tenantId, orgId, "pgemp2-" + uniq + "@org.local", deptId, now);

        String emp1Token = login(tenantId, "pgemp1-" + uniq + "@org.local");
        String emp2Token = login(tenantId, "pgemp2-" + uniq + "@org.local");

        // Create and publish workflow + submit instance
        String wfResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "PG Concurrency WF " + uniq))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(wfResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        addPhase(emp1Token, defId, verId, 1, "START", "Start", null, null);
        addPhase(emp1Token, defId, verId, 2, "APPROVAL", "Finance", deptId, "FINANCE_APPROVER");
        addPhase(emp1Token, defId, verId, 3, "END", "End", null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk());

        String draftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{\"amount\":100}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(draftResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk());

        String tasksResp = mockMvc.perform(get("/api/instances/" + instId + "/tasks")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(objectMapper.readTree(tasksResp).get(0).get("id").asText());

        // Launch 2 concurrent claim requests synchronized on a CountDownLatch
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Future<Integer> f1 = pool.submit(() -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                            .header("Authorization", "Bearer " + emp1Token))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> f2 = pool.submit(() -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                            .header("Authorization", "Bearer " + emp2Token))
                    .andReturn().getResponse().getStatus();
        });

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int s1 = f1.get(15, TimeUnit.SECONDS);
        int s2 = f2.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        List<Integer> statuses = List.of(s1, s2);
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);

        // Verify PostgreSQL state is completely consistent
        WorkflowTask persistedTask = taskRepository.findByIdAndTenantId(taskId, tenantId).orElseThrow();
        UUID expectedWinner = (s1 == 200) ? emp1Id : emp2Id;
        assertThat(persistedTask.getStatus().name()).isEqualTo("CLAIMED");
        assertThat(persistedTask.getAssigneeId()).isEqualTo(expectedWinner);
        assertThat(persistedTask.getClaimedAt()).isNotNull();

        List<WorkflowInstanceHistory> claimEvents = historyRepository
                .findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instId, tenantId)
                .stream().filter(h -> "CLAIMED".equals(h.getAction())).toList();
        assertThat(claimEvents).hasSize(1);
        assertThat(claimEvents.get(0).getActorId()).isEqualTo(expectedWinner);
    }

    private UUID createUser(UUID tenantId, UUID orgId, String email, UUID deptId, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.setPrimaryMembership(deptId, null, now);
        tenantUserRepository.save(user);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, RoleConstants.TENANT_EMPLOYEE));
        return id;
    }

    private String login(UUID tenantId, String email) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "email", email, "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    private void addPhase(String token, UUID defId, UUID verId, int order, String nodeType,
                          String name, UUID deptId, String roleCode) throws Exception {
        var map = new HashMap<String, Object>();
        map.put("phaseOrder", order);
        map.put("nodeType", nodeType);
        map.put("name", name);
        if (deptId != null) map.put("targetDepartmentId", deptId.toString());
        if (roleCode != null) map.put("targetRoleCode", roleCode);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(map)))
                .andExpect(status().isCreated());
    }
}
