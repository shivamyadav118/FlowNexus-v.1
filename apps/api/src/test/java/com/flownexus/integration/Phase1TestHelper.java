package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shared helpers for Phase integration tests to avoid fixture duplication.
 */
public final class Phase1TestHelper {

    private Phase1TestHelper() {}

    public static String createOrgAdminAndLogin(
            MockMvc mockMvc,
            ObjectMapper objectMapper,
            PasswordEncoder passwordEncoder,
            UUID tenantId,
            UUID orgId,
            String email,
            String password,
            Instant now,
            TenantUserRepository userRepo,
            Consumer<Void> extraSetup
    ) throws Exception {
        // need role repo — use spring context via supplier approach
        return null; // placeholder — handled inline in test BeforeEach
    }

    /**
     * Directly creates org admin + role and returns a valid JWT token.
     */
    public static String bootstrapOrgAdminToken(
            MockMvc mockMvc,
            ObjectMapper objectMapper,
            PasswordEncoder passwordEncoder,
            TenantUserRepository userRepo,
            TenantUserRoleRepository roleRepo,
            UUID tenantId,
            UUID orgId,
            String email,
            String password
    ) throws Exception {
        Instant now = Instant.now();
        UUID userId = UUID.randomUUID();
        TenantUser admin = new TenantUser(userId, tenantId, orgId, email, passwordEncoder.encode(password),
                "Org Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        userRepo.save(admin);
        roleRepo.save(new TenantUserRole(UUID.randomUUID(), tenantId, userId, RoleConstants.TENANT_ORG_ADMIN));

        String body = objectMapper.writeValueAsString(Map.of(
                "tenantId", tenantId.toString(), "userId", admin.getUserCode(), "password", password));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }

    public static void approveCoreConfiguration(
            OrganizationSettingsRepository settingsRepo,
            UUID tenantId,
            UUID orgId,
            UUID adminId,
            Instant now
    ) {
        OrganizationSettings settings = settingsRepo.findByTenantId(tenantId)
                .orElse(new OrganizationSettings(tenantId, orgId, 72, now));
        settings.updateCoreChecklist(true, true, true, true, true, now);
        settings.submitForApproval(now);
        settings.approveCoreConfiguration(adminId, now);
        settingsRepo.save(settings);
    }

    public static String loginByEmail(
            MockMvc mockMvc,
            ObjectMapper objectMapper,
            TenantUserRepository userRepo,
            UUID tenantId,
            String email,
            String password
    ) throws Exception {
        TenantUser user = userRepo.findByTenantIdAndNormalizedEmail(tenantId, email.trim().toLowerCase())
                .orElseThrow();
        String body = objectMapper.writeValueAsString(Map.of(
                "tenantId", tenantId.toString(), "userId", user.getUserCode(), "password", password));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }
}
