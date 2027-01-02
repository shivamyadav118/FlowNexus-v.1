package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiKnowledgeEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AiKnowledgeEntryRepository extends JpaRepository<AiKnowledgeEntry, UUID> {

    @Query("""
            SELECT k FROM AiKnowledgeEntry k
             WHERE k.active = TRUE
               AND (k.tenantId IS NULL OR k.tenantId = :tenantId)
             ORDER BY k.createdAt ASC
            """)
    List<AiKnowledgeEntry> findActiveForTenantOrGlobal(@Param("tenantId") UUID tenantId);
}
