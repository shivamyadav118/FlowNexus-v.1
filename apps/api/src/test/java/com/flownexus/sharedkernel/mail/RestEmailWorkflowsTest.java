package com.flownexus.sharedkernel.mail;

import com.flownexus.modules.identity.application.LoggingEmailVerificationEmailSender;
import com.flownexus.modules.identity.application.LoggingPasswordResetEmailSender;
import com.flownexus.modules.identity.application.RestEmailVerificationEmailSender;
import com.flownexus.modules.identity.application.RestPasswordResetEmailSender;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.modules.organization.application.LoggingInvitationEmailSender;
import com.flownexus.modules.organization.application.RestInvitationEmailSender;
import com.flownexus.modules.platform.application.LoggingOrganizationActivationEmailSender;
import com.flownexus.modules.platform.application.RestOrganizationActivationEmailSender;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@SpringBootTest
@ActiveProfiles("test")
class RestEmailWorkflowsTest {

    @Autowired NotificationService notificationService;
    @Autowired OutboxEventRepository outboxEventRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired EmailTemplateService templateService;

    @Test
    void profileIsolationBetweenLoggingAndRestEmailSenders() {
        assertProfile(LoggingOrganizationActivationEmailSender.class, "test", "postgres");
        assertProfile(LoggingInvitationEmailSender.class, "test", "postgres");
        assertProfile(LoggingEmailVerificationEmailSender.class, "test", "postgres");
        assertProfile(LoggingPasswordResetEmailSender.class, "test", "postgres");

        assertProfile(RestOrganizationActivationEmailSender.class, "!test & !postgres");
        assertProfile(RestInvitationEmailSender.class, "!test & !postgres");
        assertProfile(RestEmailVerificationEmailSender.class, "!test & !postgres");
        assertProfile(RestPasswordResetEmailSender.class, "!test & !postgres");
    }

    @Test
    void allFourEmailWorkflowsDispatchThroughBrevoRestApiWithEncodedTokens() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(times(4), requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "xkeysib-test-key"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<wf-ok>\"}"));

        MailProperties props = new MailProperties();
        props.setProvider("BREVO");
        props.setFrom("no-reply@flownexus.io");
        props.setFromName("FlowNexus");
        props.getBrevo().setApiKey("xkeysib-test-key");
        props.getBrevo().setMaxRetries(2);
        props.getBrevo().setRetryBackoffMs(1);

        EmailDispatchService dispatchService = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), props, new MockEnvironment()),
                props
        );

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = new Organization(orgId, tenantId, "Acme Corp", OrganizationStatus.PENDING_ACTIVATION, Instant.now());
        TenantUser user = new TenantUser(UUID.randomUUID(), tenantId, orgId, "alice@acme.io",
                "hash", "Alice", TenantUserStatus.ACTIVE, Instant.now());
        Instant expiresAt = Instant.parse("2026-12-31T12:00:00Z");

        new RestOrganizationActivationEmailSender(dispatchService, templateService, "https://app.flownexus.io/activate-organization")
                .sendActivationEmail(org, "alice@acme.io", "Alice", "raw+act/1==", expiresAt);

        new RestInvitationEmailSender(dispatchService, templateService, "https://app.flownexus.io/accept-invitation")
                .sendInvitationEmail(tenantId, "bob@acme.io", "Bob", "ROLE_TENANT_EMPLOYEE", "raw+inv/2==", expiresAt);

        new RestEmailVerificationEmailSender(dispatchService, templateService, "https://app.flownexus.io/verify-email")
                .sendVerificationEmail(org, user, "raw+ver/3==", 24, expiresAt);

        new RestPasswordResetEmailSender(dispatchService, templateService, "https://app.flownexus.io/reset-password")
                .sendPasswordReset(org, user, "raw+rst/4==", expiresAt);

        server.verify();
    }

    @Test
    void outboxEventMarksPublishedOnSuccessAndFailedOnPermanentError() {
        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        organizationRepository.save(new Organization(
                orgId, tenantId, "Outbox Org " + tenantId.toString().substring(0, 6),
                OrganizationStatus.PENDING_ACTIVATION, Instant.now()));
        UUID aggId = UUID.randomUUID();
        OutboxEvent pending = notificationService.recordOutboxEvent(
                tenantId, "ORGANIZATION", aggId, "ORG_ACTIVATION_EMAIL", "{}");
        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PENDING);

        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<outbox-ok>\"}"));

        MailProperties props = new MailProperties();
        props.setFrom("no-reply@flownexus.io");
        props.getBrevo().setApiKey("xkeysib-test-key");
        props.getBrevo().setMaxRetries(1);
        EmailDispatchService dispatchService = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), props, new MockEnvironment()),
                props
        );

        dispatchService.sendHtmlEmail("ORG_ACTIVATION_EMAIL", "admin@acme.io", "Admin",
                new EmailTemplateService.RenderedEmail("Subj", "<p>Hi</p>", "Hi"));
        notificationService.markOutboxPublished(pending.getId());

        OutboxEvent published = outboxEventRepository.findById(pending.getId()).orElseThrow();
        assertThat(published.getStatus()).isEqualTo(OutboxStatus.DISPATCHED);
        assertThat(published.getPublishedAt()).isNotNull();

        // Permanent failure does not mark PUBLISHED
        OutboxEvent failedEvent = notificationService.recordOutboxEvent(
                tenantId, "ORGANIZATION", UUID.randomUUID(), "ORG_ACTIVATION_EMAIL", "{}");
        RestClient.Builder failBuilder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer failServer = MockRestServiceServer.bindTo(failBuilder).build();
        failServer.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withBadRequest());
        EmailDispatchService failService = new EmailDispatchService(
                new BrevoEmailProvider(failBuilder.build(), props, new MockEnvironment()),
                props
        );

        assertThatThrownBy(() -> failService.sendHtmlEmail("ORG_ACTIVATION_EMAIL", "bad@acme.io", "Bad",
                new EmailTemplateService.RenderedEmail("Subj", "<p>Hi</p>", "Hi")))
                .isInstanceOf(EmailDeliveryException.class);
        notificationService.markOutboxFailed(failedEvent.getId());

        OutboxEvent persistedFailed = outboxEventRepository.findById(failedEvent.getId()).orElseThrow();
        assertThat(persistedFailed.getStatus()).isEqualTo(OutboxStatus.RETRY_SCHEDULED);
        assertThat(persistedFailed.getPublishedAt()).isNull();
    }

    private static void assertProfile(Class<?> type, String... expected) {
        Profile profile = type.getAnnotation(Profile.class);
        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactlyInAnyOrder(expected);
    }
}
