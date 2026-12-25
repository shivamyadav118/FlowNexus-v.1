package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.application.DesignationService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import org.springframework.data.domain.Pageable;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/flownexus?currentSchema=verify_v18_desig",
        "spring.datasource.username=flownexus",
        "spring.datasource.password=flownexus",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=verify_v18_desig",
        "spring.flyway.locations=classpath:db/migration,classpath:db/postgresql"
})
class PostgresPhaseBConcurrencyAndConstraintsTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired DesignationRepository designationRepository;
    @Autowired EmployeeDesignationHistoryRepository historyRepository;
    @Autowired DesignationService designationService;

    @Test
    void concurrentArchiveVsAssignAndCaseInsensitiveUniquenessWorkOnPostgres16() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Organization org = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PGPhaseB-" + uniq, OrganizationStatus.ACTIVE, now));
        Department dept = departmentRepository.save(new Department(
                UUID.randomUUID(), org.getTenantId(), org.getId(), "Eng-" + uniq, now));

        OrganizationSettings settings = new OrganizationSettings(org.getTenantId(), org.getId(), 72, now);
        settings.toggleDesignationEnabled(true, now);
        settingsRepository.save(settings);

        TenantUser admin = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(),
                "admin-" + uniq + "@pg.local", passwordEncoder.encode("AdminPass1!"), "Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        admin = tenantUserRepository.save(admin);
        identityUserService.assignRole(org.getTenantId(), admin.getId(), RoleConstants.TENANT_ORG_ADMIN);

        TenantUser emp = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(),
                "emp-" + uniq + "@pg.local", passwordEncoder.encode("EmpPass1!"), "Emp", TenantUserStatus.ACTIVE, now);
        emp.markEmailVerified(now);
        emp.setPrimaryMembership(dept.getId(), null, now);
        emp = tenantUserRepository.save(emp);
        identityUserService.assignRole(org.getTenantId(), emp.getId(), RoleConstants.TENANT_EMPLOYEE, dept.getId(), admin.getId());

        var adminPrincipal = new AuthenticatedPrincipal(admin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                admin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");

        Designation desig = designationService.createDesignation(
                org.getTenantId(), org.getId(), "PG_ENG_" + uniq, "PG Engineer " + uniq, null, 1, adminPrincipal);

        // 1. Case-insensitive duplicate name returns 409 Conflict without exposing SQL internals
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", org.getTenantId(), "userId", admin.getUserCode(), "password", "AdminPass1!"))))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();

        MvcResult dupRes = mockMvc.perform(post("/api/designations")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "PG_ENG_DUP_" + uniq,
                                "name", ("pg engineer " + uniq).toLowerCase(),
                                "levelOrder", 2))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andReturn();
        assertThat(dupRes.getResponse().getContentAsString()).doesNotContain("SELECT", "INSERT", "uq_designations");

        // 2. Concurrent archive vs assign under PostgreSQL 16 FOR UPDATE locking:
        //    exactly one succeeds and the other is rejected with IllegalStateException (409)
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        UUID empId = emp.getId();

        Future<?> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                designationService.assignEmployeeDesignation(org.getTenantId(), org.getId(), empId, desig.getId(), "Race", adminPrincipal);
                successes.incrementAndGet();
            } catch (IllegalStateException ex) {
                conflicts.incrementAndGet();
            }
            return null;
        });

        Future<?> f2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                designationService.archiveDesignation(org.getTenantId(), org.getId(), desig.getId(), "Race", adminPrincipal);
                successes.incrementAndGet();
            } catch (IllegalStateException ex) {
                conflicts.incrementAndGet();
            }
            return null;
        });

        ready.await();
        start.countDown();
        f1.get();
        f2.get();
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);

        Designation finalDesig = designationRepository.findByTenantIdAndId(org.getTenantId(), desig.getId()).orElseThrow();
        TenantUser finalEmp = tenantUserRepository.findByIdAndTenantId(empId, org.getTenantId()).orElseThrow();
        var historyRows = historyRepository.findByTenantIdAndUserId(org.getTenantId(), empId, Pageable.unpaged()).getContent();
        var openHistoryRows = historyRows.stream().filter(h -> h.getValidTo() == null).toList();

        assertThat(finalDesig.getStatus()).isIn(DesignationStatus.ARCHIVED, DesignationStatus.ACTIVE);
        if (finalDesig.getStatus() == DesignationStatus.ARCHIVED) {
            assertThat(finalEmp.getDesignationId()).isNull();
            assertThat(openHistoryRows).noneMatch(h -> finalDesig.getId().equals(h.getDesignationId()));
            assertThat(historyRows).isEmpty();
        } else {
            assertThat(finalEmp.getDesignationId()).isEqualTo(finalDesig.getId());
            assertThat(openHistoryRows).hasSize(1);
            assertThat(openHistoryRows.get(0).getDesignationId()).isEqualTo(finalDesig.getId());
        }
    }
}
