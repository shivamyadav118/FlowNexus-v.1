package com.flownexus.integration;

import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.application.DesignationService;
import com.flownexus.modules.organization.application.InvitationService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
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
class PostgresPhaseCConcurrencyTest {

    @Autowired PasswordEncoder passwordEncoder;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired DepartmentRepository departmentRepository;
    @Autowired TeamRepository teamRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired IdentityUserService identityUserService;
    @Autowired OrganizationSettingsRepository settingsRepository;
    @Autowired DesignationRepository designationRepository;
    @Autowired EmployeeDesignationHistoryRepository historyRepository;
    @Autowired InvitationRepository invitationRepository;
    @Autowired DesignationService designationService;
    @Autowired InvitationService invitationService;

    @Test
    void concurrentInvitationAcceptanceAndDesignationArchiveSerializeCleanlyOnPostgres16() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Organization org = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PGPhaseC-" + uniq, OrganizationStatus.ACTIVE, now));
        Department dept = departmentRepository.save(new Department(
                UUID.randomUUID(), org.getTenantId(), org.getId(), "Eng-" + uniq, now));
        Team team = teamRepository.save(new Team(
                UUID.randomUUID(), org.getTenantId(), dept.getId(), "Core-" + uniq, now));

        TenantUser admin = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(),
                "admin-" + uniq + "@pgc.local", passwordEncoder.encode("AdminPass1!"), "Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        admin = tenantUserRepository.save(admin);
        identityUserService.assignRole(org.getTenantId(), admin.getId(), RoleConstants.TENANT_ORG_ADMIN);

        OrganizationSettings settings = new OrganizationSettings(org.getTenantId(), org.getId(), 72, now);
        settings.toggleDesignationEnabled(true, now);
        settingsRepository.save(settings);

        var adminPrincipal = new AuthenticatedPrincipal(admin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                admin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");

        Designation desig = designationService.createDesignation(
                org.getTenantId(), org.getId(), "PGC_ENG_" + uniq, "PGC Engineer " + uniq, null, 1, adminPrincipal);

        // Approve Core Config after creating designation
        OrganizationSettings reloadedSettings = settingsRepository.findByTenantId(org.getTenantId()).orElseThrow();
        reloadedSettings.updateCoreChecklist(true, true, true, true, true, now);
        reloadedSettings.submitForApproval(now);
        reloadedSettings.approveCoreConfiguration(admin.getId(), now);
        settingsRepository.save(reloadedSettings);

        String inviteeEmail = "invitee-" + uniq.toLowerCase() + "@pgc.local";
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        adminPrincipal,
                        "n/a",
                        Set.of(
                                new SimpleGrantedAuthority(RoleConstants.SCOPE_TENANT),
                                new SimpleGrantedAuthority(RoleConstants.TENANT_ORG_ADMIN)
                        )
                )
        );
        InvitationService.InvitationResult inv;
        try {
            inv = invitationService.invite(
                    org.getTenantId(), org.getId(), inviteeEmail, "Invitee",
                    dept.getId(), team.getId(), RoleConstants.TENANT_EMPLOYEE, desig.getId(), adminPrincipal);
        } finally {
            SecurityContextHolder.clearContext();
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicReference<UUID> acceptedUserId = new AtomicReference<>();

        Future<?> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                TenantUser u = invitationService.acceptInvitation(inv.token(), "EmpPass1!");
                acceptedUserId.set(u.getId());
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
        Invitation finalInv = invitationRepository.findById(inv.invitationId()).orElseThrow();

        if (finalDesig.getStatus() == DesignationStatus.ARCHIVED) {
            assertThat(finalInv.getStatus()).isEqualTo(InvitationStatus.PENDING);
            assertThat(tenantUserRepository.findByTenantIdAndNormalizedEmail(org.getTenantId(), inviteeEmail)).isEmpty();
        } else {
            assertThat(finalDesig.getStatus()).isEqualTo(DesignationStatus.ACTIVE);
            assertThat(finalInv.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
            TenantUser accepted = tenantUserRepository.findByIdAndTenantId(acceptedUserId.get(), org.getTenantId()).orElseThrow();
            assertThat(accepted.getDesignationId()).isEqualTo(desig.getId());
            var hist = historyRepository.findByTenantIdAndUserId(org.getTenantId(), accepted.getId(), Pageable.unpaged()).getContent();
            assertThat(hist).hasSize(1);
            assertThat(hist.get(0).getDesignationId()).isEqualTo(desig.getId());
            assertThat(hist.get(0).getChangedBy()).isEqualTo(accepted.getId());
        }
    }

    @Test
    void concurrentResendAndAcceptanceSerializeCleanlyOnPostgres16() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Organization org = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "PGResend-" + uniq, OrganizationStatus.ACTIVE, now));
        Department dept = departmentRepository.save(new Department(
                UUID.randomUUID(), org.getTenantId(), org.getId(), "Eng-" + uniq, now));
        Team team = teamRepository.save(new Team(
                UUID.randomUUID(), org.getTenantId(), dept.getId(), "Core-" + uniq, now));

        TenantUser admin = new TenantUser(UUID.randomUUID(), org.getTenantId(), org.getId(),
                "admin-r-" + uniq + "@pgc.local", passwordEncoder.encode("AdminPass1!"), "Admin", TenantUserStatus.ACTIVE, now);
        admin.markEmailVerified(now);
        admin = tenantUserRepository.save(admin);
        identityUserService.assignRole(org.getTenantId(), admin.getId(), RoleConstants.TENANT_ORG_ADMIN);

        OrganizationSettings settings = new OrganizationSettings(org.getTenantId(), org.getId(), 72, now);
        settings.toggleDesignationEnabled(true, now);
        settingsRepository.save(settings);

        var adminPrincipal = new AuthenticatedPrincipal(admin.getId(), PrincipalScope.TENANT, org.getTenantId(), org.getId(),
                admin.getNormalizedEmail(), Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti");

        Designation desig = designationService.createDesignation(
                org.getTenantId(), org.getId(), "PGR_ENG_" + uniq, "PGR Engineer " + uniq, null, 1, adminPrincipal);

        OrganizationSettings reloadedSettings = settingsRepository.findByTenantId(org.getTenantId()).orElseThrow();
        reloadedSettings.updateCoreChecklist(true, true, true, true, true, now);
        reloadedSettings.submitForApproval(now);
        reloadedSettings.approveCoreConfiguration(admin.getId(), now);
        settingsRepository.save(reloadedSettings);

        String inviteeEmail = "resend-race-" + uniq.toLowerCase() + "@pgc.local";
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        adminPrincipal,
                        "n/a",
                        Set.of(
                                new SimpleGrantedAuthority(RoleConstants.SCOPE_TENANT),
                                new SimpleGrantedAuthority(RoleConstants.TENANT_ORG_ADMIN)
                        )
                )
        );
        InvitationService.InvitationResult inv;
        try {
            inv = invitationService.invite(
                    org.getTenantId(), org.getId(), inviteeEmail, "Invitee",
                    dept.getId(), team.getId(), RoleConstants.TENANT_EMPLOYEE, desig.getId(), adminPrincipal);
        } finally {
            SecurityContextHolder.clearContext();
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicReference<UUID> resentId = new AtomicReference<>();

        Future<?> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                invitationService.acceptInvitation(inv.token(), "EmpPass1!");
                successes.incrementAndGet();
            } catch (IllegalStateException ex) {
                conflicts.incrementAndGet();
            }
            return null;
        });

        Future<?> f2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            adminPrincipal,
                            "n/a",
                            Set.of(
                                    new SimpleGrantedAuthority(RoleConstants.SCOPE_TENANT),
                                    new SimpleGrantedAuthority(RoleConstants.TENANT_ORG_ADMIN)
                            )
                    )
            );
            try {
                var resent = invitationService.resendInvitation(org.getTenantId(), dept.getId(), inv.invitationId(), adminPrincipal);
                resentId.set(resent.invitationId());
                successes.incrementAndGet();
            } catch (IllegalStateException ex) {
                conflicts.incrementAndGet();
            } finally {
                SecurityContextHolder.clearContext();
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

        Invitation finalOrig = invitationRepository.findById(inv.invitationId()).orElseThrow();
        if (resentId.get() != null) {
            assertThat(finalOrig.getStatus()).isEqualTo(InvitationStatus.CANCELLED);
            Invitation finalResent = invitationRepository.findById(resentId.get()).orElseThrow();
            assertThat(finalResent.getStatus()).isEqualTo(InvitationStatus.PENDING);
            assertThat(finalResent.getDesignationId()).isEqualTo(desig.getId());
            assertThat(tenantUserRepository.findByTenantIdAndNormalizedEmail(org.getTenantId(), inviteeEmail)).isEmpty();
        } else {
            assertThat(finalOrig.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
            TenantUser accepted = tenantUserRepository.findByTenantIdAndNormalizedEmail(org.getTenantId(), inviteeEmail).orElseThrow();
            assertThat(accepted.getDesignationId()).isEqualTo(desig.getId());
        }
    }
}
