package com.flownexus.modules.operationregistry.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.modules.operationregistry.domain.BusinessOperationExecution;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationConfigRepository;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationExecutionRepository;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.*;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Validated, scope-authorized, idempotency-protected Business Operation execution service (R2/R3).
 * Always revalidates tenant status, enabled config, authorization, and schema before handler invocation.
 */
@Service
public class OperationExecutionService {

    private final OperationRegistryCatalog catalog;
    private final BusinessOperationConfigRepository configRepo;
    private final BusinessOperationExecutionRepository executionRepo;
    private final OperationSchemaValidator schemaValidator;
    private final OperationTargetFactory targetFactory;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final OrganizationStatusPort organizationStatusPort;
    private final AuditService auditService;
    private final TransactionTemplate txTemplate;
    private final boolean operationsEnabled;

    public OperationExecutionService(
            OperationRegistryCatalog catalog,
            BusinessOperationConfigRepository configRepo,
            BusinessOperationExecutionRepository executionRepo,
            OperationSchemaValidator schemaValidator,
            OperationTargetFactory targetFactory,
            AuthorizationEvaluator authorizationEvaluator,
            OrganizationStatusPort organizationStatusPort,
            AuditService auditService,
            TransactionTemplate txTemplate,
            @Value("${flownexus.operations.enabled:true}") boolean operationsEnabled
    ) {
        this.catalog = catalog;
        this.configRepo = configRepo;
        this.executionRepo = executionRepo;
        this.schemaValidator = schemaValidator;
        this.targetFactory = targetFactory;
        this.authorizationEvaluator = authorizationEvaluator;
        this.organizationStatusPort = organizationStatusPort;
        this.auditService = auditService;
        this.txTemplate = txTemplate;
        this.operationsEnabled = operationsEnabled;
    }

    public ExecutionOutcome executeSync(
            AuthenticatedPrincipal actor,
            String operationCode,
            Map<String, Object> rawInput,
            String idempotencyKey
    ) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new AccessDeniedException("Tenant authentication required");
        }
        return executeInternal(
                actor,
                OperationExecutionIdentities.directRequest(actor.actorId()),
                operationCode,
                null,
                rawInput,
                idempotencyKey,
                false,
                "OPERATION_REGISTRY_API"
        );
    }

    /**
     * Workflow-invoked execution path enforcing original initiator identity authorization,
     * active tenant and enabled operation checks, strict READ_ONLY enforcement, pinned contract matching,
     * and separate requester/approver/system execution identities.
     */
    public ExecutionOutcome executeForWorkflow(
            AuthenticatedPrincipal initiatorPrincipal,
            OperationExecutionIdentities identities,
            String operationCode,
            int expectedContractVersion,
            Map<String, Object> rawInput,
            String idempotencyKey
    ) {
        if (initiatorPrincipal == null || !initiatorPrincipal.isTenant() || initiatorPrincipal.tenantId() == null) {
            throw new AccessDeniedException("Workflow initiator tenant authentication required");
        }
        if (identities == null) {
            throw new IllegalArgumentException("OperationExecutionIdentities is required");
        }
        return executeInternal(
                initiatorPrincipal,
                identities,
                operationCode,
                expectedContractVersion,
                rawInput,
                idempotencyKey,
                true,
                "WORKFLOW_ENGINE"
        );
    }

    private ExecutionOutcome executeInternal(
            AuthenticatedPrincipal initiatorPrincipal,
            OperationExecutionIdentities identities,
            String operationCode,
            Integer expectedContractVersion,
            Map<String, Object> rawInput,
            String idempotencyKey,
            boolean checkInExplicitTenantContext,
            String auditSource
    ) {
        if (!operationsEnabled) {
            throw new IllegalStateException("Business Operation execution is temporarily disabled by platform config");
        }
        if (!organizationStatusPort.isOrganizationActive(initiatorPrincipal.tenantId())) {
            throw new IllegalStateException("Organization is not active");
        }

        BusinessOperationHandler handler = catalog.requireHandler(operationCode);
        BusinessOperationDescriptor desc = handler.descriptor();
        if (expectedContractVersion != null && desc.contractVersion() != expectedContractVersion) {
            throw new IllegalStateException(
                    "Operation contract version mismatch for " + desc.operationCode()
                            + ": expected v" + expectedContractVersion + ", registered v" + desc.contractVersion());
        }
        ResourceTargetDescriptor target = targetFactory.resolveTarget(initiatorPrincipal, desc);

        // Enforce permission and exact-ID scope before revealing config state or running validation
        if (checkInExplicitTenantContext) {
            authorizationEvaluator.requireAccessInTenant(
                    initiatorPrincipal.tenantId(), initiatorPrincipal, desc.requiredPermission(), target);
        } else {
            authorizationEvaluator.requireAccess(initiatorPrincipal, desc.requiredPermission(), target);
        }

        BusinessOperationConfig config = configRepo
                .findByTenantIdAndOperationCode(initiatorPrincipal.tenantId(), desc.operationCode())
                .filter(BusinessOperationConfig::isEnabled)
                .orElseThrow(() -> new IllegalStateException(
                        "Operation " + desc.operationCode() + " is not enabled for this organization"));

        if (config.getPinnedContractVersion() != null
                && !config.getPinnedContractVersion().equals(desc.contractVersion())) {
            throw new IllegalStateException(
                    "Operation " + desc.operationCode() + " is pinned to contract version "
                            + config.getPinnedContractVersion() + " which does not match registered v"
                            + desc.contractVersion());
        }

        ApprovalRequirement effectiveApproval = config.effectiveApprovalRequirement(desc.approvalRequirement());
        if (desc.executionMode() == OperationExecutionMode.APPROVAL_GATED
                || effectiveApproval == ApprovalRequirement.MANDATORY) {
            throw new IllegalStateException(
                    "Operation " + desc.operationCode() + " requires human approval workflow and cannot run directly");
        }
        if (desc.executionMode() != OperationExecutionMode.READ_ONLY) {
            throw new IllegalStateException(
                    "Write operation execution is disabled in current phase: " + desc.operationCode());
        }

        Map<String, Object> normalizedInput = schemaValidator.validateAndNormalizeInput(desc.inputSchema(), rawInput);
        String cleanKey = normalizeIdempotencyKey(desc, idempotencyKey);
        String payloadSha256 = schemaValidator.computeCanonicalSha256(normalizedInput);

        if (cleanKey != null) {
            Optional<BusinessOperationExecution> replay = checkExistingIdempotentReceipt(
                    initiatorPrincipal.tenantId(), desc.operationCode(), cleanKey, payloadSha256);
            if (replay.isPresent()) {
                return toReplayOutcome(replay.get(), initiatorPrincipal, auditSource);
            }
        }

        Map<String, Object> tenantConfigMap = schemaValidator.parseJsonObject(config.getConfigJson());
        OperationExecutionContext ctx = new OperationExecutionContext(
                initiatorPrincipal.tenantId(),
                initiatorPrincipal.organizationId(),
                identities,
                initiatorPrincipal,
                desc.operationCode(),
                desc.contractVersion(),
                target,
                normalizedInput,
                tenantConfigMap,
                cleanKey,
                MDC.get("correlationId")
        );

        OperationExecutionResult handlerResult = handler.execute(ctx);
        Map<String, Object> sanitizedOutput = handlerResult.success()
                ? schemaValidator.sanitizeOutput(desc.outputSchema(), handlerResult.output())
                : Map.of();

        return persistAndAudit(initiatorPrincipal, identities, desc, cleanKey, payloadSha256,
                handlerResult, sanitizedOutput, auditSource);
    }

    private ExecutionOutcome persistAndAudit(
            AuthenticatedPrincipal actor,
            OperationExecutionIdentities identities,
            BusinessOperationDescriptor desc,
            String cleanKey,
            String payloadSha256,
            OperationExecutionResult handlerResult,
            Map<String, Object> sanitizedOutput,
            String auditSource
    ) {
        String outputJson = handlerResult.success() ? schemaValidator.serializeJson(sanitizedOutput) : null;
        try {
            BusinessOperationExecution saved = txTemplate.execute(status -> {
                BusinessOperationExecution exec = executionRepo.saveAndFlush(new BusinessOperationExecution(
                        actor.tenantId(),
                        actor.organizationId(),
                        desc.operationCode(),
                        desc.contractVersion(),
                        identities.requesterId(),
                        identities.approverId(),
                        identities.systemExecutorId(),
                        cleanKey,
                        payloadSha256,
                        handlerResult.success() ? "SUCCEEDED" : "FAILED",
                        outputJson,
                        handlerResult.errorCode(),
                        handlerResult.errorMessage(),
                        MDC.get("correlationId"),
                        Instant.now()
                ));
                auditService.recordTenantEvent(
                        actor.tenantId(),
                        actor.organizationId(),
                        actor.actorId(),
                        primaryRole(actor),
                        "BusinessOperation",
                        desc.operationCode(),
                        handlerResult.success() ? "OPERATION_EXECUTED" : "OPERATION_EXECUTION_FAILED",
                        auditSource,
                        "executionId=" + exec.getId()
                );
                return exec;
            });
            return new ExecutionOutcome(
                    saved.getId(),
                    desc.operationCode(),
                    desc.contractVersion(),
                    handlerResult.success(),
                    false,
                    handlerResult.errorCode(),
                    handlerResult.errorMessage(),
                    sanitizedOutput,
                    saved.getCompletedAt()
            );
        } catch (DataIntegrityViolationException ex) {
            if (cleanKey != null) {
                Optional<BusinessOperationExecution> existing = checkExistingIdempotentReceipt(
                        actor.tenantId(), desc.operationCode(), cleanKey, payloadSha256);
                if (existing.isPresent()) {
                    return toReplayOutcome(existing.get(), actor, auditSource);
                }
            }
            throw ex;
        }
    }

    private Optional<BusinessOperationExecution> checkExistingIdempotentReceipt(
            UUID tenantId, String operationCode, String cleanKey, String payloadSha256) {
        Optional<BusinessOperationExecution> existingOpt =
                executionRepo.findByTenantIdAndOperationCodeAndIdempotencyKey(tenantId, operationCode, cleanKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        BusinessOperationExecution existing = existingOpt.get();
        if (!payloadSha256.equals(existing.getPayloadSha256())) {
            throw new IllegalStateException(
                    "Idempotency-Key conflict: already used with a different request payload");
        }
        return Optional.of(existing);
    }

    private ExecutionOutcome toReplayOutcome(
            BusinessOperationExecution existing,
            AuthenticatedPrincipal actor,
            String auditSource
    ) {
        Map<String, Object> parsedOutput = schemaValidator.parseJsonObject(existing.getOutputJson());
        txTemplate.executeWithoutResult(status -> auditService.recordTenantEvent(
                actor.tenantId(),
                actor.organizationId(),
                actor.actorId(),
                primaryRole(actor),
                "BusinessOperation",
                existing.getOperationCode(),
                "OPERATION_IDEMPOTENT_REPLAY",
                auditSource,
                "executionId=" + existing.getId()
        ));
        return new ExecutionOutcome(
                existing.getId(),
                existing.getOperationCode(),
                existing.getContractVersion(),
                "SUCCEEDED".equals(existing.getStatus()),
                true,
                existing.getErrorCode(),
                existing.getErrorMessage(),
                parsedOutput,
                existing.getCompletedAt()
        );
    }

    private static String normalizeIdempotencyKey(BusinessOperationDescriptor desc, String rawKey) {
        String clean = (rawKey == null || rawKey.isBlank()) ? null : rawKey.trim();
        if (clean != null && clean.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key length must not exceed 128 characters");
        }
        if (clean == null && (desc.idempotencyPolicy() == IdempotencyPolicy.KEY_MANDATORY
                || (desc.idempotencyPolicy() == IdempotencyPolicy.KEY_REQUIRED_FOR_WRITE
                && desc.executionMode() != OperationExecutionMode.READ_ONLY))) {
            throw new IllegalArgumentException("Idempotency-Key header is required for " + desc.operationCode());
        }
        return clean;
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles() == null || actor.roles().isEmpty()
                ? RoleConstants.TENANT_EMPLOYEE
                : actor.roles().iterator().next();
    }

    public record ExecutionOutcome(
            UUID executionId,
            String operationCode,
            int contractVersion,
            boolean success,
            boolean replayed,
            String errorCode,
            String errorMessage,
            Map<String, Object> output,
            Instant completedAt
    ) {}
}
