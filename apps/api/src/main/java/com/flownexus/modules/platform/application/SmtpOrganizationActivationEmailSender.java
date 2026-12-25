package com.flownexus.modules.platform.application;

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
 * Production SMTP organization-activation email dispatcher (Brevo SMTP).
 * Active in all non-dev/non-test profiles; never logs raw activation tokens or full activation URLs.
 */
@Component
@Profile("!dev & !test")
public class SmtpOrganizationActivationEmailSender implements OrganizationActivationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpOrganizationActivationEmailSender.class);

    private final EmailService emailService;
    private final EmailTemplateService templateService;
    private final String activationUrlBase;

    @Autowired
    public SmtpOrganizationActivationEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(emailService, templateService, mailProperties.getOrgActivationUrlBase());
    }

    public SmtpOrganizationActivationEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            String activationUrlBase
    ) {
        this.emailService = emailService;
        this.templateService = templateService;
        this.activationUrlBase = activationUrlBase;
    }

    @Override
    public void sendActivationEmail(
            Organization organization,
            String adminEmail,
            String adminDisplayName,
            String rawToken,
            Instant expiresAt
    ) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String separator = activationUrlBase.contains("?") ? "&" : "?";
        String activationLink = activationUrlBase + separator + "token=" + encodedToken;

        EmailTemplateService.RenderedEmail rendered = templateService.renderOrganizationActivation(
                adminDisplayName,
                organization.getName(),
                organization.getOrgCode(),
                activationLink,
                expiresAt
        );
        emailService.sendHtmlEmail(adminEmail, rendered);
        log.info("Sent SMTP organization activation email for orgCode={} expiresAt={}",
                organization.getOrgCode(), expiresAt);
    }
}
