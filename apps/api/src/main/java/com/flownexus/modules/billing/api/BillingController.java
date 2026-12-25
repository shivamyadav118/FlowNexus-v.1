package com.flownexus.modules.billing.api;

import com.flownexus.modules.billing.application.BillingService;
import com.flownexus.modules.billing.domain.BillingInvoice;
import com.flownexus.modules.billing.domain.BillingStatus;
import com.flownexus.modules.billing.domain.OrganizationSubscription;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class BillingController {

    private final BillingService service;

    public BillingController(BillingService service) {
        this.service = service;
    }

    @GetMapping("/api/billing/subscription")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<Map<String, Object>> getOrgSubscription(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        OrganizationSubscription sub = service.getOrInitForOrganization(
                principal.tenantId(), principal.organizationId());
        List<BillingInvoice> invoices = service.listInvoicesForTenant(principal.tenantId());
        return ResponseEntity.ok(Map.of(
                "subscription", sub,
                "invoices", invoices
        ));
    }

    @GetMapping("/api/platform/billing/organizations/{tenantId}/subscription")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> getSubscriptionForPlatformAdmin(
            @PathVariable UUID tenantId) {
        var org = service.getOrganizationByTenantId(tenantId);
        OrganizationSubscription sub = service.getOrInitForOrganization(org.getTenantId(), org.getId());
        List<BillingInvoice> invoices = service.listInvoicesForTenant(org.getTenantId());
        return ResponseEntity.ok(Map.of(
                "subscription", sub,
                "invoices", invoices
        ));
    }

    @PutMapping("/api/platform/billing/organizations/{tenantId}/subscription")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<OrganizationSubscription> configureSubscription(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID tenantId,
            @RequestBody ConfigureSubscriptionRequest req) {
        return ResponseEntity.ok(service.configureByPlatformAdmin(
                tenantId, principal.actorId(), req.planCode(), req.billingStatus(), req.externalCustomerRef()));
    }

    public record ConfigureSubscriptionRequest(String planCode, BillingStatus billingStatus, String externalCustomerRef) {}
}
