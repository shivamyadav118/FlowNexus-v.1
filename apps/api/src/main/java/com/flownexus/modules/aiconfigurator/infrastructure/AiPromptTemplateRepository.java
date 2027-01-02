package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiPromptTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AiPromptTemplateRepository extends JpaRepository<AiPromptTemplate, UUID> {
    Optional<AiPromptTemplate> findTopByTemplateCodeAndActiveTrueOrderByVersionNumberDesc(String templateCode);
}
