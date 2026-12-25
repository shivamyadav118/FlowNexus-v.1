package com.flownexus.modules.billing.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.billing.domain.BillingInvoice;
import com.flownexus.modules.billing.domain.BillingStatus;
import com.flownexus.modules.billing.domain.OrganizationSubscription;
import com.flownexus.modules.billing.infrastructure.BillingInvoiceRepository;
import com.flownexus.modules.billing.infrastructure.OrganizationSubscriptionRepository;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class BillingService {

    private final OrganizationSubscriptionRepository subRepo;
    private final BillingInvoiceRepository invoiceRepo;
    private final PlatformOrganizationService platformOrgService;
    private final AuditService auditService;

    public BillingService(OrganizationSubscriptionRepository subRepo,
                          BillingInvoiceRepository invoiceRepo,
                          PlatformOrganizationService platformOrgService,
                          AuditService auditService) {
        this.subRepo = subRepo;
        this.invoiceRepo = invoiceRepo;
        this.platformOrgService = platformOrgService;
        this.auditService = auditService;
    }

    public OrganizationSubscription getOrInitForOrganization(UUID tenantId, UUID organizationId) {
        return subRepo.findByTenantId(tenantId)
                .orElseGet(() -> subRepo.save(new OrganizationSubscription(tenantId, organizationId)));
    }

    public OrganizationSubscription configureByPlatformAdmin(UUID tenantId, UUID platformActorId,
                                                             String planCode, BillingStatus status,
                                                             String externalCustomerRef) {
        Organization org = platformOrgService.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found for tenant: " + tenantId));
        OrganizationSubscription sub = getOrInitForOrganization(org.getTenantId(), org.getId());
        sub.configure(planCode, status, externalCustomerRef);
        sub = subRepo.save(sub);

        auditService.recordPlatformEvent(org.getTenantId(), org.getId(), platformActorId,
                RoleConstants.PLATFORM_SUPER_ADMIN, "ORGANIZATION_SUBSCRIPTION", sub.getId().toString(),
                "SUBSCRIPTION_CONFIGURED", "PLATFORM_API", "plan=" + sub.getPlanCode() + ",status=" + sub.getBillingStatus());
        return sub;
    }

    @Transactional(readOnly = true)
    public java.util.Optional<OrganizationSubscription> findByTenantId(UUID tenantId) {
        return subRepo.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Organization getOrganizationByTenantId(UUID tenantId) {
        return platformOrgService.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found for tenant: " + tenantId));
    }

    @Transactional(readOnly = true)
    public List<BillingInvoice> listInvoicesForTenant(UUID tenantId) {
        return invoiceRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }
}
