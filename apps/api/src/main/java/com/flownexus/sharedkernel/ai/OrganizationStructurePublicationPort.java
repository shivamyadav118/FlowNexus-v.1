package com.flownexus.sharedkernel.ai;

import java.util.List;
import java.util.UUID;

/**
 * Generic publication port for AI-proposed organization structures (CR-10 / ARCH-DEC-04).
 */
public interface OrganizationStructurePublicationPort {

    record BusinessUnitSpec(String code, String name, String description) {}
    record BranchSpec(String code, String name, String description) {}
    record LocationSpec(String code, String name, String branchCode, String city, String country) {}
    record DepartmentSpec(String name, String businessUnitCode, List<String> teamNames) {}

    record OrgStructureProposalPayload(
            List<BusinessUnitSpec> businessUnits,
            List<BranchSpec> branches,
            List<LocationSpec> locations,
            List<DepartmentSpec> departments
    ) {}

    void publish(UUID tenantId, UUID organizationId, UUID actorId, OrgStructureProposalPayload payload);
}
