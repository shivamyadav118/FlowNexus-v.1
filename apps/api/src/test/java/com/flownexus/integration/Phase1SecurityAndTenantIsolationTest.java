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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1SecurityAndTenantIsolationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private OrganizationRepository organizationRepository;
    @Autowired private TenantUserRepository tenantUserRepository;
    @Autowired private TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired private PlatformAccountRepository platformAccountRepository;
    @Autowired private PlatformRoleAssignmentRepository platformRoleAssignmentRepository;

    private UUID tenantAId;
    private UUID tenantBId;
    private UUID userBId;

    @BeforeEach
    void setup() {
        Instant now = Instant.now();
        String unique = UUID.randomUUID().toString().substring(0, 8);

        // Platform Super Admin (test-only fixture)
        UUID adminId = UUID.randomUUID();
        platformAccountRepository.save(new PlatformAccount(
                adminId, "super-" + unique + "@platform.local", passwordEncoder.encode("SuperSecret1!"),
                "Super Admin", "ACTIVE", now
        ));
        platformRoleAssignmentRepository.save(new PlatformRoleAssignment(
                UUID.randomUUID(), adminId, RoleConstants.PLATFORM_SUPER_ADMIN, now
        ));

        // Tenant A + Org Admin + Employee
        UUID orgAId = UUID.randomUUID();
        tenantAId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgAId, tenantAId, "Org A " + unique, OrganizationStatus.ACTIVE, now));

        UUID userAId = UUID.randomUUID();
        tenantUserRepository.save(new TenantUser(
                userAId, tenantAId, orgAId, "admin@orga.local", passwordEncoder.encode("TenantPass1!"),
                "Org A Admin", TenantUserStatus.ACTIVE, now
        ));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantAId, userAId, RoleConstants.TENANT_ORG_ADMIN));

        UUID empAId = UUID.randomUUID();
        tenantUserRepository.save(new TenantUser(
                empAId, tenantAId, orgAId, "emp@orga.local", passwordEncoder.encode("TenantPass1!"),
                "Org A Employee", TenantUserStatus.ACTIVE, now
        ));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantAId, empAId, RoleConstants.TENANT_EMPLOYEE));

        // Tenant B + User B
        UUID orgBId = UUID.randomUUID();
        tenantBId = UUID.randomUUID();
        organizationRepository.save(new Organization(orgBId, tenantBId, "Org B " + unique, OrganizationStatus.ACTIVE, now));

        userBId = UUID.randomUUID();
        tenantUserRepository.save(new TenantUser(
                userBId, tenantBId, orgBId, "admin@orgb.local", passwordEncoder.encode("TenantPass1!"),
                "Org B Admin", TenantUserStatus.ACTIVE, now
        ));
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantBId, userBId, RoleConstants.TENANT_ORG_ADMIN));
    }

    @Test
    void platformAndTenantScopesAreStrictlySeparated() throws Exception {
        String platformEmail = platformAccountRepository.findAll().stream()
                .map(PlatformAccount::getNormalizedEmail).findFirst().orElseThrow();

        String platformToken = loginPlatform(platformEmail, "SuperSecret1!");
        String tenantAToken = loginTenant(tenantAId, "admin@orga.local", "TenantPass1!");

        // Platform principal can access platform health, NOT tenant endpoints
        mockMvc.perform(get("/api/platform/health").header("Authorization", "Bearer " + platformToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("PLATFORM"));

        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + platformToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/audit/events").header("Authorization", "Bearer " + platformToken))
                .andExpect(status().isForbidden());

        // Tenant principal can access tenant endpoints, NOT platform endpoints
        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantAId.toString()));

        mockMvc.perform(get("/api/platform/health").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/platform/audit/events").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void tenantContextIgnoresClientSuppliedTenantIdAndEnforcesRepositoryScope() throws Exception {
        String tenantAToken = loginTenant(tenantAId, "admin@orga.local", "TenantPass1!");

        // Even with spoofed header/query param for Tenant B, server-derived tenantId remains Tenant A
        mockMvc.perform(get("/api/tenant/me")
                        .header("Authorization", "Bearer " + tenantAToken)
                        .header("X-Tenant-Id", tenantBId.toString())
                        .queryParam("tenantId", tenantBId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantAId.toString()));

        // Tenant-scoped audit query returns only Tenant A events
        mockMvc.perform(get("/api/audit/events").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tenantId").value(tenantAId.toString()));

        // Employee cannot read org-admin audit events
        String empToken = loginTenant(tenantAId, "emp@orga.local", "TenantPass1!");
        mockMvc.perform(get("/api/audit/events").header("Authorization", "Bearer " + empToken))
                .andExpect(status().isForbidden());

        // Repository query scoped by tenantId prevents cross-tenant lookup
        assertThat(tenantUserRepository.findByIdAndTenantId(userBId, tenantAId)).isEmpty();
    }

    @Test
    void orgSuspensionAndLogoutImmediatelyRevokeActiveTokens() throws Exception {
        String platformEmail = platformAccountRepository.findAll().stream()
                .map(PlatformAccount::getNormalizedEmail).findFirst().orElseThrow();
        String platformToken = loginPlatform(platformEmail, "SuperSecret1!");
        String tenantAToken = loginTenant(tenantAId, "admin@orga.local", "TenantPass1!");

        // Suspend Tenant A
        mockMvc.perform(post("/api/platform/organizations/" + tenantAId + "/suspend")
                        .header("Authorization", "Bearer " + platformToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Compliance hold\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        // Existing valid JWT for Tenant A is immediately rejected
        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isUnauthorized());

        // Reactivate Tenant A -> token works again until explicit logout
        mockMvc.perform(post("/api/platform/organizations/" + tenantAId + "/activate")
                        .header("Authorization", "Bearer " + platformToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Resolved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isOk());

        // Logout revokes token jti
        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/tenant/me").header("Authorization", "Bearer " + tenantAToken))
                .andExpect(status().isUnauthorized());
    }

    private String loginTenant(UUID tenantId, String email, String password) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "tenantId", tenantId.toString(),
                "email", email,
                "password", password
        ));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(resp);
        return json.get("accessToken").asText();
    }

    private String loginPlatform(String email, String password) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "email", email,
                "password", password
        ));
        String resp = mockMvc.perform(post("/api/platform/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(resp);
        return json.get("accessToken").asText();
    }
}
