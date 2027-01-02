package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiProposal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AiProposalRepository extends JpaRepository<AiProposal, UUID> {
    List<AiProposal> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<AiProposal> findByIdAndTenantId(UUID id, UUID tenantId);
}
