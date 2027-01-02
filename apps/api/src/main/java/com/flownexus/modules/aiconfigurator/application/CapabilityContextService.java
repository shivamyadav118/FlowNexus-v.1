package com.flownexus.modules.aiconfigurator.application;

import com.flownexus.sharedkernel.operations.OperationCatalogPort;
import com.flownexus.sharedkernel.operations.OperationExecutionMode;
import com.flownexus.sharedkernel.operations.OperationSummary;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Controlled read-only capability discovery adapter for the Organization Intelligence AI (Phase 2).
 * Strictly enforces tenant enablement and actor authorization via OperationCatalogPort.
 */
@Service
public class CapabilityContextService {

    private final OperationCatalogPort operationCatalogPort;

    public CapabilityContextService(OperationCatalogPort operationCatalogPort) {
        this.operationCatalogPort = operationCatalogPort;
    }

    @Transactional(readOnly = true)
    public List<OperationSummary> listAuthorizedCapabilities(AuthenticatedPrincipal actor) {
        if (operationCatalogPort == null || actor == null) {
            return List.of();
        }
        return operationCatalogPort.listEnabledAndAuthorized(actor).stream()
                .filter(op -> op.executionMode() == OperationExecutionMode.READ_ONLY)
                .toList();
    }

    @Transactional(readOnly = true)
    public String formatCapabilityContext(AuthenticatedPrincipal actor) {
        List<OperationSummary> ops = listAuthorizedCapabilities(actor);
        if (ops.isEmpty()) {
            return "No tenant-enabled read-only business operations are currently authorized for this actor.";
        }
        StringBuilder sb = new StringBuilder();
        for (OperationSummary op : ops) {
            sb.append("- Operation Code: ").append(op.operationCode())
                    .append(" (v").append(op.contractVersion()).append(", mode=").append(op.executionMode())
                    .append(", permission=").append(op.requiredPermission()).append("): ")
                    .append(op.description()).append('\n');
        }
        return sb.toString();
    }
}
