-- Phase 6: SLA, Reminders, Notifications (Transactional Outbox), and Attachments

CREATE TABLE sla_policies (
    id                    UUID                     PRIMARY KEY,
    tenant_id             UUID                     NOT NULL UNIQUE REFERENCES organizations (tenant_id),
    organization_id       UUID                     NOT NULL REFERENCES organizations (id),
    timezone              VARCHAR(64)              NOT NULL DEFAULT 'UTC',
    work_start_hour       INTEGER                  NOT NULL DEFAULT 9,
    work_end_hour         INTEGER                  NOT NULL DEFAULT 18,
    default_due_hours     INTEGER                  NOT NULL DEFAULT 24,
    reminder_before_hours INTEGER                  NOT NULL DEFAULT 4,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE sla_trackers (
    id           UUID                     PRIMARY KEY,
    tenant_id    UUID                     NOT NULL REFERENCES organizations (tenant_id),
    instance_id  UUID                     NOT NULL REFERENCES workflow_instances (id) ON DELETE CASCADE,
    task_id      UUID,
    phase_id     UUID,
    started_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    reminder_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    due_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    status       VARCHAR(32)              NOT NULL DEFAULT 'ACTIVE',
    reminded_at  TIMESTAMP WITH TIME ZONE,
    breached_at  TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_sla_status CHECK (status IN ('ACTIVE','REMINDED','BREACHED','COMPLETED'))
);

CREATE INDEX idx_sla_tracker_tenant ON sla_trackers (tenant_id, status);
CREATE INDEX idx_sla_tracker_inst   ON sla_trackers (instance_id);

CREATE TABLE outbox_events (
    id             UUID                     PRIMARY KEY,
    tenant_id      UUID                     NOT NULL REFERENCES organizations (tenant_id),
    aggregate_type VARCHAR(64)              NOT NULL,
    aggregate_id   UUID                     NOT NULL,
    event_type     VARCHAR(100)             NOT NULL,
    payload_json   TEXT                     NOT NULL,
    status         VARCHAR(32)              NOT NULL DEFAULT 'PENDING',
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING','PUBLISHED','FAILED'))
);

CREATE INDEX idx_outbox_tenant_status ON outbox_events (tenant_id, status);

CREATE TABLE notifications (
    id                UUID                     PRIMARY KEY,
    tenant_id         UUID                     NOT NULL REFERENCES organizations (tenant_id),
    recipient_user_id UUID                     NOT NULL REFERENCES tenant_users (id),
    instance_id       UUID,
    task_id           UUID,
    channel           VARCHAR(32)              NOT NULL DEFAULT 'IN_APP',
    event_type        VARCHAR(100)             NOT NULL,
    title             VARCHAR(255)             NOT NULL,
    body              TEXT                     NOT NULL,
    read_at           TIMESTAMP WITH TIME ZONE,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_notif_channel CHECK (channel IN ('IN_APP','EMAIL'))
);

CREATE INDEX idx_notif_user ON notifications (tenant_id, recipient_user_id, created_at);

CREATE TABLE attachments (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    instance_id     UUID                     NOT NULL REFERENCES workflow_instances (id) ON DELETE CASCADE,
    uploaded_by     UUID                     NOT NULL REFERENCES tenant_users (id),
    file_name       VARCHAR(255)             NOT NULL,
    content_type    VARCHAR(128)             NOT NULL,
    size_bytes      BIGINT                   NOT NULL,
    storage_key     VARCHAR(512)             NOT NULL,
    scan_status     VARCHAR(32)              NOT NULL DEFAULT 'PENDING',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_attach_scan CHECK (scan_status IN ('PENDING','CLEAN','INFECTED'))
);

CREATE INDEX idx_attach_instance ON attachments (tenant_id, instance_id);
