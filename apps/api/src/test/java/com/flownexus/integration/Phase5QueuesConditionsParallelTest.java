package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    private UUID tenantId;
    private UUID orgId;
    private UUID deptId;
    private UUID emp1Id;
    private UUID emp2Id;
    private String emp1Token;
    private String emp2Token;
    private String mgrToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "P5Org-" + uniq, OrganizationStatus.ACTIVE, now));

        deptId = UUID.randomUUID();
        departmentRepository.save(new Department(deptId, tenantId, orgId, "Finance-" + uniq, now));

        emp1Id = createUser("emp1-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptId, now);
        emp2Id = createUser("emp2-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptId, now);
        createUser("mgr-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, deptId, now);

        emp1Token = login("emp1-" + uniq + "@org.local");
        emp2Token = login("emp2-" + uniq + "@org.local");
        mgrToken = login("mgr-" + uniq + "@org.local");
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

        // List queued tasks for role
        String queueResp = mockMvc.perform(get("/api/queues/tasks?roleCode=FINANCE_APPROVER")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode q = objectMapper.readTree(queueResp);
        assertThat(q.size()).isGreaterThanOrEqualTo(1);
        UUID taskId = UUID.fromString(q.get(0).get("id").asText());

        // Emp1 claims atomically -> CLAIMED
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLAIMED"))
                .andExpect(jsonPath("$.assigneeId").value(emp1Id.toString()));

        // Emp2 races to claim same task -> 409 CONFLICT
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + emp2Token))
                .andExpect(status().isConflict());

        // Dept Manager reassigns to Emp2 -> originalClaimantId preserved as Emp1!
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/reassign")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("newAssigneeId", emp2Id.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").value(emp2Id.toString()))
                .andExpect(jsonPath("$.originalClaimantId").value(emp1Id.toString()));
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
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId.toString(),
                                "expression", "amount > 1000",
                                "truePhaseId", highPhaseId.toString(),
                                "falsePhaseId", lowPhaseId.toString()))))
                .andExpect(status().isCreated());
        publish(defId);

        // High amount -> routes to VP Approval and completes without hitting Lead Approval
        UUID highInst = createAndSubmit(defId, "{\"amount\":2500}");
        JsonNode highTasks = getTasks(highInst);
        assertThat(highTasks.size()).isEqualTo(1);
        assertThat(highTasks.get(0).get("phaseId").asText()).isEqualTo(highPhaseId.toString());

        UUID highTaskId = UUID.fromString(highTasks.get(0).get("id").asText());
        mockMvc.perform(post("/api/instances/" + highInst + "/tasks/" + highTaskId + "/approve")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Low amount -> routes to Lead Approval
        UUID lowInst = createAndSubmit(defId, "{\"amount\":500}");
        JsonNode lowTasks = getTasks(lowInst);
        assertThat(lowTasks.size()).isEqualTo(1);
        assertThat(lowTasks.get(0).get("phaseId").asText()).isEqualTo(lowPhaseId.toString());
    }

    @Test
    void parallelSplitWaitsForAllBranchesBeforeJoinAndCompletes() throws Exception {
        UUID defId = createWorkflow("Parallel WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null);
        addPhase(defId, verId, 3, "APPROVAL", "Legal Review", deptId, "LEGAL");
        addPhase(defId, verId, 4, "APPROVAL", "Security Review", deptId, "SECURITY");
        addPhase(defId, verId, 5, "JOIN", "All Join", null, null);
        addPhase(defId, verId, 6, "END", "End", null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"Acme\"}");
        JsonNode tasks = getTasks(instId);
        assertThat(tasks.size()).isEqualTo(2);

        List<UUID> taskIds = new ArrayList<>();
        for (JsonNode t : tasks) {
            assertThat(t.get("branchId").asText()).startsWith("branch-");
            taskIds.add(UUID.fromString(t.get("id").asText()));
        }

        // Approve first branch -> instance still IN_PROGRESS (waiting for ALL join)
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskIds.get(0) + "/approve")
                        .header("Authorization", "Bearer " + emp1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // Approve second branch -> ALL branches complete -> COMPLETED
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskIds.get(1) + "/approve")
                        .header("Authorization", "Bearer " + emp2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling() throws Exception {
        UUID defId = createWorkflow("Parallel Reject WF");
        UUID verId = getVersionId(defId);
        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "PARALLEL_SPLIT", "Split", null, null);
        addPhase(defId, verId, 3, "APPROVAL", "Legal", deptId, "LEGAL");
        addPhase(defId, verId, 4, "APPROVAL", "Security", deptId, "SECURITY");
        addPhase(defId, verId, 5, "JOIN", "All Join", null, null);
        addPhase(defId, verId, 6, "END", "End", null, null);
        publish(defId);

        UUID instId = createAndSubmit(defId, "{\"vendor\":\"Risky\"}");
        JsonNode tasks = getTasks(instId);
        UUID t1 = UUID.fromString(tasks.get(0).get("id").asText());
        UUID t2 = UUID.fromString(tasks.get(1).get("id").asText());

        // Reject t1 -> instance REJECTED immediately
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + t1 + "/reject")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SECURITY_RISK"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        // Sibling task t2 must be CANCELLED
        JsonNode afterTasks = getTasks(instId);
        for (JsonNode t : afterTasks) {
            if (t.get("id").asText().equals(t2.toString())) {
                assertThat(t.get("status").asText()).isEqualTo("CANCELLED");
            }
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private UUID createUser(String email, String role, UUID primaryDeptId, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.setPrimaryMembership(primaryDeptId, null, now);
        tenantUserRepository.save(user);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, role));
        return id;
    }

    private String login(String email) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "email", email, "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    private UUID createWorkflow(String name) throws Exception {
        String resp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private UUID getVersionId(UUID defId) throws Exception {
        String resp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + emp1Token))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get(0).get("id").asText());
    }

    private UUID addPhase(UUID defId, UUID versionId, int order, String nodeType,
                          String name, UUID targetDeptId, String roleCode) throws Exception {
        var map = new java.util.HashMap<String, Object>();
        map.put("phaseOrder", order);
        map.put("nodeType", nodeType);
        map.put("name", name);
        if (targetDeptId != null) map.put("targetDepartmentId", targetDeptId.toString());
        if (roleCode != null) map.put("targetRoleCode", roleCode);

        String resp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + emp1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(map)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private void publish(UUID defId) throws Exception {
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + emp1Token))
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
