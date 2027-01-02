package com.flownexus.modules.organization.application;

import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.sharedkernel.ai.OrganizationStructurePublicationPort;
import com.flownexus.sharedkernel.security.TenantContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class OrganizationStructurePublicationAdapter implements OrganizationStructurePublicationPort {

    private final StructureCatalogService catalogService;
    private final OrganizationStructureService orgService;

    public OrganizationStructurePublicationAdapter(
            StructureCatalogService catalogService,
            OrganizationStructureService orgService
    ) {
        this.catalogService = catalogService;
        this.orgService = orgService;
    }

    @Override
    @Transactional
    public void publish(UUID tenantId, UUID organizationId, UUID actorId, OrgStructureProposalPayload payload) {
        var actor = TenantContext.requireTenantPrincipal();
        Map<String, UUID> buByCode = new HashMap<>();
        for (BusinessUnit existing : catalogService.listBusinessUnits(tenantId, false)) {
            buByCode.put(existing.getCode(), existing.getId());
        }
        if (payload.businessUnits() != null) {
            for (BusinessUnitSpec bu : payload.businessUnits()) {
                if (!buByCode.containsKey(bu.code().trim().toUpperCase())) {
                    BusinessUnit created = catalogService.createBusinessUnit(
                            tenantId, organizationId, bu.code(), bu.name(), bu.description(), actor);
                    buByCode.put(created.getCode(), created.getId());
                }
            }
        }
        Map<String, UUID> branchByCode = new HashMap<>();
        catalogService.listBranches(tenantId, false).forEach(b -> branchByCode.put(b.getCode(), b.getId()));
        if (payload.branches() != null) {
            for (BranchSpec br : payload.branches()) {
                if (!branchByCode.containsKey(br.code().trim().toUpperCase())) {
                    var created = catalogService.createBranch(
                            tenantId, organizationId, br.code(), br.name(), br.description(), actor);
                    branchByCode.put(created.getCode(), created.getId());
                }
            }
        }
        if (payload.locations() != null) {
            var existingLocCodes = catalogService.listLocations(tenantId, false, null).stream()
                    .map(l -> l.getCode()).collect(java.util.stream.Collectors.toSet());
            for (LocationSpec loc : payload.locations()) {
                if (!existingLocCodes.contains(loc.code().trim().toUpperCase())) {
                    UUID branchId = loc.branchCode() != null ? branchByCode.get(loc.branchCode().trim().toUpperCase()) : null;
                    catalogService.createLocation(
                            tenantId, organizationId, branchId, loc.code(), loc.name(),
                            null, null, loc.city(), null, loc.country(), null, actor);
                }
            }
        }
        if (payload.departments() != null) {
            Map<String, Department> existingDepts = new HashMap<>();
            orgService.listActiveDepartments(tenantId).forEach(d -> existingDepts.put(d.getName().toLowerCase(), d));
            for (DepartmentSpec deptSpec : payload.departments()) {
                Department dept = existingDepts.get(deptSpec.name().trim().toLowerCase());
                if (dept == null) {
                    UUID buId = deptSpec.businessUnitCode() != null
                            ? buByCode.get(deptSpec.businessUnitCode().trim().toUpperCase())
                            : null;
                    dept = orgService.createDepartment(tenantId, organizationId, deptSpec.name(), buId, actor);
                }
                if (deptSpec.teamNames() != null) {
                    var existingTeams = orgService.listActiveTeamsByDepartment(tenantId, dept.getId()).stream()
                            .map(t -> t.getName().toLowerCase()).collect(java.util.stream.Collectors.toSet());
                    for (String teamName : deptSpec.teamNames()) {
                        if (!existingTeams.contains(teamName.trim().toLowerCase())) {
                            orgService.createTeam(tenantId, dept.getId(), teamName, actor);
                        }
                    }
                }
            }
        }
    }
}
