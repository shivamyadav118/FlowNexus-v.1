package com.flownexus.sharedkernel.operations;

import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;

import java.util.List;
import java.util.Optional;

/**
 * Read-only discovery port for AI Configurator and non-admin consumers.
 * Must return ONLY operations that are explicitly enabled for the caller's tenant AND authorized for the caller.
 */
public interface OperationCatalogPort {

    List<OperationSummary> listEnabledAndAuthorized(AuthenticatedPrincipal actor);

    Optional<OperationSummary> findEnabledAndAuthorized(AuthenticatedPrincipal actor, String operationCode);
}
