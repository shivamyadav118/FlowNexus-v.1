package com.flownexus.modules.notifications.application;

import com.flownexus.modules.notifications.domain.Notification;
import com.flownexus.modules.notifications.domain.NotificationChannel;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import com.flownexus.modules.notifications.infrastructure.NotificationRepository;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class NotificationService {

    private final OutboxEventRepository outboxRepo;
    private final NotificationRepository notificationRepo;

    public NotificationService(OutboxEventRepository outboxRepo, NotificationRepository notificationRepo) {
        this.outboxRepo = outboxRepo;
        this.notificationRepo = notificationRepo;
    }

    /**
     * Records an outbox event in the caller's active DB transaction, and optionally
     * creates an in-app notification for a specific recipient user.
     */
    public OutboxEvent recordOutboxEvent(UUID tenantId, String aggregateType, UUID aggregateId,
                                         String eventType, String payloadJson) {
        return outboxRepo.save(new OutboxEvent(tenantId, aggregateType, aggregateId, eventType, payloadJson));
    }

    public void markOutboxPublished(UUID outboxEventId) {
        outboxRepo.findById(outboxEventId).ifPresent(event -> {
            event.markPublished();
            outboxRepo.save(event);
        });
    }

    public void markOutboxFailed(UUID outboxEventId) {
        outboxRepo.findById(outboxEventId).ifPresent(event -> {
            event.markFailed();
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
        List<OutboxEvent> pending = outboxRepo.findAllByTenantIdAndStatusOrderByCreatedAtAsc(tenantId, OutboxStatus.PENDING);
        for (OutboxEvent e : pending) {
            e.markPublished();
            outboxRepo.save(e);
        }
        return pending.size();
    }
}
