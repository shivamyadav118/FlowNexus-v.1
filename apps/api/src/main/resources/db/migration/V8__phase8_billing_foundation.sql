-- Phase 8: Organization-Level Billing Foundation
-- Strictly organization-scoped. No per-employee billing, no invented commercial rates, no AI/bot metering.

CREATE TABLE organization_subscriptions (
    id                    UUID                     PRIMARY KEY,
    tenant_id             UUID                     NOT NULL UNIQUE REFERENCES organizations (tenant_id),
    organization_id       UUID                     NOT NULL UNIQUE REFERENCES organizations (id),
    plan_code             VARCHAR(64)              NOT NULL DEFAULT 'UNCONFIGURED',
    billing_status        VARCHAR(32)              NOT NULL DEFAULT 'PENDING_COMMERCIAL_MODEL',
    external_customer_ref VARCHAR(128),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_billing_status CHECK (
        billing_status IN ('PENDING_COMMERCIAL_MODEL','ACTIVE','PAST_DUE','SUSPENDED')
    )
);

CREATE TABLE billing_invoices (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    invoice_number  VARCHAR(64)              NOT NULL,
    period_start    TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end      TIMESTAMP WITH TIME ZONE NOT NULL,
    currency        VARCHAR(16)              NOT NULL DEFAULT 'USD',
    status          VARCHAR(32)              NOT NULL DEFAULT 'DRAFT',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_billing_invoice_num UNIQUE (tenant_id, invoice_number),
    CONSTRAINT chk_invoice_status     CHECK (status IN ('DRAFT','ISSUED','PAID','VOID'))
);

CREATE INDEX idx_billing_inv_tenant ON billing_invoices (tenant_id, created_at);
