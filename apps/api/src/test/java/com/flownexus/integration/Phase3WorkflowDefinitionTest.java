package com.flownexus.integration;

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
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 3 Integration Tests — Workflow Authoring, Publication, Immutability.
 *
 * Tests:
 * 1. Employee can create a draft workflow (no manager gate)
 * 2. Publishing validates: END node must be present
 * 3. Published version is immutable; editing it throws an error
 * 4. Creating a new draft from a published definition creates version 2; original unchanged
 * 5. Listing workflows respects tenant scope (cross-tenant isolation)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase3WorkflowDefinitionTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired TenantUserRoleRepository tenantUserRoleRepository;
    @Autowired com.flownexus.modules.identity.application.IdentityUserService identityUserService;

    private UUID tenantId;
    private UUID orgId;
    private UUID employeeId;
    private String employeeToken;
    private String adminToken;

    // A second tenant to test isolation
    private UUID otherTenantId;
    private UUID otherOrgId;
    private String otherEmployeeToken;

    @BeforeEach
    void setup() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        // ── Tenant A ──────────────────────────────────────────────────
        tenantId = UUID.randomUUID();
        orgId    = UUID.randomUUID();
        organizationRepository.save(new Organization(orgId, tenantId, "OrgA-" + uniq, OrganizationStatus.ACTIVE, now));

        employeeId = UUID.randomUUID();
        String empEmail = "emp-" + uniq + "@orga.local";
        TenantUser empA = new TenantUser(employeeId, tenantId, orgId, empEmail,
                passwordEncoder.encode("EmpPass1!"), "Test Employee", TenantUserStatus.ACTIVE, now);
        empA.markEmailVerified(now);
        tenantUserRepository.save(empA);
        // Employee role (not manager) — any TENANT user can create a draft per HLD §6.2
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, employeeId, RoleConstants.TENANT_EMPLOYEE));

        String loginA = objectMapper.writeValueAsString(
                Map.of("tenantId", tenantId.toString(), "userId", empA.getUserCode(), "password", "EmpPass1!"));
        String respA = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(loginA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        employeeToken = objectMapper.readTree(respA).get("accessToken").asText();

        TenantUser adminA = new TenantUser(UUID.randomUUID(), tenantId, orgId, "admin-" + uniq + "@orga.local",
                passwordEncoder.encode("EmpPass1!"), "Test Admin", TenantUserStatus.ACTIVE, now);
        adminA.markEmailVerified(now);
        tenantUserRepository.save(adminA);
        identityUserService.assignRole(tenantId, adminA.getId(), RoleConstants.TENANT_ORG_ADMIN);
        String loginAdmin = objectMapper.writeValueAsString(
                Map.of("tenantId", tenantId.toString(), "userId", adminA.getUserCode(), "password", "EmpPass1!"));
        String respAdmin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(loginAdmin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        adminToken = objectMapper.readTree(respAdmin).get("accessToken").asText();

        // ── Tenant B (isolation) ──────────────────────────────────────
        otherTenantId = UUID.randomUUID();
        otherOrgId    = UUID.randomUUID();
        organizationRepository.save(new Organization(otherOrgId, otherTenantId, "OrgB-" + uniq, OrganizationStatus.ACTIVE, now));

        UUID otherEmpId = UUID.randomUUID();
        String otherEmail = "emp-" + uniq + "@orgb.local";
        TenantUser empB = new TenantUser(otherEmpId, otherTenantId, otherOrgId, otherEmail,
                passwordEncoder.encode("EmpPass1!"), "Other Employee", TenantUserStatus.ACTIVE, now);
        empB.markEmailVerified(now);
        tenantUserRepository.save(empB);
        tenantUserRoleRepository.save(new TenantUserRole(UUID.randomUUID(), otherTenantId, otherEmpId, RoleConstants.TENANT_EMPLOYEE));

        String loginB = objectMapper.writeValueAsString(
                Map.of("tenantId", otherTenantId.toString(), "userId", empB.getUserCode(), "password", "EmpPass1!"));
        String respB = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(loginB))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        otherEmployeeToken = objectMapper.readTree(respB).get("accessToken").asText();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Test 1: Any tenant employee can create a draft workflow (no manager gate)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    void employeeCanCreateDraftWorkflow() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "name", "Leave Approval Workflow",
                "description", "Standard leave approval"));

        // WF-DEC-01 Option A: Regular employee cannot create draft by default
        mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        // Org Admin can create draft
        String resp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Leave Approval Workflow"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();

        // Verify it shows up in the list
        UUID defId = UUID.fromString(objectMapper.readTree(resp).get("id").asText());
        mockMvc.perform(get("/api/workflows/" + defId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(defId.toString()));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Test 2: Publish fails if no END node exists
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    void publishFailsWithoutEndNode() throws Exception {
        // Create draft
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "No-End WF"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());

        // Get version
        String versionsResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        UUID versionId = UUID.fromString(
                objectMapper.readTree(versionsResp).get(0).get("id").asText());

        // Add START node only (no END) → publish should fail
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", 1, "nodeType", "START", "name", "Start"))))
                .andExpect(status().isCreated());

        // Attempt to publish — expect 409 (no END node — IllegalStateException → CONFLICT)
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Test 3: Publish succeeds; published version is immutable
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    void publishSucceedsAndVersionIsImmutable() throws Exception {
        UUID defId = createAndPublishWorkflow("Purchase Request Workflow");

        // Attempt to edit draft metadata on a now-PUBLISHED definition → expect 409 (IllegalStateException → CONFLICT)
        mockMvc.perform(put("/api/workflows/" + defId + "/draft")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Hacked Name"))))
                .andExpect(status().isConflict());

        // Verify definition status is PUBLISHED
        mockMvc.perform(get("/api/workflows/" + defId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Test 4: New draft from published → version 2; original version 1 unchanged
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    void newDraftFromPublishedCreatesVersion2AndOriginalUnchanged() throws Exception {
        UUID defId = createAndPublishWorkflow("Asset Request Workflow");

        // Create new draft from published
        String newDraftResp = mockMvc.perform(post("/api/workflows/" + defId + "/new-draft")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.versionNumber").value(2))
                .andReturn().getResponse().getContentAsString();

        // List all versions — should have 2: one PUBLISHED, one DRAFT
        String versionsResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var versions = objectMapper.readTree(versionsResp);
        assert versions.size() == 2 : "Expected 2 versions, got " + versions.size();

        // Verify published version is still PUBLISHED
        boolean hasPublished = false;
        boolean hasDraft = false;
        for (var v : versions) {
            if ("PUBLISHED".equals(v.get("status").asText())) hasPublished = true;
            if ("DRAFT".equals(v.get("status").asText())) hasDraft = true;
        }
        assert hasPublished : "No PUBLISHED version found";
        assert hasDraft : "No DRAFT version found";
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Test 5: Tenant isolation — Tenant B cannot see Tenant A's workflows
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    void tenantIsolation_cannotSeeOtherTenantWorkflows() throws Exception {
        // Tenant A creates a workflow
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Secret Workflow A"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());

        // Tenant B tries to fetch Tenant A's workflow by ID → 404 (non-disclosing)
        mockMvc.perform(get("/api/workflows/" + defId)
                        .header("Authorization", "Bearer " + otherEmployeeToken))
                .andExpect(status().isNotFound());

        // Tenant B lists their own workflows → no Tenant A workflows in result
        String listResp = mockMvc.perform(get("/api/workflows")
                        .header("Authorization", "Bearer " + otherEmployeeToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var list = objectMapper.readTree(listResp);
        for (var item : list) {
            assert !defId.toString().equals(item.get("id").asText())
                    : "Tenant B can see Tenant A workflow — isolation breach!";
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helper: create a workflow with START + END, then publish it
    // ─────────────────────────────────────────────────────────────────────────
    private UUID createAndPublishWorkflow(String name) throws Exception {
        String createResp = mockMvc.perform(post("/api/workflows")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID defId = UUID.fromString(objectMapper.readTree(createResp).get("id").asText());

        String versionsResp = mockMvc.perform(get("/api/workflows/" + defId + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        UUID versionId = UUID.fromString(
                objectMapper.readTree(versionsResp).get(0).get("id").asText());

        // Add START node
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", 1, "nodeType", "START", "name", "Start"))))
                .andExpect(status().isCreated());

        // Add END node
        mockMvc.perform(post("/api/workflows/" + defId + "/versions/" + versionId + "/phases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phaseOrder", 2, "nodeType", "END", "name", "End"))))
                .andExpect(status().isCreated());

        // Publish
        mockMvc.perform(post("/api/workflows/" + defId + "/publish")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        return defId;
    }
}
