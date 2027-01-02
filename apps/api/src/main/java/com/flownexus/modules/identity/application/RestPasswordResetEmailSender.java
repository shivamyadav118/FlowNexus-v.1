package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;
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

/**
 * Production REST API password-reset email dispatcher (Brevo).
 * Active in all non-dev/non-test profiles; never logs raw reset tokens or full reset URLs.
 */
@Component
@Profile("!test & !postgres")
public class RestPasswordResetEmailSender implements PasswordResetEmailSender {

    private static final Logger log = LoggerFactory.getLogger(RestPasswordResetEmailSender.class);

    private final EmailDispatchService dispatchService;
    private final EmailTemplateService templateService;
    private final String resetUrlBase;

    @Autowired
    public RestPasswordResetEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(dispatchService, templateService, mailProperties.getResetUrlBase());
    }

    public RestPasswordResetEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            String resetUrlBase
    ) {
        this.dispatchService = dispatchService;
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
        dispatchService.sendHtmlEmail("PASSWORD_RESET", user.getNormalizedEmail(), user.getDisplayName(), rendered);
        log.info("Dispatched REST password reset email for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
