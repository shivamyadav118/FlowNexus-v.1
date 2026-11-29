package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.PlatformRoleAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PlatformRoleAssignmentRepository extends JpaRepository<PlatformRoleAssignment, UUID> {
    List<PlatformRoleAssignment> findByPlatformAccountId(UUID platformAccountId);
}
