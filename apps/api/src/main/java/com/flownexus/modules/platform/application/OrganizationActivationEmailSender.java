package com.flownexus.modules.platform.application;

import com.flownexus.modules.platform.domain.Organization;

import java.time.Instant;

/**
 * Abstraction for delivering organization activation links to the designated Organization Admin
 * without exposing raw activation tokens in API responses or logs.
 */
public interface OrganizationActivationEmailSender {
    void sendActivationEmail(
            Organization organization,
            String adminEmail,
            String adminDisplayName,
            String rawToken,
            Instant expiresAt
    );
}
