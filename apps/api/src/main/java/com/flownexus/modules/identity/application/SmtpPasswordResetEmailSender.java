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
 * Production SMTP password-reset email dispatcher (Brevo SMTP).
 * Active in all non-dev/non-test profiles; never logs raw reset tokens or full reset URLs.
 */
@Component
@Profile("!dev & !test")
public class SmtpPasswordResetEmailSender implements PasswordResetEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpPasswordResetEmailSender.class);

    private final EmailService emailService;
    private final EmailTemplateService templateService;
    private final String resetUrlBase;

    @Autowired
    public SmtpPasswordResetEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(emailService, templateService, mailProperties.getResetUrlBase());
    }

    public SmtpPasswordResetEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            String resetUrlBase
    ) {
        this.emailService = emailService;
        this.templateService = templateService;
        this.resetUrlBase = resetUrlBase;
    }

    @Override
    public void sendPasswordReset(Organization organization, TenantUser user, String rawToken, Instant expiresAt) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String separator = resetUrlBase.contains("?") ? "&" : "?";
        String resetLink = resetUrlBase + separator + "token=" + encodedToken;

        EmailTemplateService.RenderedEmail rendered = templateService.renderPasswordReset(
                user.getDisplayName(),
                organization.getName(),
                organization.getOrgCode(),
                resetLink,
                expiresAt
        );
        emailService.sendHtmlEmail(user.getNormalizedEmail(), rendered);
        log.info("Sent SMTP password reset email for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
