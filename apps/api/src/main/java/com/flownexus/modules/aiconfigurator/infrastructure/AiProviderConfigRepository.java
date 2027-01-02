package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiProviderConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiProviderConfigRepository extends JpaRepository<AiProviderConfig, java.util.UUID> {
    List<AiProviderConfig> findByEnabledTrue();
}
