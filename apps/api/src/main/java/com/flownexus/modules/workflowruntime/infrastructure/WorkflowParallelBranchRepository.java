package com.flownexus.modules.workflowruntime.infrastructure;

import com.flownexus.modules.workflowruntime.domain.BranchStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowParallelBranch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowParallelBranchRepository extends JpaRepository<WorkflowParallelBranch, UUID> {

    List<WorkflowParallelBranch> findAllByInstanceIdAndTenantId(UUID instanceId, UUID tenantId);

    List<WorkflowParallelBranch> findAllByInstanceIdAndSplitPhaseIdAndTenantId(
            UUID instanceId, UUID splitPhaseId, UUID tenantId);

    Optional<WorkflowParallelBranch> findByInstanceIdAndBranchIdAndTenantId(
            UUID instanceId, String branchId, UUID tenantId);

    long countByInstanceIdAndSplitPhaseIdAndTenantIdAndStatus(
            UUID instanceId, UUID splitPhaseId, UUID tenantId, BranchStatus status);
}
