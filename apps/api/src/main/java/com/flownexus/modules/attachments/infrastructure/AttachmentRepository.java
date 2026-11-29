package com.flownexus.modules.attachments.infrastructure;

import com.flownexus.modules.attachments.domain.Attachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AttachmentRepository extends JpaRepository<Attachment, UUID> {

    Optional<Attachment> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Attachment> findAllByTenantIdAndInstanceId(UUID tenantId, UUID instanceId);
}
