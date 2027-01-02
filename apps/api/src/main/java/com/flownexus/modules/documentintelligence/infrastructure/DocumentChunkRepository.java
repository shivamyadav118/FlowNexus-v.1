package com.flownexus.modules.documentintelligence.infrastructure;

import com.flownexus.modules.documentintelligence.domain.DocumentChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, UUID> {

    List<DocumentChunk> findByTenantIdAndDocumentIdOrderByChunkIndexAsc(UUID tenantId, UUID documentId);

    List<DocumentChunk> findByTenantIdAndContentTextContainingIgnoreCase(UUID tenantId, String query);
}
