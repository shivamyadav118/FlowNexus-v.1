-- Phase P-0B: Transactional Outbox Hardening (OUTBOX-01 / CR-16) & Consumer Deduplication

ALTER TABLE outbox_events ADD COLUMN correlation_id VARCHAR(64);
ALTER TABLE outbox_events ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE outbox_events ADD COLUMN max_attempts INTEGER NOT NULL DEFAULT 5;
ALTER TABLE outbox_events ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE outbox_events ADD COLUMN locked_by VARCHAR(128);
ALTER TABLE outbox_events ADD COLUMN lease_expires_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE outbox_events ADD COLUMN last_error TEXT;
ALTER TABLE outbox_events ADD COLUMN dead_lettered_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE outbox_events DROP CONSTRAINT chk_outbox_status;

UPDATE outbox_events SET status = 'DISPATCHED' WHERE status = 'PUBLISHED';
UPDATE outbox_events SET status = 'RETRY_SCHEDULED' WHERE status = 'FAILED';

ALTER TABLE outbox_events ADD CONSTRAINT chk_outbox_status
    CHECK (status IN ('PENDING', 'IN_FLIGHT', 'DISPATCHED', 'RETRY_SCHEDULED', 'DEAD_LETTER'));

CREATE INDEX idx_outbox_claim ON outbox_events (status, next_attempt_at, created_at);
CREATE INDEX idx_outbox_lease_expiry ON outbox_events (status, lease_expires_at);

CREATE TABLE outbox_consumer_dedup (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID                     NOT NULL REFERENCES organizations (tenant_id),
    event_id      UUID                     NOT NULL REFERENCES outbox_events (id) ON DELETE CASCADE,
    consumer_name VARCHAR(128)             NOT NULL,
    processed_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_outbox_consumer_dedup UNIQUE (tenant_id, event_id, consumer_name)
);

CREATE INDEX idx_outbox_dedup_tenant_event ON outbox_consumer_dedup (tenant_id, event_id);
