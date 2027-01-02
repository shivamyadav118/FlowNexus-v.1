package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AiProposalVersionRepository extends JpaRepository<AiProposalVersion, UUID> {
    List<AiProposalVersion> findByTenantIdAndProposalIdOrderByVersionNumberDesc(UUID tenantId, UUID proposalId);
    Optional<AiProposalVersion> findByTenantIdAndProposalIdAndVersionNumber(UUID tenantId, UUID proposalId, int versionNumber);
    Optional<AiProposalVersion> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);
}
