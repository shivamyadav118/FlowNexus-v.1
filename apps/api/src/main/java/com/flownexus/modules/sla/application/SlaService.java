package com.flownexus.modules.sla.application;

import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.sla.domain.SlaPolicy;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.sla.domain.SlaTracker;
import com.flownexus.modules.sla.infrastructure.SlaPolicyRepository;
import com.flownexus.modules.sla.infrastructure.SlaTrackerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class SlaService {

    private final SlaPolicyRepository policyRepo;
    private final SlaTrackerRepository trackerRepo;
    private final NotificationService notificationService;

    public SlaService(SlaPolicyRepository policyRepo,
                      SlaTrackerRepository trackerRepo,
                      NotificationService notificationService) {
        this.policyRepo = policyRepo;
        this.trackerRepo = trackerRepo;
        this.notificationService = notificationService;
    }

    public SlaPolicy upsertPolicy(UUID tenantId, UUID organizationId, String timezone,
                                  int workStartHour, int workEndHour,
                                  int defaultDueHours, int reminderBeforeHours) {
        SlaPolicy policy = policyRepo.findByTenantId(tenantId)
                .map(existing -> {
                    existing.update(timezone, workStartHour, workEndHour, defaultDueHours, reminderBeforeHours);
                    return existing;
                })
                .orElseGet(() -> new SlaPolicy(tenantId, organizationId, timezone,
                        workStartHour, workEndHour, defaultDueHours, reminderBeforeHours));
        return policyRepo.save(policy);
    }

    public SlaPolicy getPolicy(UUID tenantId, UUID organizationId) {
        return policyRepo.findByTenantId(tenantId)
                .orElseGet(() -> policyRepo.save(
                        new SlaPolicy(tenantId, organizationId, "UTC", 9, 18, 24, 4)));
    }

    public SlaTracker startTaskSla(UUID tenantId, UUID organizationId,
                                   UUID instanceId, UUID taskId, UUID phaseId, Instant startedAt) {
        if (taskId != null) {
            var existing = trackerRepo.findByTaskIdAndTenantId(taskId, tenantId);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        SlaPolicy policy = getPolicy(tenantId, organizationId);
        Instant dueAt = startedAt.plus(policy.getDefaultDueHours(), ChronoUnit.HOURS);
        Instant reminderAt = dueAt.minus(policy.getReminderBeforeHours(), ChronoUnit.HOURS);
        return trackerRepo.save(new SlaTracker(
                tenantId, instanceId, taskId, phaseId, startedAt, reminderAt, dueAt));
    }

    public void completeTaskSla(UUID tenantId, UUID taskId) {
        trackerRepo.findByTaskIdAndTenantId(taskId, tenantId).ifPresent(t -> {
            t.markCompleted(Instant.now());
            trackerRepo.save(t);
        });
    }

    public void completeInstanceSlas(UUID tenantId, UUID instanceId) {
        Instant now = Instant.now();
        for (SlaTracker t : trackerRepo.findAllByInstanceIdAndTenantId(instanceId, tenantId)) {
            t.markCompleted(now);
            trackerRepo.save(t);
        }
    }

    public List<SlaTracker> evaluateSlaAt(UUID tenantId, Instant atTime) {
        List<SlaTracker> open = trackerRepo.findAllByTenantIdAndStatusIn(
                tenantId, List.of(SlaStatus.ACTIVE, SlaStatus.REMINDED));
        for (SlaTracker t : open) {
            if (!atTime.isBefore(t.getDueAt())) {
                t.markBreached(atTime);
                trackerRepo.save(t);
                notificationService.recordOutboxEvent(
                        tenantId, "SLA_TRACKER", t.getId(), "SLA_BREACHED",
                        "{\"instanceId\":\"" + t.getInstanceId() + "\",\"taskId\":\"" + t.getTaskId() + "\"}");
            } else if (t.getStatus() == SlaStatus.ACTIVE && !atTime.isBefore(t.getReminderAt())) {
                t.markReminded(atTime);
                trackerRepo.save(t);
                notificationService.recordOutboxEvent(
                        tenantId, "SLA_TRACKER", t.getId(), "SLA_REMINDER",
                        "{\"instanceId\":\"" + t.getInstanceId() + "\",\"taskId\":\"" + t.getTaskId() + "\"}");
            }
        }
        return trackerRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<SlaTracker> listTrackers(UUID tenantId) {
        return trackerRepo.findAllByTenantId(tenantId);
    }
}
