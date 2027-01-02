package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.sla.domain.SlaTracker;
import com.flownexus.modules.sla.infrastructure.SlaTrackerRepository;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.BranchStatus;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.TaskStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstanceHistory;
import com.flownexus.modules.workflowruntime.domain.WorkflowParallelBranch;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.modules.workflowruntime.infrastructure.TaskReassignmentHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceHistoryRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowParallelBranchRepository;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowTaskRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 5 Integration Tests — Role Queues, Atomic Claim, Reassignment,
 * Conditional Branching, and Parallel Splits with ALL Joins.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase5QueuesConditionsParallelTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired com.flownexus.modules.identity.application.IdentityUserService identityUserService;
    @Autowired WorkflowInstanceRepository instanceRepository;
    @Autowired WorkflowTaskRepository taskRepository;
    @Autowired WorkflowParallelBranchRepository branchRepository;
    @Autowired SlaTrackerRepository slaTrackerRepository;
    @Autowired SlaService slaService;
    @Autowired WorkflowRuntimeService workflowRuntimeService;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired WorkflowInstanceHistoryRepository historyRepository;
    @Autowired TaskReassignmentHistoryRepository reassignmentHistoryRepository;
    @Autowired AuditEventRepository auditEventRepository;

    private UUID tenantId;
    private UUID orgId;
    private UUID deptId;
    private UUID otherDeptId;
    private UUID otherTenantId;
    private UUID adminId;
    private UUID emp1Id;
    private UUID emp2Id;
    private UUID fin1Id;
    private UUID fin2Id;
    private String emp1Token;
    private String emp2Token;
    private String mgrToken;
    private String adminToken;
    private String fin1Token;
    private String fin2Token;
    private String vpToken;
    private String leadToken;
    private String legalToken;
    private String securityToken;
    private String otherDeptFinToken;
    private String otherDeptMgrToken;
    private String otherTenantAdminToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "P5Org-" + uniq, OrganizationStatus.ACTIVE, now));

        deptId = UUID.randomUUID();
        departmentRepository.save(new Department(deptId, tenantId, orgId, "Finance-" + uniq, now));

        otherDeptId = UUID.randomUUID();
        departmentRepository.save(new Department(otherDeptId, tenantId, orgId, "Operations-" + uniq, now));

        for (String roleCode : List.of("FINANCE_APPROVER", "VP", "LEAD", "LEGAL", "SECURITY")) {
            roleRepository.save(new Role(UUID.randomUUID(), tenantId, orgId, "TENANT",
                    roleCode, roleCode, roleCode, false, now));
        }

        adminId = createUser("admin-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, null, null, now);
        emp1Id = createUser("emp1-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptId, adminId, now);
        emp2Id = createUser("emp2-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptId, adminId, now);
        createUser("mgr-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, deptId, adminId, now);

        fin1Id = createUser("fin1-" + uniq + "@org.local", "FINANCE_APPROVER", deptId, adminId, now);
        fin2Id = createUser("fin2-" + uniq + "@org.local", "FINANCE_APPROVER", deptId, adminId, now);
        createUser("vp-" + uniq + "@org.local", "VP", deptId, adminId, now);
        createUser("lead-" + uniq + "@org.local", "LEAD", deptId, adminId, now);
        createUser("legal-" + uniq + "@org.local", "LEGAL", deptId, adminId, now);
        createUser("security-" + uniq + "@org.local", "SECURITY", deptId, adminId, now);

        createUser("other-fin-" + uniq + "@org.local", "FINANCE_APPROVER", otherDeptId, adminId, now);
        createUser("other-mgr-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, otherDeptId, adminId, now);

        adminToken = login("admin-" + uniq + "@org.local");
        emp1Token = login("emp1-" + uniq + "@org.local");
        emp2Token = login("emp2-" + uniq + "@org.local");
        mgrToken = login("mgr-" + uniq + "@org.local");
        fin1Token = login("fin1-" + uniq + "@org.local");
        fin2Token = login("fin2-" + uniq + "@org.local");
        vpToken = login("vp-" + uniq + "@org.local");
        leadToken = login("lead-" + uniq + "@org.local");
        legalToken = login("legal-" + uniq + "@org.local");
        securityToken = login("security-" + uniq + "@org.local");
        otherDeptFinToken = login("other-fin-" + uniq + "@org.local");
        otherDeptMgrToken = login("other-mgr-" + uniq + "@org.local");

        // Second tenant for cross-tenant isolation assertions
        otherTenantId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        organizationRepository.save(new Organization(otherOrgId, otherTenantId, "OtherP5Org-" + uniq, OrganizationStatus.ACTIVE, now));
        UUID otherAdminId = UUID.randomUUID();
        String otherAdminEmail = "other-admin-" + uniq + "@other.local";
        TenantUser otherAdmin = new TenantUser(otherAdminId, otherTenantId, otherOrgId, otherAdminEmail,
                passwordEncoder.encode("Pass123!"), otherAdminEmail, TenantUserStatus.ACTIVE, now);
        otherAdmin.markEmailVerified(now);
        tenantUserRepository.save(otherAdmin);
        identityUserService.assignRole(otherTenantId, otherAdminId, RoleConstants.TENANT_ORG_ADMIN, null, null);
        otherTenantAdminToken = Phase1TestHelper.loginByEmail(
                mockMvc, objectMapper, tenantUserRepository, otherTenantId, otherAdminEmail, "Pass123!");
    }

    @Test
    void queueAtomicClaimAndManagerReassignment() throws Exception {
        // Publish 1-step workflow targeted at Finance dept + FINANCE_APPROVER role queue
        UUID defId = createWorkflow("Queue WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "APPROVAL", "Finance Review", deptId, "FINANCE_APPROVER");
        addPhase(defId, verId, 3, "END", "End", null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"amount\":200}");

        // Ordinary employee without FINANCE_APPROVER does not see FINANCE_APPROVER queue tasks
        String empQueueResp = mockMvc.perform(get("/api/queues/tasks?roleCode=FINANCE_APPROVER")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(empQueueResp)).isEmpty();

        // Authorized FINANCE_APPROVER sees the queued task
        String queueResp = mockMvc.perform(get("/api/queues/tasks?roleCode=FINANCE_APPROVER")
                        .header("Authorization", "Bearer " + fin1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode q = objectMapper.readTree(queueResp);
        assertThat(q.size()).isEqualTo(1);
        UUID taskId = UUID.fromString(q.get(0).get("id").asText());

        // Ordinary employee cannot claim or approve FINANCE_APPROVER task -> 403
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isForbidden());

        // Cross-department FINANCE_APPROVER cannot claim Finance dept task -> 403
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + otherDeptFinToken))
                .andExpect(status().isForbidden());

        // Cross-tenant admin cannot claim, approve, or reassign -> 404 (non-disclosing)
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + otherTenantAdminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + otherTenantAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin2Id.toString()))))
                .andExpect(status().isNotFound());

        // fin1 claims atomically -> CLAIMED
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + fin1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLAIMED"))
                .andExpect(jsonPath("$.assigneeId").value(fin1Id.toString()));

        // fin2 races to claim same task -> 409 CONFLICT
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + fin2Token))
                .andExpect(status().isConflict());

        // Ordinary employee and cross-department manager cannot reassign -> 403
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin2Id.toString()))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + otherDeptMgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin2Id.toString()))))
                .andExpect(status().isForbidden());

        // Authorized Dept Manager reassigns to fin2 -> originalClaimantId preserved as fin1Id!
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin2Id.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").value(fin2Id.toString()))
                .andExpect(jsonPath("$.originalClaimantId").value(fin1Id.toString()));

        // Reassigned fin2 approves to complete the workflow
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + fin2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void concurrentClaimsAllowExactlyOneSuccessfulClaimant() throws Exception {
        UUID defId = createWorkflow("Concurrent Queue WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "APPROVAL", "Finance Review", deptId, "FINANCE_APPROVER");
        addPhase(defId, verId, 3, "END", "End", null, null);
        publish(defId);

        createAndSubmit(defId, "{\"amount\":300}");
        String queueResp = mockMvc.perform(get("/api/queues/tasks?roleCode=FINANCE_APPROVER")
                        .header("Authorization", "Bearer " + fin1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(objectMapper.readTree(queueResp).get(0).get("id").asText());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                                .header("Authorization", "Bearer " + fin1Token))
                        .andReturn();
                return res.getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                                .header("Authorization", "Bearer " + fin2Token))
                        .andReturn();
                return res.getResponse().getStatus();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int s1 = f1.get(10, TimeUnit.SECONDS);
            int s2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(Set.of(s1, s2)).isEqualTo(new HashSet<>(List.of(200, 409)));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void conditionalBranchRoutesBasedOnFormData() throws Exception {
        UUID defId = createWorkflow("Conditional WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        UUID condPhaseId = addPhase(defId, verId, 2, "CONDITION", "Amount Check", null, null);
        UUID highPhaseId = addPhase(defId, verId, 3, "APPROVAL", "VP Approval", deptId, "VP");
        UUID lowPhaseId  = addPhase(defId, verId, 4, "APPROVAL", "Lead Approval", deptId, "LEAD");
        addPhase(defId, verId, 5, "END", "End", null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/conditions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId.toString(),
                                "expression", "amount > 1000",
                                "truePhaseId", highPhaseId.toString(),
                                "falsePhaseId", lowPhaseId.toString()))))
                .andExpect(status().isCreated());
        publish(defId);

        // High amount (> 1000) -> routes to VP Approval; LEAD task is never created
        UUID highInst = createAndSubmit(defId, "{\"amount\":2500}");
        JsonNode highTasks = getTasks(highInst);
        assertThat(highTasks.size()).isEqualTo(1);
        assertThat(highTasks.get(0).get("phaseId").asText()).isEqualTo(highPhaseId.toString());

        UUID highTaskId = UUID.fromString(highTasks.get(0).get("id").asText());
        // Ordinary employee and LEAD cannot approve VP task -> 403
        mockMvc.perform(post("/api/instances/" + highInst + "/tasks/" + highTaskId + "/approve")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/instances/" + highInst + "/tasks/" + highTaskId + "/approve")
                        .header("Authorization", "Bearer " + leadToken))
                .andExpect(status().isForbidden());

        // Authorized VP approves -> COMPLETED; still no LEAD task created
        mockMvc.perform(post("/api/instances/" + highInst + "/tasks/" + highTaskId + "/approve")
                        .header("Authorization", "Bearer " + vpToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(getTasks(highInst).size()).isEqualTo(1);

        // Low amount (<= 1000) -> routes to Lead Approval; VP task is never created
        UUID lowInst = createAndSubmit(defId, "{\"amount\":500}");
        JsonNode lowTasks = getTasks(lowInst);
        assertThat(lowTasks.size()).isEqualTo(1);
        assertThat(lowTasks.get(0).get("phaseId").asText()).isEqualTo(lowPhaseId.toString());

        UUID lowTaskId = UUID.fromString(lowTasks.get(0).get("id").asText());
        // VP cannot approve LEAD task -> 403
        mockMvc.perform(post("/api/instances/" + lowInst + "/tasks/" + lowTaskId + "/approve")
                        .header("Authorization", "Bearer " + vpToken))
                .andExpect(status().isForbidden());

        // Authorized LEAD approves -> COMPLETED; still no VP task created
        mockMvc.perform(post("/api/instances/" + lowInst + "/tasks/" + lowTaskId + "/approve")
                        .header("Authorization", "Bearer " + leadToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(getTasks(lowInst).size()).isEqualTo(1);
    }

    @Test
    void parallelSplitWaitsForAllBranchesBeforeJoinAndCompletes() throws Exception {
        UUID defId = createWorkflow("Parallel WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null);
        UUID legalPhaseId = addPhase(defId, verId, 3, "APPROVAL", "Legal Review", deptId, "LEGAL");
        UUID securityPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Security Review", deptId, "SECURITY");
        addPhase(defId, verId, 5, "JOIN", "All Join", null, null);
        addPhase(defId, verId, 6, "END", "End", null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"Acme\"}");
        JsonNode tasks = getTasks(instId);
        assertThat(tasks.size()).isEqualTo(2);

        UUID legalTaskId = null;
        UUID securityTaskId = null;
        for (JsonNode t : tasks) {
            assertThat(t.get("branchId").asText()).startsWith("branch-");
            if (legalPhaseId.toString().equals(t.get("phaseId").asText())) {
                legalTaskId = UUID.fromString(t.get("id").asText());
            } else if (securityPhaseId.toString().equals(t.get("phaseId").asText())) {
                securityTaskId = UUID.fromString(t.get("id").asText());
            }
        }
        assertThat(legalTaskId).isNotNull();
        assertThat(securityTaskId).isNotNull();

        // Ordinary employee and SECURITY user cannot approve LEGAL task -> 403
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + legalTaskId + "/approve")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + legalTaskId + "/approve")
                        .header("Authorization", "Bearer " + securityToken))
                .andExpect(status().isForbidden());

        // Authorized LEGAL user approves first branch -> instance still IN_PROGRESS (waiting for ALL join)
        List<SlaTracker> activeTrackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(activeTrackers).hasSize(2);
        assertThat(activeTrackers).allSatisfy(tr -> assertThat(tr.getStatus()).isEqualTo(SlaStatus.ACTIVE));

        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + legalTaskId + "/approve")
                        .header("Authorization", "Bearer " + legalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // LEGAL user cannot approve SECURITY task -> 403
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + securityTaskId + "/approve")
                        .header("Authorization", "Bearer " + legalToken))
                .andExpect(status().isForbidden());

        // Authorized SECURITY user approves second branch -> ALL branches complete -> COMPLETED
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + securityTaskId + "/approve")
                        .header("Authorization", "Bearer " + securityToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        List<SlaTracker> completedTrackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(completedTrackers).hasSize(2);
        assertThat(completedTrackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.COMPLETED);
            assertThat(tr.getCompletedAt()).isNotNull();
        });
    }

    @Test
    void parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling() throws Exception {
        UUID defId = createWorkflow("Parallel Reject WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null);
        UUID legalPhaseId = addPhase(defId, verId, 3, "APPROVAL", "Legal", deptId, "LEGAL");
        UUID securityPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Security", deptId, "SECURITY");
        addPhase(defId, verId, 5, "JOIN", "All Join", null, null);
        addPhase(defId, verId, 6, "END", "End", null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"Risky\"}");
        JsonNode tasks = getTasks(instId);
        assertThat(tasks.size()).isEqualTo(2);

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

        List<SlaTracker> initialTrackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(initialTrackers).hasSize(2);
        assertThat(initialTrackers).allSatisfy(tr -> assertThat(tr.getStatus()).isEqualTo(SlaStatus.ACTIVE));

        // Ordinary employee cannot reject LEGAL task -> 403
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + legalTaskId + "/reject")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SECURITY_RISK"))))
                .andExpect(status().isForbidden());

        // Authorized LEGAL user rejects -> instance REJECTED immediately
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + legalTaskId + "/reject")
                        .header("Authorization", "Bearer " + legalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SECURITY_RISK"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        // Sibling SECURITY task must be CANCELLED and LEGAL task must be REJECTED
        JsonNode afterTasks = getTasks(instId);
        boolean foundRejected = false;
        boolean foundCancelled = false;
        for (JsonNode t : afterTasks) {
            if (t.get("id").asText().equals(legalTaskId.toString())) {
                assertThat(t.get("status").asText()).isEqualTo("REJECTED");
                foundRejected = true;
            }
            if (t.get("id").asText().equals(securityTaskId.toString())) {
                assertThat(t.get("status").asText()).isEqualTo("CANCELLED");
                foundCancelled = true;
            }
        }
        assertThat(foundRejected).isTrue();
        assertThat(foundCancelled).isTrue();

        // P1: Parallel rejection closes all instance SLA trackers
        List<SlaTracker> trackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(trackers).hasSize(2);
        assertThat(trackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.COMPLETED);
            assertThat(tr.getCompletedAt()).isNotNull();
        });

        // P1: Audit event persisted for instance REJECT
        List<AuditEvent> audits = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId);
        assertThat(audits).anyMatch(a -> "REJECT".equals(a.getAction()) && instId.toString().equals(a.getEntityId()));
    }

    @Test
    void concurrentAnyOneApprovalsAllowOneWinnerAndCancelSibling() throws Exception {
        UUID defId = createWorkflow("Concurrent ANY_ONE WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null, "ANY_ONE");
        UUID legalPhaseId = addPhase(defId, verId, 3, "APPROVAL", "Legal", deptId, "LEGAL", null);
        UUID securityPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Security", deptId, "SECURITY", null);
        addPhase(defId, verId, 5, "JOIN", "Any Join", null, null, "ANY_ONE");
        addPhase(defId, verId, 6, "END", "End", null, null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"FastTrack\"}");
        JsonNode tasks = getTasks(instId);
        assertThat(tasks.size()).isEqualTo(2);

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

        List<SlaTracker> initialTrackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(initialTrackers).hasSize(2);
        assertThat(initialTrackers).allSatisfy(tr -> assertThat(tr.getStatus()).isEqualTo(SlaStatus.ACTIVE));

        UUID finalLegalTaskId = legalTaskId;
        UUID finalSecurityTaskId = securityTaskId;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + finalLegalTaskId + "/approve")
                                .header("Authorization", "Bearer " + legalToken))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + finalSecurityTaskId + "/approve")
                                .header("Authorization", "Bearer " + securityToken))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int s1 = f1.get(10, TimeUnit.SECONDS);
            int s2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(Set.of(s1, s2)).isEqualTo(new HashSet<>(List.of(200, 409)));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        // Terminal state: COMPLETED, exactly 1 COMPLETED task and 1 CANCELLED sibling task
        var inst = instanceRepository.findByIdAndTenantId(instId, tenantId).orElseThrow();
        assertThat(inst.getStatus()).isEqualTo(InstanceStatus.COMPLETED);

        List<WorkflowTask> persistedTasks = taskRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(persistedTasks).hasSize(2);
        assertThat(persistedTasks.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count()).isEqualTo(1);
        assertThat(persistedTasks.stream().filter(t -> t.getStatus() == TaskStatus.CANCELLED).count()).isEqualTo(1);

        List<WorkflowParallelBranch> branches = branchRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(branches).hasSize(2);
        assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.COMPLETED).count()).isEqualTo(1);
        assertThat(branches.stream().filter(b -> b.getStatus() == BranchStatus.CANCELLED).count()).isEqualTo(1);

        // Both SLA trackers closed (COMPLETED)
        List<SlaTracker> trackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(trackers).hasSize(2);
        assertThat(trackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.COMPLETED);
            assertThat(tr.getCompletedAt()).isNotNull();
        });

        // No duplicate APPROVED/AUTO_CANCELLED_ANY_ONE history
        List<WorkflowInstanceHistory> history = historyRepository.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instId, tenantId);
        assertThat(history.stream().filter(h -> "APPROVED".equals(h.getAction())).count()).isEqualTo(1);
        assertThat(history.stream().filter(h -> "AUTO_CANCELLED_ANY_ONE".equals(h.getAction())).count()).isEqualTo(1);
    }

    @Test
    void duplicateAndPostCompletionRequestsReturnConflictWithoutMutatingState() throws Exception {
        UUID defId = createWorkflow("Duplicate Guard WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        addPhase(defId, verId, 2, "APPROVAL", "Finance Review", deptId, "FINANCE_APPROVER", null);
        addPhase(defId, verId, 3, "END", "End", null, null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"amount\":100}");
        UUID taskId = UUID.fromString(getTasks(instId).get(0).get("id").asText());

        // First approval succeeds -> COMPLETED
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + fin1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        long historyBefore = historyRepository.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instId, tenantId).size();
        long approveAuditsBefore = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId).stream()
                .filter(a -> "APPROVE".equals(a.getAction()) && taskId.toString().equals(a.getEntityId())).count();

        // Duplicate approval -> 409 Conflict
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + fin2Token))
                .andExpect(status().isConflict());

        // Rejection after completion -> 409 Conflict
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/reject")
                        .header("Authorization", "Bearer " + fin1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "LATE"))))
                .andExpect(status().isConflict());

        // No state mutation or duplicate history/audit events
        assertThat(instanceRepository.findByIdAndTenantId(instId, tenantId).orElseThrow().getStatus())
                .isEqualTo(InstanceStatus.COMPLETED);
        assertThat(historyRepository.findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(instId, tenantId)).hasSize((int) historyBefore);
        long approveAuditsAfter = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId).stream()
                .filter(a -> "APPROVE".equals(a.getAction()) && taskId.toString().equals(a.getEntityId())).count();
        assertThat(approveAuditsAfter).isEqualTo(approveAuditsBefore);

        // Second instance: duplicate rejection -> 409 Conflict
        UUID inst2 = createAndSubmit(defId, "{\"amount\":150}");
        UUID task2 = UUID.fromString(getTasks(inst2).get(0).get("id").asText());
        mockMvc.perform(post("/api/instances/" + inst2 + "/tasks/" + task2 + "/reject")
                        .header("Authorization", "Bearer " + fin1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "BAD"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        mockMvc.perform(post("/api/instances/" + inst2 + "/tasks/" + task2 + "/reject")
                        .header("Authorization", "Bearer " + fin1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "DUP"))))
                .andExpect(status().isConflict());
    }

    @Test
    void crossTenantApproveAndRejectReturnNotFoundWithoutMutatingState() throws Exception {
        UUID defId = createWorkflow("Cross Tenant Action WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        addPhase(defId, verId, 2, "APPROVAL", "Finance Review", deptId, "FINANCE_APPROVER", null);
        addPhase(defId, verId, 3, "END", "End", null, null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"amount\":120}");
        UUID taskId = UUID.fromString(getTasks(instId).get(0).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + otherTenantAdminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/reject")
                        .header("Authorization", "Bearer " + otherTenantAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "HACK"))))
                .andExpect(status().isNotFound());

        assertThat(instanceRepository.findByIdAndTenantId(instId, tenantId).orElseThrow().getStatus())
                .isEqualTo(InstanceStatus.IN_PROGRESS);
    }

    @Test
    void conditionalRoutingWithMissingAndNullFieldsRoutesToFalseBranch() throws Exception {
        UUID defId = createWorkflow("Conditional Null WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        UUID condPhaseId = addPhase(defId, verId, 2, "CONDITION", "Amount Check", null, null, null);
        UUID highPhaseId = addPhase(defId, verId, 3, "APPROVAL", "VP Approval", deptId, "VP", null);
        UUID lowPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Lead Approval", deptId, "LEAD", null);
        addPhase(defId, verId, 5, "END", "End", null, null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/conditions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId.toString(),
                                "expression", "amount > 1000",
                                "truePhaseId", highPhaseId.toString(),
                                "falsePhaseId", lowPhaseId.toString()))))
                .andExpect(status().isCreated());
        publish(defId);

        // Missing field -> routes to falsePhaseId (LEAD)
        UUID missingInst = createAndSubmit(defId, "{}");
        JsonNode missingTasks = getTasks(missingInst);
        assertThat(missingTasks.size()).isEqualTo(1);
        assertThat(missingTasks.get(0).get("phaseId").asText()).isEqualTo(lowPhaseId.toString());

        // Null field -> routes to falsePhaseId (LEAD)
        UUID nullInst = createAndSubmit(defId, "{\"amount\":null}");
        JsonNode nullTasks = getTasks(nullInst);
        assertThat(nullTasks.size()).isEqualTo(1);
        assertThat(nullTasks.get(0).get("phaseId").asText()).isEqualTo(lowPhaseId.toString());
    }

    @Test
    void invalidConditionExpressionRejectedByValidationAndPublish() throws Exception {
        UUID defId = createWorkflow("Invalid Cond WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        UUID condPhaseId = addPhase(defId, verId, 2, "CONDITION", "Bad Check", null, null, null);
        UUID highPhaseId = addPhase(defId, verId, 3, "APPROVAL", "VP", deptId, "VP", null);
        UUID lowPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Lead", deptId, "LEAD", null);
        addPhase(defId, verId, 5, "END", "End", null, null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/conditions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId.toString(),
                                "expression", "amount INVALID 1000",
                                "truePhaseId", highPhaseId.toString(),
                                "falsePhaseId", lowPhaseId.toString()))))
                .andExpect(status().isCreated());

        // Validate endpoint reports INVALID_CONDITION_SYNTAX
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/validate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_CONDITION_SYNTAX"));

        // Publish fails with 409 Conflict
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // DEF-P5-03: Double-operator expression (amount >> 1000) must also fail validation
        UUID defId2 = createWorkflow("Double Op Cond WF");
        UUID verId2 = getVersionId(defId2);
        addPhase(defId2, verId2, 1, "START", "Start", null, null, null);
        UUID condPhaseId2 = addPhase(defId2, verId2, 2, "CONDITION", "Double Op Check", null, null, null);
        UUID highPhaseId2 = addPhase(defId2, verId2, 3, "APPROVAL", "VP", deptId, "VP", null);
        UUID lowPhaseId2 = addPhase(defId2, verId2, 4, "APPROVAL", "Lead", deptId, "LEAD", null);
        addPhase(defId2, verId2, 5, "END", "End", null, null, null);

        mockMvc.perform(post("/api/workflows/" + defId2 + "/versions/" + verId2 + "/conditions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId2.toString(),
                                "expression", "amount >> 1000",
                                "truePhaseId", highPhaseId2.toString(),
                                "falsePhaseId", lowPhaseId2.toString()))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/workflows/" + defId2 + "/versions/" + verId2 + "/validate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_CONDITION_SYNTAX"));
    }

    @Test
    void deptManagerCannotReassignOrgWideOrClosedTaskAndAuditEventsRecorded() throws Exception {
        // 1. Org-wide task (targetDepartmentId == null) cannot be reassigned by Dept Manager -> 403
        UUID orgWideDef = createWorkflow("OrgWide Reassign WF");
        UUID orgWideVer = getVersionId(orgWideDef);
        addPhase(orgWideDef, orgWideVer, 1, "START", "Start", null, null, null);
        addPhase(orgWideDef, orgWideVer, 2, "APPROVAL", "OrgWide Review", null, "FINANCE_APPROVER", null);
        addPhase(orgWideDef, orgWideVer, 3, "END", "End", null, null, null);
        publish(orgWideDef);

        UUID orgWideInst = createAndSubmit(orgWideDef, "{\"amount\":50}");
        UUID orgWideTaskId = UUID.fromString(getTasks(orgWideInst).get(0).get("id").asText());

        mockMvc.perform(post("/api/queues/tasks/" + orgWideTaskId + "/reassign")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin2Id.toString()))))
                .andExpect(status().isForbidden());

        // 2. Dept-scoped workflow: verify claim -> reassign -> approve persists TaskReassignmentHistory + AuditEvents,
        //    and reassigning a COMPLETED task fails with 409 Conflict
        UUID deptDef = createWorkflow("Reassign Closed & Audit WF");
        UUID deptVer = getVersionId(deptDef);
        addPhase(deptDef, deptVer, 1, "START", "Start", null, null, null);
        addPhase(deptDef, deptVer, 2, "APPROVAL", "Dept Review", deptId, "FINANCE_APPROVER", null);
        addPhase(deptDef, deptVer, 3, "END", "End", null, null, null);
        publish(deptDef);

        UUID deptInst = createAndSubmit(deptDef, "{\"amount\":75}");
        UUID deptTaskId = UUID.fromString(getTasks(deptInst).get(0).get("id").asText());

        mockMvc.perform(post("/api/queues/tasks/" + deptTaskId + "/claim")
                        .header("Authorization", "Bearer " + fin1Token))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/queues/tasks/" + deptTaskId + "/reassign")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newAssigneeId", fin2Id.toString(),
                                "reason", "Shift handoff"))))
                .andExpect(status().isOk());

        var reassignHist = reassignmentHistoryRepository.findByTenantIdAndTaskIdOrderByCreatedAtDesc(tenantId, deptTaskId);
        assertThat(reassignHist).hasSize(1);
        assertThat(reassignHist.get(0).getOriginalAssigneeId()).isEqualTo(fin1Id);
        assertThat(reassignHist.get(0).getNewAssigneeId()).isEqualTo(fin2Id);
        assertThat(reassignHist.get(0).getReason()).isEqualTo("Shift handoff");

        mockMvc.perform(post("/api/instances/" + deptInst + "/tasks/" + deptTaskId + "/approve")
                        .header("Authorization", "Bearer " + fin2Token))
                .andExpect(status().isOk());

        // Closed task cannot be reassigned -> 409 Conflict
        mockMvc.perform(post("/api/queues/tasks/" + deptTaskId + "/reassign")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", fin1Id.toString()))))
                .andExpect(status().isConflict());

        // Audit events recorded for CLAIM, REASSIGN, APPROVE on deptTaskId
        List<AuditEvent> audits = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId);
        assertThat(audits).anyMatch(a -> "CLAIM".equals(a.getAction()) && deptTaskId.toString().equals(a.getEntityId()));
        assertThat(audits).anyMatch(a -> "REASSIGN".equals(a.getAction()) && deptTaskId.toString().equals(a.getEntityId()));
        assertThat(audits).anyMatch(a -> "APPROVE".equals(a.getAction()) && deptTaskId.toString().equals(a.getEntityId()));
    }

    @Test
    void parallelSplitAutoStartsIdempotentSlaTrackersWithCustomPolicyAndRollsBackOnFailure() throws Exception {
        // Configure custom SLA policy: 12h due, 2h reminder before due
        slaService.upsertPolicy(tenantId, orgId, "UTC", 9, 18, 12, 2);

        UUID defId = createWorkflow("Parallel SLA Policy WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null, "ANY_ONE");
        UUID legalPhaseId = addPhase(defId, verId, 3, "APPROVAL", "Legal", deptId, "LEGAL", null);
        UUID securityPhaseId = addPhase(defId, verId, 4, "APPROVAL", "Security", deptId, "SECURITY", null);
        addPhase(defId, verId, 5, "JOIN", "Any Join", null, null, "ANY_ONE");
        addPhase(defId, verId, 6, "END", "End", null, null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"SlaCheck\"}");
        List<WorkflowTask> tasks = taskRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(tasks).hasSize(2);

        List<SlaTracker> trackers = slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId);
        assertThat(trackers).hasSize(2);
        assertThat(trackers).allSatisfy(tr -> {
            assertThat(tr.getStatus()).isEqualTo(SlaStatus.ACTIVE);
            assertThat(tr.getDueAt()).isEqualTo(tr.getStartedAt().plusSeconds(12L * 3600L));
            assertThat(tr.getReminderAt()).isEqualTo(tr.getDueAt().minusSeconds(2L * 3600L));
        });
        assertThat(trackers.stream().map(SlaTracker::getPhaseId).toList())
                .containsExactlyInAnyOrder(legalPhaseId, securityPhaseId);

        // Repeated startTaskSla call for same taskId is idempotent (no duplicate tracker)
        WorkflowTask firstTask = tasks.get(0);
        slaService.startTaskSla(tenantId, orgId, instId, firstTask.getId(), firstTask.getPhaseId(), Instant.now());
        assertThat(slaTrackerRepository.findAllByInstanceIdAndTenantId(instId, tenantId)).hasSize(2);

        // Transaction rollback after PARALLEL_SPLIT SLA creation leaves zero orphan SLA trackers or tasks
        String draftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{\"vendor\":\"RollbackCheck\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID rollbackInstId = UUID.fromString(objectMapper.readTree(draftResp).get("id").asText());

        transactionTemplate.executeWithoutResult(status -> {
            workflowRuntimeService.submit(
                    tenantId, orgId, rollbackInstId, emp1Id, RoleConstants.TENANT_EMPLOYEE, null);
            assertThat(slaTrackerRepository.findAllByInstanceIdAndTenantId(rollbackInstId, tenantId)).hasSize(2);
            status.setRollbackOnly();
        });

        assertThat(slaTrackerRepository.findAllByInstanceIdAndTenantId(rollbackInstId, tenantId)).isEmpty();
        assertThat(taskRepository.findAllByInstanceIdAndTenantId(rollbackInstId, tenantId)).isEmpty();
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private UUID createUser(String email, String role, UUID primaryDeptId, UUID grantedBy, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        user.setPrimaryMembership(primaryDeptId, null, now);
        tenantUserRepository.save(user);
        identityUserService.assignRole(tenantId, id, role, primaryDeptId, grantedBy);
        return id;
    }

    private String login(String email) throws Exception {
        return Phase1TestHelper.loginByEmail(mockMvc, objectMapper, tenantUserRepository, tenantId, email, "Pass123!");
    }

    private UUID createWorkflow(String name) throws Exception {
        String resp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private UUID getVersionId(UUID defId) throws Exception {
        String resp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get(0).get("id").asText());
    }

    private UUID addPhase(UUID defId, UUID versionId, int order, String nodeType,
                          String name, UUID targetDeptId, String roleCode) throws Exception {
        return addPhase(defId, versionId, order, nodeType, name, targetDeptId, roleCode, null);
    }

    private UUID addPhase(UUID defId, UUID versionId, int order, String nodeType,
                          String name, UUID targetDeptId, String roleCode, String approvalRule) throws Exception {
        var map = new java.util.HashMap<String, Object>();
        map.put("phaseOrder", order);
        map.put("nodeType", nodeType);
        map.put("name", name);
        if (targetDeptId != null) map.put("targetDepartmentId", targetDeptId.toString());
        if (roleCode != null) map.put("targetRoleCode", roleCode);
        if (approvalRule != null) map.put("approvalRule", approvalRule);

        String resp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(map)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private void publish(UUID defId) throws Exception {
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private UUID createAndSubmit(UUID defId, String formDataJson) throws Exception {
        String resp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", formDataJson))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(resp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk());
        return instId;
    }

    private JsonNode getTasks(UUID instId) throws Exception {
        String resp = mockMvc.perform(get("/api/instances/" + instId + "/tasks")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp);
    }
}
