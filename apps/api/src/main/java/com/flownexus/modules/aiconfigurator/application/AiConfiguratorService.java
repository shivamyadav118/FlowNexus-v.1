package com.flownexus.modules.aiconfigurator.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.aiconfigurator.domain.AiProposal;
import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import com.flownexus.modules.aiconfigurator.domain.AiProviderConfig;
import com.flownexus.modules.aiconfigurator.domain.AiUsageLog;
import com.flownexus.modules.aiconfigurator.domain.ProposalStatus;
import com.flownexus.modules.aiconfigurator.infrastructure.AiProposalRepository;
import com.flownexus.modules.aiconfigurator.infrastructure.AiProposalVersionRepository;
import com.flownexus.modules.aiconfigurator.infrastructure.AiProviderClient;
import com.flownexus.modules.aiconfigurator.infrastructure.AiProviderConfigRepository;
import com.flownexus.modules.aiconfigurator.infrastructure.AiUsageLogRepository;
import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.sharedkernel.ai.DashboardConfigPublicationPort;
import com.flownexus.sharedkernel.ai.OrganizationStructurePublicationPort;
import com.flownexus.sharedkernel.ai.RolePermissionPublicationPort;
import com.flownexus.sharedkernel.ai.WorkflowDefinitionPublicationPort;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.operations.OperationCatalogPort;
import com.flownexus.sharedkernel.operations.OperationSummary;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AiConfiguratorService {

    private final AiProposalRepository proposalRepo;
    private final AiProposalVersionRepository versionRepo;
    private final AiProviderConfigRepository providerConfigRepo;
    private final AiUsageLogRepository usageLogRepo;
    private final AiProviderClient aiProviderClient;
    private final DocumentIntelligenceService documentService;
    private final OrganizationStructurePublicationPort orgPubPort;
    private final WorkflowDefinitionPublicationPort wfPubPort;
    private final DashboardConfigPublicationPort dashPubPort;
    private final RolePermissionPublicationPort rolePubPort;
    private final OperationCatalogPort operationCatalogPort;
    private final GeminiOrchestrationService orchestrationService;
    private final FlowNexusKnowledgeService knowledgeService;
    private final CapabilityContextService capabilityContextService;
    private final BlueprintValidator blueprintValidator;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    @org.springframework.beans.factory.annotation.Autowired
    public AiConfiguratorService(
            AiProposalRepository proposalRepo,
            AiProposalVersionRepository versionRepo,
            AiProviderConfigRepository providerConfigRepo,
            AiUsageLogRepository usageLogRepo,
            AiProviderClient aiProviderClient,
            DocumentIntelligenceService documentService,
            OrganizationStructurePublicationPort orgPubPort,
            WorkflowDefinitionPublicationPort wfPubPort,
            DashboardConfigPublicationPort dashPubPort,
            RolePermissionPublicationPort rolePubPort,
            OperationCatalogPort operationCatalogPort,
            GeminiOrchestrationService orchestrationService,
            FlowNexusKnowledgeService knowledgeService,
            CapabilityContextService capabilityContextService,
            BlueprintValidator blueprintValidator,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.proposalRepo = proposalRepo;
        this.versionRepo = versionRepo;
        this.providerConfigRepo = providerConfigRepo;
        this.usageLogRepo = usageLogRepo;
        this.aiProviderClient = aiProviderClient;
        this.documentService = documentService;
        this.orgPubPort = orgPubPort;
        this.wfPubPort = wfPubPort;
        this.dashPubPort = dashPubPort;
        this.rolePubPort = rolePubPort;
        this.operationCatalogPort = operationCatalogPort;
        this.orchestrationService = orchestrationService;
        this.knowledgeService = knowledgeService;
        this.capabilityContextService = capabilityContextService;
        this.blueprintValidator = blueprintValidator;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    /**
     * AI-facing discovery: returns ONLY operations that are both tenant-enabled and authorized for the actor.
     */
    @Transactional(readOnly = true)
    public List<OperationSummary> listDiscoverableOperations(AuthenticatedPrincipal actor) {
        return operationCatalogPort == null ? List.of() : operationCatalogPort.listEnabledAndAuthorized(actor);
    }

    /**
     * Executes AI generation OUTSIDE any DB transaction (CR-15), then persists immutable v1 inside a short local ACID Tx.
     */
    public AiProposalVersion generateFromDocument(
            UUID tenantId, UUID organizationId, UUID documentId, String title, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        UploadedDocument doc = documentService.getDocument(tenantId, documentId);
        String knowledgeContext = knowledgeService.buildKnowledgeContext(tenantId, doc.getExtractedText(), documentId);
        String capabilityContext = capabilityContextService.formatCapabilityContext(actor);

        // External/AI call happens OUTSIDE DB transaction (CR-15)
        var outcome = orchestrationService.orchestrateOrganizationBlueprint(
                new GeminiOrchestrationService.OrchestrationRequest(
                        tenantId,
                        null,
                        "Extract organization structure, roles, communication handoffs, draft workflows, and dashboard widgets.",
                        doc.getExtractedText(),
                        knowledgeContext,
                        capabilityContext,
                        List.of()
                )
        );

        return persistGeneratedProposal(
                tenantId,
                organizationId,
                documentId,
                title != null && !title.isBlank() ? title.trim() : "Proposal from " + doc.getFileName(),
                outcome.result(),
                actor
        );
    }

    /**
     * Persists an immutable v1 proposal + usage log + audit event inside a short local ACID Tx.
     * Reused by both single-shot document generation and multi-turn AI conversations (CONF-01 / AI-WF-DEC-01).
     */
    public AiProposalVersion persistGeneratedProposal(
            UUID tenantId,
            UUID organizationId,
            UUID documentId,
            String proposalTitle,
            AiProviderClient.AiGenerationResult aiResult,
            AuthenticatedPrincipal actor
    ) {
        String validationReport = validateProposalJson(aiResult.structuredProposalJson(), actor);
        String cleanTitle = (proposalTitle == null || proposalTitle.isBlank())
                ? "AI Configuration Proposal"
                : proposalTitle.trim();

        return txTemplate.execute(status -> {
            AiProposal proposal = proposalRepo.save(new AiProposal(
                    tenantId, organizationId, documentId, cleanTitle, actor.actorId()
            ));
            AiProposalVersion v1 = versionRepo.save(new AiProposalVersion(
                    tenantId, proposal.getId(), 1, aiResult.structuredProposalJson(), validationReport, actor.actorId()
            ));
            usageLogRepo.save(new AiUsageLog(
                    tenantId, proposal.getId(), aiResult.providerCode(), aiResult.modelName(),
                    aiResult.promptTokens(), aiResult.completionTokens(), aiResult.estimatedCostUsd()
            ));
            auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                    "AiProposal", proposal.getId().toString(), "AI_PROPOSAL_GENERATED", "AI_CONFIG_API", "v1");
            return v1;
        });
    }

    /**
     * Creating an edited version supersedes previous non-published versions and invalidates prior approvals (CR-04).
     */
    @Transactional
    public AiProposalVersion createEditedVersion(
            UUID tenantId, UUID proposalId, String updatedProposalJson, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));

        List<AiProposalVersion> existing = versionRepo.findByTenantIdAndProposalIdOrderByVersionNumberDesc(tenantId, proposalId);
        for (AiProposalVersion v : existing) {
            if (v.getStatus() != ProposalStatus.PUBLISHED
                    && v.getStatus() != ProposalStatus.APPLIED
                    && v.getStatus() != ProposalStatus.SUPERSEDED) {
                v.markSuperseded();
                versionRepo.save(v);
            }
        }
        int nextVer = proposal.incrementVersion();
        proposalRepo.save(proposal);

        String validationReport = validateProposalJson(updatedProposalJson, actor);
        AiProposalVersion created = versionRepo.save(new AiProposalVersion(
                tenantId, proposalId, nextVer, updatedProposalJson, validationReport, actor.actorId()
        ));
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposal", proposalId.toString(), "AI_PROPOSAL_VERSION_CREATED", "AI_CONFIG_API", "v" + nextVer);
        return created;
    }

    @Transactional
    public AiProposalVersion validateVersion(UUID tenantId, UUID proposalId, int versionNumber, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        BlueprintValidator.ValidationResult result = blueprintValidator.validate(ver.getProposalJson(), actor);
        String reportJson = serializeValidation(result);
        ver.markValidated(reportJson, result.valid());
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(),
                result.valid() ? "AI_BLUEPRINT_VALIDATED" : "AI_BLUEPRINT_VALIDATION_FAILED",
                "AI_CONFIG_API", "v" + versionNumber);
        return saved;
    }

    @Transactional
    public AiProposalVersion submitForApproval(UUID tenantId, UUID proposalId, int versionNumber, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        BlueprintValidator.ValidationResult result = blueprintValidator.validate(ver.getProposalJson(), actor);
        if (!result.valid()) {
            throw new IllegalStateException("Blueprint failed validation: " + String.join("; ", result.errors()));
        }
        ver.markValidated(serializeValidation(result), true);
        ver.submitForApproval();
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(), "AI_BLUEPRINT_SUBMITTED", "AI_CONFIG_API", "v" + versionNumber);
        return saved;
    }

    @Transactional
    public AiProposalVersion applyVersion(
            UUID tenantId, UUID proposalId, int versionNumber, String idempotencyKey, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        String cleanIdemKey = null;
        if (idempotencyKey != null) {
            cleanIdemKey = idempotencyKey.trim();
            if (cleanIdemKey.isEmpty() || cleanIdemKey.length() > 128) {
                throw new IllegalArgumentException("INVALID_IDEMPOTENCY_KEY: Idempotency-Key must be 1-128 non-blank characters.");
            }
            var existing = versionRepo.findByTenantIdAndIdempotencyKey(tenantId, cleanIdemKey);
            if (existing.isPresent()) {
                AiProposalVersion prev = existing.get();
                if (!prev.getProposalId().equals(proposalId) || prev.getVersionNumber() != versionNumber) {
                    throw new IllegalStateException("IDEMPOTENCY_KEY_CONFLICT: Idempotency-Key already used for a different proposal version.");
                }
                return prev;
            }
        }
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        if (ver.getStatus() == ProposalStatus.APPLIED || ver.getStatus() == ProposalStatus.PUBLISHED) {
            return ver;
        }
        if (ver.getStatus() != ProposalStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED blueprint versions can be applied (CONF-01 / AI-WF-DEC-01).");
        }
        BlueprintValidator.ValidationResult result = blueprintValidator.validate(ver.getProposalJson(), actor);
        if (!result.valid()) {
            throw new IllegalStateException("Blueprint failed pre-application validation: " + String.join("; ", result.errors()));
        }

        publishViaGenericPorts(tenantId, proposal.getOrganizationId(), actor.actorId(), ver.getProposalJson());

        ver.markApplied(actor.actorId(), cleanIdemKey);
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(), "AI_BLUEPRINT_APPLIED", "AI_CONFIG_API", "v" + versionNumber);
        return saved;
    }

    @Transactional
    public AiProposalVersion approveVersion(UUID tenantId, UUID proposalId, int versionNumber, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        BlueprintValidator.ValidationResult result = blueprintValidator.validate(ver.getProposalJson(), actor);
        if (!result.valid()) {
            throw new IllegalStateException("Only valid blueprints can be approved: " + String.join("; ", result.errors()));
        }
        if (ver.getStatus() == ProposalStatus.PENDING_REVIEW || ver.getStatus() == ProposalStatus.AI_GENERATED) {
            ver.markValidated(serializeValidation(result), true);
        }
        ver.approve(actor.actorId());
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(), "AI_PROPOSAL_APPROVED", "AI_CONFIG_API", "v" + versionNumber);
        return saved;
    }

    @Transactional
    public AiProposalVersion rejectVersion(UUID tenantId, UUID proposalId, int versionNumber, String reason, AuthenticatedPrincipal actor) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        ver.reject(actor.actorId(), reason);
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(), "AI_PROPOSAL_REJECTED", "AI_CONFIG_API", reason);
        return saved;
    }

    @Transactional
    public AiProposalVersion publishVersion(
            UUID tenantId, UUID proposalId, int versionNumber, String idempotencyKey, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = versionRepo.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey.trim());
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        AiProposal proposal = proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        AiProposalVersion ver = versionRepo.findByTenantIdAndProposalIdAndVersionNumber(tenantId, proposalId, versionNumber)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal version not found"));

        if (ver.getStatus() != ProposalStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED proposal versions can be published (CONF-01 / AI-WF-DEC-01).");
        }
        if (hasBlockedReportingLines(ver.getProposalJson())) {
            throw new IllegalStateException("Publication blocked: OS-DEC-09 reporting hierarchy is deferred.");
        }

        publishViaGenericPorts(tenantId, proposal.getOrganizationId(), actor.actorId(), ver.getProposalJson());

        ver.markPublished(actor.actorId(), idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey.trim() : null);
        AiProposalVersion saved = versionRepo.save(ver);
        auditService.recordTenantEvent(tenantId, proposal.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "AiProposalVersion", saved.getId().toString(), "AI_PROPOSAL_PUBLISHED", "AI_CONFIG_API", "v" + versionNumber);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<AiProposal> listProposals(UUID tenantId) {
        return proposalRepo.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<AiProposalVersion> listVersions(UUID tenantId, UUID proposalId) {
        proposalRepo.findByIdAndTenantId(proposalId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AI Proposal not found"));
        return versionRepo.findByTenantIdAndProposalIdOrderByVersionNumberDesc(tenantId, proposalId);
    }

    @Transactional(readOnly = true)
    public List<AiUsageLog> listUsageLogs(UUID tenantId) {
        return usageLogRepo.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<AiUsageLog> listAllUsageLogsPlatform() {
        return usageLogRepo.findAll();
    }

    @Transactional(readOnly = true)
    public List<AiProviderConfig> listProviderConfigs() {
        return providerConfigRepo.findAll();
    }

    @Transactional
    public AiProviderConfig saveProviderConfig(String providerCode, String modelName, boolean enabled) {
        return providerConfigRepo.save(new AiProviderConfig(null, providerCode.trim().toUpperCase(), modelName.trim(), enabled));
    }

    private void publishViaGenericPorts(UUID tenantId, UUID organizationId, UUID actorId, String proposalJson) {
        try {
            JsonNode root = objectMapper.readTree(proposalJson);
            if (root.has("organizationStructure")) {
                var orgPayload = objectMapper.treeToValue(
                        root.get("organizationStructure"),
                        OrganizationStructurePublicationPort.OrgStructureProposalPayload.class
                );
                orgPubPort.publish(tenantId, organizationId, actorId, orgPayload);
            }
            if (root.has("roles") && root.get("roles").isArray() && rolePubPort != null) {
                List<RolePermissionPublicationPort.RoleSpec> roleSpecs = new ArrayList<>();
                for (JsonNode rNode : root.get("roles")) {
                    List<String> perms = new ArrayList<>();
                    if (rNode.has("recommendedPermissions") && rNode.get("recommendedPermissions").isArray()) {
                        for (JsonNode p : rNode.get("recommendedPermissions")) {
                            perms.add(p.asText());
                        }
                    }
                    roleSpecs.add(new RolePermissionPublicationPort.RoleSpec(
                            rNode.path("roleCode").asText(null),
                            rNode.path("name").asText(null),
                            rNode.path("rationale").asText(null),
                            perms
                    ));
                }
                rolePubPort.publishRoles(tenantId, organizationId, actorId, roleSpecs);
            }
            if (root.has("workflows") && root.get("workflows").isArray()) {
                for (JsonNode wfNode : root.get("workflows")) {
                    var wfPayload = objectMapper.treeToValue(wfNode, WorkflowDefinitionPublicationPort.WorkflowProposalPayload.class);
                    wfPubPort.publishDraft(tenantId, organizationId, actorId, wfPayload);
                }
            }
            if (root.has("dashboards") && root.get("dashboards").isArray()) {
                for (JsonNode dashNode : root.get("dashboards")) {
                    var dashPayload = objectMapper.treeToValue(dashNode, DashboardConfigPublicationPort.DashboardConfigProposalPayload.class);
                    dashPubPort.publish(tenantId, organizationId, actorId, dashPayload);
                }
            }
        } catch (Exception ex) {
            throw new IllegalArgumentException("Failed to publish AI proposal payload: " + ex.getMessage(), ex);
        }
    }

    private String validateProposalJson(String proposalJson, AuthenticatedPrincipal actor) {
        BlueprintValidator.ValidationResult result = blueprintValidator.validate(proposalJson, actor);
        return serializeValidation(result);
    }

    private String serializeValidation(BlueprintValidator.ValidationResult result) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "valid", result.valid(),
                    "errors", result.errors(),
                    "warnings", result.warnings()
            ));
        } catch (Exception ex) {
            return "{\"valid\":false,\"errors\":[\"JSON_SERIALIZATION_ERROR\"],\"warnings\":[]}";
        }
    }

    private boolean hasBlockedReportingLines(String proposalJson) {
        if (proposalJson == null) return false;
        if (proposalJson.contains("manager_user_id") || proposalJson.contains("reporting_line")) {
            return true;
        }
        try {
            JsonNode root = objectMapper.readTree(proposalJson);
            JsonNode rl = root.get("reportingLineCandidates");
            return rl != null && rl.isArray() && rl.size() > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().stream().findFirst().orElse("ROLE_TENANT_ORG_ADMIN");
    }
}
