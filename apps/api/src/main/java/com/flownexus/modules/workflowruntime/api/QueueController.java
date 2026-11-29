package com.flownexus.modules.workflowruntime.api;

import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/queues/tasks")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class QueueController {

    private final WorkflowRuntimeService runtimeService;

    public QueueController(WorkflowRuntimeService runtimeService) {
        this.runtimeService = runtimeService;
    }

    @GetMapping
    public ResponseEntity<List<WorkflowTask>> listQueued(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) String roleCode) {
        return ResponseEntity.ok(runtimeService.listQueuedTasks(principal.tenantId(), departmentId, roleCode));
    }

    @PostMapping("/{taskId}/claim")
    public ResponseEntity<WorkflowTask> claim(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID taskId) {
        String primaryRole = principal.roles().stream().findFirst().orElse("EMPLOYEE");
        return ResponseEntity.ok(runtimeService.claimTask(
                principal.tenantId(), principal.organizationId(), taskId, principal.actorId(), primaryRole));
    }

    @PostMapping("/{taskId}/reassign")
    public ResponseEntity<WorkflowTask> reassign(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID taskId,
            @RequestBody ReassignRequest req) {
        return ResponseEntity.ok(runtimeService.reassignTask(
                principal.tenantId(), principal.organizationId(), taskId,
                principal.actorId(), principal.roles(), req.newAssigneeId()));
    }

    public record ReassignRequest(UUID newAssigneeId) {}
}
