package com.flownexus.modules.aiconfigurator.infrastructure;

import com.flownexus.modules.aiconfigurator.domain.AiConversationMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AiConversationMessageRepository extends JpaRepository<AiConversationMessage, UUID> {

    List<AiConversationMessage> findByTenantIdAndConversationIdOrderBySequenceNoAsc(
            UUID tenantId, UUID conversationId);

    int countByConversationId(UUID conversationId);
}
