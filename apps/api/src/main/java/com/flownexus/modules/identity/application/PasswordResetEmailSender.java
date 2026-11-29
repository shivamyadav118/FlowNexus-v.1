package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;

import java.time.Instant;

/**
 * Abstraction for delivering password-reset instructions without exposing tokens in API responses.
 */
public interface PasswordResetEmailSender {
    void sendPasswordReset(Organization organization, TenantUser user, String rawToken, Instant expiresAt);
}
