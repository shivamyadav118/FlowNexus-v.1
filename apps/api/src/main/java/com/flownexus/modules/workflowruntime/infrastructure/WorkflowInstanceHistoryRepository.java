package com.flownexus.modules.workflowruntime.infrastructure;

import com.flownexus.modules.workflowruntime.domain.WorkflowInstanceHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WorkflowInstanceHistoryRepository extends JpaRepository<WorkflowInstanceHistory, UUID> {

    List<WorkflowInstanceHistory> findAllByInstanceIdAndTenantIdOrderByCreatedAtAsc(UUID instanceId, UUID tenantId);
}
