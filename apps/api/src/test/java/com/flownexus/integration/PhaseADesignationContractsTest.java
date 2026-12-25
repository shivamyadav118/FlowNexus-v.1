package com.flownexus.integration;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.DesignationStatus;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.security.EmployeeDesignationPort;
import com.flownexus.sharedkernel.security.EmployeeDesignationSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class PhaseADesignationContractsTest {

    @Autowired OrganizationRepository organizationRepository;
    @Autowired TenantUserRepository tenantUserRepository;
    @Autowired DesignationRepository designationRepository;
    @Autowired EmployeeDesignationHistoryRepository historyRepository;
    @Autowired EmployeeDesignationPort employeeDesignationPort;

    @Test
    @Transactional
    void designationEntityLifecycleHistoryMonotonicityAndPortContractWork() {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Organization org = organizationRepository.save(new Organization(
                UUID.randomUUID(), UUID.randomUUID(), "DesigOrg-" + uniq, OrganizationStatus.ACTIVE, now));

        Designation desig = designationRepository.save(new Designation(
                UUID.randomUUID(), org.getTenantId(), "  sr_eng_" + uniq + " ", "Senior Engineer", "Lead IC", 2, now));
        assertThat(desig.getCode()).isEqualTo("SR_ENG_" + uniq);
        assertThat(desig.getStatus()).isEqualTo(DesignationStatus.ACTIVE);

        TenantUser user = tenantUserRepository.save(new TenantUser(
                UUID.randomUUID(), org.getTenantId(), org.getId(),
                "u-" + uniq + "@desig.local", "hash", "Emp", TenantUserStatus.ACTIVE, now));

        EmployeeDesignationSnapshot initial = employeeDesignationPort
                .readEmployeeDesignationSnapshot(org.getTenantId(), user.getId())
                .orElseThrow();
        assertThat(initial.currentDesignationId()).isNull();
        assertThat(initial.active()).isTrue();

        employeeDesignationPort.applyDesignationPointer(org.getTenantId(), user.getId(), desig.getId(), now);
        assertThat(employeeDesignationPort.existsActiveEmployeeWithDesignation(org.getTenantId(), desig.getId())).isTrue();

        EmployeeDesignationHistory h1 = historyRepository.save(new EmployeeDesignationHistory(
                UUID.randomUUID(), org.getTenantId(), user.getId(), desig.getId(), now, user.getId(), "Initial"));
        Instant effectiveNext = EmployeeDesignationHistory.computeEffectiveNow(h1.getValidFrom(), h1.getValidFrom());
        assertThat(effectiveNext).isAfter(h1.getValidFrom());
        h1.close(effectiveNext);
        historyRepository.save(h1);

        desig.archive(effectiveNext);
        designationRepository.save(desig);
        assertThat(desig.getStatus()).isEqualTo(DesignationStatus.ARCHIVED);
        assertThatThrownBy(() -> desig.updateDetails("New Name", null, 3, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }
}
