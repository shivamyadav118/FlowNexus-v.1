package com.flownexus.sharedkernel.mail;

import jakarta.annotation.PostConstruct;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

/**
 * Local development SMTP email provider backed by Spring Boot JavaMailSender.
 * Active only in the 'dev' profile; never initialized in production.
 * Never logs SMTP passwords, raw tokens, or verification URLs.
 */
@Component
@Profile("dev")
public class SmtpEmailProvider implements EmailProvider {

    public static final String PROVIDER_NAME = "SMTP";
    private static final Logger log = LoggerFactory.getLogger(SmtpEmailProvider.class);

    private final JavaMailSender mailSender;
    private final MailProperties mailProperties;
    private final Environment environment;

    public SmtpEmailProvider(JavaMailSender mailSender, MailProperties mailProperties, Environment environment) {
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
        this.environment = environment;
    }

    @PostConstruct
    void validateStartupConfiguration() {
        String host = environment.getProperty("spring.mail.host");
        String portRaw = environment.getProperty("spring.mail.port");
        String username = environment.getProperty("spring.mail.username");
        String password = environment.getProperty("spring.mail.password");
        String from = mailProperties.getFrom();

        if (host == null || host.isBlank()) {
            throw new IllegalStateException("MAIL_HOST is required in 'dev' profile for SMTP delivery");
        }
        int port;
        try {
            port = Integer.parseInt(portRaw == null ? "" : portRaw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("MAIL_PORT must be a valid integer in 'dev' profile", ex);
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalStateException("MAIL_PORT must be between 1 and 65535 in 'dev' profile");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("MAIL_USERNAME is required in 'dev' profile for SMTP delivery");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("MAIL_PASSWORD is required in 'dev' profile for SMTP delivery");
        }
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("MAIL_FROM is required in 'dev' profile for SMTP delivery");
        }
        log.info("Email provider initialized: {}", PROVIDER_NAME);
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public EmailResponse send(EmailRequest request) {
        String fromEmail = mailProperties.getFrom();
        if (fromEmail == null || fromEmail.isBlank()) {
            throw new EmailDeliveryException("MAIL_FROM is not configured for SMTP delivery", PROVIDER_NAME, 0, false);
        }
        if (request == null || request.toEmail() == null || request.toEmail().isBlank()) {
            throw new IllegalArgumentException("Recipient email address is required");
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            String fromName = mailProperties.getFromName();
            if (fromName != null && !fromName.isBlank()) {
                helper.setFrom(new InternetAddress(fromEmail.trim(), fromName.trim(), StandardCharsets.UTF_8.name()));
            } else {
                helper.setFrom(fromEmail.trim());
            }
            helper.setTo(request.toEmail().trim());
            helper.setSubject(request.subject());
            helper.setText(request.textBody(), request.htmlBody());

            mailSender.send(message);
            return new EmailResponse(PROVIDER_NAME, null, 250, true);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new EmailDeliveryException("Failed to prepare SMTP email", PROVIDER_NAME, 0, false, null, ex);
        } catch (MailAuthenticationException ex) {
            throw new EmailDeliveryException("SMTP authentication failed", PROVIDER_NAME, 535, false, null, ex);
        } catch (MailException ex) {
            throw new EmailDeliveryException("SMTP connection or delivery failure", PROVIDER_NAME, 0, true, null, ex);
        }
    }
}
