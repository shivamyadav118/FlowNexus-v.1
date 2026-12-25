package com.flownexus.integration;

import com.flownexus.modules.identity.application.EmailVerificationEmailSender;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.platform.application.OrganizationActivationEmailSender;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.sharedkernel.mail.MailProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Live Brevo SMTP delivery verification test.
 * Skipped by default; run with FLOW_NEXUS_RUN_BREVO_LIVE_TEST=true and .env loaded.
 */
@SpringBootTest
@ActiveProfiles("smtp-live")
@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_BREVO_LIVE_TEST", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:flownexus_brevo_live;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.locations=classpath:db/migration",
        "flownexus.security.jwt-secret=brevo-live-test-only-jwt-secret-key-32-bytes-minimum"
})
class BrevoLiveSmtpDeliveryTest {

    @Autowired MailProperties mailProperties;
    @Autowired EmailVerificationEmailSender emailVerificationEmailSender;
    @Autowired OrganizationActivationEmailSender organizationActivationEmailSender;

    @Test
    void sendsRealHtmlVerificationAndActivationEmailsThroughBrevoSmtp() {
        String recipient = mailProperties.getFrom();
        assertThat(recipient).isNotBlank();

        Instant now = Instant.now();
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Organization org = new Organization(orgId, tenantId, "FlowNexus Live Test Org", OrganizationStatus.PENDING_ACTIVATION, now);
        TenantUser user = new TenantUser(
                UUID.randomUUID(),
                tenantId,
                orgId,
                recipient,
                "unused-hash",
                "FlowNexus Admin",
                TenantUserStatus.ACTIVE,
                now
        );

        organizationActivationEmailSender.sendActivationEmail(
                org,
                recipient,
                "FlowNexus Admin",
                "live-test-activation-token-" + org.getOrgCode(),
                now.plus(72, ChronoUnit.HOURS)
        );

        emailVerificationEmailSender.sendVerificationEmail(
                org,
                user,
                "live-test-verify-token-" + org.getOrgCode(),
                24,
                now.plus(24, ChronoUnit.HOURS)
        );
    }
}
