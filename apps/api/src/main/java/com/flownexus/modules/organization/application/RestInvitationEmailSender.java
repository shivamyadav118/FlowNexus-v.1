package com.flownexus.modules.organization.application;

import com.flownexus.sharedkernel.mail.EmailDispatchService;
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
 * Production REST API employee-invitation email dispatcher (Brevo).
 * Active in all non-dev/non-test profiles; never logs raw invitation tokens or URLs.
 */
@Component
@Profile("!test & !postgres")
public class RestInvitationEmailSender implements InvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(RestInvitationEmailSender.class);

    private final EmailDispatchService dispatchService;
    private final EmailTemplateService templateService;
    private final String invitationUrlBase;

    @Autowired
    public RestInvitationEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(dispatchService, templateService, mailProperties.getInvitationUrlBase());
    }

    public RestInvitationEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            String invitationUrlBase
    ) {
        this.dispatchService = dispatchService;
        this.templateService = templateService;
        this.invitationUrlBase = invitationUrlBase;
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
        dispatchService.sendHtmlEmail("EMPLOYEE_INVITATION", email, displayName, rendered);
        log.info("Dispatched REST employee invitation email for tenantId={} expiresAt={}", tenantId, expiresAt);
    }
}
