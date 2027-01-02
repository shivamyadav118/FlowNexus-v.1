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
 * Production REST API email verification dispatcher (Brevo).
 * Active in all non-dev/non-test profiles; never logs raw verification tokens or URLs.
 */
@Component
@Profile("!test & !postgres")
public class RestEmailVerificationEmailSender implements EmailVerificationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(RestEmailVerificationEmailSender.class);

    private final EmailDispatchService dispatchService;
    private final EmailTemplateService templateService;
    private final String verifyEmailUrlBase;

    @Autowired
    public RestEmailVerificationEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            MailProperties mailProperties
    ) {
        this(dispatchService, templateService, mailProperties.getVerifyEmailUrlBase());
    }

    public RestEmailVerificationEmailSender(
            EmailDispatchService dispatchService,
            EmailTemplateService templateService,
            String verifyEmailUrlBase
    ) {
        this.dispatchService = dispatchService;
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
        dispatchService.sendHtmlEmail("EMAIL_VERIFICATION", user.getNormalizedEmail(), user.getDisplayName(), rendered);
        log.info("Dispatched REST verification email for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
