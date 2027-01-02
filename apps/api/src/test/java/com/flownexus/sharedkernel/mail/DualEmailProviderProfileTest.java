package com.flownexus.sharedkernel.mail;

import com.flownexus.FlowNexusApplication;
import com.flownexus.modules.identity.application.RestEmailVerificationEmailSender;
import com.flownexus.modules.identity.application.RestPasswordResetEmailSender;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.application.RestInvitationEmailSender;
import com.flownexus.modules.platform.application.RestOrganizationActivationEmailSender;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;

import java.time.Instant;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DualEmailProviderProfileTest {

    @Test
    void devProfileInitializesOnlySmtpEmailProviderWithoutBrevoApiKey() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(FlowNexusApplication.class)
                .web(WebApplicationType.SERVLET)
                .profiles("dev")
                .run(
                        "--server.port=0",
                        "--spring.datasource.url=jdbc:h2:mem:dual_dev;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                        "--spring.datasource.driver-class-name=org.h2.Driver",
                        "--spring.datasource.username=sa",
                        "--spring.datasource.password=",
                        "--spring.flyway.locations=classpath:db/migration",
                        "--spring.mail.host=localhost",
                        "--spring.mail.port=2525",
                        "--spring.mail.username=dev-user",
                        "--spring.mail.password=dev-pass",
                        "--flownexus.mail.from=dev@flownexus.local",
                        "--flownexus.security.jwt-secret=dev-profile-test-jwt-secret-key-at-least-32-bytes"
                )) {
            assertThat(ctx.getBeansOfType(EmailProvider.class)).hasSize(1);
            assertThat(ctx.getBean(EmailProvider.class)).isInstanceOf(SmtpEmailProvider.class);
            assertThat(ctx.getBeansOfType(BrevoEmailProvider.class)).isEmpty();
            assertThat(ctx.getBeansOfType(JavaMailSender.class)).hasSize(1);
        }
    }

    @Test
    void prodProfileInitializesOnlyBrevoEmailProviderWithoutSmtpCredentials() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(FlowNexusApplication.class)
                .web(WebApplicationType.SERVLET)
                .profiles("prod")
                .run(
                        "--server.port=0",
                        "--spring.datasource.url=jdbc:h2:mem:dual_prod;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                        "--spring.datasource.driver-class-name=org.h2.Driver",
                        "--spring.datasource.username=sa",
                        "--spring.datasource.password=",
                        "--spring.flyway.locations=classpath:db/migration",
                        "--flownexus.mail.from=verified@flownexus.io",
                        "--flownexus.mail.brevo.api-key=xkeysib-prod-test-only",
                        "--flownexus.security.jwt-secret=prod-profile-test-jwt-secret-key-at-least-32-bytes"
                )) {
            assertThat(ctx.getBeansOfType(EmailProvider.class)).hasSize(1);
            assertThat(ctx.getBean(EmailProvider.class)).isInstanceOf(BrevoEmailProvider.class);
            assertThat(ctx.getBeansOfType(SmtpEmailProvider.class)).isEmpty();
            assertThat(ctx.getBeansOfType(JavaMailSender.class)).isEmpty();
        }
    }

    @Test
    void unsupportedOrMissingProfileFailsStartupWithClearConfigurationError() {
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(FlowNexusApplication.class)
                    .web(WebApplicationType.SERVLET)
                    .profiles("staging")
                    .run(
                            "--server.port=0",
                            "--spring.datasource.url=jdbc:h2:mem:dual_missing;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                            "--spring.datasource.driver-class-name=org.h2.Driver",
                            "--spring.datasource.username=sa",
                            "--spring.datasource.password=",
                            "--spring.flyway.locations=classpath:db/migration",
                            "--flownexus.security.jwt-secret=staging-profile-test-jwt-secret-key-at-least-32-bytes"
                    )) {
                ctx.getBean(EmailDispatchService.class);
            }
        }).hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("No unique EmailProvider configured");
    }

    @Test
    void smtpProviderSendsHtmlAndHandlesConnectionAndAuthFailures() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mime);

        MailProperties props = new MailProperties();
        props.setFrom("dev@flownexus.local");
        props.setFromName("FlowNexus");
        props.getBrevo().setMaxRetries(2);
        props.getBrevo().setRetryBackoffMs(1);

        SmtpEmailProvider smtpProvider = new SmtpEmailProvider(mailSender, props, new MockEnvironment());
        EmailDispatchService dispatchService = new EmailDispatchService(smtpProvider, props);
        EmailTemplateService templateService = new EmailTemplateService();

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = new Organization(orgId, tenantId, "Acme Dev", OrganizationStatus.PENDING_ACTIVATION, Instant.now());
        TenantUser user = new TenantUser(UUID.randomUUID(), tenantId, orgId, "alice@acme.io",
                "hash", "Alice", TenantUserStatus.ACTIVE, Instant.now());
        Instant expiresAt = Instant.parse("2026-12-31T12:00:00Z");

        new RestOrganizationActivationEmailSender(dispatchService, templateService, "http://localhost:5173/activate-organization")
                .sendActivationEmail(org, "alice@acme.io", "Alice", "tok1", expiresAt);
        new RestInvitationEmailSender(dispatchService, templateService, "http://localhost:5173/accept-invitation")
                .sendInvitationEmail(tenantId, "bob@acme.io", "Bob", "ROLE_TENANT_EMPLOYEE", "tok2", expiresAt);
        new RestEmailVerificationEmailSender(dispatchService, templateService, "http://localhost:5173/verify-email")
                .sendVerificationEmail(org, user, "tok3", 24, expiresAt);
        new RestPasswordResetEmailSender(dispatchService, templateService, "http://localhost:5173/reset-password")
                .sendPasswordReset(org, user, "tok4", expiresAt);

        verify(mailSender, times(4)).send(any(MimeMessage.class));

        // Transient SMTP connection failure -> retryable
        doThrow(new MailSendException("Connection refused")).when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> dispatchService.dispatch(
                new EmailRequest(UUID.randomUUID(), "TEST", "a@b.com", "A", "Subj", "<p>Hi</p>", "Hi")))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isTrue());

        // SMTP auth failure -> non-retryable
        doThrow(new MailAuthenticationException("Bad credentials")).when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> dispatchService.dispatch(
                new EmailRequest(UUID.randomUUID(), "TEST", "a@b.com", "A", "Subj", "<p>Hi</p>", "Hi")))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isFalse());
    }
}
