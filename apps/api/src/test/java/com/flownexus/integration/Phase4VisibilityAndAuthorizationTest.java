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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 4 P1 Remediation Tests — Backend-enforced visibility rules for
 * GET /api/instances, GET /api/instances/{id}, /tasks, /history, and GET /api/queues/tasks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase4VisibilityAndAuthorizationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;

    private UUID tenantId;
    private UUID orgId;
    private UUID deptAId;
    private UUID deptBId;

    private String orgAdminToken;
    private String deptAManagerToken;
    private String empAToken;
    private String empBToken;
    private String otherTenantAdminToken;

    private UUID wfDeptAId;
    private UUID wfDeptBId;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "VisOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        deptAId = UUID.randomUUID();
        deptBId = UUID.randomUUID();
        departmentRepository.save(new Department(deptAId, tenantId, orgId, "DeptA-" + uniq, now));
        departmentRepository.save(new Department(deptBId, tenantId, orgId, "DeptB-" + uniq, now));

        createUser("admin-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, null, now);
        createUser("mgra-" + uniq + "@org.local", RoleConstants.TENANT_DEPT_MANAGER, deptAId, now);
        createUser("empa-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptAId, now);
        createUser("empb-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, deptBId, now);

        orgAdminToken = login(tenantId, "admin-" + uniq + "@org.local");
        deptAManagerToken = login(tenantId, "mgra-" + uniq + "@org.local");
        empAToken = login(tenantId, "empa-" + uniq + "@org.local");
        empBToken = login(tenantId, "empb-" + uniq + "@org.local");

        wfDeptAId = createAndPublishWorkflow("WF-DeptA-" + uniq, deptAId);
        wfDeptBId = createAndPublishWorkflow("WF-DeptB-" + uniq, deptBId);

        // Other tenant
        UUID otherTenantId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        organizationRepository.save(new Organization(otherOrgId, otherTenantId, "OtherVisOrg-" + uniq, OrganizationStatus.ACTIVE, now));
        UUID otherAdminId = UUID.randomUUID();
        String otherEmail = "other-admin-" + uniq + "@org.local";
        tenantUserRepository.save(new TenantUser(otherAdminId, otherTenantId, otherOrgId, otherEmail,
                passwordEncoder.encode("Pass123!"), "Other Admin", TenantUserStatus.ACTIVE, now));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), otherTenantId, otherAdminId, RoleConstants.TENANT_ORG_ADMIN));
        otherTenantAdminToken = login(otherTenantId, otherEmail);
    }

    @Test
    void employeeCanOnlySeeOwnInstancesAndCannotAccessAnotherEmployeesInstance() throws Exception {
        UUID instA = createAndSubmit(empAToken, wfDeptAId);
        UUID instB = createAndSubmit(empBToken, wfDeptBId);

        // Employee A list contains only instA
        JsonNode listA = getJsonArray("/api/instances", empAToken);
        assertThat(listA).hasSize(1);
        assertThat(listA.get(0).get("id").asText()).isEqualTo(instA.toString());

        // Employee B list contains only instB
        JsonNode listB = getJsonArray("/api/instances", empBToken);
        assertThat(listB).hasSize(1);
        assertThat(listB.get(0).get("id").asText()).isEqualTo(instB.toString());

        // Direct ID access by Employee A to Employee B's instance, tasks, and history -> 403
        mockMvc.perform(get("/api/instances/" + instB).header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/instances/" + instB + "/tasks").header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/instances/" + instB + "/history").header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void deptManagerSeesOnlyAuthorizedDepartmentInstancesAndCannotBypassViaQueryParamsOrIds() throws Exception {
        UUID instDeptA = createAndSubmit(empAToken, wfDeptAId);
        UUID instDeptB = createAndSubmit(empBToken, wfDeptBId);

        // Dept A Manager sees instDeptA, not instDeptB
        JsonNode mgrList = getJsonArray("/api/instances", deptAManagerToken);
        assertThat(mgrList).hasSize(1);
        assertThat(mgrList.get(0).get("id").asText()).isEqualTo(instDeptA.toString());

        // Dept A Manager can view instDeptA directly
        mockMvc.perform(get("/api/instances/" + instDeptA).header("Authorization", "Bearer " + deptAManagerToken))
                .andExpect(status().isOk());

        // Dept A Manager cannot view instDeptB directly -> 403
        mockMvc.perform(get("/api/instances/" + instDeptB).header("Authorization", "Bearer " + deptAManagerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/instances/" + instDeptB + "/tasks").header("Authorization", "Bearer " + deptAManagerToken))
                .andExpect(status().isForbidden());

        // Dept A Manager cannot query Dept B's queue via ?departmentId= -> 403
        mockMvc.perform(get("/api/queues/tasks?departmentId=" + deptBId)
                        .header("Authorization", "Bearer " + deptAManagerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void orgAdminSeesAllOwnOrganizationInstancesButCrossTenantAccessIsDenied() throws Exception {
        UUID instA = createAndSubmit(empAToken, wfDeptAId);
        UUID instB = createAndSubmit(empBToken, wfDeptBId);

        // Own Org Admin sees both instA and instB
        JsonNode adminList = getJsonArray("/api/instances", orgAdminToken);
        assertThat(adminList).hasSize(2);

        // Other tenant's Org Admin sees 0 instances from our tenant
        JsonNode otherList = getJsonArray("/api/instances", otherTenantAdminToken);
        assertThat(otherList).isEmpty();

        // Cross-tenant direct ID access -> 404 (non-disclosing)
        mockMvc.perform(get("/api/instances/" + instA).header("Authorization", "Bearer " + otherTenantAdminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/instances/" + instB + "/tasks").header("Authorization", "Bearer " + otherTenantAdminToken))
                .andExpect(status().isNotFound());
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private void createUser(String email, String role, UUID primaryDeptId, Instant now) {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        if (primaryDeptId != null) {
            user.setPrimaryMembership(primaryDeptId, null, now);
        }
        tenantUserRepository.save(user);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, role));
    }

    private String login(UUID tId, String email) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tId.toString(), "email", email, "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    private UUID createAndPublishWorkflow(String name, UUID targetDeptId) throws Exception {
        String wfResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(wfResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        addPhase(defId, verId, 1, "START", "Start", null, null);
        addPhase(defId, verId, 2, "APPROVAL", "Dept Review", targetDeptId, RoleConstants.TENANT_DEPT_MANAGER);
        addPhase(defId, verId, 3, "END", "End", null, null);

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk());
        return defId;
    }

    private void addPhase(UUID defId, UUID verId, int order, String nodeType,
                          String name, UUID targetDeptId, String roleCode) throws Exception {
        var map = new HashMap<String, Object>();
        map.put("phaseOrder", order);
        map.put("nodeType", nodeType);
        map.put("name", name);
        if (targetDeptId != null) map.put("targetDepartmentId", targetDeptId.toString());
        if (roleCode != null) map.put("targetRoleCode", roleCode);

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + orgAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(map)))
                .andExpect(status().isCreated());
    }

    private UUID createAndSubmit(String token, UUID defId) throws Exception {
        String draftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{\"note\":\"vis-test\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instId = UUID.fromString(objectMapper.readTree(draftResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instId + "/submit")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return instId;
    }

    private JsonNode getJsonArray(String url, String token) throws Exception {
        String resp = mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp);
    }
}
