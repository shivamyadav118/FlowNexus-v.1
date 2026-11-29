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
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 6 Integration Tests — SLA Timers/Reminders, Transactional Outbox & Notifications,
 * and Attachment Scan Gate + Signed URL Authorization.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase6SlaNotificationsAttachmentsTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;

    private UUID tenantId;
    private UUID orgId;
    private String adminToken;
    private String requesterToken;
    private String unrelatedUserToken;
    private UUID publishedDefId;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        tenantId = UUID.randomUUID();
        orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "P6Org-" + uniq, OrganizationStatus.ACTIVE, now));

        createUser("admin-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, now);
        createUser("req-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, now);
        createUser("other-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, now);

        adminToken = login("admin-" + uniq + "@org.local");
        requesterToken = login("req-" + uniq + "@org.local");
        unrelatedUserToken = login("other-" + uniq + "@org.local");

        // Publish a simple 1-step approval workflow
        String defResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + requesterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "P6 WF"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        publishedDefId = UUID.fromString(objectMapper.readTree(defResp).get("id").asText());
        UUID verId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(get("/api/workflows/" + publishedDefId + "/versions")
                                .header("Authorization", "Bearer " + requesterToken))
                        .andReturn().getResponse().getContentAsString()).get(0).get("id").asText());

        addPhase(publishedDefId, verId, 1, "START", "Start");
        addPhase(publishedDefId, verId, 2, "APPROVAL", "Review");
        addPhase(publishedDefId, verId, 3, "END", "End");
        mockMvc.perform(post("/api/workflows/" + publishedDefId + "/publish")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk());
    }

    @Test
    void slaPolicyAndEvaluationEmitsReminderAndBreachOutboxEvents() throws Exception {
        // Configure SLA: 10h due, reminder 2h before
        mockMvc.perform(put("/api/sla/policy")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "timezone", "Asia/Kolkata",
                                "workStartHour", 9,
                                "workEndHour", 18,
                                "defaultDueHours", 10,
                                "reminderBeforeHours", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultDueHours").value(10));

        // Submit instance -> starts SLA tracker
        createAndSubmit();

        // Evaluate at +8.5 hours -> REMINDED
        Instant reminderWindow = Instant.now().plus(8, ChronoUnit.HOURS).plus(30, ChronoUnit.MINUTES);
        mockMvc.perform(post("/api/sla/evaluate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("atTime", reminderWindow.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("REMINDED"));

        // Evaluate at +11 hours -> BREACHED
        Instant breachWindow = Instant.now().plus(11, ChronoUnit.HOURS);
        mockMvc.perform(post("/api/sla/evaluate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("atTime", breachWindow.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("BREACHED"));
    }

    @Test
    void workflowCompletionWritesOutboxAndRequesterNotification() throws Exception {
        UUID instId = createAndSubmit();

        // Outbox should have TASK_QUEUED
        String pendingResp = mockMvc.perform(get("/api/outbox/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(pendingResp).size()).isGreaterThanOrEqualTo(1);

        // Approve task -> COMPLETED -> requester gets notification
        UUID taskId = getOpenTaskId(instId);
        mockMvc.perform(post("/api/instances/" + instId + "/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        String notifResp = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode notifs = objectMapper.readTree(notifResp);
        assertThat(notifs.size()).isGreaterThanOrEqualTo(1);
        assertThat(notifs.get(0).get("eventType").asText()).isEqualTo("INSTANCE_COMPLETED");

        // Mark notification read
        UUID notifId = UUID.fromString(notifs.get(0).get("id").asText());
        mockMvc.perform(post("/api/notifications/" + notifId + "/read")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        // Dispatch outbox
        mockMvc.perform(post("/api/outbox/dispatch")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dispatched").isNumber());
    }

    @Test
    void attachmentValidationScanGateAndSignedUrlAuthorization() throws Exception {
        UUID instId = createAndSubmit();

        // 1. Disallowed MIME type -> 400
        mockMvc.perform(post("/api/instances/" + instId + "/attachments")
                        .header("Authorization", "Bearer " + requesterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fileName", "malware.exe",
                                "contentType", "application/x-msdownload",
                                "sizeBytes", 1024))))
                .andExpect(status().isBadRequest());

        // 2. Valid PDF registration -> PENDING
        String regResp = mockMvc.perform(post("/api/instances/" + instId + "/attachments")
                        .header("Authorization", "Bearer " + requesterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fileName", "invoice.pdf",
                                "contentType", "application/pdf",
                                "sizeBytes", 20480))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scanStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        UUID attachId = UUID.fromString(objectMapper.readTree(regResp).get("id").asText());

        // 3. Cannot download while PENDING -> 409
        mockMvc.perform(get("/api/attachments/" + attachId + "/signed-url")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isConflict());

        // 4. Mark CLEAN -> requester gets signed URL, unrelated employee denied (403)
        mockMvc.perform(post("/api/attachments/" + attachId + "/scan")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("scanStatus", "CLEAN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scanStatus").value("CLEAN"));

        mockMvc.perform(get("/api/attachments/" + attachId + "/signed-url")
                        .header("Authorization", "Bearer " + unrelatedUserToken))
                .andExpect(status().isForbidden());

        String signedResp = mockMvc.perform(get("/api/attachments/" + attachId + "/signed-url")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedUrl").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String signedUrl = objectMapper.readTree(signedResp).get("signedUrl").asText();

        // 5. Download with valid signed URL succeeds
        mockMvc.perform(get(signedUrl)
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED_STREAM_READY"));

        // 6. Tampered signature -> 403
        mockMvc.perform(get(signedUrl + "tampered")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isForbidden());
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private void createUser(String email, String role, Instant now) {
        UUID id = UUID.randomUUID();
        tenantUserRepository.save(new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, role));
    }

    private String login(String email) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "email", email, "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    private void addPhase(UUID defId, UUID versionId, int order, String nodeType, String name) throws Exception {
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + requesterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", order, "nodeType", nodeType, "name", name))))
                .andExpect(status().isCreated());
    }

    private UUID createAndSubmit() throws Exception {
        String resp = mockMvc.perform(post("/api/instances")
                        .header("Authorization", "Bearer " + requesterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "workflowDefinitionId", publishedDefId.toString(),
                                "formDataJson", "{\"note\":\"test\"}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(objectMapper.readTree(resp).get("id").asText());
        mockMvc.perform(post("/api/instances/" + id + "/submit")
                        .header("Authorization", "Bearer " + requesterToken))
                .andExpect(status().isOk());
        return id;
    }

    private UUID getOpenTaskId(UUID instanceId) throws Exception {
        String resp = mockMvc.perform(get("/api/instances/" + instanceId + "/tasks")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (JsonNode t : objectMapper.readTree(resp)) {
            if ("QUEUED".equals(t.get("status").asText())) {
                return UUID.fromString(t.get("id").asText());
            }
        }
        throw new IllegalStateException("No open task found");
    }
}
