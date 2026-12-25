package com.flownexus.modules.workflowruntime.infrastructure;

import com.flownexus.modules.workflowruntime.domain.TaskStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowTaskRepository extends JpaRepository<WorkflowTask, UUID> {

    Optional<WorkflowTask> findByIdAndTenantId(UUID id, UUID tenantId);

    List<WorkflowTask> findAllByInstanceIdAndTenantId(UUID instanceId, UUID tenantId);

    List<WorkflowTask> findAllByTenantId(UUID tenantId);

    List<WorkflowTask> findAllByTenantIdAndStatus(UUID tenantId, TaskStatus status);

    List<WorkflowTask> findAllByTenantIdAndStatusAndTargetDepartmentId(
            UUID tenantId, TaskStatus status, UUID targetDepartmentId);

    List<WorkflowTask> findAllByTenantIdAndStatusAndTargetRoleCode(
            UUID tenantId, TaskStatus status, String targetRoleCode);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE WorkflowTask t
               SET t.status = com.flownexus.modules.workflowruntime.domain.TaskStatus.CLAIMED,
                   t.assigneeId = :actorId,
                   t.claimedAt = :now,
                   t.updatedAt = :now
             WHERE t.id = :taskId
               AND t.tenantId = :tenantId
               AND t.status = com.flownexus.modules.workflowruntime.domain.TaskStatus.QUEUED
            """)
    int claimQueuedTask(@Param("taskId") UUID taskId,
                        @Param("tenantId") UUID tenantId,
                        @Param("actorId") UUID actorId,
                        @Param("now") Instant now);
}
