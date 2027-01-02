package com.flownexus.modules.platform.application;

import com.flownexus.modules.platform.domain.Organization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Development/test-only organization-activation email dispatcher.
 * Logs masked delivery metadata (never the raw activation token or email address).
 */
@Component
@Profile({"test", "postgres"})
public class LoggingOrganizationActivationEmailSender implements OrganizationActivationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingOrganizationActivationEmailSender.class);

    @Override
    public void sendActivationEmail(
            Organization organization,
            String adminEmail,
            String adminDisplayName,
            String rawToken,
            Instant expiresAt
    ) {
        log.info("Dispatched organization activation email for orgCode={} expiresAt={}",
                organization.getOrgCode(), expiresAt);
    }
}
