# FlowNexus — Phase P-0B Implementation, Verification & Requirements Comparison Report

**Phase:** `P-0B` — Transactional Outbox Hardening (`OUTBOX-01`, `CR-15`, `CR-16`) & `sharedkernel` `CR-08` Purity  
**Date:** `2026-12-30`  
**Status:** `PASS` (H2 + PostgreSQL 16.14 + V20 Migration + ArchUnit Verified)

---

## 1. Changes Implemented

1. **Database Migration (`V20__outbox_hardening_and_dedup.sql`):**
   - Preserved `V1`–`V19` untouched.
   - Added `correlation_id`, `attempt_count`, `max_attempts`, `next_attempt_at`, `locked_by`, `lease_expires_at`, `last_error`, `dead_lettered_at` to `outbox_events`.
   - Migrated legacy statuses (`PUBLISHED -> DISPATCHED`, `FAILED -> RETRY_SCHEDULED`) and updated `chk_outbox_status` to `('PENDING', 'IN_FLIGHT', 'DISPATCHED', 'RETRY_SCHEDULED', 'DEAD_LETTER')`.
   - Added `idx_outbox_claim` and `idx_outbox_lease_expiry`, plus `outbox_consumer_dedup` with `UNIQUE (tenant_id, event_id, consumer_name)`.
2. **`sharedkernel` Contracts (`CR-08`):**
   - Added domain-agnostic `DomainEntityRef`, `OutboxEnvelope`, and `OutboxEventHandler` SPI.
   - Strengthened `ModuleBoundaryTest` with `sharedkernelMustNotContainDomainSpecificEvents_Cr08` and `workflowruntimeMustNotDependOnManufacturingOrDashboards`.
3. **3-Phase Transactional Outbox (`OUTBOX-01`, `CR-16`):**
   - `OutboxClaimService` (`Tx A`, `REQUIRES_NEW`): `FOR UPDATE SKIP LOCKED` claim + lease acquisition + `attemptCount` increment.
   - `OutboxDispatcher` (Zero DB Tx held): `@Scheduled` bounded `ExecutorService`, `TenantContext`/MDC propagation with `finally` cleanup, Micrometer/atomic counters, `@PreDestroy` graceful shutdown, and expired-lease sweeper.
   - `OutboxAckService` (`Tx B`, `REQUIRES_NEW`): `DISPATCHED` ack, jittered exponential backoff (`RETRY_SCHEDULED`), `DEAD_LETTER` exhaustion, and `reclaimExpiredLeases()`.
   - `OutboxConsumerDeduplicationService` (`Propagation.MANDATORY`): PostgreSQL `ON CONFLICT DO NOTHING` (`insertIgnore`) + H2-compatible atomic check inside consumer's local ACID transaction.
4. **Authorized DLQ Replay & Metrics:**
   - Added `POST /api/outbox/{id}/replay` (`SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` / `OUTBOX_DLQ_REPLAY`, returning `404` cross-tenant, `403` unauthorized, `200` + `AuditEvent` for authorized), `POST /api/platform/outbox/{id}/replay`, and `GET /api/platform/outbox/metrics`.

---

## 2. Test Execution Results (Post-Final-Edit)

| Suite / Profile | Tests Run | Failures | Errors | Skipped | Result |
|---|---|---|---|---|---|
| `ModuleBoundaryTest` (ArchUnit) | 5 | 0 | 0 | 0 | **PASS** |
| `PhaseP0BOutboxHardeningTest` (H2 `test`) | 3 | 0 | 0 | 0 | **PASS** |
| `Phase5EmailRecoveryAndHardeningTest` (H2 `test`) | 1 | 0 | 0 | 0 | **PASS** |
| `RestEmailWorkflowsTest` (H2 `test`) | 3 | 0 | 0 | 0 | **PASS** |
| `PostgresP0BOutboxConcurrencyTest` (PostgreSQL 16.14 `postgres`, `V20` applied) | 1 | 0 | 0 | 0 | **PASS** |

---

## 3. Continuous Requirements Comparison (`P-0B`)

- **`OUTBOX-01` & `CR-16`:** All 13 Outbox semantics (including producer-crash-before-ack with `outbox_consumer_dedup`) verified.
- **`CR-08`:** `sharedkernel` contains zero business events, enforced by ArchUnit.
- **Ready for Next Phase:** **`P-1` (`LLD-03` Organization Structure Management)**.
