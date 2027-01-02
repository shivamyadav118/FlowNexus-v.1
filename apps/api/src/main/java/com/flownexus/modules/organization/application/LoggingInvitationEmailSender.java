package com.flownexus.modules.organization.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Development/test-only employee-invitation email dispatcher.
 */
@Component
@Profile({"test", "postgres"})
public class LoggingInvitationEmailSender implements InvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingInvitationEmailSender.class);

    @Override
    public void sendInvitationEmail(
            UUID tenantId,
            String email,
            String displayName,
            String roleCode,
            String rawToken,
            Instant expiresAt
    ) {
        log.info("Dispatched employee invitation email for tenantId={} expiresAt={}", tenantId, expiresAt);
    }
}
