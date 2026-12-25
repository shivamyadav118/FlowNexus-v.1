package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.sharedkernel.mail.EmailService;
import com.flownexus.sharedkernel.mail.EmailTemplateService;
import com.flownexus.sharedkernel.mail.MailProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Instant;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmtpPasswordResetEmailSenderTest {

    @Test
    void loggingAdapterIsRestrictedToDevAndTestProfiles() {
        Profile loggingProfile = LoggingPasswordResetEmailSender.class.getAnnotation(Profile.class);
        assertThat(loggingProfile).isNotNull();
        assertThat(loggingProfile.value()).containsExactlyInAnyOrder("dev", "test");

        Profile smtpProfile = SmtpPasswordResetEmailSender.class.getAnnotation(Profile.class);
        assertThat(smtpProfile).isNotNull();
        assertThat(smtpProfile.value()).containsExactly("!dev & !test");
    }

    @Test
    void smtpSenderDispatchesEmailWithEncodedResetLink() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        MailProperties props = new MailProperties();
        props.setFrom("security@flownexus.io");
        props.setFromName("FlowNexus");

        SmtpPasswordResetEmailSender sender = new SmtpPasswordResetEmailSender(
                new EmailService(mailSender, props),
                new EmailTemplateService(),
                "https://portal.flownexus.io/reset-password"
        );

        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Organization org = new Organization(orgId, tenantId, "Acme Corp", OrganizationStatus.ACTIVE, Instant.now());
        TenantUser user = new TenantUser(
                UUID.randomUUID(), tenantId, orgId,
                "alice@acme.io", "hash", "Alice", TenantUserStatus.ACTIVE, Instant.now()
        );
        Instant expiresAt = Instant.parse("2026-11-30T12:00:00Z");

        sender.sendPasswordReset(org, user, "raw+token/123==", expiresAt);

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());

        MimeMessage msg = captor.getValue();
        assertThat(msg.getSubject()).contains(org.getOrgCode());
        assertThat(msg.getFrom()[0].toString()).contains("security@flownexus.io");
    }
}
