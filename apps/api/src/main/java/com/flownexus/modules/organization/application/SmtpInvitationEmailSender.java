package com.flownexus.modules.organization.application;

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
import java.util.UUID;

/**
 * Production SMTP employee-invitation email dispatcher (Brevo SMTP).
 * Active in all non-dev/non-test profiles; never logs raw invitation tokens or URLs.
 */
@Component
@Profile("!dev & !test")
public class SmtpInvitationEmailSender implements InvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpInvitationEmailSender.class);

    private final EmailService emailService;
    private final EmailTemplateService templateService;
    private final String invitationUrlBase;

    @Autowired
    public SmtpInvitationEmailSender(
            EmailService emailService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this.emailService = emailService;
        this.templateService = templateService;
        this.invitationUrlBase = mailProperties.getInvitationUrlBase();
    }

    @Override
    public void sendInvitationEmail(
            UUID tenantId,
            String email,
            String displayName,
            String roleCode,
            String rawToken,
            Instant expiresAt
    ) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String separator = invitationUrlBase.contains("?") ? "&" : "?";
        String acceptUrl = invitationUrlBase + separator + "token=" + encodedToken;

        EmailTemplateService.RenderedEmail rendered = templateService.renderEmployeeInvitation(
                displayName,
                roleCode,
                acceptUrl,
                expiresAt
        );
        emailService.sendHtmlEmail(email, rendered);
        log.info("Sent SMTP employee invitation email for tenantId={} expiresAt={}", tenantId, expiresAt);
    }
}
