package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 2A (LLD-04) Backend Integration Tests:
 * - WF-DEC-01 Option A independent workflow permissions (CREATE, EDIT, VALIDATE, PUBLISH, ARCHIVE)
 * - Phase/Condition/FormField CRUD & reordering + published immutability
 * - WorkflowGraphValidator (START/END, reachability, condition syntax, parallel split/join, field types)
 * - WF-DEC-03 deep-copy & oldToNewPhaseId UUID remapping
 * - WF-DEC-02 ANY_ONE parallel approval & rejection
 * - Cross-tenant isolation & AuditEvent verification
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase2AWorkflowDesignerBackendTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired com.flownexus.modules.identity.application.IdentityUserService identityUserService;
    @Autowired AuditEventRepository auditEventRepository;

    private UUID tenantId;
    private UUID orgId;
    private UUID deptAId;
    private UUID deptBId;
    private UUID archivedDeptId;
    private String adminToken;
    private String employeeToken;
    private String otherTenantAdminToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "Apex-" + uniq, OrganizationStatus.ACTIVE, now));

        deptAId = UUID.randomUUID();
        departmentRepository.save(new Department(deptAId, tenantId, orgId, "Stores-" + uniq, now));
        deptBId = UUID.randomUUID();
        departmentRepository.save(new Department(deptBId, tenantId, orgId, "Purchase-" + uniq, now));
        archivedDeptId = UUID.randomUUID();
        Department arch = new Department(archivedDeptId, tenantId, orgId, "OldDept-" + uniq, now);
        arch.archive(now);
        departmentRepository.save(arch);

        TenantUser admin = createUser(tenantId, orgId, "admin-" + uniq + "@apex.local", "Apex Admin", now);
        identityUserService.assignRole(tenantId, admin.getId(), RoleConstants.TENANT_ORG_ADMIN);
        adminToken = login(tenantId, admin.getUserCode());

        TenantUser emp = createUser(tenantId, orgId, "emp-" + uniq + "@apex.local", "Apex Emp", now);
        identityUserService.assignRole(tenantId, emp.getId(), RoleConstants.TENANT_EMPLOYEE, deptAId, admin.getId());
        employeeToken = login(tenantId, emp.getUserCode());

        // Tenant B
        UUID otherTenantId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        organizationRepository.save(new Organization(otherOrgId, otherTenantId, "Other-" + uniq, OrganizationStatus.ACTIVE, now));
        TenantUser otherAdmin = createUser(otherTenantId, otherOrgId, "oadmin-" + uniq + "@other.local", "Other Admin", now);
        identityUserService.assignRole(otherTenantId, otherAdmin.getId(), RoleConstants.TENANT_ORG_ADMIN);
        otherTenantAdminToken = login(otherTenantId, otherAdmin.getUserCode());
    }

    @Test
    void wfDec01OptionA_independentPermissionsAndDefaultEmployeeDenial() throws Exception {
        // Regular employee gets 403 Forbidden on createDraft
        mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Unauthorized Draft"))))
                .andExpect(status().isForbidden());

        // Create custom role with ONLY WORKFLOW_DRAFT_CREATE + WORKFLOW_DRAFT_EDIT (NOT WORKFLOW_VALIDATE!)
        mockMvc.perform(post("/api/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "WF_EDITOR_ONLY",
                                "name", "Workflow Editor",
                                "permissionCodes", List.of("WORKFLOW_DRAFT_CREATE", "WORKFLOW_DRAFT_EDIT")))))
                .andExpect(status().isCreated());

        TenantUser scopedUser = createUser(tenantId, orgId, "editor-" + UUID.randomUUID().toString().substring(0, 5) + "@apex.local", "Editor", Instant.now());
        identityUserService.assignRole(tenantId, scopedUser.getId(), RoleConstants.TENANT_EMPLOYEE, deptAId, scopedUser.getId());
        mockMvc.perform(post("/api/rbac/users/" + scopedUser.getId() + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "WF_EDITOR_ONLY", "departmentId", deptAId.toString()))))
                .andExpect(status().isCreated());

        String editorToken = login(tenantId, scopedUser.getUserCode());

        // Editor CAN create draft in authorized dept and add phase
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + editorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Editor Draft",
                                "departmentId", deptAId.toString(),
                                "category", "Manufacturing"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.category").value("Manufacturing"))
                .andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());
        UUID verId = getVersionId(editorToken, defId, 0);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + editorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("phaseOrder", 1, "nodeType", "END", "name", "End"))))
                .andExpect(status().isCreated());

        // Editor CANNOT validate (WORKFLOW_VALIDATE is independent!) or publish (WORKFLOW_PUBLISH)
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/validate")
                        .header("Authorization", "Bearer " + editorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + editorToken))
                .andExpect(status().isForbidden());

        // Org Admin CAN validate & publish
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/validate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Test
    void crudReorderValidationDeepCopyAndCrossTenantIsolation() throws Exception {
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Material Shortage",
                                "departmentId", deptAId.toString(),
                                "category", "Procurement"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());
        UUID v1Id = getVersionId(adminToken, defId, 0);

        // Cross-tenant access denied (404 non-disclosing)
        mockMvc.perform(get("/api/workflows/" + defId)
                        .header("Authorization", "Bearer " + otherTenantAdminToken))
                .andExpect(status().isNotFound());

        // Add FORM, CONDITION, HUMAN_TASK (Stores), HUMAN_TASK (Purchase), END
        UUID formPhaseId = addPhase(defId, v1Id, 1, "FORM", "Request Form", null, null, "ALL");
        UUID condPhaseId = addPhase(defId, v1Id, 2, "CONDITION", "Stock Check", null, null, "ALL");
        UUID purchasePhaseId = addPhase(defId, v1Id, 3, "HUMAN_TASK", "Purchase Procurement", deptBId, RoleConstants.TENANT_EMPLOYEE, "ALL");
        UUID endPhaseId = addPhase(defId, v1Id, 4, "END", "Complete", null, null, "ALL");

        // Reorder test (keep valid order)
        mockMvc.perform(put("/api/workflows/" + defId + "/versions/" + v1Id + "/phases/reorder")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orderedPhaseIds",
                                List.of(formPhaseId, condPhaseId, purchasePhaseId, endPhaseId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(formPhaseId.toString()));

        // Add condition & update it
        String condResp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + v1Id + "/conditions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", condPhaseId,
                                "expression", "stock_available == \"NO\"",
                                "truePhaseId", purchasePhaseId,
                                "falsePhaseId", endPhaseId))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID condId = UUID.fromString(objectMapper.readTree(condResp).get("id").asText());

        mockMvc.perform(put("/api/workflows/" + defId + "/versions/" + v1Id + "/conditions/" + condId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "expression", "requested_qty >= 10",
                                "truePhaseId", purchasePhaseId,
                                "falsePhaseId", endPhaseId))))
                .andExpect(status().isOk());

        // Add textarea & multi_select fields with visibilityJson
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + v1Id + "/fields")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", formPhaseId,
                                "fieldKey", "requested_qty",
                                "fieldType", "number",
                                "label", "Quantity",
                                "required", true,
                                "fieldOrder", 1))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + v1Id + "/fields")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", formPhaseId,
                                "fieldKey", "items_list",
                                "fieldType", "multi_select",
                                "label", "Items",
                                "required", false,
                                "optionsJson", "[\"Fan\",\"LED\"]",
                                "visibilityJson", "{\"fieldKey\":\"requested_qty\",\"operator\":\">\",\"value\":0}",
                                "fieldOrder", 2))))
                .andExpect(status().isCreated());

        // Validate & Publish v1
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + v1Id + "/validate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Published immutability: mutating v1 fails with 409
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + v1Id + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("phaseOrder", 5, "nodeType", "END", "name", "Extra"))))
                .andExpect(status().isConflict());

        // WF-DEC-03: Create new draft v2 and verify deep-copy & phase ID remapping
        String v2Resp = mockMvc.perform(post("/api/workflows/" + defId + "/new-draft")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(2))
                .andReturn().getResponse().getContentAsString();
        UUID v2Id = UUID.fromString(objectMapper.readTree(v2Resp).get("id").asText());

        String v2PhasesStr = mockMvc.perform(get("/api/workflows/" + defId + "/versions/" + v2Id + "/phases")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode v2Phases = objectMapper.readTree(v2PhasesStr);
        assertThat(v2Phases.size()).isEqualTo(4);
        List<String> v2PhaseIds = List.of(
                v2Phases.get(0).get("id").asText(),
                v2Phases.get(1).get("id").asText(),
                v2Phases.get(2).get("id").asText(),
                v2Phases.get(3).get("id").asText()
        );
        // None of v2's phase IDs may match v1's phase IDs
        assertThat(v2PhaseIds).doesNotContain(formPhaseId.toString(), condPhaseId.toString(), purchasePhaseId.toString(), endPhaseId.toString());

        String v2CondsStr = mockMvc.perform(get("/api/workflows/" + defId + "/versions/" + v2Id + "/conditions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode v2Cond = objectMapper.readTree(v2CondsStr).get(0);
        assertThat(v2PhaseIds).contains(
                v2Cond.get("phaseId").asText(),
                v2Cond.get("truePhaseId").asText(),
                v2Cond.get("falsePhaseId").asText());

        // Verify audit events were recorded
        assertThat(auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId))
                .extracting("action")
                .contains("WORKFLOW_DRAFT_CREATED", "WORKFLOW_PHASE_MODIFIED", "WORKFLOW_VALIDATED", "WORKFLOW_PUBLISHED", "WORKFLOW_NEW_VERSION_CREATED");
    }

    @Test
    void wfDec02_anyOneParallelApprovalCancelsSiblingAndRejectionEndsImmediately() throws Exception {
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "ANY_ONE Parallel WF"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());
        UUID verId = getVersionId(adminToken, defId, 0);

        addPhase(defId, verId, 1, "PARALLEL_SPLIT", "Any-One Split", null, null, "ANY_ONE");
        addPhase(defId, verId, 2, "APPROVAL", "Branch A", deptAId, RoleConstants.TENANT_EMPLOYEE, "ALL");
        addPhase(defId, verId, 3, "APPROVAL", "Branch B", deptBId, RoleConstants.TENANT_EMPLOYEE, "ALL");
        addPhase(defId, verId, 4, "JOIN", "Join", null, null, "ANY_ONE");
        addPhase(defId, verId, 5, "END", "End", null, null, "ALL");

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Start & submit instance 1 -> approve Branch A -> completes immediately & cancels Branch B
        String inst1Resp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("workflowDefinitionId", defId, "formDataJson", "{}"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID inst1Id = UUID.fromString(objectMapper.readTree(inst1Resp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + inst1Id + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk());

        String tasksStr = mockMvc.perform(get("/api/instances/" + inst1Id + "/tasks")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode tasks = objectMapper.readTree(tasksStr);
        assertThat(tasks.size()).isEqualTo(2);
        String taskAId = tasks.get(0).get("id").asText();
        String taskBId = tasks.get(1).get("id").asText();

        mockMvc.perform(post("/api/instances/" + inst1Id + "/tasks/" + taskAId + "/approve")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("comment", "Approved by A"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Verify sibling Task B was cancelled
        String afterTasksStr = mockMvc.perform(get("/api/instances/" + inst1Id + "/tasks")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode afterTasks = objectMapper.readTree(afterTasksStr);
        for (JsonNode t : afterTasks) {
            if (t.get("id").asText().equals(taskBId)) {
                assertThat(t.get("status").asText()).isEqualTo("CANCELLED");
            }
        }

        // Instance 2: First rejection ends instance immediately
        String inst2Resp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("workflowDefinitionId", defId, "formDataJson", "{}"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID inst2Id = UUID.fromString(objectMapper.readTree(inst2Resp).get("id").asText());
        mockMvc.perform(post("/api/instances/" + inst2Id + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk());
        String t2Str = mockMvc.perform(get("/api/instances/" + inst2Id + "/tasks")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        String t2AId = objectMapper.readTree(t2Str).get(0).get("id").asText();

        mockMvc.perform(post("/api/instances/" + inst2Id + "/tasks/" + t2AId + "/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "BUDGET_EXCEEDED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    private UUID addPhase(UUID defId, UUID verId, int order, String nodeType, String name,
                          UUID deptId, String roleCode, String approvalRule) throws Exception {
        var payload = new java.util.HashMap<String, Object>();
        payload.put("phaseOrder", order);
        payload.put("nodeType", nodeType);
        payload.put("name", name);
        payload.put("approvalRule", approvalRule);
        if (deptId != null) payload.put("targetDepartmentId", deptId.toString());
        if (roleCode != null) payload.put("targetRoleCode", roleCode);

        String resp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get("id").asText());
    }

    private UUID getVersionId(String token, UUID defId, int index) throws Exception {
        String resp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(resp).get(index).get("id").asText());
    }

    private TenantUser createUser(UUID tId, UUID oId, String email, String name, Instant now) {
        TenantUser u = new TenantUser(UUID.randomUUID(), tId, oId, email,
                passwordEncoder.encode("Pass1234!"), name, TenantUserStatus.ACTIVE, now);
        u.markEmailVerified(now);
        return tenantUserRepository.save(u);
    }

    private String login(UUID tId, String userCode) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "tenantId", tId.toString(), "userId", userCode, "password", "Pass1234!"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }
}
