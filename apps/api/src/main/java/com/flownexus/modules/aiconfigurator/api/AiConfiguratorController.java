package com.flownexus.modules.aiconfigurator.api;

import com.flownexus.modules.aiconfigurator.application.AiConfiguratorService;
import com.flownexus.modules.aiconfigurator.application.AiConversationService;
import com.flownexus.modules.aiconfigurator.application.CapabilityContextService;
import com.flownexus.modules.aiconfigurator.application.FlowNexusKnowledgeService;
import com.flownexus.modules.aiconfigurator.domain.AiConversation;
import com.flownexus.modules.aiconfigurator.domain.AiConversationMessage;
import com.flownexus.modules.aiconfigurator.domain.AiKnowledgeEntry;
import com.flownexus.modules.aiconfigurator.domain.AiProposal;
import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import com.flownexus.modules.aiconfigurator.domain.AiProviderConfig;
import com.flownexus.modules.aiconfigurator.domain.AiUsageLog;
import com.flownexus.modules.aiconfigurator.infrastructure.RoutingAiProviderClient;
import com.flownexus.sharedkernel.operations.OperationSummary;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
public class AiConfiguratorController {

    private final AiConfiguratorService service;
    private final AiConversationService conversationService;
    private final RoutingAiProviderClient routingAiProviderClient;
    private final CapabilityContextService capabilityContextService;
    private final FlowNexusKnowledgeService knowledgeService;

    public AiConfiguratorController(
            AiConfiguratorService service,
            AiConversationService conversationService,
            RoutingAiProviderClient routingAiProviderClient,
            CapabilityContextService capabilityContextService,
            FlowNexusKnowledgeService knowledgeService
    ) {
        this.service = service;
        this.conversationService = conversationService;
        this.routingAiProviderClient = routingAiProviderClient;
        this.capabilityContextService = capabilityContextService;
        this.knowledgeService = knowledgeService;
    }

    @PostMapping("/api/v1/ai/proposals/generate")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion generate(@Valid @RequestBody GenerateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.generateFromDocument(
                principal.tenantId(), principal.organizationId(), req.documentId(), req.title(), principal);
    }

    @GetMapping("/api/v1/ai/proposals")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiProposal> listProposals() {
        return service.listProposals(TenantContext.requireTenantId());
    }

    @GetMapping("/api/v1/ai/proposals/{proposalId}/versions")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiProposalVersion> listVersions(@PathVariable UUID proposalId) {
        return service.listVersions(TenantContext.requireTenantId(), proposalId);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion createEditedVersion(
            @PathVariable UUID proposalId,
            @Valid @RequestBody EditProposalRequest req
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.createEditedVersion(principal.tenantId(), proposalId, req.proposalJson(), principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/validate")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion validate(@PathVariable UUID proposalId, @PathVariable int versionNumber) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.validateVersion(principal.tenantId(), proposalId, versionNumber, principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/submit-approval")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion submitApproval(@PathVariable UUID proposalId, @PathVariable int versionNumber) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.submitForApproval(principal.tenantId(), proposalId, versionNumber, principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/apply")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion apply(
            @PathVariable UUID proposalId,
            @PathVariable int versionNumber,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.applyVersion(principal.tenantId(), proposalId, versionNumber, idempotencyKey, principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/approve")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion approve(@PathVariable UUID proposalId, @PathVariable int versionNumber) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.approveVersion(principal.tenantId(), proposalId, versionNumber, principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/reject")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion reject(
            @PathVariable UUID proposalId,
            @PathVariable int versionNumber,
            @RequestBody(required = false) RejectRequest req
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.rejectVersion(principal.tenantId(), proposalId, versionNumber, req == null ? null : req.reason(), principal);
    }

    @PostMapping("/api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/publish")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiProposalVersion publish(
            @PathVariable UUID proposalId,
            @PathVariable int versionNumber,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.publishVersion(principal.tenantId(), proposalId, versionNumber, idempotencyKey, principal);
    }

    @GetMapping("/api/v1/ai/usage")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiUsageLog> listTenantUsage() {
        return service.listUsageLogs(TenantContext.requireTenantId());
    }

    @GetMapping("/api/v1/ai/operations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('OPERATION_REGISTRY_READ')")
    public List<OperationSummary> listDiscoverableOperationsForAi() {
        return service.listDiscoverableOperations(TenantContext.requireTenantPrincipal());
    }

    @GetMapping("/api/v1/ai/provider-status")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public RoutingAiProviderClient.ProviderStatus providerStatus() {
        TenantContext.requireTenantPrincipal();
        return routingAiProviderClient.status();
    }

    @GetMapping("/api/v1/ai/capabilities")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<OperationSummary> listAuthorizedCapabilities() {
        return capabilityContextService.listAuthorizedCapabilities(TenantContext.requireTenantPrincipal());
    }

    @GetMapping("/api/v1/ai/knowledge")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiKnowledgeEntry> listVisibleKnowledge() {
        return knowledgeService.listVisibleKnowledge(TenantContext.requireTenantId());
    }

    // ── Persistent Multi-Turn AI Conversations ───────────────────────────────

    @GetMapping("/api/v1/ai/conversations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiConversation> listConversations() {
        return conversationService.listConversations(TenantContext.requireTenantPrincipal());
    }

    @PostMapping("/api/v1/ai/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiConversation createConversation(@RequestBody(required = false) CreateConversationRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return conversationService.createConversation(
                principal,
                req == null ? null : req.title(),
                req == null ? null : req.contextType(),
                req == null ? List.of() : req.documentIds()
        );
    }

    @GetMapping("/api/v1/ai/conversations/{conversationId}/messages")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AiConversationMessage> listConversationMessages(@PathVariable UUID conversationId) {
        return conversationService.listMessages(TenantContext.requireTenantPrincipal(), conversationId);
    }

    @PostMapping("/api/v1/ai/conversations/{conversationId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiConversationService.TurnOutcome sendConversationTurn(
            @PathVariable UUID conversationId,
            @Valid @RequestBody SendTurnRequest req
    ) {
        return conversationService.sendTurn(
                TenantContext.requireTenantPrincipal(),
                conversationId,
                req.prompt(),
                req.documentId(),
                req.proposalTitle()
        );
    }

    @PostMapping("/api/v1/ai/conversations/{conversationId}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public AiConversation archiveConversation(@PathVariable UUID conversationId) {
        return conversationService.archiveConversation(TenantContext.requireTenantPrincipal(), conversationId);
    }

    // ── Platform Admin AI Governance ─────────────────────────────────────────

    @GetMapping("/api/platform/ai/providers")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public List<AiProviderConfig> listProviders() {
        return service.listProviderConfigs();
    }

    @PostMapping("/api/platform/ai/providers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public AiProviderConfig saveProvider(@Valid @RequestBody ProviderConfigRequest req) {
        return service.saveProviderConfig(req.providerCode(), req.modelName(), req.enabled());
    }

    @GetMapping("/api/platform/ai/usage")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public List<AiUsageLog> listPlatformUsage() {
        return service.listAllUsageLogsPlatform();
    }

    public record GenerateRequest(@NotNull UUID documentId, String title) {}
    public record EditProposalRequest(@NotBlank String proposalJson) {}
    public record RejectRequest(String reason) {}
    public record ProviderConfigRequest(@NotBlank String providerCode, @NotBlank String modelName, boolean enabled) {}
    public record CreateConversationRequest(String title, String contextType, List<UUID> documentIds) {}
    public record SendTurnRequest(@NotBlank String prompt, UUID documentId, String proposalTitle) {}
}
