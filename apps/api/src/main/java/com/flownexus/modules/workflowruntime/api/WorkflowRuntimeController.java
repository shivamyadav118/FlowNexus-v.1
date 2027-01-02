package com.flownexus.modules.workflowruntime.api;

import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstanceHistory;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/instances")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class WorkflowRuntimeController {

        private final WorkflowRuntimeService service;

        public WorkflowRuntimeController(WorkflowRuntimeService service) {
                this.service = service;
        }

        @PostMapping
        public ResponseEntity<WorkflowInstance> createDraft(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @RequestBody CreateInstanceDraftRequest req) {
                WorkflowInstance created = service.createDraft(
                                principal.tenantId(),
                                principal.organizationId(),
                                req.workflowDefinitionId(),
                                principal.actorId(),
                                req.formDataJson());
                return ResponseEntity.status(HttpStatus.CREATED).body(created);
        }

        @PutMapping("/{id}/draft")
        public ResponseEntity<WorkflowInstance> updateDraft(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @RequestBody UpdateInstanceDraftRequest req) {
                return ResponseEntity.ok(service.updateDraft(
                                principal.tenantId(), id, principal.actorId(), req.formDataJson()));
        }

        @PostMapping("/{id}/submit")
        public ResponseEntity<WorkflowInstance> submit(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
                        @RequestBody(required = false) SubmitRequest req) {
                String key = headerKey != null ? headerKey : (req != null ? req.idempotencyKey() : null);
                return ResponseEntity.ok(service.submit(
                                principal.tenantId(), principal.organizationId(), id,
                                principal.actorId(), primaryRole(principal), key));
        }

        @GetMapping
        public ResponseEntity<List<WorkflowInstance>> list(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal) {
                return ResponseEntity.ok(service.listInstances(
                                principal.tenantId(), principal.actorId(), principal.roles()));
        }

        @GetMapping("/{id}")
        public ResponseEntity<WorkflowInstance> get(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id) {
                return ResponseEntity.ok(service.getInstance(
                                principal.tenantId(), id, principal.actorId(), principal.roles()));
        }

        @GetMapping("/{id}/tasks")
        public ResponseEntity<List<WorkflowTask>> listTasks(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id) {
                return ResponseEntity.ok(service.listTasks(
                                principal.tenantId(), id, principal.actorId(), principal.roles()));
        }

        @GetMapping("/{id}/history")
        public ResponseEntity<List<WorkflowInstanceHistory>> listHistory(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id) {
                return ResponseEntity.ok(service.listHistory(
                                principal.tenantId(), id, principal.actorId(), principal.roles()));
        }

        @PostMapping("/{id}/tasks/{taskId}/approve")
        public ResponseEntity<WorkflowInstance> approveTask(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @PathVariable UUID taskId,
                        @RequestBody(required = false) ApproveRequest req) {
                String comment = req != null ? req.comment() : null;
                return ResponseEntity.ok(service.approveTask(
                                principal.tenantId(), principal.organizationId(), id, taskId,
                                principal.actorId(), principal.roles(), comment));
        }

        @PostMapping("/{id}/tasks/{taskId}/reject")
        public ResponseEntity<WorkflowInstance> rejectTask(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @PathVariable UUID taskId,
                        @RequestBody RejectRequest req) {
                return ResponseEntity.ok(service.rejectTask(
                                principal.tenantId(), principal.organizationId(), id, taskId,
                                principal.actorId(), principal.roles(),
                                req.reasonCode(), req.explanation()));
        }

        @PostMapping("/{id}/tasks/{taskId}/send-back")
        public ResponseEntity<WorkflowInstance> sendBackTask(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @PathVariable UUID taskId,
                        @RequestBody SendBackRequest req) {
                return ResponseEntity.ok(service.sendBackTask(
                                principal.tenantId(), principal.organizationId(), id, taskId,
                                principal.actorId(), principal.roles(),
                                req.sentBackFieldsJson(), req.comment()));
        }

        @PostMapping("/{id}/resubmit")
        public ResponseEntity<WorkflowInstance> resubmit(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @RequestBody(required = false) ResubmitRequest req) {
                String formData = req != null ? req.formDataJson() : null;
                return ResponseEntity.ok(service.resubmit(
                                principal.tenantId(), principal.organizationId(), id,
                                principal.actorId(), primaryRole(principal), formData));
        }

        @PostMapping("/{id}/cancel")
        public ResponseEntity<WorkflowInstance> cancel(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @RequestBody CancelRequest req) {
                return ResponseEntity.ok(service.cancelInstance(
                                principal.tenantId(), principal.organizationId(), id,
                                principal.actorId(), principal.roles(),
                                req.category(), req.explanation()));
        }

        @PostMapping("/{id}/retry-operation")
        public ResponseEntity<WorkflowInstance> retryOperation(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id) {
                WorkflowInstance instance = service.getInstance(
                                principal.tenantId(), id, principal.actorId(), principal.roles());
                return ResponseEntity.ok(service.retryOperationNode(
                                principal.tenantId(), instance.getId(), principal.actorId()));
        }

        @GetMapping("/paused")
        @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
        public ResponseEntity<List<WorkflowInstance>> listPaused(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal) {
                return ResponseEntity.ok(service.listPausedInstances(principal.tenantId()));
        }

        @PostMapping("/{id}/resolve-suspension")
        @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
        public ResponseEntity<WorkflowInstance> resolveSuspension(
                        @AuthenticationPrincipal AuthenticatedPrincipal principal,
                        @PathVariable UUID id,
                        @RequestBody ResolveSuspensionRequest req) {
                return ResponseEntity.ok(service.resolvePausedInstance(
                                principal.tenantId(), principal.organizationId(), id,
                                principal.actorId(), req.resolution()));
        }

        private String primaryRole(AuthenticatedPrincipal principal) {
                return principal.roles().stream().findFirst().orElse("EMPLOYEE");
        }

        public record CreateInstanceDraftRequest(UUID workflowDefinitionId, String formDataJson) {
        }

        public record UpdateInstanceDraftRequest(String formDataJson) {
        }

        public record SubmitRequest(String idempotencyKey) {
        }

        public record ApproveRequest(String comment) {
        }

        public record RejectRequest(String reasonCode, String explanation) {
        }

        public record SendBackRequest(String sentBackFieldsJson, String comment) {
        }

        public record ResubmitRequest(String formDataJson) {
        }

        public record CancelRequest(String category, String explanation) {
        }

        public record ResolveSuspensionRequest(String resolution) {
        }
}
