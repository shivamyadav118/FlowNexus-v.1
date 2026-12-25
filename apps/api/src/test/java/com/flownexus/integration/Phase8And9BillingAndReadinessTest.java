package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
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
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 8 & 9 Integration Tests — Organization-Level Billing Foundation & Release Readiness.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase8And9BillingAndReadinessTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PlatformAccountRepository platformAccountRepository;
    @Autowired PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;

    private UUID tenantId;
    private String superAdminToken;
    private String orgAdminToken;
    private String employeeToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID superId = UUID.randomUUID();
        String superEmail = "super8-" + uniq + "@platform.local";
        platformAccountRepository.save(new PlatformAccount(
                superId, superEmail, passwordEncoder.encode("SuperSecret1!"), "Super Admin", "ACTIVE", now));
        platformRoleAssignmentRepository.save(new PlatformRoleAssignment(
                UUID.randomUUID(), superId, RoleConstants.PLATFORM_SUPER_ADMIN, now));

        superAdminToken = objectMapper.readTree(
                mockMvc.perform(post("/api/platform/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "email", superEmail, "password", "SuperSecret1!"))))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("accessToken").asText();

        tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "BillingOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        orgAdminToken = createAndLogin("admin8-" + uniq + "@org.local", RoleConstants.TENANT_ORG_ADMIN, orgId, now);
        employeeToken = createAndLogin("emp8-" + uniq + "@org.local", RoleConstants.TENANT_EMPLOYEE, orgId, now);
    }

    @Test
    void billingIsOrgScopedAndRestrictedToOrgAdminAndSuperAdmin() throws Exception {
        // Employee denied -> 403
        mockMvc.perform(get("/api/billing/subscription")
                        .header("Authorization", "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        // Org Admin sees default PENDING_COMMERCIAL_MODEL subscription
        mockMvc.perform(get("/api/billing/subscription")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.billingStatus").value("PENDING_COMMERCIAL_MODEL"))
                .andExpect(jsonPath("$.subscription.planCode").value("UNCONFIGURED"));

        // Super Admin configures org subscription plan
        mockMvc.perform(put("/api/platform/billing/organizations/" + tenantId + "/subscription")
                        .header("Authorization", "Bearer " + superAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "planCode", "ENTERPRISE_ORG",
                                "billingStatus", "ACTIVE",
                                "externalCustomerRef", "cus_org_123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planCode").value("ENTERPRISE_ORG"))
                .andExpect(jsonPath("$.billingStatus").value("ACTIVE"));

        // Org Admin sees updated subscription
        mockMvc.perform(get("/api/billing/subscription")
                        .header("Authorization", "Bearer " + orgAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.planCode").value("ENTERPRISE_ORG"));
    }

    @Test
    void actuatorHealthEndpointIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private String createAndLogin(String email, String role, UUID orgId, Instant now) throws Exception {
        UUID id = UUID.randomUUID();
        TenantUser user = new TenantUser(id, tenantId, orgId, email,
                passwordEncoder.encode("Pass123!"), email, TenantUserStatus.ACTIVE, now);
        user.markEmailVerified(now);
        tenantUserRepository.save(user);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, id, role));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId.toString(), "userId", user.getUserCode(), "password", "Pass123!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).get("accessToken").asText();
    }
}
