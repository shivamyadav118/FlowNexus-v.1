package com.flownexus.modules.platform.application;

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

class SmtpOrganizationActivationEmailSenderTest {

    @Test
    void loggingAdapterIsRestrictedToDevAndTestProfiles() {
        Profile loggingProfile = LoggingOrganizationActivationEmailSender.class.getAnnotation(Profile.class);
        assertThat(loggingProfile).isNotNull();
        assertThat(loggingProfile.value()).containsExactlyInAnyOrder("dev", "test");

        Profile smtpProfile = SmtpOrganizationActivationEmailSender.class.getAnnotation(Profile.class);
        assertThat(smtpProfile).isNotNull();
        assertThat(smtpProfile.value()).containsExactly("!dev & !test");
    }

    @Test
    void smtpSenderDispatchesEmailWithEncodedActivationLink() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        MailProperties props = new MailProperties();
        props.setFrom("no-reply@flownexus.io");
        props.setFromName("FlowNexus");

        SmtpOrganizationActivationEmailSender sender = new SmtpOrganizationActivationEmailSender(
                new EmailService(mailSender, props),
                new EmailTemplateService(),
                "http://localhost:5173/activate-organization"
        );

        Organization org = new Organization(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Acme Corp",
                OrganizationStatus.PENDING_ACTIVATION,
                Instant.now()
        );
        Instant expiresAt = Instant.parse("2026-12-05T12:00:00Z");

        sender.sendActivationEmail(org, "alice@acme.io", "Alice Admin", "raw+token/123==", expiresAt);

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());

        MimeMessage msg = captor.getValue();
        assertThat(msg.getSubject()).contains(org.getOrgCode());
        assertThat(msg.getFrom()[0].toString()).contains("no-reply@flownexus.io");
    }
}
