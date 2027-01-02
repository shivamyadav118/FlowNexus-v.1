package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Development/test-only email verification dispatcher.
 * Logs masked delivery metadata (never raw tokens or verification URLs).
 */
@Component
@Profile({"test", "postgres"})
public class LoggingEmailVerificationEmailSender implements EmailVerificationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailVerificationEmailSender.class);

    @Override
    public void sendVerificationEmail(
            Organization organization,
            TenantUser user,
            String rawToken,
            long expiryHours,
            Instant expiresAt
    ) {
        log.info("Dispatched email verification link for orgCode={} userCode={} expiresAt={}",
                organization.getOrgCode(), user.getUserCode(), expiresAt);
    }
}
