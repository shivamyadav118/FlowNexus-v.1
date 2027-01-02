package com.flownexus.modules.platform.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.application.LoginRateLimiter;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationActivationToken;
import com.flownexus.modules.platform.domain.OrganizationActivationTokenStatus;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.OrganizationActivationTokenRepository;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.OrganizationStatusPort;
import com.flownexus.sharedkernel.security.RoleConstants;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class PlatformOrganizationService implements OrganizationStatusPort {

    private static final Logger log = LoggerFactory.getLogger(PlatformOrganizationService.class);
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 3;
    private static final int DEFAULT_INVITATION_EXPIRY_HOURS = 72;

    private final OrganizationRepository organizationRepository;
    private final OrganizationActivationTokenRepository activationTokenRepository;
    private final PlatformAccountRepository platformAccountRepository;
    private final PlatformRoleAssignmentRepository roleAssignmentRepository;
    private final OrganizationStructureService organizationStructureService;
    private final IdentityUserService identityUserService;
    private final PasswordEncoder passwordEncoder;
    private final OrganizationActivationEmailSender activationEmailSender;
    private final NotificationService notificationService;
    private final LoginRateLimiter loginRateLimiter;
    private final AuditService auditService;
    private final WorkflowRuntimeService workflowRuntimeService;
    private final TransactionTemplate transactionTemplate;
    private final long activationExpiryHours;
    private final int resendLimitPerMinute;
    private final SecureRandom secureRandom = new SecureRandom();

    public PlatformOrganizationService(
            OrganizationRepository organizationRepository,
            OrganizationActivationTokenRepository activationTokenRepository,
            PlatformAccountRepository platformAccountRepository,
            PlatformRoleAssignmentRepository roleAssignmentRepository,
            OrganizationStructureService organizationStructureService,
            IdentityUserService identityUserService,
            PasswordEncoder passwordEncoder,
            OrganizationActivationEmailSender activationEmailSender,
            NotificationService notificationService,
            LoginRateLimiter loginRateLimiter,
            AuditService auditService,
            WorkflowRuntimeService workflowRuntimeService,
            PlatformTransactionManager transactionManager,
            @Value("${flownexus.security.org-activation-expiry-hours:72}") long activationExpiryHours,
            @Value("${flownexus.security.org-activation-resend-limit-per-minute:3}") int resendLimitPerMinute
    ) {
        this.organizationRepository = organizationRepository;
        this.activationTokenRepository = activationTokenRepository;
        this.platformAccountRepository = platformAccountRepository;
        this.roleAssignmentRepository = roleAssignmentRepository;
        this.organizationStructureService = organizationStructureService;
        this.identityUserService = identityUserService;
        this.passwordEncoder = passwordEncoder;
        this.activationEmailSender = activationEmailSender;
        this.notificationService = notificationService;
        this.loginRateLimiter = loginRateLimiter;
        this.auditService = auditService;
        this.workflowRuntimeService = workflowRuntimeService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.activationExpiryHours = Math.max(1, activationExpiryHours);
        this.resendLimitPerMinute = Math.max(1, resendLimitPerMinute);
    }

    @Transactional(readOnly = true)
    public boolean isOrganizationActive(UUID tenantId) {
        return organizationRepository.findByTenantId(tenantId)
                .map(Organization::isActive)
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Optional<Organization> findByTenantId(UUID tenantId) {
        return organizationRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<Organization> findByOrgCode(String orgCode) {
        if (orgCode == null || orgCode.isBlank()) {
            return Optional.empty();
        }
        return organizationRepository.findByOrgCode(orgCode.trim().toUpperCase(Locale.ROOT));
    }

    @Transactional(readOnly = true)
    public Optional<Organization> findActiveOrganizationByCode(String orgCode) {
        if (orgCode == null || orgCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = orgCode.trim().toUpperCase(Locale.ROOT);
        return organizationRepository.findByOrgCode(normalized)
                .filter(Organization::isActive);
    }

    @Transactional(readOnly = true)
    public Optional<PlatformAccount> findActiveAccountById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        return platformAccountRepository.findById(id)
                .filter(PlatformAccount::isActive);
    }

    @Transactional(readOnly = true)
    public Optional<PlatformAccount> findActiveAccountByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return platformAccountRepository.findByNormalizedEmail(normalized)
                .filter(PlatformAccount::isActive);
    }

    @Transactional(readOnly = true)
    public List<String> getAccountRoles(UUID platformAccountId) {
        return roleAssignmentRepository.findByPlatformAccountId(platformAccountId).stream()
                .map(PlatformRoleAssignment::getRoleCode)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Organization> listAllOrganizations() {
        return organizationRepository.findAll();
    }

    @Transactional(readOnly = true)
    public long countByStatus(OrganizationStatus status) {
        return organizationRepository.countByStatus(status);
    }

    /**
     * Lists organizations with optional search (name, orgCode, legalName), status, and industry filters.
     */
    @Transactional(readOnly = true)
    public Page<Organization> listOrganizations(
            String search,
            OrganizationStatus status,
            String industry,
            Pageable pageable
    ) {
        Specification<Organization> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(root.get("orgCode")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("legalName"), "")), pattern)
                ));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (industry != null && !industry.isBlank()) {
                predicates.add(cb.equal(
                        cb.lower(cb.coalesce(root.get("industry"), "")),
                        industry.trim().toLowerCase(Locale.ROOT)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return organizationRepository.findAll(spec, pageable);
    }

    /**
     * Retrieves organization profile, settings, and activation metadata (never raw tokens or hashes).
     */
    @Transactional(readOnly = true)
    public OrganizationDetail getOrganizationDetail(UUID id) {
        Organization org = findByIdOrTenantId(id);
        OrganizationSettings settings = organizationStructureService.getSettings(org.getTenantId(), org.getId());
        OrganizationActivationToken latestToken = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org.getId())
                .orElse(null);
        String adminEmail = latestToken != null ? latestToken.getNormalizedEmail() : null;
        String adminDisplayName = latestToken != null ? latestToken.getDisplayName() : null;
        String adminUserCode = null;
        if (!org.isPendingActivation()) {
            Optional<TenantUser> adminUser = identityUserService.findPrimaryOrgAdmin(org.getTenantId(), adminEmail);
            if (adminUser.isPresent()) {
                adminEmail = adminUser.get().getNormalizedEmail();
                adminDisplayName = adminUser.get().getDisplayName();
                adminUserCode = adminUser.get().getUserCode();
            }
        }
        return new OrganizationDetail(org, settings.getInvitationExpiryHours(), latestToken, adminEmail, adminDisplayName, adminUserCode);
    }

    /**
     * Provisions a new organization in PENDING_ACTIVATION status, initializes settings eagerly,
     * persists the hashed activation token and outbox event atomically, then dispatches the email
     * after commit so transient SMTP failures never lose the organization or activation record.
     */
    public CreatedOrganizationResult createOrganization(CreateOrganizationCommand cmd, AuthenticatedPrincipal actor) {
        if (cmd.name() == null || cmd.name().isBlank()) {
            throw new IllegalArgumentException("Organization name is required");
        }
        if (cmd.adminEmail() == null || cmd.adminEmail().isBlank()) {
            throw new IllegalArgumentException("Admin email is required");
        }
        if (cmd.adminDisplayName() == null || cmd.adminDisplayName().isBlank()) {
            throw new IllegalArgumentException("Admin display name is required");
        }

        int invitationExpiryHours = cmd.invitationExpiryHours() != null
                ? cmd.invitationExpiryHours()
                : DEFAULT_INVITATION_EXPIRY_HOURS;
        if (invitationExpiryHours < 1 || invitationExpiryHours > 720) {
            throw new IllegalArgumentException("Invitation expiry hours must be between 1 and 720");
        }

        String normalizedAdminEmail = cmd.adminEmail().trim().toLowerCase(Locale.ROOT);
        String adminDisplayName = cmd.adminDisplayName().trim();

        PendingEmailDispatch committed = transactionTemplate.execute(status -> {
            Instant now = Instant.now();
            UUID orgId = UUID.randomUUID();
            UUID tenantId = UUID.randomUUID();

            Organization org = new Organization(orgId, tenantId, cmd.name().trim(), OrganizationStatus.PENDING_ACTIVATION, now);
            org.applyProfileMetadata(
                    cmd.legalName(),
                    cmd.industry(),
                    cmd.country(),
                    cmd.timezone(),
                    cmd.contactEmail(),
                    now
            );
            Organization saved = persistWithOrgCodeRetry(org);

            organizationStructureService.initializeSettings(tenantId, orgId, invitationExpiryHours);

            IssuedActivationToken issued = issueActivationToken(
                    saved, normalizedAdminEmail, adminDisplayName, actor.actorId(), now
            );

            OutboxEvent outbox = notificationService.recordOutboxEvent(
                    tenantId,
                    "ORGANIZATION",
                    orgId,
                    "ORGANIZATION_ACTIVATION_EMAIL_QUEUED",
                    "{\"organizationId\":\"" + orgId + "\",\"orgCode\":\"" + saved.getOrgCode() + "\"}"
            );

            auditService.recordPlatformEvent(
                    tenantId,
                    orgId,
                    actor.actorId(),
                    RoleConstants.PLATFORM_SUPER_ADMIN,
                    "Organization",
                    orgId.toString(),
                    "ORGANIZATION_CREATED",
                    "PLATFORM_API",
                    "orgCode=" + saved.getOrgCode()
            );

            return new PendingEmailDispatch(saved, issued.rawToken(), issued.expiresAt(), outbox.getId());
        });

        boolean emailDispatched = dispatchActivationEmailWithOutboxTracking(
                committed.organization(),
                normalizedAdminEmail,
                adminDisplayName,
                committed.rawToken(),
                committed.expiresAt(),
                committed.outboxEventId()
        );

        return new CreatedOrganizationResult(
                committed.organization(),
                invitationExpiryHours,
                normalizedAdminEmail,
                committed.expiresAt(),
                emailDispatched
        );
    }

    /**
     * Updates mutable organization profile metadata, invitation expiry hours, and primary admin contact
     * without allowing changes to id, tenantId, orgCode, or status.
     */
    public OrganizationDetail updateOrganizationProfile(
            UUID id,
            UpdateOrganizationProfileCommand cmd,
            AuthenticatedPrincipal actor
    ) {
        if (cmd.name() != null && cmd.name().isBlank()) {
            throw new IllegalArgumentException("Organization name cannot be blank");
        }
        if (cmd.invitationExpiryHours() != null && (cmd.invitationExpiryHours() < 1 || cmd.invitationExpiryHours() > 720)) {
            throw new IllegalArgumentException("Invitation expiry hours must be between 1 and 720");
        }

        PendingResendDispatch pendingEmailDispatch = transactionTemplate.execute(status -> {
            Organization org = findByIdOrTenantId(id);
            org.updateProfile(
                    cmd.name(),
                    cmd.legalName(),
                    cmd.industry(),
                    cmd.country(),
                    cmd.timezone(),
                    cmd.contactEmail(),
                    Instant.now()
            );
            Organization saved = organizationRepository.save(org);

            if (cmd.invitationExpiryHours() != null) {
                organizationStructureService.updateSettings(
                        saved.getTenantId(), saved.getId(), cmd.invitationExpiryHours(), actor);
            }

            PendingResendDispatch dispatch = null;
            boolean hasAdminEmailChange = cmd.adminEmail() != null && !cmd.adminEmail().isBlank();
            boolean hasAdminNameChange = cmd.adminDisplayName() != null && !cmd.adminDisplayName().isBlank();

            if (hasAdminEmailChange || hasAdminNameChange) {
                OrganizationActivationToken latest = activationTokenRepository
                        .findTopByOrganizationIdOrderByCreatedAtDesc(saved.getId())
                        .orElse(null);

                if (saved.isPendingActivation() && latest != null) {
                    String nextEmail = hasAdminEmailChange
                            ? cmd.adminEmail().trim().toLowerCase(Locale.ROOT)
                            : latest.getNormalizedEmail();
                    String nextName = hasAdminNameChange
                            ? cmd.adminDisplayName().trim()
                            : latest.getDisplayName();
                    boolean emailChanged = !nextEmail.equalsIgnoreCase(latest.getNormalizedEmail());
                    boolean nameChanged = !nextName.equals(latest.getDisplayName());

                    if (emailChanged || nameChanged) {
                        List<OrganizationActivationToken> pendingTokens = activationTokenRepository
                                .findAllByOrganizationIdAndStatus(saved.getId(), OrganizationActivationTokenStatus.PENDING);
                        for (OrganizationActivationToken token : pendingTokens) {
                            token.revoke();
                            activationTokenRepository.save(token);
                        }
                        IssuedActivationToken issued = issueActivationToken(
                                saved, nextEmail, nextName, actor.actorId(), Instant.now()
                        );
                        OutboxEvent outbox = notificationService.recordOutboxEvent(
                                saved.getTenantId(),
                                "ORGANIZATION",
                                saved.getId(),
                                "ORGANIZATION_ADMIN_UPDATED",
                                "{\"organizationId\":\"" + saved.getId() + "\",\"orgCode\":\"" + saved.getOrgCode() + "\"}"
                        );
                        if (emailChanged) {
                            dispatch = new PendingResendDispatch(
                                    saved, nextEmail, nextName,
                                    issued.rawToken(), issued.expiresAt(), outbox.getId()
                            );
                        }
                    }
                } else if (!saved.isPendingActivation()) {
                    String fallbackEmail = latest != null ? latest.getNormalizedEmail() : null;
                    identityUserService.updatePrimaryOrgAdmin(
                            saved.getTenantId(),
                            fallbackEmail,
                            hasAdminEmailChange ? cmd.adminEmail().trim().toLowerCase(Locale.ROOT) : null,
                            hasAdminNameChange ? cmd.adminDisplayName().trim() : null
                    );
                }
            }

            auditService.recordPlatformEvent(
                    saved.getTenantId(),
                    saved.getId(),
                    actor.actorId(),
                    RoleConstants.PLATFORM_SUPER_ADMIN,
                    "Organization",
                    saved.getId().toString(),
                    "ORGANIZATION_PROFILE_UPDATED",
                    "PLATFORM_API",
                    null
            );
            return dispatch;
        });

        if (pendingEmailDispatch != null) {
            dispatchActivationEmailWithOutboxTracking(
                    pendingEmailDispatch.organization(),
                    pendingEmailDispatch.adminEmail(),
                    pendingEmailDispatch.adminDisplayName(),
                    pendingEmailDispatch.rawToken(),
                    pendingEmailDispatch.expiresAt(),
                    pendingEmailDispatch.outboxEventId()
            );
        }

        return getOrganizationDetail(id);
    }

    @Transactional
    public AdminPasswordUpdateResult setPrimaryAdminPassword(
            UUID idOrTenantId,
            String newPassword,
            AuthenticatedPrincipal actor
    ) {
        if (newPassword == null || newPassword.isBlank() || newPassword.length() < 8
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("New password must be between 8 and 72 characters");
        }
        Organization org = findByIdOrTenantId(idOrTenantId);
        if (org.isPendingActivation()) {
            throw new IllegalStateException("Organization must be activated before setting admin password directly");
        }
        OrganizationActivationToken latest = activationTokenRepository
                .findTopByOrganizationIdOrderByCreatedAtDesc(org.getId())
                .orElse(null);
        String fallbackEmail = latest != null ? latest.getNormalizedEmail() : org.getContactEmail();
        TenantUser admin = identityUserService.findPrimaryOrgAdmin(org.getTenantId(), fallbackEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Primary Organization Admin account not found"));

        Instant now = Instant.now();
        admin.changePasswordHash(passwordEncoder.encode(newPassword), now);
        identityUserService.save(admin);
        identityUserService.revokeAllRefreshTokensForUser(admin.getId(), "PLATFORM_ADMIN_PASSWORD_SET");

        auditService.recordPlatformEvent(
                org.getTenantId(),
                org.getId(),
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "TenantUser",
                admin.getId().toString(),
                "PRIMARY_ADMIN_PASSWORD_SET",
                "PLATFORM_API",
                "orgCode=" + org.getOrgCode() + ",adminUserCode=" + admin.getUserCode()
        );
        return new AdminPasswordUpdateResult(
                org.getTenantId(),
                org.getId(),
                admin.getUserCode(),
                admin.getNormalizedEmail(),
                now
        );
    }

    /**
     * Revokes any prior pending activation tokens and issues a fresh activation link for a pending organization.
     * Commits token rotation and outbox record before dispatching email so SMTP errors remain recoverable.
     */
    public ResendActivationResult resendActivation(UUID tenantId, AuthenticatedPrincipal actor) {
        loginRateLimiter.checkAndRecord("ORG_ACTIVATION_RESEND:" + tenantId, resendLimitPerMinute);

        PendingResendDispatch committed = transactionTemplate.execute(status -> {
            Organization org = organizationRepository.findByTenantId(tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
            if (!org.isPendingActivation()) {
                throw new IllegalStateException("Activation can only be resent for pending organizations");
            }

            OrganizationActivationToken latest = activationTokenRepository
                    .findTopByOrganizationIdOrderByCreatedAtDesc(org.getId())
                    .orElseThrow(() -> new IllegalStateException("No activation record found for organization"));

            List<OrganizationActivationToken> pendingTokens = activationTokenRepository
                    .findAllByOrganizationIdAndStatus(org.getId(), OrganizationActivationTokenStatus.PENDING);
            for (OrganizationActivationToken token : pendingTokens) {
                token.revoke();
                activationTokenRepository.save(token);
            }

            Instant now = Instant.now();
            IssuedActivationToken issued = issueActivationToken(
                    org, latest.getNormalizedEmail(), latest.getDisplayName(), actor.actorId(), now
            );

            OutboxEvent outbox = notificationService.recordOutboxEvent(
                    org.getTenantId(),
                    "ORGANIZATION",
                    org.getId(),
                    "ORGANIZATION_ACTIVATION_RESENT_QUEUED",
                    "{\"organizationId\":\"" + org.getId() + "\",\"orgCode\":\"" + org.getOrgCode() + "\"}"
            );

            auditService.recordPlatformEvent(
                    org.getTenantId(),
                    org.getId(),
                    actor.actorId(),
                    RoleConstants.PLATFORM_SUPER_ADMIN,
                    "Organization",
                    org.getId().toString(),
                    "ORGANIZATION_ACTIVATION_RESENT",
                    "PLATFORM_API",
                    null
            );

            return new PendingResendDispatch(
                    org, latest.getNormalizedEmail(), latest.getDisplayName(),
                    issued.rawToken(), issued.expiresAt(), outbox.getId()
            );
        });

        boolean emailDispatched = dispatchActivationEmailWithOutboxTracking(
                committed.organization(),
                committed.adminEmail(),
                committed.adminDisplayName(),
                committed.rawToken(),
                committed.expiresAt(),
                committed.outboxEventId()
        );

        return new ResendActivationResult(
                committed.organization().getTenantId(),
                committed.organization().getId(),
                committed.adminEmail(),
                committed.expiresAt(),
                emailDispatched
        );
    }

    /**
     * Validates an organization activation token without consuming it or activating the organization.
     */
    @Transactional(readOnly = true)
    public ActivationTokenValidationResult validateActivationToken(String rawToken, String clientIp) {
        loginRateLimiter.checkAndRecord("ORG_ACTIVATE_VALIDATE:" + (clientIp == null ? "unknown" : clientIp));
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Activation token is required");
        }

        String tokenHash = sha256(rawToken.trim());
        OrganizationActivationToken token = activationTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invalid activation link"));

        Instant now = Instant.now();
        requireUsableTokenState(token, now);

        Organization org = organizationRepository.findById(token.getOrganizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (!org.isPendingActivation()) {
            throw new IllegalStateException("Organization is already active or cannot be activated");
        }

        return new ActivationTokenValidationResult(
                org.getName(),
                org.getOrgCode(),
                token.getNormalizedEmail(),
                token.getDisplayName(),
                token.getExpiresAt()
        );
    }

    /**
     * Atomically redeems a single-use activation token, creates the initial Organization Admin
     * with ROLE_TENANT_ORG_ADMIN, activates the organization, and records a tenant audit event.
     */
    @Transactional
    public CompletedOrganizationActivationResult completeOrganizationActivation(
            String rawToken,
            String password,
            String clientIp
    ) {
        loginRateLimiter.checkAndRecord("ORG_ACTIVATE_COMPLETE:" + (clientIp == null ? "unknown" : clientIp));
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Activation token is required");
        }
        String generatedTempPassword = null;
        String effectivePassword = password;
        if (effectivePassword == null || effectivePassword.isBlank()) {
            generatedTempPassword = generateTemporaryPassword();
            effectivePassword = generatedTempPassword;
        } else {
            validateActivationPassword(effectivePassword);
        }

        String tokenHash = sha256(rawToken.trim());
        Instant now = Instant.now();

        int updated = activationTokenRepository.consumeIfPendingAndValid(tokenHash, now);
        if (updated == 0) {
            OrganizationActivationToken existing = activationTokenRepository.findByTokenHash(tokenHash)
                    .orElseThrow(() -> new ResourceNotFoundException("Invalid activation link"));
            requireUsableTokenState(existing, now);
            throw new IllegalStateException("Activation link is no longer valid");
        }

        OrganizationActivationToken token = activationTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invalid activation link"));

        Organization org = organizationRepository.findById(token.getOrganizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (!org.isPendingActivation()) {
            throw new IllegalStateException("Organization is already active or cannot be activated");
        }

        UUID tenantId = org.getTenantId();
        UUID organizationId = org.getId();
        if (identityUserService.findByTenantIdAndEmail(tenantId, token.getNormalizedEmail()).isPresent()) {
            throw new IllegalStateException("Organization Admin account already exists");
        }

        UUID adminUserId = UUID.randomUUID();
        String sequentialUserCode = identityUserService.nextSequentialUserCode();
        TenantUser newAdmin = new TenantUser(
                adminUserId,
                tenantId,
                organizationId,
                sequentialUserCode,
                token.getNormalizedEmail(),
                passwordEncoder.encode(effectivePassword),
                token.getDisplayName(),
                TenantUserStatus.ACTIVE,
                now
        );
        newAdmin.markEmailVerified(now);
        TenantUser adminUser = persistUserWithCodeRetry(newAdmin);
        identityUserService.assignRole(tenantId, adminUser.getId(), RoleConstants.TENANT_ORG_ADMIN);

        org.activate(now);
        Organization savedOrg = organizationRepository.save(org);

        auditService.recordTenantEvent(
                tenantId,
                organizationId,
                adminUser.getId(),
                RoleConstants.TENANT_ORG_ADMIN,
                "Organization",
                organizationId.toString(),
                "ORG_ADMIN_ACTIVATED",
                "ACTIVATION_API",
                null
        );

        return new CompletedOrganizationActivationResult(
                savedOrg.getName(),
                savedOrg.getOrgCode(),
                adminUser.getNormalizedEmail(),
                adminUser.getUserCode(),
                savedOrg.getStatus().name(),
                generatedTempPassword
        );
    }

    private String generateTemporaryPassword() {
        final String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder("Fn!");
        for (int i = 0; i < 11; i++) {
            sb.append(chars.charAt(secureRandom.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static void requireUsableTokenState(OrganizationActivationToken token, Instant now) {
        if (token.getStatus() == OrganizationActivationTokenStatus.USED) {
            throw new IllegalStateException("Activation link has already been used");
        }
        if (token.getStatus() == OrganizationActivationTokenStatus.REVOKED) {
            throw new IllegalStateException("Activation link has been revoked");
        }
        if (token.getStatus() == OrganizationActivationTokenStatus.EXPIRED || !token.getExpiresAt().isAfter(now)) {
            throw new IllegalStateException("Activation link has expired");
        }
    }

    private static void validateActivationPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Password is required");
        }
        if (password.length() < 8 || password.length() > 128) {
            throw new IllegalArgumentException("Password must be between 8 and 128 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 UTF-8 bytes");
        }
    }

    private TenantUser persistUserWithCodeRetry(TenantUser user) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            try {
                return identityUserService.saveAndFlush(user);
            } catch (DataIntegrityViolationException ex) {
                String msg = ex.getMessage();
                boolean isCodeCollision = msg != null && msg.toLowerCase(Locale.ROOT).contains("user_code");
                if (isCodeCollision && attempt < MAX_CODE_GENERATION_ATTEMPTS - 1) {
                    user.regenerateUserCode();
                } else {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Failed to generate unique user_code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
    }

    @Transactional
    public Organization suspendOrganization(UUID tenantId, String reason, AuthenticatedPrincipal actor) {
        Organization org = organizationRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (org.isPendingActivation()) {
            throw new IllegalStateException("Cannot suspend an organization that is pending activation");
        }
        org.suspend(Instant.now());
        Organization saved = organizationRepository.save(org);
        workflowRuntimeService.pauseActiveInstancesForTenant(saved.getTenantId());
        identityUserService.revokeAllRefreshTokensForTenant(saved.getTenantId(), "ORGANIZATION_SUSPENDED");
        auditService.recordPlatformEvent(
                saved.getTenantId(),
                saved.getId(),
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "Organization",
                saved.getId().toString(),
                "ORGANIZATION_SUSPENDED",
                "PLATFORM_API",
                reason
        );
        return saved;
    }

    @Transactional
    public Organization activateOrganization(UUID tenantId, String reason, AuthenticatedPrincipal actor) {
        Organization org = organizationRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (org.isPendingActivation() || org.getActivatedAt() == null) {
            throw new IllegalStateException("Pending organizations must be activated via the admin activation link");
        }
        org.activate(Instant.now());
        Organization saved = organizationRepository.save(org);
        auditService.recordPlatformEvent(
                saved.getTenantId(),
                saved.getId(),
                actor.actorId(),
                RoleConstants.PLATFORM_SUPER_ADMIN,
                "Organization",
                saved.getId().toString(),
                "ORGANIZATION_ACTIVATED",
                "PLATFORM_API",
                reason
        );
        return saved;
    }

    private boolean dispatchActivationEmailWithOutboxTracking(
            Organization org,
            String adminEmail,
            String adminDisplayName,
            String rawToken,
            Instant expiresAt,
            UUID outboxEventId
    ) {
        try {
            activationEmailSender.sendActivationEmail(org, adminEmail, adminDisplayName, rawToken, expiresAt);
            notificationService.markOutboxPublished(outboxEventId);
            return true;
        } catch (RuntimeException ex) {
            log.warn("Activation email dispatch failed for orgCode={} outboxEventId={}: {} - {}",
                    org.getOrgCode(), outboxEventId, ex.getClass().getSimpleName(), ex.getMessage());
            notificationService.markOutboxFailed(outboxEventId);
            return false;
        }
    }

    @Transactional(readOnly = true)
    public Organization findByIdOrTenantId(UUID id) {
        return organizationRepository.findById(id)
                .or(() -> organizationRepository.findByTenantId(id))
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
    }

    private IssuedActivationToken issueActivationToken(
            Organization org,
            String normalizedEmail,
            String displayName,
            UUID createdByPlatformAccountId,
            Instant now
    ) {
        String rawToken = generateOpaqueToken();
        Instant expiresAt = now.plus(activationExpiryHours, ChronoUnit.HOURS);
        OrganizationActivationToken entity = new OrganizationActivationToken(
                UUID.randomUUID(),
                org.getTenantId(),
                org.getId(),
                normalizedEmail,
                displayName,
                sha256(rawToken),
                expiresAt,
                createdByPlatformAccountId,
                now
        );
        activationTokenRepository.save(entity);
        return new IssuedActivationToken(rawToken, expiresAt);
    }

    private Organization persistWithOrgCodeRetry(Organization org) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            try {
                return organizationRepository.saveAndFlush(org);
            } catch (DataIntegrityViolationException ex) {
                String msg = ex.getMessage();
                boolean isCodeCollision = msg != null && msg.toLowerCase(Locale.ROOT).contains("uq_organizations_org_code");
                if (isCodeCollision && attempt < MAX_CODE_GENERATION_ATTEMPTS - 1) {
                    log.warn("org_code collision on attempt {}; regenerating", attempt + 1);
                    org.regenerateOrgCode();
                } else {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Failed to generate unique org_code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private record IssuedActivationToken(String rawToken, Instant expiresAt) {}

    private record PendingEmailDispatch(Organization organization, String rawToken, Instant expiresAt, UUID outboxEventId) {}

    private record PendingResendDispatch(
            Organization organization,
            String adminEmail,
            String adminDisplayName,
            String rawToken,
            Instant expiresAt,
            UUID outboxEventId
    ) {}

    public record CreateOrganizationCommand(
            String name,
            String legalName,
            String industry,
            String country,
            String timezone,
            String contactEmail,
            String adminEmail,
            String adminDisplayName,
            Integer invitationExpiryHours
    ) {}

    public record UpdateOrganizationProfileCommand(
            String name,
            String legalName,
            String industry,
            String country,
            String timezone,
            String contactEmail,
            String adminEmail,
            String adminDisplayName,
            Integer invitationExpiryHours
    ) {}

    public record CreatedOrganizationResult(
            Organization organization,
            int invitationExpiryHours,
            String adminEmail,
            Instant activationExpiresAt,
            boolean emailDispatched
    ) {}

    public record OrganizationDetail(
            Organization organization,
            int invitationExpiryHours,
            OrganizationActivationToken latestActivationToken,
            String adminEmail,
            String adminDisplayName,
            String adminUserCode
    ) {}

    public record ResendActivationResult(
            UUID tenantId,
            UUID organizationId,
            String adminEmail,
            Instant expiresAt,
            boolean emailDispatched
    ) {}

    public record ActivationTokenValidationResult(
            String organizationName,
            String orgCode,
            String adminEmail,
            String adminDisplayName,
            Instant expiresAt
    ) {}

    public record CompletedOrganizationActivationResult(
            String organizationName,
            String orgCode,
            String adminEmail,
            String adminUserCode,
            String status,
            String temporaryPassword
    ) {}

    public record AdminPasswordUpdateResult(
            UUID tenantId,
            UUID organizationId,
            String adminUserCode,
            String adminEmail,
            Instant updatedAt
    ) {}
}
