package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.sharedkernel.mail.EmailService;
import com.flownexus.sharedkernel.mail.EmailTemplateService;
import com.flownexus.sharedkernel.mail.MailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Production Brevo SMTP email verification dispatcher.
 * Active in all non-dev/non-test profiles; never logs raw verification tokens or URLs.
 */
@Component
@Profile("!dev & !test")
public class SmtpEmailVerificationEmailSender implements EmailVerificationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailVerificationEmailSender.class);

    private final EmailService emailService;
    private final EmailTemplateService templateService;
    private final String verifyEmailUrlBase;

    @Autowired
    public SmtpEmailVerificationEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(emailService, templateService, mailProperties.getVerifyEmailUrlBase());
    }

    public SmtpEmailVerificationEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            String verifyEmailUrlBase
    ) {
        this.emailService = emailService;
        this.templateService = templateService;
        this.verifyEmailUrlBase = verifyEmailUrlBase;
    }

    @Override
    public void sendVerificationEmail(
            Organization organization,
            TenantUser user,
            String rawToken,
            long expiryHours,
            Instant expiresAt
    ) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String separator = verifyEmailUrlBase.contains("?") ? "&" : "?";
        String verificationUrl = verifyEmailUrlBase + separator + "token=" + encodedToken;

        EmailTemplateService.RenderedEmail rendered = templateService.renderEmailVerification(
                user.getDisplayName(),
                organization.getName(),
                organization.getOrgCode(),
                verificationUrl,
                expiryHours
        );
        emailService.sendHtmlEmail(user.getNormalizedEmail(), rendered);
        log.info("Sent SMTP verification email for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
