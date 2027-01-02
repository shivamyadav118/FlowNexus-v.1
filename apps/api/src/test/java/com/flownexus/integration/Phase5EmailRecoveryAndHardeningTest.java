package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.modules.platform.application.OrganizationActivationEmailSender;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationActivationToken;
import com.flownexus.modules.platform.domain.OrganizationActivationTokenStatus;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.OrganizationActivationTokenRepository;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.flownexus.sharedkernel.mail.EmailDeliveryException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 5.2.1 Verification — Email dispatch failure resilience and outbox recovery.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase5EmailRecoveryAndHardeningTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PlatformAccountRepository platformAccountRepository;
    @Autowired PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired OrganizationActivationTokenRepository activationTokenRepository;
    @Autowired OutboxEventRepository outboxEventRepository;

    @MockBean OrganizationActivationEmailSender emailSender;

    private String superAdminToken;
    private String uniq;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID superId = UUID.randomUUID();
        String superEmail = "super-mail-" + uniq + "@platform.local";
        platformAccountRepository.save(new PlatformAccount(
                superId, superEmail, passwordEncoder.encode("SuperSecret1!"), "Super Admin", "ACTIVE", now));
        platformRoleAssignmentRepository.save(new PlatformRoleAssignment(
                UUID.randomUUID(), superId, RoleConstants.PLATFORM_SUPER_ADMIN, now));

        superAdminToken = objectMapper.readTree(
                        mockMvc.perform(post("/api/platform/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(Map.of(
                                                "email", superEmail, "password", "SuperSecret1!"))))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    @Test
    void failedEmailDeliveryPreservesOrgTokenAndFailedOutboxAndRecoversOnResend() throws Exception {
        Mockito.doThrow(new EmailDeliveryException("Simulated REST provider outage", "BREVO", 503, true))
                .when(emailSender).sendActivationEmail(any(), anyString(), anyString(), anyString(), any());

        String createdBody = mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Resilient Org " + uniq,
                                "adminEmail", "admin-" + uniq + "@resilient.example",
                                "adminDisplayName", "Resilient Admin"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_ACTIVATION"))
                .andExpect(jsonPath("$.emailDispatched").value(false))
                .andReturn().getResponse().getContentAsString();

        JsonNode created = objectMapper.readTree(createdBody);
        UUID orgId = UUID.fromString(created.get("id").asText());
        UUID tenantId = UUID.fromString(created.get("tenantId").asText());

        // Organization and token remain persisted atomically despite SMTP failure
        Organization org = organizationRepository.findById(orgId).orElseThrow();
        assertThat(org.getStatus()).isEqualTo(OrganizationStatus.PENDING_ACTIVATION);

        OrganizationActivationToken firstToken = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(orgId).orElseThrow();
        assertThat(firstToken.getStatus()).isEqualTo(OrganizationActivationTokenStatus.PENDING);

        List<OutboxEvent> failedEvents = outboxEventRepository.findAll().stream()
                .filter(e -> tenantId.equals(e.getTenantId()))
                .toList();
        assertThat(failedEvents).hasSize(1);
        assertThat(failedEvents.get(0).getStatus()).isEqualTo(OutboxStatus.RETRY_SCHEDULED);

        // Recover via resend-activation once SMTP is healthy
        Mockito.doNothing().when(emailSender)
                .sendActivationEmail(any(), anyString(), anyString(), anyString(), any());

        mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/resend-activation")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailDispatched").value(true));

        assertThat(activationTokenRepository.findById(firstToken.getId()).orElseThrow().getStatus())
                .isEqualTo(OrganizationActivationTokenStatus.REVOKED);

        List<OutboxEvent> allEvents = outboxEventRepository.findAll().stream()
                .filter(e -> tenantId.equals(e.getTenantId()))
                .toList();
        assertThat(allEvents).hasSize(2);
        assertThat(allEvents).anyMatch(e -> "ORGANIZATION_ACTIVATION_RESENT_QUEUED".equals(e.getEventType())
                && e.getStatus() == OutboxStatus.DISPATCHED);
    }
}
