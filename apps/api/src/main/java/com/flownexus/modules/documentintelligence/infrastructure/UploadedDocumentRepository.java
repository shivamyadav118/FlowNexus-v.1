package com.flownexus.modules.documentintelligence.infrastructure;

import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UploadedDocumentRepository extends JpaRepository<UploadedDocument, UUID> {

    List<UploadedDocument> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    Optional<UploadedDocument> findByIdAndTenantId(UUID id, UUID tenantId);
}
