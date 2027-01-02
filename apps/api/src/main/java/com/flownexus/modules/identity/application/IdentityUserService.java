package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.ReactivationChallenge;
import com.flownexus.modules.identity.domain.RefreshToken;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.domain.ScopeStatus;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.PermissionRepository;
import com.flownexus.modules.identity.infrastructure.ReactivationChallengeRepository;
import com.flownexus.modules.identity.infrastructure.RefreshTokenRepository;
import com.flownexus.modules.identity.infrastructure.RolePermissionRepository;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.EmployeeDesignationPort;
import com.flownexus.sharedkernel.security.EmployeeDesignationSnapshot;
import com.flownexus.sharedkernel.security.EmployeeMembershipPort;
import com.flownexus.sharedkernel.security.EmployeeMembershipSnapshot;
import com.flownexus.sharedkernel.security.EmployeeScopeRevocationPort;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.ScopeType;
import com.flownexus.sharedkernel.security.TenantPrincipalLookupPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Application service for identity operations needed by other modules.
 * Keeps identity.infrastructure encapsulated within the identity module boundary.
 */
@Service
public class IdentityUserService implements EmployeeDesignationPort, EmployeeMembershipPort, EmployeeScopeRevocationPort, TenantPrincipalLookupPort {

    private static final Set<String> PRIVILEGED_PERMISSIONS = Set.of("RBAC_ROLE_MANAGE", "ORG_EMPLOYEE_MANAGE");

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionRepository permissionRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TenantUserRoleScopeRepository scopeRepository;
    private final ReactivationChallengeRepository reactivationChallengeRepository;
    private final JdbcTemplate jdbcTemplate;
    private final boolean isPostgres;

    public IdentityUserService(
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository,
            PermissionRepository permissionRepository,
            RefreshTokenRepository refreshTokenRepository,
            TenantUserRoleScopeRepository scopeRepository,
            ReactivationChallengeRepository reactivationChallengeRepository,
            JdbcTemplate jdbcTemplate
    ) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionRepository = permissionRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.scopeRepository = scopeRepository;
        this.reactivationChallengeRepository = reactivationChallengeRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.isPostgres = detectPostgres(jdbcTemplate);
    }

    private static boolean detectPostgres(JdbcTemplate jdbc) {
        try (var conn = jdbc.getDataSource().getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("postgresql");
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Generates a strictly sequential User ID in the format TNT01, TNT02, ...
     */
    public String nextSequentialUserCode() {
        String sql = isPostgres
                ? "SELECT nextval('tenant_user_code_seq')"
                : "SELECT NEXT VALUE FOR tenant_user_code_seq";
        for (int attempt = 0; attempt < 100; attempt++) {
            Long next = jdbcTemplate.queryForObject(sql, Long.class);
            long seq = next == null ? 1L : next;
            String candidate = String.format("TNT%02d", seq);
            if (!userRepository.existsByUserCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to allocate sequential TNT user code.");
    }

    @Transactional(readOnly = true)
    public Optional<TenantUser> findByIdAndTenantId(UUID id, UUID tenantId) {
        return userRepository.findByIdAndTenantId(id, tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<TenantUser> findByTenantIdAndEmail(UUID tenantId, String normalizedEmail) {
        return userRepository.findByTenantIdAndNormalizedEmail(tenantId, normalizedEmail);
    }

    @Transactional(readOnly = true)
    public Optional<TenantUser> findPrimaryOrgAdmin(UUID tenantId, String fallbackEmail) {
        if (fallbackEmail != null && !fallbackEmail.isBlank()) {
            Optional<TenantUser> byEmail = userRepository.findByTenantIdAndNormalizedEmail(
                    tenantId, fallbackEmail.trim().toLowerCase(Locale.ROOT));
            if (byEmail.isPresent()) {
                return byEmail;
            }
        }
        return userRepository.findByTenantId(tenantId).stream()
                .filter(u -> userRoleRepository.findByTenantIdAndUserId(tenantId, u.getId()).stream()
                        .anyMatch(r -> RoleConstants.TENANT_ORG_ADMIN.equals(r.getRoleCode())))
                .findFirst();
    }

    @Transactional
    public Optional<TenantUser> updatePrimaryOrgAdmin(
            UUID tenantId,
            String fallbackEmail,
            String newEmail,
            String newDisplayName
    ) {
        Optional<TenantUser> adminOpt = findPrimaryOrgAdmin(tenantId, fallbackEmail);
        if (adminOpt.isEmpty()) {
            return Optional.empty();
        }
        TenantUser admin = adminOpt.get();
        Instant now = Instant.now();
        if (newDisplayName != null && !newDisplayName.isBlank()) {
            admin.updateDisplayName(newDisplayName.trim(), now);
        }
        if (newEmail != null && !newEmail.isBlank()) {
            String normalized = newEmail.trim().toLowerCase(Locale.ROOT);
            if (!normalized.equalsIgnoreCase(admin.getNormalizedEmail())) {
                userRepository.findByTenantIdAndNormalizedEmail(tenantId, normalized)
                        .filter(existing -> !existing.getId().equals(admin.getId()))
                        .ifPresent(existing -> {
                            throw new IllegalArgumentException("Another user in this organization already uses email: " + normalized);
                        });
                admin.changeEmail(normalized, now);
                admin.markEmailVerified(now);
                revokeAllRefreshTokensForUser(admin.getId(), "PLATFORM_ADMIN_EMAIL_UPDATED");
            }
        }
        return Optional.of(userRepository.save(admin));
    }

    @Transactional(readOnly = true)
    public List<TenantUser> listByTenantId(UUID tenantId) {
        return userRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<TenantUser> listByTenantIdAndDepartmentIds(UUID tenantId, List<UUID> departmentIds) {
        if (departmentIds == null || departmentIds.isEmpty()) {
            return List.of();
        }
        return userRepository.findByTenantIdAndPrimaryDepartmentIdIn(tenantId, departmentIds);
    }

    @Transactional(readOnly = true)
    public List<UUID> findAuthorizedDepartmentIds(UUID tenantId, UUID actorId) {
        List<UUID> assignmentIds = userRoleRepository.findByTenantIdAndUserId(tenantId, actorId).stream()
                .map(TenantUserRole::getId)
                .toList();
        if (assignmentIds.isEmpty()) {
            return List.of();
        }
        return scopeRepository.findByTenantIdAndTenantUserRoleIdInAndScopeStatus(
                        tenantId, assignmentIds, ScopeStatus.ACTIVE).stream()
                .filter(s -> s.getScopeType() == ScopeType.DEPARTMENT && s.getDepartmentId() != null)
                .map(TenantUserRoleScope::getDepartmentId)
                .distinct()
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean hasActiveRoleInDepartmentOrOrg(UUID tenantId, UUID userId, String roleCode, UUID departmentId) {
        if (roleCode == null || roleCode.isBlank()) {
            return false;
        }
        List<UUID> matchingAssignmentIds = userRoleRepository.findByTenantIdAndUserId(tenantId, userId).stream()
                .filter(r -> roleCode.equals(r.getRoleCode()))
                .map(TenantUserRole::getId)
                .toList();
        if (matchingAssignmentIds.isEmpty()) {
            return false;
        }
        return scopeRepository.findByTenantIdAndTenantUserRoleIdInAndScopeStatus(
                        tenantId, matchingAssignmentIds, ScopeStatus.ACTIVE).stream()
                .anyMatch(s -> s.getScopeType() == ScopeType.ORGANIZATION
                        || (departmentId != null
                        && s.getScopeType() == ScopeType.DEPARTMENT
                        && departmentId.equals(s.getDepartmentId())));
    }

    @Transactional
    public TenantUser save(TenantUser user) {
        return userRepository.save(user);
    }

    @Transactional
    public TenantUser saveAndFlush(TenantUser user) {
        return userRepository.saveAndFlush(user);
    }

    @Transactional
    public void flush() {
        userRepository.flush();
    }

    @Transactional
    public TenantUser createUser(UUID id, UUID tenantId, UUID organizationId,
                                  String normalizedEmail, String passwordHash,
                                  String displayName, TenantUserStatus status, Instant now) {
        return userRepository.save(new TenantUser(id, tenantId, organizationId,
                normalizedEmail, passwordHash, displayName, status, now));
    }

    @Transactional
    public void assignRole(UUID tenantId, UUID userId, String roleCode) {
        assignRole(tenantId, userId, roleCode, null, null);
    }

    @Transactional
    public void assignRole(UUID tenantId, UUID userId, String roleCode, UUID departmentId, UUID grantedBy) {
        UUID roleId = resolveRoleId(tenantId, roleCode);
        Instant now = Instant.now();
        TenantUserRole assignment = userRoleRepository.save(new TenantUserRole(
                UUID.randomUUID(), tenantId, userId, roleCode, roleId, departmentId, grantedBy, now
        ));
        String normalizedCode = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        if (RoleConstants.TENANT_ORG_ADMIN.equals(normalizedCode)) {
            scopeRepository.save(TenantUserRoleScope.organization(tenantId, assignment.getId(), grantedBy, now));
        } else if (departmentId != null) {
            scopeRepository.save(TenantUserRoleScope.department(tenantId, assignment.getId(), departmentId, grantedBy, now));
        } else if (RoleConstants.TENANT_EMPLOYEE.equals(normalizedCode)) {
            scopeRepository.save(TenantUserRoleScope.assignedOnly(tenantId, assignment.getId(), grantedBy, now));
            scopeRepository.save(TenantUserRoleScope.requesterOwned(tenantId, assignment.getId(), grantedBy, now));
        } else {
            scopeRepository.save(TenantUserRoleScope.pendingReview(tenantId, assignment.getId(), "ASSIGN_ROLE_NO_DEPT", grantedBy, now));
        }
    }

    @Transactional
    public void replaceUserRoles(UUID tenantId, UUID userId, List<String> roleCodes, UUID departmentId, UUID grantedBy) {
        userRoleRepository.deleteByTenantIdAndUserId(tenantId, userId);
        userRoleRepository.flush();
        for (String roleCode : roleCodes) {
            assignRole(tenantId, userId, roleCode, departmentId, grantedBy);
        }
        userRepository.findByIdAndTenantId(userId, tenantId).ifPresent(u -> {
            u.bumpTokenVersion(Instant.now());
            userRepository.save(u);
        });
        revokeAllRefreshTokensForUser(userId, "USER_ROLES_REPLACED");
    }

    @Transactional
    public void revokeAllRefreshTokensForUser(UUID userId, String reason) {
        Instant now = Instant.now();
        List<RefreshToken> activeTokens = refreshTokenRepository
                .findByActorIdAndScopeAndRevokedAtIsNull(userId, PrincipalScope.TENANT.name());
        for (RefreshToken token : activeTokens) {
            token.revoke(now, reason, null);
            refreshTokenRepository.save(token);
        }
    }

    @Transactional
    public void revokeAllRefreshTokensForTenant(UUID tenantId, String reason) {
        Instant now = Instant.now();
        List<RefreshToken> activeTokens = refreshTokenRepository.findByTenantIdAndRevokedAtIsNull(tenantId);
        for (RefreshToken token : activeTokens) {
            token.revoke(now, reason, null);
            refreshTokenRepository.save(token);
        }
    }

    @Transactional
    public String issueReactivationChallenge(UUID tenantId, UUID userId, Instant expiresAt) {
        for (ReactivationChallenge old : reactivationChallengeRepository.findByTenantIdAndUserIdAndStatus(tenantId, userId, "PENDING")) {
            old.revoke();
            reactivationChallengeRepository.save(old);
        }
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        String rawToken = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = sha256Hex(rawToken);
        reactivationChallengeRepository.save(new ReactivationChallenge(
                UUID.randomUUID(), tenantId, userId, hash, expiresAt, Instant.now()
        ));
        return rawToken;
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void verifyAndConsumeReactivationChallenge(UUID tenantId, UUID userId, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Reactivation challenge token is required");
        }
        String hash = sha256Hex(rawToken.trim());
        ReactivationChallenge challenge = reactivationChallengeRepository
                .findByTenantUserAndHashForUpdate(tenantId, userId, hash)
                .orElse(null);
        if (challenge == null) {
            for (ReactivationChallenge pending : reactivationChallengeRepository.findByTenantIdAndUserIdAndStatus(tenantId, userId, "PENDING")) {
                pending.recordFailedAttempt();
                reactivationChallengeRepository.save(pending);
            }
            throw new IllegalArgumentException("Invalid reactivation challenge token");
        }
        Instant now = Instant.now();
        if (!challenge.isPendingAndValid(now)) {
            throw new IllegalArgumentException("Reactivation challenge is expired, already used, or locked");
        }
        int consumed = reactivationChallengeRepository.consumeIfPendingAndValid(challenge.getId(), now);
        if (consumed == 0) {
            throw new IllegalArgumentException("Reactivation challenge could not be redeemed");
        }
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public void clearUserRoles(UUID tenantId, UUID userId) {
        userRoleRepository.deleteByTenantIdAndUserId(tenantId, userId);
        userRoleRepository.flush();
    }

    @Transactional(readOnly = true)
    public Optional<Role> findTenantRoleByCode(UUID tenantId, String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = roleCode.trim().toUpperCase(Locale.ROOT);
        return roleRepository.findByTenantIdAndCode(tenantId, normalized)
                .or(() -> roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.TENANT.name(), normalized))
                .filter(role -> PrincipalScope.TENANT.name().equals(role.getScope()));
    }

    @Transactional(readOnly = true)
    public boolean isPrivilegedTenantRole(UUID tenantId, String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return false;
        }
        String normalized = roleCode.trim().toUpperCase(Locale.ROOT);
        if (RoleConstants.TENANT_ORG_ADMIN.equals(normalized) || RoleConstants.TENANT_DEPT_MANAGER.equals(normalized)) {
            return true;
        }
        return findTenantRoleByCode(tenantId, normalized)
                .map(role -> {
                    List<UUID> permIds = rolePermissionRepository.findByRoleId(role.getId()).stream()
                            .map(RolePermission::getPermissionId)
                            .toList();
                    if (permIds.isEmpty()) {
                        return false;
                    }
                    return permissionRepository.findAllById(permIds).stream()
                            .map(Permission::getCode)
                            .anyMatch(PRIVILEGED_PERMISSIONS::contains);
                })
                .orElse(false);
    }

    private UUID resolveRoleId(UUID tenantId, String roleCode) {
        return findTenantRoleByCode(tenantId, roleCode)
                .map(Role::getId)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EmployeeDesignationSnapshot> readEmployeeDesignationSnapshot(UUID tenantId, UUID userId) {
        return userRepository.findByIdAndTenantId(userId, tenantId)
                .map(u -> new EmployeeDesignationSnapshot(
                        u.getId(),
                        u.getTenantId(),
                        u.getPrimaryDepartmentId(),
                        u.getDesignationId(),
                        u.isActive()
                ));
    }

    @Override
    @Transactional
    public EmployeeDesignationSnapshot lockEmployeeForDesignationUpdate(UUID tenantId, UUID userId) {
        TenantUser user = userRepository.findByIdAndTenantIdForUpdate(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found in organization"));
        return new EmployeeDesignationSnapshot(
                user.getId(),
                user.getTenantId(),
                user.getPrimaryDepartmentId(),
                user.getDesignationId(),
                user.isActive()
        );
    }

    @Override
    @Transactional
    public void applyDesignationPointer(UUID tenantId, UUID userId, UUID newDesignationId, Instant now) {
        TenantUser user = userRepository.findByIdAndTenantIdForUpdate(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found in organization"));
        user.updateDesignationId(newDesignationId, now);
        userRepository.save(user);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsActiveEmployeeWithDesignation(UUID tenantId, UUID designationId) {
        return userRepository.existsByTenantIdAndDesignationIdAndStatus(tenantId, designationId, TenantUserStatus.ACTIVE);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EmployeeMembershipSnapshot> readSnapshot(UUID tenantId, UUID userId) {
        return userRepository.findByIdAndTenantId(userId, tenantId)
                .map(IdentityUserService::toMembershipSnapshot);
    }

    @Override
    @Transactional
    public EmployeeMembershipSnapshot lockEmployeeForTransfer(UUID tenantId, UUID userId) {
        TenantUser user = userRepository.findByIdAndTenantIdForUpdate(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found in organization"));
        return toMembershipSnapshot(user);
    }

    @Override
    @Transactional
    public void applyPrimaryMembership(
            UUID tenantId,
            UUID userId,
            UUID departmentId,
            UUID teamId,
            UUID businessUnitId,
            UUID branchId,
            UUID locationId,
            Instant now
    ) {
        TenantUser user = userRepository.findByIdAndTenantIdForUpdate(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found in organization"));
        user.applyPrimaryMembership(departmentId, teamId, businessUnitId, branchId, locationId, now);
        userRepository.save(user);
    }

    @Override
    @Transactional
    public int revokeNonOrgScopesForUser(UUID tenantId, UUID userId) {
        List<TenantUserRole> assignments = userRoleRepository.findByTenantIdAndUserId(tenantId, userId);
        if (assignments.isEmpty()) {
            return 0;
        }
        List<UUID> assignmentIds = assignments.stream().map(TenantUserRole::getId).toList();
        List<TenantUserRoleScope> activeScopes = scopeRepository
                .findByTenantIdAndTenantUserRoleIdInAndScopeStatus(tenantId, assignmentIds, ScopeStatus.ACTIVE);
        int revoked = 0;
        for (TenantUserRoleScope scope : activeScopes) {
            if (scope.getScopeType() != ScopeType.ORGANIZATION) {
                scope.revoke();
                scopeRepository.save(scope);
                revoked++;
            }
        }
        if (revoked > 0) {
            userRepository.findByIdAndTenantIdForUpdate(userId, tenantId).ifPresent(user -> {
                user.bumpTokenVersion(Instant.now());
                userRepository.save(user);
            });
            revokeAllRefreshTokensForUser(userId, "EMPLOYEE_TRANSFER_SCOPE_REVOKED");
        }
        return revoked;
    }

    /**
     * Resolves the user's current live active role codes. Returns an empty set if the user
     * does not exist or is not ACTIVE (prevents stale authorization snapshots in async workers).
     */
    @Transactional(readOnly = true)
    public Set<String> findActiveRoleCodesForUser(UUID tenantId, UUID userId) {
        Optional<TenantUser> userOpt = userRepository.findByIdAndTenantId(userId, tenantId);
        if (userOpt.isEmpty() || userOpt.get().getStatus() != TenantUserStatus.ACTIVE) {
            return Set.of();
        }
        List<TenantUserRole> assignments = userRoleRepository.findByTenantIdAndUserId(tenantId, userId);
        if (assignments.isEmpty()) {
            return Set.of();
        }
        List<UUID> assignmentIds = assignments.stream().map(TenantUserRole::getId).toList();
        Set<UUID> activeAssignmentIds = scopeRepository
                .findByTenantIdAndTenantUserRoleIdInAndScopeStatus(tenantId, assignmentIds, ScopeStatus.ACTIVE)
                .stream()
                .map(TenantUserRoleScope::getTenantUserRoleId)
                .collect(java.util.stream.Collectors.toSet());
        return assignments.stream()
                .filter(a -> activeAssignmentIds.contains(a.getId()))
                .map(TenantUserRole::getRoleCode)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Reconstructs an active tenant user's server-derived AuthenticatedPrincipal from live DB state.
     * Never grants permissions on top of what the user currently holds; returns empty if missing or not ACTIVE.
     */
    @Transactional(readOnly = true)
    public Optional<AuthenticatedPrincipal> loadActiveTenantPrincipal(UUID tenantId, UUID userId) {
        if (tenantId == null || userId == null) {
            return Optional.empty();
        }
        Optional<TenantUser> userOpt = userRepository.findByIdAndTenantId(userId, tenantId)
                .filter(TenantUser::isActive);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }
        TenantUser user = userOpt.get();
        Set<String> activeRoles = findActiveRoleCodesForUser(tenantId, userId);
        return Optional.of(new AuthenticatedPrincipal(
                user.getId(),
                PrincipalScope.TENANT,
                user.getTenantId(),
                user.getOrganizationId(),
                user.getNormalizedEmail(),
                activeRoles,
                user.getTokenVersion(),
                "workflow-initiator"
        ));
    }

    private static EmployeeMembershipSnapshot toMembershipSnapshot(TenantUser u) {
        return new EmployeeMembershipSnapshot(
                u.getId(),
                u.getTenantId(),
                u.isActive(),
                u.getPrimaryDepartmentId(),
                u.getPrimaryTeamId(),
                u.getPrimaryBusinessUnitId(),
                u.getPrimaryBranchId(),
                u.getPrimaryLocationId()
        );
    }
}
