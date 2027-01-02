package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiConversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AiConversationRepository extends JpaRepository<AiConversation, UUID> {

    List<AiConversation> findByTenantIdAndOwnerUserIdAndStatusOrderByLastMessageAtDesc(
            UUID tenantId, UUID ownerUserId, String status);

    Optional<AiConversation> findByIdAndTenantIdAndOwnerUserId(
            UUID id, UUID tenantId, UUID ownerUserId);
}
