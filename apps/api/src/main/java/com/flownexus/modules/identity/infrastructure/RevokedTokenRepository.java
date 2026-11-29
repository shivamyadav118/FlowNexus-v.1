package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.RevokedToken;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RevokedTokenRepository extends JpaRepository<RevokedToken, String> {
    boolean existsByJti(String jti);
}
