package com.flownexus.modules.operationregistry.application;

import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationConfigRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.OrganizationStatusPort;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Immutable code-owned Business Operation Catalog and separated Admin vs. AI/Employee discovery views (R1/R2).
 */
@Service
public class OperationRegistryCatalog implements OperationCatalogPort {

    private final Map<String, BusinessOperationHandler> handlersByCode;
    private final BusinessOperationConfigRepository configRepo;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final OrganizationStatusPort organizationStatusPort;
    private final OperationTargetFactory targetFactory;

    public OperationRegistryCatalog(
            List<BusinessOperationHandler> handlers,
            BusinessOperationConfigRepository configRepo,
            AuthorizationEvaluator authorizationEvaluator,
            OrganizationStatusPort organizationStatusPort,
            OperationTargetFactory targetFactory
    ) {
        this.handlersByCode = validateAndIndexHandlers(handlers);
        this.configRepo = configRepo;
        this.authorizationEvaluator = authorizationEvaluator;
        this.organizationStatusPort = organizationStatusPort;
        this.targetFactory = targetFactory;
    }

    /**
     * Startup validation enforcing unique operation codes and valid contract metadata (R1).
     */
    public static Map<String, BusinessOperationHandler> validateAndIndexHandlers(List<BusinessOperationHandler> handlers) {
        Map<String, BusinessOperationHandler> index = new LinkedHashMap<>();
        if (handlers == null) {
            return Collections.unmodifiableMap(index);
        }
        for (BusinessOperationHandler handler : handlers) {
            if (handler == null) {
                throw new IllegalStateException("Null BusinessOperationHandler registered");
            }
            BusinessOperationDescriptor desc = handler.descriptor();
            if (desc == null) {
                throw new IllegalStateException(
                        "BusinessOperationHandler " + handler.getClass().getName() + " returned null descriptor");
            }
            validateSchemaDefinitions(desc);
            BusinessOperationHandler prev = index.putIfAbsent(desc.operationCode(), handler);
            if (prev != null) {
                throw new IllegalStateException(
                        "Duplicate BusinessOperationDescriptor operationCode registered: " + desc.operationCode());
            }
        }
        return Collections.unmodifiableMap(index);
    }

    private static void validateSchemaDefinitions(BusinessOperationDescriptor desc) {
        validateContractSchema(desc.operationCode(), "inputSchema", desc.inputSchema());
        validateContractSchema(desc.operationCode(), "outputSchema", desc.outputSchema());
    }

    private static void validateContractSchema(String opCode, String schemaRole, OperationContractSchema schema) {
        Set<String> declaredNames = new LinkedHashSet<>();
        for (OperationFieldRule rule : schema.fields()) {
            if (!declaredNames.add(rule.name())) {
                throw new IllegalStateException(
                        "Duplicate field rule '" + rule.name() + "' in " + schemaRole + " for " + opCode);
            }
            if (rule.pattern() != null) {
                try {
                    Pattern.compile(rule.pattern());
                } catch (Exception ex) {
                    throw new IllegalStateException(
                            "Invalid regex pattern in " + schemaRole + " field '" + rule.name() + "' for " + opCode, ex);
                }
            }
        }
        for (List<String> group : schema.requireAtLeastOneOf()) {
            if (group.isEmpty() || !declaredNames.containsAll(group)) {
                throw new IllegalStateException(
                        "requireAtLeastOneOf references undeclared field in " + schemaRole + " for " + opCode);
            }
        }
    }

    public BusinessOperationHandler requireHandler(String operationCode) {
        if (operationCode == null || operationCode.isBlank()) {
            throw new ResourceNotFoundException("Operation not found");
        }
        BusinessOperationHandler handler = handlersByCode.get(operationCode.trim());
        if (handler == null) {
            throw new ResourceNotFoundException("Registered operation not found: " + operationCode);
        }
        return handler;
    }

    /**
     * Admin Catalog: returns ALL code-registered operations (including DEFAULT_DISABLED entries)
     * strictly for callers authorized with OPERATION_CONFIG_MANAGE in an active tenant.
     */
    @Transactional(readOnly = true)
    public List<AdminOperationCatalogEntry> listAdminCatalog(AuthenticatedPrincipal actor) {
        requireActiveAdminCatalogAccess(actor);
        Map<String, BusinessOperationConfig> configs = loadConfigMap(actor.tenantId());
        return handlersByCode.values().stream()
                .map(h -> toAdminEntry(h.descriptor(), configs.get(h.descriptor().operationCode())))
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminOperationCatalogEntry getAdminOperation(AuthenticatedPrincipal actor, String operationCode) {
        requireActiveAdminCatalogAccess(actor);
        BusinessOperationDescriptor desc = requireHandler(operationCode).descriptor();
        BusinessOperationConfig cfg = configRepo.findByTenantIdAndOperationCode(actor.tenantId(), desc.operationCode())
                .orElse(null);
        return toAdminEntry(desc, cfg);
    }

    /**
     * AI / Employee Catalog (OperationCatalogPort):
     * Exposes ONLY operations that are BOTH enabled for the tenant AND authorized for the caller.
     */
    @Override
    @Transactional(readOnly = true)
    public List<OperationSummary> listEnabledAndAuthorized(AuthenticatedPrincipal actor) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            return List.of();
        }
        if (!organizationStatusPort.isOrganizationActive(actor.tenantId())) {
            return List.of();
        }
        List<BusinessOperationConfig> enabledConfigs = configRepo.findAllByTenantIdAndEnabledTrue(actor.tenantId());
        if (enabledConfigs.isEmpty()) {
            return List.of();
        }
        List<OperationSummary> result = new ArrayList<>();
        for (BusinessOperationConfig cfg : enabledConfigs) {
            BusinessOperationHandler handler = handlersByCode.get(cfg.getOperationCode());
            if (handler == null) {
                continue;
            }
            BusinessOperationDescriptor desc = handler.descriptor();
            ResourceTargetDescriptor target = targetFactory.resolveTarget(actor, desc);
            if (authorizationEvaluator.hasAccess(actor, desc.requiredPermission(), target)) {
                result.add(toSummary(desc, cfg));
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OperationSummary> findEnabledAndAuthorized(AuthenticatedPrincipal actor, String operationCode) {
        if (operationCode == null || operationCode.isBlank()) {
            return Optional.empty();
        }
        String code = operationCode.trim();
        return listEnabledAndAuthorized(actor).stream()
                .filter(op -> op.operationCode().equals(code))
                .findFirst();
    }

    private void requireActiveAdminCatalogAccess(AuthenticatedPrincipal actor) {
        if (actor == null || !actor.isTenant() || actor.tenantId() == null) {
            throw new org.springframework.security.access.AccessDeniedException("Tenant authentication required");
        }
        if (!organizationStatusPort.isOrganizationActive(actor.tenantId())) {
            throw new IllegalStateException("Organization is not active");
        }
        authorizationEvaluator.requireAccess(
                actor,
                "OPERATION_CONFIG_MANAGE",
                ResourceTargetDescriptor.forOrganization(actor.tenantId())
        );
    }

    private Map<String, BusinessOperationConfig> loadConfigMap(UUID tenantId) {
        Map<String, BusinessOperationConfig> map = new HashMap<>();
        for (BusinessOperationConfig c : configRepo.findAllByTenantId(tenantId)) {
            map.put(c.getOperationCode(), c);
        }
        return map;
    }

    private static AdminOperationCatalogEntry toAdminEntry(
            BusinessOperationDescriptor desc, BusinessOperationConfig cfg) {
        boolean enabled = cfg != null && cfg.isEnabled();
        ApprovalRequirement effectiveApproval = cfg != null
                ? cfg.effectiveApprovalRequirement(desc.approvalRequirement())
                : desc.approvalRequirement();
        return new AdminOperationCatalogEntry(
                desc.operationCode(),
                desc.moduleOwnership(),
                desc.displayName(),
                desc.description(),
                desc.contractVersion(),
                enabled,
                desc.executionMode(),
                desc.approvalRequirement(),
                effectiveApproval,
                cfg != null ? cfg.getApprovalOverride() : null,
                cfg != null ? cfg.getPinnedContractVersion() : null,
                desc.idempotencyPolicy(),
                desc.auditPolicy(),
                desc.requiredPermission(),
                desc.supportedScopes(),
                desc.inputSchema(),
                desc.outputSchema(),
                desc.declaredErrorCodes()
        );
    }

    private static OperationSummary toSummary(BusinessOperationDescriptor desc, BusinessOperationConfig cfg) {
        return new OperationSummary(
                desc.operationCode(),
                desc.moduleOwnership(),
                desc.displayName(),
                desc.description(),
                desc.contractVersion(),
                desc.executionMode(),
                cfg.effectiveApprovalRequirement(desc.approvalRequirement()),
                desc.idempotencyPolicy(),
                desc.requiredPermission(),
                desc.supportedScopes(),
                desc.inputSchema(),
                desc.outputSchema(),
                desc.declaredErrorCodes()
        );
    }

    public record AdminOperationCatalogEntry(
            String operationCode,
            String moduleOwnership,
            String displayName,
            String description,
            int contractVersion,
            boolean enabled,
            OperationExecutionMode executionMode,
            ApprovalRequirement baselineApprovalRequirement,
            ApprovalRequirement effectiveApprovalRequirement,
            ApprovalRequirement approvalOverride,
            Integer pinnedContractVersion,
            IdempotencyPolicy idempotencyPolicy,
            AuditPolicy auditPolicy,
            String requiredPermission,
            Set<com.flownexus.sharedkernel.security.ScopeType> supportedScopes,
            OperationContractSchema inputSchema,
            OperationContractSchema outputSchema,
            List<String> declaredErrorCodes
    ) {}
}
