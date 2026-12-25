package com.flownexus.sharedkernel.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

/**
 * Central SMTP email sender backed by Spring Boot JavaMailSender (Brevo SMTP).
 * Never logs credentials, raw tokens, or verification URLs.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final MailProperties mailProperties;

    public EmailService(JavaMailSender mailSender, MailProperties mailProperties) {
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
    }

    public void sendHtmlEmail(String toEmail, EmailTemplateService.RenderedEmail rendered) {
        String fromEmail = mailProperties.getFrom();
        if (fromEmail == null || fromEmail.isBlank()) {
            throw new IllegalStateException("MAIL_FROM is not configured for SMTP delivery");
        }
        if (toEmail == null || toEmail.isBlank()) {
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
            helper.setTo(toEmail.trim());
            helper.setSubject(rendered.subject());
            helper.setText(rendered.textBody(), rendered.htmlBody());

            mailSender.send(message);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            log.warn("Failed to construct email message: {}", ex.getClass().getSimpleName());
            throw new MailSendException("Failed to prepare SMTP email", ex);
        } catch (MailException ex) {
            log.warn("SMTP email delivery failed: {}", ex.getClass().getSimpleName());
            throw ex;
        }
    }
}
