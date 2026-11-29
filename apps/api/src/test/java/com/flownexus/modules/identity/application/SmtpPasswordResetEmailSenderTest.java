package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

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
    void smtpSenderDispatchesEmailWithEncodedResetLink() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpPasswordResetEmailSender sender = new SmtpPasswordResetEmailSender(
                mailSender,
                "security@flownexus.io",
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

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());

        SimpleMailMessage msg = captor.getValue();
        assertThat(msg.getFrom()).isEqualTo("security@flownexus.io");
        assertThat(msg.getTo()).containsExactly("alice@acme.io");
        assertThat(msg.getSubject()).contains(org.getOrgCode());
        assertThat(msg.getText()).contains("https://portal.flownexus.io/reset-password?token=raw%2Btoken%2F123%3D%3D");
        assertThat(msg.getText()).contains(expiresAt.toString());
    }
}
