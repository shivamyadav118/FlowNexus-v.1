package com.flownexus.modules.workflowruntime.infrastructure;

import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, UUID> {

        Optional<WorkflowInstance> findByIdAndTenantId(UUID id, UUID tenantId);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("SELECT i FROM WorkflowInstance i WHERE i.id = :id AND i.tenantId = :tenantId")
        Optional<WorkflowInstance> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

        Optional<WorkflowInstance> findByTenantIdAndRequesterIdAndIdempotencyKey(
                        UUID tenantId, UUID requesterId, String idempotencyKey);

        List<WorkflowInstance> findAllByTenantId(UUID tenantId);

        List<WorkflowInstance> findAllByTenantIdAndRequesterId(UUID tenantId, UUID requesterId);

        List<WorkflowInstance> findAllByTenantIdAndStatus(UUID tenantId, InstanceStatus status);

        /**
         * Returns distinct instances that are either requested by the manager or have
         * at least one task
         * targeting the given department. Used for dept-manager scoped visibility.
         */
        @Query("""
                        SELECT DISTINCT i FROM WorkflowInstance i
                          LEFT JOIN WorkflowTask t ON t.instanceId = i.id
                         WHERE i.tenantId = :tenantId
                           AND (i.requesterId = :requesterId OR t.targetDepartmentId = :departmentId)
                        """)
        List<WorkflowInstance> findAllVisibleToDeptManager(
                        @Param("tenantId") UUID tenantId,
                        @Param("requesterId") UUID requesterId,
                        @Param("departmentId") UUID departmentId);
}
