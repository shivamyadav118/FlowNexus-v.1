package com.flownexus.modules.organization.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbound employee-invitation email dispatcher.
 */
public interface InvitationEmailSender {

    void sendInvitationEmail(
            UUID tenantId,
            String email,
            String displayName,
            String roleCode,
            String rawToken,
            Instant expiresAt
    );
}
