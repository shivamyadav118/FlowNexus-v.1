package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.modules.organization.application.EmployeeLifecycleService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
class PostgresP1OrganizationStructureTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private TenantUserRoleRepository userRoleRepo;
    @Autowired private TenantUserRoleScopeRepository scopeRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private OrganizationStructureService orgStructureService;
    @Autowired private EmployeeLifecycleService employeeLifecycleService;
    @Autowired private MembershipHistoryRepository membershipHistoryRepo;

    @Test
    void postgresEnforcesMembershipOverlapExclusionAndAtomicTransfer() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "PG P1 " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));
        Phase1TestHelper.bootstrapOrgAdminToken(
                mockMvc, objectMapper, passwordEncoder, userRepo, userRoleRepo,
                tenantId, orgId, "pg-admin-" + tenantId.toString().substring(0, 6) + "@p1.test", "Admin@12345!");

        UUID adminId = userRepo.findByTenantId(tenantId).get(0).getId();
        UUID adminRoleId = userRoleRepo.findByTenantIdAndUserId(tenantId, adminId).get(0).getId();
        scopeRepo.save(TenantUserRoleScope.organization(tenantId, adminRoleId, adminId, Instant.now()));
        AuthenticatedPrincipal admin = new AuthenticatedPrincipal(
                adminId, PrincipalScope.TENANT, tenantId, orgId,
                "admin@p1.test", Set.of("ROLE_TENANT_ORG_ADMIN"), 0L, "jti");

        Department d1 = orgStructureService.createDepartment(tenantId, orgId, "Production PG", admin);
        Department d2 = orgStructureService.createDepartment(tenantId, orgId, "Dispatch PG", admin);
        Team t1 = orgStructureService.createTeam(tenantId, d1.getId(), "Motor Line", admin);
        Team t2 = orgStructureService.createTeam(tenantId, d2.getId(), "Logistics", admin);

        UUID empId = UUID.randomUUID();
        TenantUser emp = new TenantUser(
                empId, tenantId, orgId, "pg-emp-" + empId.toString().substring(0, 6) + "@p1.test",
                passwordEncoder.encode("Emp@12345!"), "PG Worker", TenantUserStatus.ACTIVE, Instant.now());
        emp.markEmailVerified(Instant.now());
        emp.applyPrimaryMembership(d1.getId(), t1.getId(), null, null, null, Instant.now());
        userRepo.save(emp);

        Instant start = Instant.now().minusSeconds(120);
        membershipHistoryRepo.save(new MembershipHistory(
                UUID.randomUUID(), tenantId, empId, d1.getId(), t1.getId(), start, adminId, "Initial"));

        // Verify PostgreSQL V22 uq_membership_history_current / ex_mh_no_overlap blocks duplicate open interval
        assertThatThrownBy(() -> membershipHistoryRepo.saveAndFlush(new MembershipHistory(
                UUID.randomUUID(), tenantId, empId, d2.getId(), t2.getId(), start.plusSeconds(10), adminId, "Overlap")))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Execute real transfer in PostgreSQL 16.14
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, List.of()));
        TenantUser transferred;
        try {
            transferred = employeeLifecycleService.transfer(
                    tenantId, empId, admin, d2.getId(), t2.getId(), null, "PG transfer");
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(transferred.getPrimaryDepartmentId()).isEqualTo(d2.getId());
        assertThat(transferred.getPrimaryTeamId()).isEqualTo(t2.getId());

        List<MembershipHistory> hist = membershipHistoryRepo.findByTenantIdAndUserIdOrderByValidFromDesc(tenantId, empId);
        assertThat(hist).hasSize(2);
        assertThat(hist.get(0).getValidTo()).isNull();
        assertThat(hist.get(1).getValidTo()).isNotNull();
    }
}
