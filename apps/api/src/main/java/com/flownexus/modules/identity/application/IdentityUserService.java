package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.RefreshToken;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.PermissionRepository;
import com.flownexus.modules.identity.infrastructure.RefreshTokenRepository;
import com.flownexus.modules.identity.infrastructure.RolePermissionRepository;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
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
public class IdentityUserService {

    private static final Set<String> PRIVILEGED_PERMISSIONS = Set.of("RBAC_ROLE_MANAGE", "ORG_EMPLOYEE_MANAGE");

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionRepository permissionRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    public IdentityUserService(
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository,
            PermissionRepository permissionRepository,
            RefreshTokenRepository refreshTokenRepository
    ) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionRepository = permissionRepository;
        this.refreshTokenRepository = refreshTokenRepository;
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
    public List<TenantUser> listByTenantId(UUID tenantId) {
        return userRepository.findAll().stream()
                .filter(u -> u.getTenantId().equals(tenantId))
                .toList();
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
        userRoleRepository.save(new TenantUserRole(
                UUID.randomUUID(), tenantId, userId, roleCode, roleId, departmentId, grantedBy, Instant.now()
        ));
    }

    @Transactional
    public void replaceUserRoles(UUID tenantId, UUID userId, List<String> roleCodes, UUID departmentId, UUID grantedBy) {
        userRoleRepository.deleteByTenantIdAndUserId(tenantId, userId);
        userRoleRepository.flush();
        for (String roleCode : roleCodes) {
            assignRole(tenantId, userId, roleCode, departmentId, grantedBy);
        }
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
}
