package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.platform.domain.Organization;

import java.time.Instant;

public interface EmailVerificationEmailSender {

    void sendVerificationEmail(
            Organization organization,
            TenantUser user,
            String rawToken,
            long expiryHours,
            Instant expiresAt
    );
}
