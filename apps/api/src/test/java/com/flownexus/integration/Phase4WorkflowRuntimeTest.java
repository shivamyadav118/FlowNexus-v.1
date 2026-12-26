package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 4 Integration Tests — Drafts, Version Pinning, Edit Lock, and Core Transitions.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase4WorkflowRuntimeTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired com.flownexus.modules.identity.application.IdentityUserService identityUserService;

    private UUID tenantId;
    private UUID orgId;
    private String employeeToken;
    private String adminToken;
    private String otherTenantToken;
    private UUID publishedDefId;
    private UUID pinnedVersionId;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "RuntimeOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID empId = UUID.randomUUID();
        String email = "req-" + uniq + "@org.local";
        TenantUser emp = new TenantUser(empId, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), "Requester", TenantUserStatus.ACTIVE, now);
        emp.markEmailVerified(now);
        tenantUserRepository.save(emp);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, empId, RoleConstants.TENANT_EMPLOYEE));

        String loginResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "userId", emp.getUserCode(), "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        employeeToken = objectMapper.readTree(loginResp).get("accessToken").asText();

        UUID adminId = UUID.randomUUID();
        TenantUser admin = new TenantUser(adminId, tenantId, orgId, "admin-" + uniq + "@org.local",
                passwordEncoder.encode("Pass123!"), "Org Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        tenantUserRepository.save(admin);
        identityUserService.assignRole(tenantId, adminId, RoleConstants.TENANT_ORG_ADMIN);

        String adminLoginResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "userId", admin.getUserCode(), "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        adminToken = objectMapper.readTree(adminLoginResp).get("accessToken").asText();

        // Other tenant for isolation
        UUID otherTenant = UUID.randomUUID();
        UUID otherOrg = UUID.randomUUID();
        organizationRepository.save(new Organization(otherOrg, otherTenant, "OtherOrg-" + uniq, OrganizationStatus.ACTIVE, now));
        UUID otherUser = UUID.randomUUID();
        String otherEmail = "other-" + uniq + "@org.local";
        TenantUser other = new TenantUser(otherUser, otherTenant, otherOrg, otherEmail,
                passwordEncoder.encode("Pass123!"), "Other User", TenantUserStatus.ACTIVE, now);
        other.markEmailVerified(now);
        tenantUserRepository.save(other);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), otherTenant, otherUser, RoleConstants.TENANT_EMPLOYEE));
        String otherLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", otherTenant.toString(), "userId", other.getUserCode(), "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        otherTenantToken = objectMapper.readTree(otherLogin).get("accessToken").asText();

        // Create and publish a 2-step approval workflow: START -> APPROVAL1 -> APPROVAL2 -> END
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Expense Approval"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        publishedDefId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + publishedDefId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        pinnedVersionId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        addPhase(publishedDefId, pinnedVersionId, 1, "START", "Start");
        addPhase(publishedDefId, pinnedVersionId, 2, "APPROVAL", "Manager Approval");
        addPhase(publishedDefId, pinnedVersionId, 3, "APPROVAL", "Finance Approval");
        addPhase(publishedDefId, pinnedVersionId, 4, "END", "End");

        mockMvc.perform(post("/api/workflows/" + publishedDefId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void draftEditSubmitPinsVersionAndLocksDraftEdits() throws Exception {
        // 1. Create draft
        String draftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", publishedDefId.toString(),
                                "formDataJson", "{\"amount\":100}"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        UUID instanceId = UUID.fromString(objectMapper.readTree(draftResp).get("id").asText());

        // 2. Edit draft
        mockMvc.perform(put("/api/instances/" + instanceId + "/draft")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("formDataJson", "{\"amount\":250}"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formDataJson").value("{\"amount\":250}"));

        // 3. Submit with Idempotency-Key -> pins version & moves to IN_PROGRESS
        String idempKey = "submit-" + UUID.randomUUID();
        String subResp = mockMvc.perform(post("/api/instances/" + instanceId + "/submit")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", idempKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.workflowVersionId").value(pinnedVersionId.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(subResp).get("slaStartedAt").asText()).isNotBlank();

        // 4. Re-submit with same Idempotency-Key returns same instance (no error/duplicate)
        mockMvc.perform(post("/api/instances/" + instanceId + "/submit")
                        .header("Authorization", "Bearer " + employeeToken)
                        .header("Idempotency-Key", idempKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(instanceId.toString()));

        // 5. Edit lock during IN_PROGRESS -> 409 CONFLICT
        mockMvc.perform(put("/api/instances/" + instanceId + "/draft")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("formDataJson", "{\"amount\":999}"))))
                .andExpect(status().isConflict());

        // 6. Cross-tenant access -> 404
        mockMvc.perform(get("/api/instances/" + instanceId)
                        .header("Authorization", "Bearer " + otherTenantToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void multiStepApprovalAdvancesToCompleted() throws Exception {
        UUID instanceId = createAndSubmit("{\"amount\":500}");

        // Approve step 1 (Manager)
        UUID task1 = getOpenTaskId(instanceId);
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + task1 + "/approve")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("comment", "LGTM"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // Approve step 2 (Finance) -> COMPLETED
        UUID task2 = getOpenTaskId(instanceId);
        assertThat(task2).isNotEqualTo(task1);
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + task2 + "/approve")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void rejectRequiresReasonOrExplanationAndTerminatesImmediately() throws Exception {
        UUID instanceId = createAndSubmit("{\"amount\":1000}");
        UUID taskId = getOpenTaskId(instanceId);

        // Missing both reasonCode and explanation -> 400
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + taskId + "/reject")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "", "explanation", ""))))
                .andExpect(status().isBadRequest());

        // Valid reject with reasonCode -> REJECTED immediately
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + taskId + "/reject")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "OVER_BUDGET"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReasonCode").value("OVER_BUDGET"));
    }

    @Test
    void cancelRequiresBothCategoryAndExplanation() throws Exception {
        UUID instanceId = createAndSubmit("{\"amount\":300}");

        // Missing explanation -> 400
        mockMvc.perform(post("/api/instances/" + instanceId + "/cancel")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("category", "DUPLICATE", "explanation", ""))))
                .andExpect(status().isBadRequest());

        // Valid cancel -> CANCELLED
        mockMvc.perform(post("/api/instances/" + instanceId + "/cancel")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "category", "DUPLICATE",
                                "explanation", "Submitted twice by mistake"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationCategory").value("DUPLICATE"));
    }

    @Test
    void sendBackPreservesSlaAndAllowsResubmitToCompletion() throws Exception {
        UUID instanceId = createAndSubmit("{\"amount\":400}");
        String initialSla = objectMapper.readTree(
                mockMvc.perform(get("/api/instances/" + instanceId)
                                .header("Authorization", "Bearer " + employeeToken))
                        .andReturn().getResponse().getContentAsString())
                .get("slaStartedAt").asText();

        UUID task1 = getOpenTaskId(instanceId);
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + task1 + "/send-back")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sentBackFieldsJson", "[\"amount\"]",
                                "comment", "Clarify amount"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SENT_BACK"))
                .andExpect(jsonPath("$.slaStartedAt").value(initialSla));

        // Resubmit
        mockMvc.perform(post("/api/instances/" + instanceId + "/resubmit")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("formDataJson", "{\"amount\":350}"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.formDataJson").value("{\"amount\":350}"))
                .andExpect(jsonPath("$.slaStartedAt").value(initialSla));

        // Approve both steps -> COMPLETED
        UUID reopenedTask = getOpenTaskId(instanceId);
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + reopenedTask + "/approve")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk());
        UUID step2Task = getOpenTaskId(instanceId);
        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + step2Task + "/approve")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void requiredFormFieldsAreValidatedOnSubmitAndQueueClaimEnforcesDeptAndRole() throws Exception {
        // Create a workflow with a FORM phase + required NUMBER field + scoped APPROVAL phase
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Validated Expense"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());

        String verResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        UUID verId = UUID.fromString(objectMapper.readTree(verResp).get(0).get("id").asText());

        String formPhaseResp = mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", 1, "nodeType", "FORM", "name", "Request Form"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID formPhaseId = UUID.fromString(objectMapper.readTree(formPhaseResp).get("id").asText());

        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/fields")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseId", formPhaseId.toString(),
                                "fieldKey", "amount",
                                "fieldType", "number",
                                "label", "Amount",
                                "required", true,
                                "fieldOrder", 1))))
                .andExpect(status().isCreated());

        // Scoped approval phase requiring ROLE_TENANT_DEPT_MANAGER
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + verId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", 2,
                                "nodeType", "APPROVAL",
                                "name", "Manager Gate",
                                "targetRoleCode", RoleConstants.TENANT_DEPT_MANAGER))))
                .andExpect(status().isCreated());
        addPhase(defId, verId, 3, "END", "End");

        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Draft missing required field -> submit returns 400
        String badDraftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", defId.toString(),
                                "formDataJson", "{}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID instanceId = UUID.fromString(objectMapper.readTree(badDraftResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + instanceId + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isBadRequest());

        // Update draft with valid number -> submit succeeds
        mockMvc.perform(put("/api/instances/" + instanceId + "/draft")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("formDataJson", "{\"amount\":425.50}"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/instances/" + instanceId + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // Employee without ROLE_TENANT_DEPT_MANAGER cannot claim or approve the scoped task -> 403
        UUID taskId = getOpenTaskId(instanceId);
        mockMvc.perform(post("/api/queues/tasks/" + taskId + "/claim")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/instances/" + instanceId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());
    }

    private void addPhase(UUID defId, UUID versionId, int order, String nodeType, String name) throws Exception {
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", order, "nodeType", nodeType, "name", name))))
                .andExpect(status().isCreated());
    }

    private UUID createAndSubmit(String formDataJson) throws Exception {
        String draftResp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", publishedDefId.toString(),
                                "formDataJson", formDataJson))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(objectMapper.readTree(draftResp).get("id").asText());

        mockMvc.perform(post("/api/instances/" + id + "/submit")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        return id;
    }

    private UUID getOpenTaskId(UUID instanceId) throws Exception {
        String resp = mockMvc.perform(get("/api/instances/" + instanceId + "/tasks")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode tasks = objectMapper.readTree(resp);
        for (JsonNode t : tasks) {
            String st = t.get("status").asText();
            if ("QUEUED".equals(st) || "CLAIMED".equals(st)) {
                return UUID.fromString(t.get("id").asText());
            }
        }
        throw new IllegalStateException("No open task found for instance " + instanceId);
    }
}
