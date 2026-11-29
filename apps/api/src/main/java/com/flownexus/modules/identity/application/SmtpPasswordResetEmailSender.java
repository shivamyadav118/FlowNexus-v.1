package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Production SMTP password-reset email dispatcher.
 * Active in all non-dev/non-test profiles; never logs raw reset tokens or full reset URLs.
 */
@Component
@Profile("!dev & !test")
public class SmtpPasswordResetEmailSender implements PasswordResetEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpPasswordResetEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String resetUrlBase;

    public SmtpPasswordResetEmailSender(
            JavaMailSender mailSender,
            @Value("${flownexus.mail.from:no-reply@flownexus.io}") String fromAddress,
            @Value("${flownexus.mail.reset-url-base:https://app.flownexus.io/reset-password}") String resetUrlBase
    ) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.resetUrlBase = resetUrlBase;
    }

    @Override
    public void sendPasswordReset(Organization organization, TenantUser user, String rawToken, Instant expiresAt) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String separator = resetUrlBase.contains("?") ? "&" : "?";
        String resetLink = resetUrlBase + separator + "token=" + encodedToken;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(user.getNormalizedEmail());
        message.setSubject("FlowNexus Password Reset (" + organization.getOrgCode() + ")");
        message.setText(
                "Hello " + user.getDisplayName() + ",\n\n"
                        + "A password reset was requested for your FlowNexus account in organization "
                        + organization.getName() + " (" + organization.getOrgCode() + ").\n\n"
                        + "Use the following link to set a new password (expires at " + expiresAt + "):\n"
                        + resetLink + "\n\n"
                        + "If you did not request this reset, you can safely ignore this email."
        );

        mailSender.send(message);
        log.info("Sent SMTP password reset email for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
