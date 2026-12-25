-- Phase 6: Email Verification Link System (Brevo SMTP)
-- Preserves organization PENDING_ACTIVATION vs user email_verified separation.

ALTER TABLE tenant_users ADD COLUMN email_verified    BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tenant_users ADD COLUMN email_verified_at TIMESTAMP WITH TIME ZONE;

-- Backfill existing active accounts created prior to V13 so existing workflows remain valid
UPDATE tenant_users
SET email_verified = TRUE,
    email_verified_at = created_at
WHERE status = 'ACTIVE';

CREATE TABLE email_verification_tokens (
    id               UUID PRIMARY KEY,
    tenant_id        UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id  UUID         NOT NULL REFERENCES organizations (id),
    user_id          UUID         NOT NULL REFERENCES tenant_users (id),
    normalized_email VARCHAR(255) NOT NULL,
    token_hash       VARCHAR(128) NOT NULL UNIQUE,
    status           VARCHAR(32)  NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at          TIMESTAMP WITH TIME ZONE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_email_verification_status CHECK (status IN ('PENDING', 'USED', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX idx_email_verification_user_status ON email_verification_tokens (user_id, status);
CREATE INDEX idx_email_verification_tenant_email ON email_verification_tokens (tenant_id, normalized_email, status);
