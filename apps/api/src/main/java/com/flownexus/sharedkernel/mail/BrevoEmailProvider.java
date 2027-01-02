package com.flownexus.sharedkernel.mail;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Arrays;
import java.util.List;

/**
 * Brevo Transactional Email REST API provider (POST /v3/smtp/email).
 * Active only in the 'prod' profile; never logs API keys, raw tokens, or sensitive content.
 */
@Component
@Profile("prod")
public class BrevoEmailProvider implements EmailProvider {

    public static final String PROVIDER_NAME = "BREVO_REST_API";
    private static final Logger log = LoggerFactory.getLogger(BrevoEmailProvider.class);
    private static final String SEND_EMAIL_PATH = "/v3/smtp/email";

    private final RestClient restClient;
    private final MailProperties mailProperties;
    private final Environment environment;

    @Autowired
    public BrevoEmailProvider(RestClient brevoRestClient, MailProperties mailProperties, Environment environment) {
        this.restClient = brevoRestClient;
        this.mailProperties = mailProperties;
        this.environment = environment;
    }

    @PostConstruct
    void validateStartupConfiguration() {
        String apiKey = mailProperties.getBrevo().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("BREVO_API_KEY is required in 'prod' profile");
        }
        String from = mailProperties.getFrom();
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("MAIL_FROM is required in 'prod' profile");
        }
        log.info("Email provider initialized: {}", PROVIDER_NAME);
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public EmailResponse send(EmailRequest request) {
        String apiKey = mailProperties.getBrevo().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new EmailDeliveryException("BREVO_API_KEY is not configured", PROVIDER_NAME, 0, false);
        }
        String fromEmail = mailProperties.getFrom();
        if (fromEmail == null || fromEmail.isBlank()) {
            throw new EmailDeliveryException("MAIL_FROM is not configured", PROVIDER_NAME, 0, false);
        }
        if (request == null || request.toEmail() == null || request.toEmail().isBlank()) {
            throw new IllegalArgumentException("Recipient email address is required");
        }

        String fromName = mailProperties.getFromName();
        Sender sender = new Sender(
                fromName != null && !fromName.isBlank() ? fromName.trim() : "FlowNexus",
                fromEmail.trim()
        );
        Recipient recipient = new Recipient(
                request.toEmail().trim(),
                request.toName() != null && !request.toName().isBlank() ? request.toName().trim() : null
        );
        BrevoSendPayload payload = new BrevoSendPayload(
                sender,
                List.of(recipient),
                request.subject(),
                request.htmlBody(),
                request.textBody()
        );

        try {
            ResponseEntity<BrevoSendResult> response = restClient.post()
                    .uri(SEND_EMAIL_PATH)
                    .header("api-key", apiKey.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toEntity(BrevoSendResult.class);

            int status = response.getStatusCode().value();
            BrevoSendResult body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null || body.messageId() == null || body.messageId().isBlank()) {
                throw new EmailDeliveryException(
                        "Malformed or non-accepted Brevo API response (status=" + status + ")",
                        PROVIDER_NAME,
                        status,
                        status >= 500
                );
            }
            return new EmailResponse(PROVIDER_NAME, body.messageId(), status, true);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            boolean retryable = status == 429 || status >= 500;
            Long retryAfterSeconds = parseRetryAfterSeconds(ex.getResponseHeaders());
            String reason = classifyHttpError(status);
            throw new EmailDeliveryException(reason, PROVIDER_NAME, status, retryable, retryAfterSeconds, ex);
        } catch (ResourceAccessException ex) {
            throw new EmailDeliveryException("Network timeout or I/O error calling Brevo API", PROVIDER_NAME, 0, true, null, ex);
        } catch (RestClientException ex) {
            throw new EmailDeliveryException("Malformed or unreadable Brevo API response", PROVIDER_NAME, 0, false, null, ex);
        }
    }

    private static Long parseRetryAfterSeconds(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        String raw = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long val = Long.parseLong(raw.trim());
            return val > 0 ? val : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String classifyHttpError(int status) {
        return switch (status) {
            case 401 -> "Brevo API unauthorized: invalid API key (401)";
            case 403 -> "Brevo API access forbidden (403)";
            case 400 -> "Brevo API rejected request: invalid sender, recipient, or payload (400)";
            case 429 -> "Brevo API rate limit exceeded (429)";
            default -> status >= 500
                    ? "Brevo API provider unavailable (" + status + ")"
                    : "Brevo API request failed (" + status + ")";
        };
    }

    private record Sender(String name, String email) {}

    private record Recipient(String email, String name) {}

    private record BrevoSendPayload(
            Sender sender,
            List<Recipient> to,
            String subject,
            String htmlContent,
            String textContent
    ) {}

    private record BrevoSendResult(@JsonProperty("messageId") String messageId) {}
}
