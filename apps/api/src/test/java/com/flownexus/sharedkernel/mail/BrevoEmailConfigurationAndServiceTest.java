package com.flownexus.sharedkernel.mail;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@SpringBootTest
@ActiveProfiles("test")
class BrevoEmailConfigurationAndServiceTest {

    @Autowired Environment env;
    @Autowired ApplicationContext applicationContext;
    @Autowired EmailTemplateService templateService;
    @Autowired MailProperties mailProperties;

    @Test
    void applicationStartsWithoutSmtpCredentialsOrJavaMailSender() {
        assertThat(env.getProperty("spring.mail.host")).isNull();
        assertThat(env.getProperty("spring.mail.port")).isNull();
        assertThat(mailProperties.getFromName()).isEqualTo("FlowNexus");
        assertThat(mailProperties.getVerifyEmailUrlBase()).endsWith("/verify-email");
        assertThat(applicationContext.containsBean("mailSender")).isFalse();
    }

    @Test
    void missingApiKeyFailsStartupInProdAndFailsSendSafely() {
        MailProperties props = validProps();
        props.getBrevo().setApiKey("");
        RestClient client = RestClient.builder().baseUrl("https://api.brevo.com").build();
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");

        BrevoEmailProvider provider = new BrevoEmailProvider(client, props, prodEnv);

        assertThatThrownBy(provider::validateStartupConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BREVO_API_KEY");

        EmailRequest req = sampleRequest("EMAIL_VERIFICATION");
        assertThatThrownBy(() -> provider.send(req))
                .isInstanceOf(EmailDeliveryException.class)
                .hasMessageContaining("BREVO_API_KEY");
    }

    @Test
    void missingSenderAddressFailsSafelyWithClearMessage() {
        MailProperties props = validProps();
        props.setFrom("");
        RestClient client = RestClient.builder().baseUrl("https://api.brevo.com").build();
        BrevoEmailProvider provider = new BrevoEmailProvider(client, props, new MockEnvironment());

        assertThatThrownBy(() -> provider.send(sampleRequest("EMAIL_VERIFICATION")))
                .isInstanceOf(EmailDeliveryException.class)
                .hasMessageContaining("MAIL_FROM");
    }

    @Test
    void successfulBrevoRestDeliveryReturnsMessageIdAndSendsExpectedJson() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "xkeysib-test-key"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sender.email").value("verified@flownexus.io"))
                .andExpect(jsonPath("$.sender.name").value("FlowNexus"))
                .andExpect(jsonPath("$.to[0].email").value("alice@acme.io"))
                .andExpect(jsonPath("$.subject").value("Verify Your FlowNexus Email Address"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<msg-201@brevo>\"}"));

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), validProps(), new MockEnvironment()),
                validProps()
        );

        EmailResponse response = service.sendHtmlEmail(
                "EMAIL_VERIFICATION",
                "alice@acme.io",
                "Alice",
                templateService.renderEmailVerification(
                        "Alice", "Acme Corp", "ORG-8F2K9P1A",
                        "http://localhost:5173/verify-email?token=tok123", 24)
        );

        assertThat(response.accepted()).isTrue();
        assertThat(response.httpStatus()).isEqualTo(201);
        assertThat(response.providerName()).isEqualTo("BREVO_REST_API");
        assertThat(response.messageId()).isEqualTo("<msg-201@brevo>");
        server.verify();
    }

    @Test
    void invalidApiKey401IsPermanentAndNotRetried() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(times(1), requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withUnauthorizedRequest().body("{\"message\":\"Key not found\"}"));

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), validProps(), new MockEnvironment()),
                validProps()
        );

        assertThatThrownBy(() -> service.dispatch(sampleRequest("ORG_ACTIVATION")))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> {
                    EmailDeliveryException ede = (EmailDeliveryException) ex;
                    assertThat(ede.getHttpStatus()).isEqualTo(401);
                    assertThat(ede.isRetryable()).isFalse();
                });
        server.verify();
    }

    @Test
    void invalidSender400IsPermanentAndNotRetried() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(times(1), requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withBadRequest().body("{\"code\":\"invalid_parameter\",\"message\":\"Invalid sender\"}"));

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), validProps(), new MockEnvironment()),
                validProps()
        );

        assertThatThrownBy(() -> service.dispatch(sampleRequest("INVITATION")))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> {
                    EmailDeliveryException ede = (EmailDeliveryException) ex;
                    assertThat(ede.getHttpStatus()).isEqualTo(400);
                    assertThat(ede.isRetryable()).isFalse();
                });
        server.verify();
    }

    @Test
    void rateLimit429RespectsRetryAfterAndRetriesUntilSuccess() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        HttpHeaders rateHeaders = new HttpHeaders();
        rateHeaders.set(HttpHeaders.RETRY_AFTER, "0");

        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withTooManyRequests().headers(rateHeaders));
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<msg-retry-429>\"}"));

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), validProps(), new MockEnvironment()),
                validProps()
        );

        EmailResponse response = service.dispatch(sampleRequest("PASSWORD_RESET"));
        assertThat(response.messageId()).isEqualTo("<msg-retry-429>");
        server.verify();
    }

    @Test
    void providerFailure500RetriesAndSucceedsOnRecovery() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withServerError());
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<msg-retry-500>\"}"));

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), validProps(), new MockEnvironment()),
                validProps()
        );

        EmailResponse response = service.dispatch(sampleRequest("ORG_ACTIVATION"));
        assertThat(response.messageId()).isEqualTo("<msg-retry-500>");
        server.verify();
    }

    @Test
    void networkTimeoutRetriesUpToMaxAttemptsAndFailsWithRetryableException() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.brevo.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        MailProperties props = validProps();
        props.getBrevo().setMaxRetries(2);
        props.getBrevo().setRetryBackoffMs(1);

        server.expect(times(2), requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(req -> {
                    throw new ResourceAccessException("Read timed out", new SocketTimeoutException("Read timed out"));
                });

        EmailDispatchService service = new EmailDispatchService(
                new BrevoEmailProvider(builder.build(), props, new MockEnvironment()),
                props
        );

        assertThatThrownBy(() -> service.dispatch(sampleRequest("EMAIL_VERIFICATION")))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> {
                    EmailDeliveryException ede = (EmailDeliveryException) ex;
                    assertThat(ede.isRetryable()).isTrue();
                    assertThat(ede.getHttpStatus()).isZero();
                });
        server.verify();
    }

    private static MailProperties validProps() {
        MailProperties props = new MailProperties();
        props.setProvider("BREVO");
        props.setFrom("verified@flownexus.io");
        props.setFromName("FlowNexus");
        props.getBrevo().setApiKey("xkeysib-test-key");
        props.getBrevo().setBaseUrl("https://api.brevo.com");
        props.getBrevo().setMaxRetries(3);
        props.getBrevo().setRetryBackoffMs(1);
        return props;
    }

    private static EmailRequest sampleRequest(String emailType) {
        return new EmailRequest(
                UUID.randomUUID(),
                emailType,
                "alice@acme.io",
                "Alice",
                "Test Subject",
                "<p>Hello</p>",
                "Hello"
        );
    }
}
