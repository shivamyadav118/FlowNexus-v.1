package com.flownexus.modules.notifications.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "recipient_user_id", nullable = false)
    private UUID recipientUserId;

    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(name = "task_id")
    private UUID taskId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationChannel channel = NotificationChannel.IN_APP;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Notification() {}

    public Notification(UUID tenantId, UUID recipientUserId, UUID instanceId, UUID taskId,
                        NotificationChannel channel, String eventType, String title, String body) {
        this.tenantId = tenantId;
        this.recipientUserId = recipientUserId;
        this.instanceId = instanceId;
        this.taskId = taskId;
        this.channel = channel;
        this.eventType = eventType;
        this.title = title;
        this.body = body;
    }

    public void markRead() {
        if (this.readAt == null) {
            this.readAt = Instant.now();
        }
    }

    public UUID getId()                    { return id; }
    public UUID getTenantId()              { return tenantId; }
    public UUID getRecipientUserId()       { return recipientUserId; }
    public UUID getInstanceId()            { return instanceId; }
    public UUID getTaskId()                { return taskId; }
    public NotificationChannel getChannel(){ return channel; }
    public String getEventType()           { return eventType; }
    public String getTitle()               { return title; }
    public String getBody()                { return body; }
    public Instant getReadAt()             { return readAt; }
    public Instant getCreatedAt()          { return createdAt; }
}
