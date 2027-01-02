package com.flownexus.sharedkernel.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Centralized email dispatcher backed by the active environment EmailProvider
 * ('dev' -> SmtpEmailProvider, 'prod' -> BrevoEmailProvider).
 * Never logs API keys, SMTP passwords, tokens, or sensitive email bodies.
 */
@Service
public class EmailDispatchService {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatchService.class);

    private final EmailProvider emailProvider;
    private final MailProperties mailProperties;

    @Autowired
    public EmailDispatchService(
            ObjectProvider<EmailProvider> emailProvider,
            MailProperties mailProperties,
            Environment environment
    ) {
        this.mailProperties = mailProperties;
        List<String> activeProfiles = environment == null ? List.of() : Arrays.asList(environment.getActiveProfiles());
        EmailProvider resolved = emailProvider.getIfUnique();
        if (resolved == null && !activeProfiles.contains("test") && !activeProfiles.contains("postgres")) {
            throw new IllegalStateException(
                    "No unique EmailProvider configured for active profiles " + activeProfiles
                            + ". Activate 'dev' (SMTP) or 'prod' (BREVO_REST_API)."
            );
        }
        this.emailProvider = resolved;
    }

    public EmailDispatchService(EmailProvider emailProvider, MailProperties mailProperties) {
        this.emailProvider = emailProvider;
        this.mailProperties = mailProperties;
    }

    public EmailResponse dispatch(EmailRequest request) {
        if (emailProvider == null) {
            throw new IllegalStateException("No EmailProvider available in current profile");
        }
        if (request == null) {
            throw new IllegalArgumentException("EmailRequest is required");
        }
        UUID eventId = request.eventId() != null ? request.eventId() : UUID.randomUUID();
        String emailType = request.emailType() != null ? request.emailType() : "EMAIL";
        int maxAttempts = Math.max(1, mailProperties.getBrevo().getMaxRetries());
        long baseBackoffMs = Math.max(0L, mailProperties.getBrevo().getRetryBackoffMs());

        EmailDeliveryException lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                EmailResponse response = emailProvider.send(request);
                log.info("Email dispatched: eventId={} emailType={} provider={} status=DELIVERED httpStatus={} attempt={}",
                        eventId, emailType, response.providerName(), response.httpStatus(), attempt);
                return response;
            } catch (EmailDeliveryException ex) {
                lastFailure = ex;
                if (!ex.isRetryable() || attempt >= maxAttempts) {
                    log.warn("Email delivery failed: eventId={} emailType={} provider={} status=FAILED httpStatus={} retryable={} attempt={}",
                            eventId, emailType, ex.getProviderName(), ex.getHttpStatus(), ex.isRetryable(), attempt);
                    throw ex;
                }
                log.warn("Email delivery transient failure, retrying: eventId={} emailType={} provider={} status=RETRYING httpStatus={} attempt={}",
                        eventId, emailType, ex.getProviderName(), ex.getHttpStatus(), attempt);
                sleepBackoff(ex, baseBackoffMs, attempt);
            }
        }
        throw lastFailure;
    }

    public EmailResponse sendHtmlEmail(String emailType, String toEmail, String toName, EmailTemplateService.RenderedEmail rendered) {
        return dispatch(new EmailRequest(
                UUID.randomUUID(),
                emailType,
                toEmail,
                toName,
                rendered.subject(),
                rendered.htmlBody(),
                rendered.textBody()
        ));
    }

    private static void sleepBackoff(EmailDeliveryException ex, long baseBackoffMs, int attempt) {
        long delayMs = ex.getRetryAfterSeconds() != null
                ? Math.min(ex.getRetryAfterSeconds() * 1000L, 10_000L)
                : baseBackoffMs * attempt;
        if (delayMs <= 0L) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw ex;
        }
    }
}
