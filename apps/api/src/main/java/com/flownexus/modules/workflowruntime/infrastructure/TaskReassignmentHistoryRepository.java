package com.flownexus.modules.workflowruntime.infrastructure;

import com.flownexus.modules.workflowruntime.domain.TaskReassignmentHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TaskReassignmentHistoryRepository extends JpaRepository<TaskReassignmentHistory, UUID> {
    List<TaskReassignmentHistory> findByTenantIdAndTaskIdOrderByCreatedAtDesc(UUID tenantId, UUID taskId);
}
