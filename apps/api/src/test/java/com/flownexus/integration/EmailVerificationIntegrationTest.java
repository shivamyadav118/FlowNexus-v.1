package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.EmailVerificationEmailSender;
import com.flownexus.modules.identity.application.EmailVerificationService;
import com.flownexus.modules.identity.domain.EmailVerificationToken;
import com.flownexus.modules.identity.domain.EmailVerificationTokenStatus;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.EmailVerificationTokenRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EmailVerificationIntegrationTest {

    @TestConfiguration
    static class CapturingVerificationSenderConfig {
        @Bean
        @Primary
        CapturingVerificationSender capturingVerificationSender() {
            return new CapturingVerificationSender();
        }
    }

    static class CapturingVerificationSender implements EmailVerificationEmailSender {
        private final AtomicReference<String> lastToken = new AtomicReference<>();

        @Override
        public void sendVerificationEmail(
                Organization organization,
                TenantUser user,
                String rawToken,
                long expiryHours,
                Instant expiresAt
        ) {
            lastToken.set(rawToken);
        }

        String getLastToken() {
            return lastToken.get();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired EmailVerificationTokenRepository tokenRepository;
    @Autowired EmailVerificationService verificationService;
    @Autowired CapturingVerificationSender capturingSender;
    @Autowired AuditEventRepository auditEventRepository;

    private String uniq;

    @BeforeEach
    void setup() {
        uniq = UUID.randomUUID().toString().substring(0, 6);
    }

    @Test
    void verifyEmailMarksUserVerifiedSingleUseAndPreservesPendingOrgStatus() throws Exception {
        Instant now = Instant.now();
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = organizationRepository.save(
                new Organization(orgId, tenantId, "Verify Org " + uniq, OrganizationStatus.PENDING_ACTIVATION, now));

        TenantUser user = tenantUserRepository.save(new TenantUser(
                UUID.randomUUID(), tenantId, orgId,
                "emp-" + uniq + "@verify.local", passwordEncoder.encode("Secret123!"),
                "Verify Employee", TenantUserStatus.ACTIVE, now
        ));
        assertThat(user.isEmailVerified()).isFalse();

        verificationService.issueAndSendVerification(user, org);
        String rawToken = capturingSender.getLastToken();
        assertThat(rawToken).isNotBlank();

        // Verify email via public API
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", rawToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.orgCode").value(org.getOrgCode()))
                .andExpect(jsonPath("$.organizationStatus").value("PENDING_ACTIVATION"));

        TenantUser updatedUser = tenantUserRepository.findByIdAndTenantId(user.getId(), tenantId).orElseThrow();
        assertThat(updatedUser.isEmailVerified()).isTrue();
        assertThat(updatedUser.getEmailVerifiedAt()).isNotNull();

        // CRITICAL: Verifying a user's email must NOT activate a PENDING_ACTIVATION organization
        Organization stillPending = organizationRepository.findById(orgId).orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo(OrganizationStatus.PENDING_ACTIVATION);

        // Replay must fail with 409 Conflict
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", rawToken))))
                .andExpect(status().isConflict());

        assertThat(auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId))
                .anyMatch(a -> "EMAIL_VERIFIED".equals(a.getAction()));
    }

    @Test
    void invalidExpiredResendCooldownAndUnauthorizedStatusAreEnforced() throws Exception {
        // 1. Invalid token -> 404
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", "invalid-" + uniq))))
                .andExpect(status().isNotFound());

        // 2. Unauthenticated verification-status -> 401
        mockMvc.perform(get("/api/v1/auth/verification-status"))
                .andExpect(status().isUnauthorized());

        // 3. Expired token -> 409
        Instant now = Instant.now();
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = organizationRepository.save(
                new Organization(orgId, tenantId, "Active Org " + uniq, OrganizationStatus.ACTIVE, now));
        TenantUser user = tenantUserRepository.save(new TenantUser(
                UUID.randomUUID(), tenantId, orgId,
                "exp-" + uniq + "@verify.local", passwordEncoder.encode("Secret123!"),
                "Expired User", TenantUserStatus.ACTIVE, now
        ));

        String expiredRaw = "expired-email-" + uniq;
        tokenRepository.save(new EmailVerificationToken(
                UUID.randomUUID(), tenantId, orgId, user.getId(), user.getNormalizedEmail(),
                sha256(expiredRaw), now.minus(1, ChronoUnit.HOURS), now.minus(25, ChronoUnit.HOURS)
        ));

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", expiredRaw))))
                .andExpect(status().isConflict());

        // 4. Resend succeeds once, then cooldown blocks immediate second resend (429)
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgCode", org.getOrgCode(),
                                "email", user.getNormalizedEmail()))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgCode", org.getOrgCode(),
                                "email", user.getNormalizedEmail()))))
                .andExpect(status().isTooManyRequests());

        // 5. Unknown email resend returns generic 200 (no enumeration)
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgCode", org.getOrgCode(),
                                "email", "nobody-" + uniq + "@verify.local"))))
                .andExpect(status().isOk());
    }

    private static String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
