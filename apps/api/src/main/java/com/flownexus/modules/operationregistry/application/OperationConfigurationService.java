package com.flownexus.modules.operationregistry.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.modules.operationregistry.infrastructure.BusinessOperationConfigRepository;
import com.flownexus.sharedkernel.operations.ApprovalRequirement;
import com.flownexus.sharedkernel.operations.BusinessOperationDescriptor;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.OrganizationStatusPort;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;

/**
 * Concurrency-safe tenant configuration management preserving DEFAULT_DISABLED policy (R2).
 */
@Service
public class OperationConfigurationService {

    private final OperationRegistryCatalog catalog;
    private final BusinessOperationConfigRepository configRepo;
    private final OperationSchemaValidator schemaValidator;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final OrganizationStatusPort organizationStatusPort;
    private final AuditService auditService;
    private final TransactionTemplate txTemplate;

    public OperationConfigurationService(
            OperationRegistryCatalog catalog,
            BusinessOperationConfigRepository configRepo,
            OperationSchemaValidator schemaValidator,
            AuthorizationEvaluator authorizationEvaluator,
            OrganizationStatusPort organizationStatusPort,
            AuditService auditService,
            TransactionTemplate txTemplate
    ) {
        this.catalog = catalog;
        this.configRepo = configRepo;
        this.schemaValidator = schemaValidator;
        this.authorizationEvaluator = authorizationEvaluator;
        this.organizationStatusPort = organizationStatusPort;
        this.auditService = auditService;
        this.txTemplate = txTemplate;
    }

    public BusinessOperationConfig configure(
            AuthenticatedPrincipal actor,
            String operationCode,
            boolean enabled,
            ApprovalRequirement approvalOverride,
            Integer pinnedContractVersion,
            Map<String, Object> configParams
    ) {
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

        BusinessOperationDescriptor desc = catalog.requireHandler(operationCode).descriptor();
        String serializedConfig = (configParams == null || configParams.isEmpty())
                ? null
                : schemaValidator.serializeJson(configParams);

        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return txTemplate.execute(status -> upsertInTransaction(
                        actor, desc, enabled, approvalOverride, pinnedContractVersion, serializedConfig));
            } catch (DataIntegrityViolationException ex) {
                if (attempt == 2) {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Unable to configure operation " + desc.operationCode());
    }

    private BusinessOperationConfig upsertInTransaction(
            AuthenticatedPrincipal actor,
            BusinessOperationDescriptor desc,
            boolean enabled,
            ApprovalRequirement approvalOverride,
            Integer pinnedContractVersion,
            String serializedConfig
    ) {
        Instant now = Instant.now();
        BusinessOperationConfig config = configRepo
                .findByTenantIdAndOperationCodeForUpdate(actor.tenantId(), desc.operationCode())
                .orElseGet(() -> new BusinessOperationConfig(
                        actor.tenantId(), actor.organizationId(), desc.operationCode(), now));

        config.applyUpdate(
                enabled,
                desc.approvalRequirement(),
                approvalOverride,
                pinnedContractVersion,
                desc.contractVersion(),
                serializedConfig,
                actor.actorId(),
                now
        );
        BusinessOperationConfig saved = configRepo.saveAndFlush(config);

        auditService.recordTenantEvent(
                actor.tenantId(),
                actor.organizationId(),
                actor.actorId(),
                primaryRole(actor),
                "BusinessOperationConfig",
                desc.operationCode(),
                "OPERATION_CONFIG_UPDATED",
                "OPERATION_REGISTRY_API",
                "enabled=" + enabled + ",approvalOverride=" + approvalOverride
        );
        return saved;
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles() == null || actor.roles().isEmpty()
                ? RoleConstants.TENANT_ORG_ADMIN
                : actor.roles().iterator().next();
    }
}
