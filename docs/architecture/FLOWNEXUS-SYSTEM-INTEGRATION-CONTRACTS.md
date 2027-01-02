# FlowNexus — System Integration Contracts

**Version:** `2.0`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Scope:** API & Event Contracts, `CR-08` Event Ownership, `CR-15`/`CR-16`/`OUTBOX-01` Complete Outbox Spec, HTTP Transaction Rules  
**Date:** `2026-12-29`

---

## 1. REST API & Integration Conventions

- **Versioning & Paths:** Existing controllers use `/api/...` (and `/api/v1/auth/...` for email verification). New domain modules (`manufacturing`, `ai-configurator`, `dashboard-engine`, `reporting-export`) MUST use `/api/v1/...` or consistent tenant-scoped paths without breaking existing `/api/**` routes.
- **DTO Isolation:** Never expose JPA persistence entities directly from `@RestController` endpoints. Always map to explicit Request/Response DTOs.
- **Correlation & Observability:** `CorrelationIdFilter` propagates `X-Correlation-Id` across HTTP requests, MDC (`actorId`, `tenantId`), `outbox_events.correlation_id`, and `audit_events`.
- **Pagination & Filtering:** Standard `page`, `size`, `sort`, `status`, and search query parameters; bounded max page size (`100`).
- **Idempotency:** Mutating command endpoints (`SalesOrder` submit, `GoodsReceipt`, `DispatchOrder`, AI proposal publish) require `Idempotency-Key` header or unique domain reference.
- **Error Contract:** `GlobalExceptionHandler` maps domain/validation/conflict/auth errors to structured JSON without leaking SQL or stack traces.
- **OpenAPI:** Springdoc OpenAPI specification generated at `app-bootstrap` covering all tenant and platform endpoints.

---

## 2. Domain Event & Port Ownership (`CR-08`, `CR-09`, `CR-10`)

| Contract / Event | Owning Module | Package | Consumers / Implementers |
|---|---|---|---|
| `OutboxEnvelope` (`eventId`, `tenantId`, `correlationId`, `aggregateType`, `aggregateId`, `payloadJson`) | `sharedkernel` | `sharedkernel.outbox` (P-0B) | All modules |
| `TenantContext`, `AuthenticatedPrincipal`, `AuthorizationEvaluator`, `DomainEntityRef` | `sharedkernel` | `sharedkernel.security` / `domain` | All modules |
| `EmailProvider`, `EmailDispatchService` | `sharedkernel` | `sharedkernel.mail` | `platform`, `identity`, `notifications` |
| `WorkflowOutcomeEvent` (`APPROVED`, `REJECTED`, `CANCELLED`, `REWORK`) | `workflowruntime` | `workflowruntime.api` | `manufacturing`, `sla`, `audit` |
| `ManufacturingOrderEvent`, `ProductionBatchCompletedEvent`, `QualityInspectionFailedEvent` | `manufacturing` | `manufacturing.api` | `audit`, `notifications` |
| `DashboardWidgetDataProvider` (read-only SPI) | `dashboard-engine` | `dashboard.spi` (P-3) | Implemented by `organization`, `workflowruntime`, `sla` (P-3), `manufacturing` (P-4) |
| `OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, `DashboardConfigPublicationPort` | Target modules / generic port contract | `*.api` | Invoked by `ai-configurator` (P-2) |

---

## 3. Complete Transactional Outbox Specification (`CR-15`, `CR-16`, `OUTBOX-01`)

> **Baseline Reality Check:** Currently (`V6`), `outbox_events` and `NotificationService.recordOutboxEvent` exist, but there is **no `@Scheduled` background dispatcher**, no lease/retry/DLQ columns, and no `outbox_consumer_dedup` table. Full Outbox hardening is scheduled in **`P-0B`**.

### 3.1 Full 13-Point Lifecycle & Recovery Semantics (`CR-16`)
1. **Event Creation:** Producer writes domain state + `outbox_events` row (`status = 'PENDING'`, `tenant_id`, `correlation_id`, `attempt_count = 0`, `next_attempt_at = NOW()`) in the **same local ACID transaction**.
2. **Claim & Lease (`Tx A`):** Short ACID Tx executes `SELECT ... FROM outbox_events WHERE status IN ('PENDING', 'RETRY_SCHEDULED') AND next_attempt_at <= NOW() ORDER BY created_at ASC FOR UPDATE SKIP LOCKED LIMIT :batchSize`, sets `status = 'IN_FLIGHT'`, `locked_by = :workerId`, `lease_expires_at = NOW() + :leaseDuration`, increments `attempt_count`, and **commits immediately**.
3. **External Dispatch (Zero DB Tx Held):** Worker dispatches outside any DB transaction/lock using a bounded thread pool (`ThreadPoolTaskExecutor`).
4. **Acknowledgement (`Tx B`):** On success -> `status = 'DISPATCHED'`, `dispatched_at = NOW()`, clears `locked_by` & `lease_expires_at`.
5. **Retry & Jittered Backoff (`Tx B`):** On transient failure when `attempt_count < max_attempts` -> `status = 'RETRY_SCHEDULED'`, `next_attempt_at = NOW() + min(maxDelay, baseDelay * 2^(attempt_count - 1)) * uniformRandom(0.5, 1.0)`, `last_error = truncated(ex)`.
6. **Dead-Letter Handling (`Tx B`):** When `attempt_count >= max_attempts` -> `status = 'DEAD_LETTER'`, `dead_lettered_at = NOW()`, clears lease, retains `last_error`.
7. **Lease Expiration Recovery:** Sweeper job reclaims `IN_FLIGHT` rows where `lease_expires_at < NOW()`, resetting to `RETRY_SCHEDULED` (or `DEAD_LETTER` if `attempt_count >= max_attempts`).
8. **Worker Restart:** Because leases are persisted in PostgreSQL (`locked_by`, `lease_expires_at`), a crashed worker's in-flight rows automatically expire and are reclaimed by surviving/restarted workers.
9. **Consumer Deduplication & Producer-Crash-Before-Ack:**
   - **Delivery Guarantee:** **At-least-once delivery** with **idempotent consumers**.
   - If a consumer successfully processes an event and commits its local Tx, but the Outbox worker crashes before committing `Tx B` (`DISPATCHED`), the lease expires and the worker redelivers the event.
   - The consumer executes `INSERT INTO outbox_consumer_dedup (tenant_id, event_id, consumer_name, processed_at) VALUES (...) ON CONFLICT DO NOTHING` inside its local ACID Tx. If `0` rows inserted, the consumer skips domain mutation and returns success so `Tx B` marks the event `DISPATCHED`.
10. **Replay Authorization:** Replaying `DEAD_LETTER` rows requires `ROLE_PLATFORM_SUPER_ADMIN` or `ORG_ADMIN` with `OUTBOX_DLQ_REPLAY` (tenant-scoped), resets `status = 'PENDING'`, `attempt_count = 0`, and writes an `AuditEvent`.
11. **Tenant Context:** Worker populates `TenantContext` / MDC from `outbox_events.tenant_id` before invoking tenant-scoped consumers and clears it in a `finally` block.
12. **Attempt-Count Semantics:** `attempt_count` increments in `Tx A` (claim) so crash loops during dispatch still bound retries toward `max_attempts`.
13. **Observability:** Expose Micrometer/Actuator metrics (`outbox.pending.count`, `outbox.in_flight.count`, `outbox.dead_letter.count`, `outbox.dispatch.latency`) and structured logs with `eventId`, `tenantId`, `correlationId`.

---

## 4. HTTP Read vs. Write Transaction Rule

- **Read-Only Endpoints (`GET`, `dashboard-engine` widget queries):** `@Transactional(readOnly = true)`, zero `FOR UPDATE` locks, zero `outbox_events` writes.
- **Write Endpoints (`POST`/`PUT`/`PATCH`/`DELETE`):** Bounded local ACID Tx following global lock order, writing Outbox events in the same Tx, never performing network/HTTP calls inside the DB Tx (`CR-15`).
