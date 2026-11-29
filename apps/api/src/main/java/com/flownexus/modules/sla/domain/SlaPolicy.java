package com.flownexus.modules.sla.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sla_policies")
public class SlaPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, unique = true)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(nullable = false)
    private String timezone = "UTC";

    @Column(name = "work_start_hour", nullable = false)
    private int workStartHour = 9;

    @Column(name = "work_end_hour", nullable = false)
    private int workEndHour = 18;

    @Column(name = "default_due_hours", nullable = false)
    private int defaultDueHours = 24;

    @Column(name = "reminder_before_hours", nullable = false)
    private int reminderBeforeHours = 4;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected SlaPolicy() {}

    public SlaPolicy(UUID tenantId, UUID organizationId, String timezone,
                     int workStartHour, int workEndHour, int defaultDueHours, int reminderBeforeHours) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        update(timezone, workStartHour, workEndHour, defaultDueHours, reminderBeforeHours);
    }

    public void update(String timezone, int workStartHour, int workEndHour,
                       int defaultDueHours, int reminderBeforeHours) {
        if (defaultDueHours <= 0 || reminderBeforeHours < 0 || reminderBeforeHours >= defaultDueHours) {
            throw new IllegalArgumentException("Invalid SLA due/reminder hours.");
        }
        this.timezone = (timezone != null && !timezone.isBlank()) ? timezone : "UTC";
        this.workStartHour = workStartHour;
        this.workEndHour = workEndHour;
        this.defaultDueHours = defaultDueHours;
        this.reminderBeforeHours = reminderBeforeHours;
        this.updatedAt = Instant.now();
    }

    public UUID getId()                 { return id; }
    public UUID getTenantId()           { return tenantId; }
    public UUID getOrganizationId()     { return organizationId; }
    public String getTimezone()         { return timezone; }
    public int getWorkStartHour()       { return workStartHour; }
    public int getWorkEndHour()         { return workEndHour; }
    public int getDefaultDueHours()     { return defaultDueHours; }
    public int getReminderBeforeHours() { return reminderBeforeHours; }
    public Instant getCreatedAt()       { return createdAt; }
    public Instant getUpdatedAt()       { return updatedAt; }
}
