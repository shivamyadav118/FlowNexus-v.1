package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Application service for identity operations needed by other modules.
 * Keeps identity.infrastructure encapsulated within the identity module boundary.
 */
@Service
public class IdentityUserService {

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository roleRepository;

    public IdentityUserService(TenantUserRepository userRepository, TenantUserRoleRepository roleRepository) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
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
        roleRepository.save(new TenantUserRole(UUID.randomUUID(), tenantId, userId, roleCode));
    }
}
