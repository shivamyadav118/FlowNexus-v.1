package com.flownexus.modules.platform.application;

import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import com.flownexus.modules.platform.infrastructure.PlatformAccountRepository;
import com.flownexus.modules.platform.infrastructure.PlatformRoleAssignmentRepository;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Bootstraps initial Super Admin ONLY when explicitly enabled via deployment configuration/environment.
 * Never embeds hardcoded credentials in source code or Flyway migrations.
 */
@Component
public class PlatformBootstrapRunner implements ApplicationRunner {

    private final boolean enabled;
    private final String email;
    private final String password;
    private final PlatformAccountRepository accountRepository;
    private final PlatformRoleAssignmentRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public PlatformBootstrapRunner(
            @Value("${flownexus.platform.bootstrap.enabled:false}") boolean enabled,
            @Value("${flownexus.platform.bootstrap.email:}") String email,
            @Value("${flownexus.platform.bootstrap.password:}") String password,
            PlatformAccountRepository accountRepository,
            PlatformRoleAssignmentRepository roleRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.enabled = enabled;
        this.email = email;
        this.password = password;
        this.accountRepository = accountRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled || email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (accountRepository.findByNormalizedEmail(normalized).isPresent()) {
            return;
        }
        Instant now = Instant.now();
        UUID accountId = UUID.randomUUID();
        accountRepository.save(new PlatformAccount(
                accountId,
                normalized,
                passwordEncoder.encode(password),
                "Platform Super Admin",
                "ACTIVE",
                now
        ));
        roleRepository.save(new PlatformRoleAssignment(
                UUID.randomUUID(),
                accountId,
                RoleConstants.PLATFORM_SUPER_ADMIN,
                now
        ));
    }
}
