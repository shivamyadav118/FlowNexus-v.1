package com.flownexus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.PasswordResetToken;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.PasswordResetTokenRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 4 P0 Remediation — Real SMTP Integration Verification against Mailpit sandbox.
 * Activates non-dev/non-test profile ("smtp-verify") so SmtpPasswordResetEmailSender is active.
 * Run with FLOW_NEXUS_RUN_SMTP_INTEGRATION=true while Mailpit is listening on localhost:1025 / 8025.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("smtp-verify")
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_SMTP_INTEGRATION", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:flownexus_smtp_verify;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.locations=classpath:db/migration",
        "spring.mail.host=localhost",
        "spring.mail.port=1025",
        "spring.mail.properties.mail.smtp.auth=false",
        "spring.mail.properties.mail.smtp.starttls.enable=false",
        "flownexus.mail.from=no-reply@flownexus.local",
        "flownexus.mail.reset-url-base=http://localhost:5173/reset-password",
        "flownexus.security.jwt-secret=smtp-verify-only-jwt-secret-key-32-bytes-minimum-1234",
        "flownexus.security.ip-rate-limit-per-minute=500"
})
class RealSmtpPasswordResetVerificationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired PasswordResetTokenRepository passwordResetTokenRepository;

    @Test
    void realSmtpDeliveryEndToEndResetSingleUseExpiryAndNoTokenLogged(CapturedOutput output) throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        // Clear Mailpit inbox before test
        http.send(HttpRequest.newBuilder(URI.create("http://localhost:8025/api/v1/messages"))
                .DELETE().build(), HttpResponse.BodyHandlers.discarding());

        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = organizationRepository.save(
                new Organization(orgId, tenantId, "SmtpVerifyOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID userId = UUID.randomUUID();
        String email = "smtp-user-" + uniq + "@inbox.local";
        TenantUser user = new TenantUser(userId, tenantId, orgId, email,
                passwordEncoder.encode("OldPass123!"), "SMTP Verify User", TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        tenantUserRepository.save(user);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, userId, RoleConstants.TENANT_EMPLOYEE));

        // 1. Trigger forgot-password -> dispatches real SMTP email to Mailpit
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgCode", org.getOrgCode(),
                                "email", email))))
                .andExpect(status().isOk());

        // 2. Fetch delivered message from Mailpit HTTP API
        HttpResponse<String> listResp = http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:8025/api/v1/messages")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(listResp.statusCode()).isEqualTo(200);
        JsonNode messages = objectMapper.readTree(listResp.body()).get("messages");
        assertThat(messages).isNotNull();
        assertThat(messages.size()).isEqualTo(1);

        String messageId = messages.get(0).get("ID").asText();
        HttpResponse<String> detailResp = http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:8025/api/v1/message/" + messageId)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(detailResp.statusCode()).isEqualTo(200);
        JsonNode detail = objectMapper.readTree(detailResp.body());
        String bodyText = detail.get("Text").asText();
        assertThat(detail.get("To").get(0).get("Address").asText()).isEqualTo(email);

        // 3. Extract reset link & URL-encoded token
        Matcher m = Pattern.compile("http://localhost:5173/reset-password\\?token=([^\\s]+)").matcher(bodyText);
        assertThat(m.find()).isTrue();
        String encodedToken = m.group(1);
        String rawToken = URLDecoder.decode(encodedToken, StandardCharsets.UTF_8);
        assertThat(rawToken).isNotBlank();

        // 4. Verify raw token and reset URL are NEVER logged
        String logs = output.getAll();
        assertThat(logs).contains("Sent SMTP password reset email");
        assertThat(logs).doesNotContain(rawToken);
        assertThat(logs).doesNotContain(encodedToken);
        assertThat(logs).doesNotContain("reset-password?token=");

        // 5. Consume token to reset password
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", rawToken,
                                "newPassword", "NewStrongPass456!"))))
                .andExpect(status().isNoContent());

        // 6. Verify login works with new password
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "userId", user.getUserCode(),
                                "password", "NewStrongPass456!"))))
                .andExpect(status().isOk());

        // 7. Verify single-use: replaying the same token fails with 401
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", rawToken,
                                "newPassword", "AnotherPass789!"))))
                .andExpect(status().isUnauthorized());

        // 8. Verify expiry enforcement
        String expiredRaw = "expired-test-token-" + UUID.randomUUID();
        byte[] hashBytes = MessageDigest.getInstance("SHA-256").digest(expiredRaw.getBytes(StandardCharsets.UTF_8));
        String expiredHash = HexFormat.of().formatHex(hashBytes);
        passwordResetTokenRepository.save(new PasswordResetToken(
                UUID.randomUUID(), expiredHash, tenantId, userId,
                now.minusSeconds(60), now.minusSeconds(120)));

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", expiredRaw,
                                "newPassword", "ShouldFailPass123!"))))
                .andExpect(status().isUnauthorized());
    }
}
