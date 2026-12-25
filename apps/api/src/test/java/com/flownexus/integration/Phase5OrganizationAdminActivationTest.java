package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 5.3 Integration Tests — Organization Admin Activation:
 * Public token validation, single-use & concurrency-safe redemption,
 * TenantUser + ROLE_TENANT_ORG_ADMIN creation, BCrypt hashing,
 * PENDING_ACTIVATION -> ACTIVE transition, rollback, and post-activation login.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase5OrganizationAdminActivationTest {

    @TestConfiguration
    static class CapturingEmailConfig {
        @Bean
        @Primary
        CapturingActivationEmailSender capturingActivationEmailSender() {
            return new CapturingActivationEmailSender();
        }
    }

    static class CapturingActivationEmailSender implements OrganizationActivationEmailSender {
        private final AtomicReference<String> lastToken = new AtomicReference<>();

        @Override
        public void sendActivationEmail(
                Organization organization,
                String adminEmail,
                String adminDisplayName,
                String rawToken,
                Instant expiresAt
        ) {
            lastToken.set(rawToken);
        }

        String consumeLastToken() {
            return lastToken.get();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired CapturingActivationEmailSender emailSender;
    @Autowired PlatformAccountRepository platformAccountRepository;
    @Autowired PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired OrganizationActivationTokenRepository activationTokenRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired AuditEventRepository auditEventRepository;

    private String superAdminToken;
    private String uniq;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID superId = UUID.randomUUID();
        String superEmail = "super53-" + uniq + "@platform.local";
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

    private ProvisionedOrg provisionPendingOrg(String suffix) throws Exception {
        String adminEmail = "admin-" + suffix + "-" + uniq + "@acme.local";
        Map<String, Object> payload = Map.of(
                "name", "Acme Corp " + suffix + " " + uniq,
                "legalName", "Acme Corp LLC",
                "industry", "Technology",
                "country", "US",
                "timezone", "America/New_York",
                "contactEmail", "contact-" + suffix + "@acme.local",
                "adminEmail", adminEmail,
                "adminDisplayName", "Alice Admin",
                "invitationExpiryHours", 48
        );

        String responseBody = mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_ACTIVATION"))
                .andReturn().getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(responseBody);
        return new ProvisionedOrg(
                UUID.fromString(json.get("id").asText()),
                UUID.fromString(json.get("tenantId").asText()),
                json.get("orgCode").asText(),
                adminEmail,
                emailSender.consumeLastToken()
        );
    }

    @Test
    void validTokenValidationDoesNotActivateOrgAndFullActivationEnablesLogin() throws Exception {
        ProvisionedOrg org = provisionPendingOrg("happy");

        // Pending organization must be blocked from identification/login before activation
        mockMvc.perform(post("/api/auth/identify-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orgCode", org.orgCode()))))
                .andExpect(status().isNotFound());

        // Validate endpoint returns minimal info without activating org
        String validateBody = mockMvc.perform(get("/api/auth/activate-organization/validate")
                        .param("token", org.rawToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orgCode").value(org.orgCode()))
                .andExpect(jsonPath("$.adminEmail").value(org.adminEmail()))
                .andExpect(jsonPath("$.adminDisplayName").value("Alice Admin"))
                .andExpect(jsonPath("$.tokenHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(validateBody).doesNotContain(org.rawToken());

        Organization stillPending = organizationRepository.findById(org.orgId()).orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo(OrganizationStatus.PENDING_ACTIVATION);
        assertThat(stillPending.getActivatedAt()).isNull();

        // Complete activation by setting admin password
        String chosenPassword = "OrgAdminPass#2026";
        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", org.rawToken(),
                                "password", chosenPassword))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orgCode").value(org.orgCode()))
                .andExpect(jsonPath("$.adminEmail").value(org.adminEmail()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Verify organization transitioned to ACTIVE with activatedAt populated
        Organization activated = organizationRepository.findById(org.orgId()).orElseThrow();
        assertThat(activated.getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        assertThat(activated.getActivatedAt()).isNotNull();

        // Verify token marked USED
        OrganizationActivationToken tokenEntity = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org.orgId()).orElseThrow();
        assertThat(tokenEntity.getStatus()).isEqualTo(OrganizationActivationTokenStatus.USED);
        assertThat(tokenEntity.getUsedAt()).isNotNull();

        // Verify TenantUser created with BCrypt hash & ROLE_TENANT_ORG_ADMIN
        TenantUser adminUser = tenantUserRepository
                .findByTenantIdAndNormalizedEmail(org.tenantId(), org.adminEmail()).orElseThrow();
        assertThat(adminUser.getStatus()).isEqualTo(TenantUserStatus.ACTIVE);
        assertThat(adminUser.getPasswordHash()).startsWith("$2");
        assertThat(passwordEncoder.matches(chosenPassword, adminUser.getPasswordHash())).isTrue();

        List<TenantUserRole> roles = tenantUserRoleRepository.findByTenantIdAndUserId(org.tenantId(), adminUser.getId());
        assertThat(roles).extracting(TenantUserRole::getRoleCode).containsExactly(RoleConstants.TENANT_ORG_ADMIN);

        // Verify audit event recorded
        List<AuditEvent> audits = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(org.tenantId());
        assertThat(audits).anyMatch(a -> "ORG_ADMIN_ACTIVATED".equals(a.getAction()));

        // Consumed token must be rejected on validate & replay
        mockMvc.perform(get("/api/auth/activate-organization/validate")
                        .param("token", org.rawToken()))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", org.rawToken(),
                                "password", "AnotherPass123!"))))
                .andExpect(status().isConflict());

        // Admin can now identify organization, log in, and access /api/tenant/me
        mockMvc.perform(post("/api/auth/identify-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orgCode", org.orgCode()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(org.tenantId().toString()));

        TenantUser activatedAdmin = tenantUserRepository.findByTenantIdAndNormalizedEmail(
                org.tenantId(), org.adminEmail().toLowerCase()
        ).orElseThrow();
        String loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", org.tenantId().toString(),
                                "userId", activatedAdmin.getUserCode(),
                                "password", chosenPassword))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(loginRes).get("accessToken").asText();

        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(org.adminEmail()))
                .andExpect(jsonPath("$.roles[0]").value(RoleConstants.TENANT_ORG_ADMIN));
    }

    @Test
    void invalidExpiredAndRevokedTokensAreRejected() throws Exception {
        // 1. Invalid token
        mockMvc.perform(get("/api/auth/activate-organization/validate")
                        .param("token", "non-existent-token-" + uniq))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", "non-existent-token-" + uniq,
                                "password", "ValidPass123!"))))
                .andExpect(status().isNotFound());

        // 2. Revoked token (after resend)
        ProvisionedOrg org = provisionPendingOrg("revoked");
        String firstToken = org.rawToken();

        mockMvc.perform(post("/api/platform/organizations/" + org.tenantId() + "/resend-activation")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk());
        String secondToken = emailSender.consumeLastToken();

        mockMvc.perform(get("/api/auth/activate-organization/validate")
                        .param("token", firstToken))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", firstToken,
                                "password", "ValidPass123!"))))
                .andExpect(status().isConflict());

        // 3. Expired token
        String expiredRaw = "expired-raw-" + uniq;
        activationTokenRepository.save(new OrganizationActivationToken(
                UUID.randomUUID(),
                org.tenantId(),
                org.orgId(),
                org.adminEmail(),
                "Alice Admin",
                sha256(expiredRaw),
                Instant.now().minus(1, ChronoUnit.HOURS),
                UUID.randomUUID(),
                Instant.now().minus(2, ChronoUnit.HOURS)
        ));

        mockMvc.perform(get("/api/auth/activate-organization/validate")
                        .param("token", expiredRaw))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", expiredRaw,
                                "password", "ValidPass123!"))))
                .andExpect(status().isConflict());

        // Organization must still be PENDING_ACTIVATION; valid second token still works
        assertThat(organizationRepository.findById(org.orgId()).orElseThrow().getStatus())
                .isEqualTo(OrganizationStatus.PENDING_ACTIVATION);
        assertThat(secondToken).isNotBlank();
    }

    @Test
    void concurrentActivationAttemptsAllowOnlyOneSuccessAndNoDuplicateAdmin() throws Exception {
        ProvisionedOrg org = provisionPendingOrg("concurrent");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                MvcResult res = mockMvc.perform(post("/api/auth/activate-organization")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "token", org.rawToken(),
                                        "password", "ConcurrentPass#" + idx))))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }

        ready.await();
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);

        List<TenantUser> users = tenantUserRepository.findAll().stream()
                .filter(u -> org.tenantId().equals(u.getTenantId()))
                .toList();
        assertThat(users).hasSize(1);
        assertThat(organizationRepository.findById(org.orgId()).orElseThrow().getStatus())
                .isEqualTo(OrganizationStatus.ACTIVE);
    }

    @Test
    void transactionRollsBackTokenConsumptionIfAdminAccountAlreadyExists() throws Exception {
        ProvisionedOrg org = provisionPendingOrg("rollback");

        // Pre-seed a conflicting TenantUser with the same email to trigger failure after token consumption
        tenantUserRepository.save(new TenantUser(
                UUID.randomUUID(),
                org.tenantId(),
                org.orgId(),
                org.adminEmail(),
                passwordEncoder.encode("ExistingPass123!"),
                "Existing User",
                TenantUserStatus.ACTIVE,
                Instant.now()
        ));

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", org.rawToken(),
                                "password", "NewAdminPass123!"))))
                .andExpect(status().isConflict());

        // Token consumption and org status must roll back cleanly
        OrganizationActivationToken tokenEntity = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org.orgId()).orElseThrow();
        assertThat(tokenEntity.getStatus()).isEqualTo(OrganizationActivationTokenStatus.PENDING);
        assertThat(tokenEntity.getUsedAt()).isNull();
        assertThat(organizationRepository.findById(org.orgId()).orElseThrow().getStatus())
                .isEqualTo(OrganizationStatus.PENDING_ACTIVATION);
    }

    @Test
    void passwordPolicyValidationRejectsShortPasswordsWithoutConsumingToken() throws Exception {
        ProvisionedOrg org = provisionPendingOrg("pwpolicy");

        mockMvc.perform(post("/api/auth/activate-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", org.rawToken(),
                                "password", "short"))))
                .andExpect(status().isBadRequest());

        OrganizationActivationToken tokenEntity = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org.orgId()).orElseThrow();
        assertThat(tokenEntity.getStatus()).isEqualTo(OrganizationActivationTokenStatus.PENDING);
    }

    private static String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    private record ProvisionedOrg(UUID orgId, UUID tenantId, String orgCode, String adminEmail, String rawToken) {}
}
