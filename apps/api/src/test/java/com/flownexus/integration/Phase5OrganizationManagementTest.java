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
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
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
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 5.2 Integration Tests — Organization Management Backend Foundation:
 * Wizard provisioning, PENDING_ACTIVATION lifecycle, hashed activation tokens,
 * eager settings initialization, search/filter/pagination, profile updates, and resend flow.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase5OrganizationManagementTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PlatformAccountRepository platformAccountRepository;
    @Autowired PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired OrganizationActivationTokenRepository activationTokenRepository;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired OutboxEventRepository outboxEventRepository;
    @Autowired AuditEventRepository auditEventRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;

    private String superAdminToken;
    private String tenantAdminToken;
    private String uniq;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID superId = UUID.randomUUID();
        String superEmail = "super-" + uniq + "@platform.local";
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

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "Existing Active " + uniq, OrganizationStatus.ACTIVE, now));
        tenantAdminToken = Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, tenantUserRepository, tenantUserRoleRepository,
                tenantId, orgId, "admin-" + uniq + "@active.local", "TenantPass123!");
    }

    @Test
    void wizardCreationInitializesPendingOrgSettingsHashedTokenAndAudit() throws Exception {
        Map<String, Object> payload = Map.of(
                "name", "Apex Logistics " + uniq,
                "legalName", "Apex Logistics Pvt Ltd",
                "industry", "Logistics",
                "country", "India",
                "timezone", "Asia/Kolkata",
                "contactEmail", "ops-" + uniq + "@apex.example",
                "adminEmail", "Founder-" + uniq + "@apex.example",
                "adminDisplayName", "Aarav Mehta",
                "invitationExpiryHours", 48
        );

        String body = mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_ACTIVATION"))
                .andExpect(jsonPath("$.orgCode").exists())
                .andExpect(jsonPath("$.legalName").value("Apex Logistics Pvt Ltd"))
                .andExpect(jsonPath("$.industry").value("Logistics"))
                .andExpect(jsonPath("$.country").value("India"))
                .andExpect(jsonPath("$.timezone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.invitationExpiryHours").value(48))
                .andExpect(jsonPath("$.adminEmail").value("founder-" + uniq + "@apex.example"))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.tokenHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        JsonNode created = objectMapper.readTree(body);
        UUID orgId = UUID.fromString(created.get("id").asText());
        UUID tenantId = UUID.fromString(created.get("tenantId").asText());
        String orgCode = created.get("orgCode").asText();

        Organization persisted = organizationRepository.findById(orgId).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(OrganizationStatus.PENDING_ACTIVATION);
        assertThat(persisted.getActivatedAt()).isNull();
        assertThat(persisted.isActive()).isFalse();

        OrganizationSettings settings = settingsRepository.findByTenantId(tenantId).orElseThrow();
        assertThat(settings.getInvitationExpiryHours()).isEqualTo(48);
        assertThat(settings.getOrganizationId()).isEqualTo(orgId);

        OrganizationActivationToken token = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(orgId).orElseThrow();
        assertThat(token.getStatus()).isEqualTo(OrganizationActivationTokenStatus.PENDING);
        assertThat(token.getNormalizedEmail()).isEqualTo("founder-" + uniq + "@apex.example");
        assertThat(token.getTokenHash()).hasSize(64).matches("^[0-9a-f]{64}$");

        List<OutboxEvent> outbox = outboxEventRepository.findAll().stream()
                .filter(e -> tenantId.equals(e.getTenantId()))
                .toList();
        assertThat(outbox).anyMatch(e -> "ORGANIZATION_ACTIVATION_EMAIL_QUEUED".equals(e.getEventType()));

        List<AuditEvent> audits = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantId);
        assertThat(audits).anyMatch(a -> "ORGANIZATION_CREATED".equals(a.getAction()));

        // Pending organization cannot be identified or logged into, nor bypassed via /activate
        mockMvc.perform(post("/api/auth/identify-organization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("orgCode", orgCode))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/activate")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isConflict());

        // Pending organization cannot be suspended either (prevents suspend -> activate bypass)
        mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/suspend")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void pendingOrganizationRejectsTenantLoginEvenIfUserExists() throws Exception {
        Instant now = Instant.now();
        UUID pendingTenantId = UUID.randomUUID();
        UUID pendingOrgId = UUID.randomUUID();
        organizationRepository.save(new Organization(
                pendingOrgId, pendingTenantId, "Pending Co " + uniq, OrganizationStatus.PENDING_ACTIVATION, now));

        UUID userId = UUID.randomUUID();
        String email = "user-" + uniq + "@pending.example";
        TenantUser pendingUser = new TenantUser(
                userId, pendingTenantId, pendingOrgId, email,
                passwordEncoder.encode("SecretPass1!"), "Pending User", TenantUserStatus.ACTIVE, now);
        pendingUser.markEmailVerified(now);
        tenantUserRepository.save(pendingUser);
        tenantUserRoleRepository.save(new TenantUserRole(
                UUID.randomUUID(), pendingTenantId, userId, RoleConstants.TENANT_ORG_ADMIN));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", pendingTenantId.toString(),
                                "userId", pendingUser.getUserCode(),
                                "password", "SecretPass1!"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listSearchFilterPaginateAndProfileUpdateAndResendFlow() throws Exception {
        // Create two orgs with distinct industries
        String resp1 = mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Nova FinTech " + uniq,
                                "legalName", "Nova FinTech Inc",
                                "industry", "FinTech",
                                "country", "USA",
                                "timezone", "America/New_York",
                                "contactEmail", "hello@nova.example",
                                "adminEmail", "admin1-" + uniq + "@nova.example",
                                "adminDisplayName", "Nova Admin"
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode org1 = objectMapper.readTree(resp1);
        UUID org1Id = UUID.fromString(org1.get("id").asText());
        UUID org1TenantId = UUID.fromString(org1.get("tenantId").asText());
        String org1Code = org1.get("orgCode").asText();

        mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "MedCore Health " + uniq,
                                "industry", "Healthcare",
                                "adminEmail", "admin2-" + uniq + "@medcore.example",
                                "adminDisplayName", "Med Admin"
                        ))))
                .andExpect(status().isCreated());

        // Search by orgCode
        mockMvc.perform(get("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .param("search", org1Code)
                        .param("status", "PENDING_ACTIVATION")
                        .param("industry", "FinTech"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(org1Id.toString()));

        // Detail endpoint
        mockMvc.perform(get("/api/platform/organizations/" + org1Id)
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orgCode").value(org1Code))
                .andExpect(jsonPath("$.invitationExpiryHours").value(72))
                .andExpect(jsonPath("$.activation.status").value("PENDING"))
                .andExpect(jsonPath("$.activation.adminEmail").value("admin1-" + uniq + "@nova.example"))
                .andExpect(jsonPath("$.activation.tokenHash").doesNotExist());

        // Profile update preserves orgCode/tenantId/status even if immutable fields are sent in JSON
        mockMvc.perform(patch("/api/platform/organizations/" + org1Id)
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "id", UUID.randomUUID().toString(),
                                "tenantId", UUID.randomUUID().toString(),
                                "orgCode", "ORG-HACKED01",
                                "status", "ACTIVE",
                                "name", "Nova FinTech Global " + uniq,
                                "country", "UK",
                                "timezone", "Europe/London"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nova FinTech Global " + uniq))
                .andExpect(jsonPath("$.orgCode").value(org1Code))
                .andExpect(jsonPath("$.tenantId").value(org1TenantId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING_ACTIVATION"))
                .andExpect(jsonPath("$.country").value("UK"));

        // Resend activation revokes previous PENDING token and creates a new one
        OrganizationActivationToken firstToken = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org1Id).orElseThrow();

        mockMvc.perform(post("/api/platform/organizations/" + org1TenantId + "/resend-activation")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(org1TenantId.toString()))
                .andExpect(jsonPath("$.adminEmail").value("admin1-" + uniq + "@nova.example"));

        OrganizationActivationToken refreshedFirst = activationTokenRepository.findById(firstToken.getId()).orElseThrow();
        assertThat(refreshedFirst.getStatus()).isEqualTo(OrganizationActivationTokenStatus.REVOKED);

        OrganizationActivationToken secondToken = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org1Id).orElseThrow();
        assertThat(secondToken.getId()).isNotEqualTo(firstToken.getId());
        assertThat(secondToken.getStatus()).isEqualTo(OrganizationActivationTokenStatus.PENDING);
        assertThat(secondToken.getTokenHash()).isNotEqualTo(firstToken.getTokenHash());

        // Super admin dashboard includes pendingActivationOrganizations
        mockMvc.perform(get("/api/platform/dashboard/summary")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingActivationOrganizations").isNumber())
                .andExpect(jsonPath("$.activeOrganizations").isNumber());

        // Tenant admin cannot access platform org management endpoints
        mockMvc.perform(get("/api/platform/organizations")
                        .header("Authorization", "Bearer " + tenantAdminToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + tenantAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blocked Org",
                                "adminEmail", "a@b.com",
                                "adminDisplayName", "A B"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void validationRejectsInvalidRequests() throws Exception {
        mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "",
                                "adminEmail", "not-an-email",
                                "adminDisplayName", "Admin",
                                "invitationExpiryHours", 9999
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tokenExpiryReplayRevocationAndResendRateLimiting() throws Exception {
        Instant now = Instant.now();
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        organizationRepository.save(new Organization(
                orgId, tenantId, "Token Test " + uniq, OrganizationStatus.PENDING_ACTIVATION, now));

        // Expired token cannot be used
        OrganizationActivationToken expired = new OrganizationActivationToken(
                UUID.randomUUID(), tenantId, orgId, "a@b.com", "Admin",
                "a".repeat(64), now.minusSeconds(60), UUID.randomUUID(), now.minusSeconds(3600));
        assertThat(expired.isPendingAndValid(now)).isFalse();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> expired.markUsed(now));

        // Used token cannot be replayed
        OrganizationActivationToken valid = new OrganizationActivationToken(
                UUID.randomUUID(), tenantId, orgId, "a@b.com", "Admin",
                "b".repeat(64), now.plusSeconds(3600), UUID.randomUUID(), now);
        valid.markUsed(now);
        assertThat(valid.isPendingAndValid(now)).isFalse();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> valid.markUsed(now));

        // Revoked token cannot be used
        OrganizationActivationToken revoked = new OrganizationActivationToken(
                UUID.randomUUID(), tenantId, orgId, "a@b.com", "Admin",
                "c".repeat(64), now.plusSeconds(3600), UUID.randomUUID(), now);
        revoked.revoke();
        assertThat(revoked.isPendingAndValid(now)).isFalse();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> revoked.markUsed(now));

        // Rate limit on resend-activation (default 3/min)
        String createBody = mockMvc.perform(post("/api/platform/organizations")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Rate Limit Org " + uniq,
                                "adminEmail", "rate-" + uniq + "@example.com",
                                "adminDisplayName", "Rate Admin"
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID rateTenantId = UUID.fromString(objectMapper.readTree(createBody).get("tenantId").asText());

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/platform/organizations/" + rateTenantId + "/resend-activation")
                            .header("Authorization", "Bearer " + superAdminToken))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/platform/organizations/" + rateTenantId + "/resend-activation")
                        .header("Authorization", "Bearer " + superAdminToken))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void superAdminCanDirectlyChangePrimaryOrgAdminPasswordAndAdminCanSignInImmediately() throws Exception {
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        Instant now = Instant.now();
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "DirectPwd Org " + uniq, OrganizationStatus.ACTIVE, now));

        UUID adminId = UUID.randomUUID();
        String adminEmail = "direct-admin-" + uniq + "@example.com";
        TenantUser admin = new TenantUser(
                adminId, tenantId, orgId, adminEmail,
                passwordEncoder.encode("OldAdminPass!11"), "Direct Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        tenantUserRepository.save(admin);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, adminId, RoleConstants.TENANT_ORG_ADMIN));

        // Directly set new primary admin password as Super Admin
        String pwdResp = mockMvc.perform(post("/api/platform/organizations/" + tenantId + "/admin-password")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newPassword", "NewAdminPass!99"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()))
                .andExpect(jsonPath("$.adminUserCode").value(admin.getUserCode()))
                .andReturn().getResponse().getContentAsString();

        String adminUserCode = objectMapper.readTree(pwdResp).get("adminUserCode").asText();

        // Admin signs in immediately using adminUserCode and the newly set password
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "userId", adminUserCode,
                                "password", "NewAdminPass!99"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // Old password no longer works
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(),
                                "userId", adminUserCode,
                                "password", "OldAdminPass!11"
                        ))))
                .andExpect(status().isUnauthorized());
    }
}
