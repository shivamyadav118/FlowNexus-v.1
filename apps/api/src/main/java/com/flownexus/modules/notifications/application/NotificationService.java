package com.flownexus.modules.notifications.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.notifications.domain.Notification;
import com.flownexus.modules.notifications.domain.NotificationChannel;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import com.flownexus.modules.notifications.infrastructure.NotificationRepository;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
public class NotificationService {

    private final OutboxEventRepository outboxRepo;
    private final NotificationRepository notificationRepo;
    private final OutboxAckService outboxAckService;
    private final AuditService auditService;

    public NotificationService(
            OutboxEventRepository outboxRepo,
            NotificationRepository notificationRepo,
            OutboxAckService outboxAckService,
            AuditService auditService
    ) {
        this.outboxRepo = outboxRepo;
        this.notificationRepo = notificationRepo;
        this.outboxAckService = outboxAckService;
        this.auditService = auditService;
    }

    /**
     * Records an outbox event in the caller's active DB transaction.
     */
    public OutboxEvent recordOutboxEvent(UUID tenantId, String aggregateType, UUID aggregateId,
                                         String eventType, String payloadJson) {
        String correlationId = MDC.get("correlationId");
        return outboxRepo.save(new OutboxEvent(
                tenantId, aggregateType, aggregateId, eventType, payloadJson, correlationId, 5));
    }

    public void markOutboxPublished(UUID outboxEventId) {
        outboxRepo.findById(outboxEventId).ifPresent(event -> {
            event.markDispatched(Instant.now());
            outboxRepo.save(event);
        });
    }

    public void markOutboxFailed(UUID outboxEventId) {
        outboxRepo.findById(outboxEventId).ifPresent(event -> {
            event.scheduleRetry("Immediate dispatch failed", Instant.now().plusSeconds(5));
            outboxRepo.save(event);
        });
    }

    public Notification notifyUser(UUID tenantId, UUID recipientUserId, UUID instanceId, UUID taskId,
                                   String eventType, String title, String body) {
        recordOutboxEvent(tenantId, "NOTIFICATION", instanceId != null ? instanceId : recipientUserId,
                eventType, "{\"recipientUserId\":\"" + recipientUserId + "\",\"title\":\"" + title + "\"}");
        return notificationRepo.save(new Notification(
                tenantId, recipientUserId, instanceId, taskId,
                NotificationChannel.IN_APP, eventType, title, body));
    }

    @Transactional(readOnly = true)
    public List<Notification> listForUser(UUID tenantId, UUID userId) {
        return notificationRepo.findAllByTenantIdAndRecipientUserIdOrderByCreatedAtDesc(tenantId, userId);
    }

    public Notification markRead(UUID tenantId, UUID userId, UUID notificationId) {
        Notification n = notificationRepo.findByIdAndTenantIdAndRecipientUserId(notificationId, tenantId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + notificationId));
        n.markRead();
        return notificationRepo.save(n);
    }

    @Transactional(readOnly = true)
    public List<OutboxEvent> listPendingOutbox(UUID tenantId) {
        return outboxRepo.findAllByTenantIdAndStatusOrderByCreatedAtAsc(tenantId, OutboxStatus.PENDING);
    }

    public int dispatchPendingOutbox(UUID tenantId) {
        Instant now = Instant.now();
        List<OutboxEvent> pending = outboxRepo.findAllByTenantIdAndStatusOrderByCreatedAtAsc(tenantId, OutboxStatus.PENDING);
        for (OutboxEvent e : pending) {
            e.markDispatched(now);
            outboxRepo.save(e);
        }
        return pending.size();
    }

    public OutboxEvent replayTenantDeadLetter(UUID tenantId, UUID organizationId, UUID actorId,
                                              String actorRole, UUID eventId) {
        OutboxEvent event = outboxRepo.findByIdAndTenantId(eventId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("OutboxEvent not found: " + eventId));
        event.resetForReplay(Instant.now());
        OutboxEvent saved = outboxRepo.save(event);
        auditService.recordTenantEvent(
                tenantId, organizationId, actorId, actorRole,
                "OUTBOX_EVENT", eventId.toString(), "REPLAY", "API", "DLQ replay requested");
        return saved;
    }

    public OutboxEvent replayPlatformDeadLetter(UUID actorId, UUID eventId) {
        OutboxEvent event = outboxRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("OutboxEvent not found: " + eventId));
        event.resetForReplay(Instant.now());
        OutboxEvent saved = outboxRepo.save(event);
        auditService.recordTenantEvent(
                event.getTenantId(), event.getTenantId(), actorId, "ROLE_PLATFORM_SUPER_ADMIN",
                "OUTBOX_EVENT", eventId.toString(), "REPLAY", "PLATFORM_API", "Platform DLQ replay");
        return saved;
    }

    @Transactional(readOnly = true)
    public Map<String, Long> getOutboxMetrics() {
        return Map.of(
                "pending", outboxRepo.countByStatus(OutboxStatus.PENDING),
                "inFlight", outboxRepo.countByStatus(OutboxStatus.IN_FLIGHT),
                "retryScheduled", outboxRepo.countByStatus(OutboxStatus.RETRY_SCHEDULED),
                "dispatched", outboxRepo.countByStatus(OutboxStatus.DISPATCHED),
                "deadLetter", outboxRepo.countByStatus(OutboxStatus.DEAD_LETTER)
        );
    }
}
