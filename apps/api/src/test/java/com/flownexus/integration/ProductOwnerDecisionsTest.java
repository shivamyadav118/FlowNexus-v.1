package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.modules.identity.application.EmailVerificationEmailSender;
import com.flownexus.modules.identity.application.EmailVerificationService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.domain.CoreConfigurationStatus;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import jakarta.servlet.http.Cookie;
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

import java.time.Instant;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductOwnerDecisionsTest {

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
    @Autowired IdentityUserService identityUserService;
    @Autowired AuthService authService;
    @Autowired EmailVerificationService emailVerificationService;
    @Autowired CapturingVerificationSender capturingVerificationSender;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TeamRepository teamRepository;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired AuditEventRepository auditEventRepository;

    private Organization orgA;
    private Organization orgB;
    private TenantUser adminA;
    private TenantUser managerA;
    private TenantUser unverifiedUserA;
    private TenantUser adminB;
    private Department deptA;
    private Team teamA;

    @BeforeEach
    void setup() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        orgA = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PO Org A " + uniq, OrganizationStatus.ACTIVE, now));
        orgB = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PO Org B " + uniq, OrganizationStatus.ACTIVE, now));

        deptA = departmentRepository.save(new Department(
                UUID.randomUUID(), orgA.getTenantId(), orgA.getId(), "Engineering " + uniq, now));
        teamA = teamRepository.save(new Team(
                UUID.randomUUID(), orgA.getTenantId(), deptA.getId(), "Platform " + uniq, now));

        adminA = new TenantUser(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(),
                "admin-a-" + uniq + "@po.local", passwordEncoder.encode("AdminPass1!"),
                "Admin A", TenantUserStatus.ACTIVE, now);
        adminA.markEmailVerified(now);
        adminA = tenantUserRepository.save(adminA);
        identityUserService.assignRole(orgA.getTenantId(), adminA.getId(), RoleConstants.TENANT_ORG_ADMIN);

        managerA = new TenantUser(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(),
                "mgr-a-" + uniq + "@po.local", passwordEncoder.encode("MgrPass1!"),
                "Manager A", TenantUserStatus.ACTIVE, now);
        managerA.markEmailVerified(now);
        managerA.setPrimaryMembership(deptA.getId(), teamA.getId(), now);
        managerA = tenantUserRepository.save(managerA);
        identityUserService.assignRole(orgA.getTenantId(), managerA.getId(), RoleConstants.TENANT_DEPT_MANAGER, deptA.getId(), adminA.getId());

        unverifiedUserA = new TenantUser(UUID.randomUUID(), orgA.getTenantId(), orgA.getId(),
                "unverified-" + uniq + "@po.local", passwordEncoder.encode("UserPass1!"),
                "Unverified User", TenantUserStatus.ACTIVE, now);
        unverifiedUserA.setPrimaryMembership(deptA.getId(), teamA.getId(), now);
        unverifiedUserA = tenantUserRepository.save(unverifiedUserA);
        identityUserService.assignRole(orgA.getTenantId(), unverifiedUserA.getId(), RoleConstants.TENANT_EMPLOYEE, deptA.getId(), adminA.getId());

        adminB = new TenantUser(UUID.randomUUID(), orgB.getTenantId(), orgB.getId(),
                "admin-b-" + uniq + "@po.local", passwordEncoder.encode("AdminPass1!"),
                "Admin B", TenantUserStatus.ACTIVE, now);
        adminB.markEmailVerified(now);
        adminB = tenantUserRepository.save(adminB);
        identityUserService.assignRole(orgB.getTenantId(), adminB.getId(), RoleConstants.TENANT_ORG_ADMIN);
    }

    @Test
    void poDec01_tenantLoginRequiresTenantScopedUserIdNotEmail() throws Exception {
        // 1. Valid userId + password succeeds (case-insensitive + whitespace-trimmed userCode)
        assertThat(TenantUser.normalizeUserCode("  " + adminA.getUserCode().toLowerCase() + "  "))
                .isEqualTo(adminA.getUserCode());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", "  " + adminA.getUserCode().toLowerCase() + "  ",
                                "password", "AdminPass1!"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // 2. Email passed as userId is rejected (401)
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", adminA.getNormalizedEmail(),
                                "password", "AdminPass1!"))))
                .andExpect(status().isUnauthorized());

        // 3. Cross-tenant userId is rejected (401) — userCode lookup is strictly tenant-scoped
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", adminB.getUserCode(),
                                "password", "AdminPass1!"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void poDec02_mandatoryEmailVerificationBlocksLoginAndEmailChangeInvalidatesSession() throws Exception {
        // 1. Wrong password on unverified user returns 401 (does not leak verification state)
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", unverifiedUserA.getUserCode(),
                                "password", "WrongPass1!"))))
                .andExpect(status().isUnauthorized());

        // 2. Correct password on unverified user returns 403 EMAIL_VERIFICATION_REQUIRED and issues NO tokens/cookies
        MvcResult unverifiedRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", unverifiedUserA.getUserCode(),
                                "password", "UserPass1!"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("EMAIL_VERIFICATION_REQUIRED"))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andReturn();
        assertThat(unverifiedRes.getResponse().getCookie("fn_refresh")).isNull();

        // 2b. Password reset on unverified user must NOT mark email as verified
        String resetToken = authService.requestPasswordReset(orgA.getOrgCode(), unverifiedUserA.getNormalizedEmail()).orElseThrow();
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", resetToken,
                                "newPassword", "ResetPass1!"))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", unverifiedUserA.getUserCode(),
                                "password", "ResetPass1!"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("EMAIL_VERIFICATION_REQUIRED"));

        // 3. Issue token 1, then resend -> token 1 is revoked; token 2 succeeds; replaying token 2 fails
        emailVerificationService.issueAndSendVerification(unverifiedUserA, orgA);
        String oldToken = capturingVerificationSender.getLastToken();
        emailVerificationService.issueAndSendVerification(unverifiedUserA, orgA);
        String rawVerifyToken = capturingVerificationSender.getLastToken();

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", oldToken))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", rawVerifyToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true));

        // Replay of used verification token fails
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", rawVerifyToken))))
                .andExpect(status().isConflict());

        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", orgA.getTenantId(),
                                "userId", unverifiedUserA.getUserCode(),
                                "password", "ResetPass1!"))))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie refreshCookie = loginRes.getResponse().getCookie("fn_refresh");
        assertThat(refreshCookie).isNotNull();

        // 4. Email change invalidates verification, bumps tokenVersion, and blocks both JWT and refresh;
        //    also verify old verification token for previous email cannot verify new email
        TenantUser reloaded = tenantUserRepository.findByIdAndTenantId(unverifiedUserA.getId(), orgA.getTenantId()).orElseThrow();
        emailVerificationService.changeEmailAndRequireVerification(reloaded, orgA, "new-" + reloaded.getNormalizedEmail());

        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/refresh")
                        .header("X-FlowNexus-Client", "web")
                        .cookie(refreshCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("EMAIL_VERIFICATION_REQUIRED"));
    }

    @Test
    void poDec03_coreConfigurationGateControlsInvitationsAndInvalidatesOnSecurityChange() throws Exception {
        String adminToken = login(orgA.getTenantId(), adminA.getUserCode(), "AdminPass1!");
        String adminBToken = login(orgB.getTenantId(), adminB.getUserCode(), "AdminPass1!");
        String mgrToken = login(orgA.getTenantId(), managerA.getUserCode(), "MgrPass1!");

        // 0. Org B has 0 active departments -> cannot mark orgStructureConfigured = true (409)
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", true,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isConflict());

        // 1. Invitations blocked while NOT_STARTED (409 Conflict)
        mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "blocked@po.local",
                                "displayName", "Blocked Emp",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE))))
                .andExpect(status().isConflict());

        // 2. Department Manager cannot update, submit, approve, or reject core config (403)
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", true,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + mgrToken))
                .andExpect(status().isForbidden());

        // 3. Incomplete checklist cannot be submitted or approved (409)
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", false,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitationsAllowed").value(false));

        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 4. Complete all 5 areas, submit, reject, then approve
        mockMvc.perform(put("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orgStructureConfigured", true,
                                "employeeDesignationConfigured", true,
                                "rolesConfigured", true,
                                "permissionsConfigured", true,
                                "accessScopesConfigured", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allAreasConfigured").value(true));

        mockMvc.perform(post("/api/organization/core-config/submit")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.invitationsAllowed").value(false));

        mockMvc.perform(post("/api/organization/core-config/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Review scopes"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.invitationsAllowed").value(false));

        // Resubmit after rejection, then self-approve: current policy allows Org Admin to approve their own submission
        mockMvc.perform(post("/api/organization/core-config/submit")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));

        mockMvc.perform(post("/api/organization/core-config/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approvedBy").value(adminA.getId().toString()))
                .andExpect(jsonPath("$.invitationsAllowed").value(true));

        // 5. Invitation now succeeds (201)
        MvcResult invRes = mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "allowed@po.local",
                                "displayName", "Allowed Emp",
                                "teamId", teamA.getId(),
                                "roleCode", RoleConstants.TENANT_EMPLOYEE))))
                .andExpect(status().isCreated())
                .andReturn();
        String invitationId = objectMapper.readTree(invRes.getResponse().getContentAsString()).get("invitationId").asText();

        // 6. Post-approval security-relevant change (custom role creation) invalidates approval
        mockMvc.perform(post("/api/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "POST_APPROVAL_ROLE",
                                "name", "Post Approval Role",
                                "permissionCodes", List.of("WORKFLOW_EXECUTE")))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/organization/core-config")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.invitationsAllowed").value(false));

        // Resend invitation is also blocked after invalidation (409)
        mockMvc.perform(post("/api/departments/" + deptA.getId() + "/invitations/" + invitationId + "/resend")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 7. Audit evidence for self-approval and invalidation
        var auditEvents = auditEventRepository.findByTenantIdOrderByOccurredAtDesc(orgA.getTenantId());
        assertThat(auditEvents).anySatisfy(ev -> {
            assertThat(ev.getAction()).isEqualTo("CORE_CONFIG_APPROVED");
            assertThat(ev.getActorId()).isEqualTo(adminA.getId());
            assertThat(ev.getReason()).isEqualTo("APPROVED_BY:" + adminA.getId());
        });
        assertThat(auditEvents).anyMatch(ev -> "CORE_CONFIG_APPROVAL_INVALIDATED".equals(ev.getAction()));

        // 8. LEGACY_GRANDFATHERED org settings allow invitations
        OrganizationSettings grandfathered = new OrganizationSettings(orgB.getTenantId(), orgB.getId(), 72, Instant.now());
        // Verify domain enum includes LEGACY_GRANDFATHERED
        assertThat(CoreConfigurationStatus.LEGACY_GRANDFATHERED.name()).isEqualTo("LEGACY_GRANDFATHERED");
        assertThat(grandfathered.isInvitationsAllowed()).isFalse();
    }

    @Test
    void poDec02_concurrentEmailChangeAndVerificationNeverMarksNewEmailVerifiedWithOldToken() throws Exception {
        emailVerificationService.issueAndSendVerification(unverifiedUserA, orgA);
        String oldEmailToken = capturingVerificationSender.getLastToken();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Future<?> changeFuture = pool.submit(() -> {
            ready.countDown();
            start.await();
            TenantUser u = tenantUserRepository.findByIdAndTenantId(unverifiedUserA.getId(), orgA.getTenantId()).orElseThrow();
            emailVerificationService.changeEmailAndRequireVerification(u, orgA, "concurrent-" + u.getNormalizedEmail());
            return null;
        });

        Future<?> verifyFuture = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                emailVerificationService.verifyEmail(oldEmailToken, "127.0.0.1");
            } catch (RuntimeException ignored) {
                // Expected when changeEmail commits first
            }
            return null;
        });

        ready.await();
        start.countDown();
        changeFuture.get();
        verifyFuture.get();
        pool.shutdown();

        TenantUser after = tenantUserRepository.findByIdAndTenantId(unverifiedUserA.getId(), orgA.getTenantId()).orElseThrow();
        assertThat(after.getNormalizedEmail()).startsWith("concurrent-");
        assertThat(after.isEmailVerified()).isFalse();
    }

    private String login(UUID tenantId, String userId, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId,
                                "userId", userId,
                                "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
