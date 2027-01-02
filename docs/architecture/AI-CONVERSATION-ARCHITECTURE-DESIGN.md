# FlowNexus — Persistent AI Conversation & Live LLM Provider Architecture Design

> **Status:** ARCHITECTURE DESIGN ONLY (Phase 5 — Production Cleanup Deliverable)
> **Implementation Constraint:** Preserves CR-04 and `CONF-01` / `AI-WF-DEC-01`. No direct AI mutation of live business configuration is permitted.

---

## 1. Purpose & Design Scope

This document defines the target architecture for upgrading FlowNexus's AI Assistant (`aiconfigurator` + `docintelligence` modules) from stateless single-turn generation to **multi-turn, persistent, tenant- and user-owned AI conversations** backed by a pluggable live LLM provider abstraction (`AiModelProvider`), while strictly preserving the existing **immutable proposal review and human approval lifecycle**.

### Non-Goals / Guardrails
- **Zero Bypass of Human Approval:** AI outputs may only produce versioned draft artifacts (`AiOrganizationProposal` / `WorkflowDraft`), never direct mutations to `departments`, `teams`, `designations`, `roles`, `workflow_definitions`, or `mfg_*` tables.
- **No Premature Schema Execution:** Flyway migrations described here are **proposed design contracts** for the dedicated AI persistence sprint (subsequent to the current release). Existing historical migrations `V1`–`V28` remain untouched.

---

## 2. Domain Model: Conversation & Message Entities

### 2.1 `AiConversation`
Represents a logical multi-turn design thread scoped strictly to a single `(tenant_id, owner_user_id)`.

| Column / Field | Type | Constraints / Notes |
|---|---|---|
| `id` | `UUID` | Primary key |
| `tenant_id` | `UUID` | `NOT NULL`, indexed, immutable |
| `organization_id` | `UUID` | `NOT NULL` |
| `owner_user_id` | `UUID` | `NOT NULL` — creator (`TenantUser.id`) |
| `title` | `VARCHAR(160)` | `NOT NULL`, auto-derived from first prompt or user-edited |
| `context_type` | `VARCHAR(32)` | `ORG_STRUCTURE`, `WORKFLOW_DESIGN`, `GENERAL_OPS` |
| `status` | `VARCHAR(24)` | `ACTIVE`, `ARCHIVED` |
| `attached_document_ids_json` | `TEXT` | JSON array of ingested `IngestedDocument.id` references scoped to same `tenant_id` |
| `latest_proposal_id` | `UUID` | Nullable FK/ref to most recent `AiOrganizationProposal` generated in this thread |
| `model_provider` | `VARCHAR(64)` | e.g., `GEMINI`, `OPENAI`, `DETERMINISTIC_FALLBACK` |
| `last_message_at` | `TIMESTAMPTZ` | `NOT NULL` (for cursor sorting) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `updatable = false` |
| `archived_at` | `TIMESTAMPTZ` | Nullable |

### 2.2 `AiConversationMessage`
Append-only chronological message log within an `AiConversation`.

| Column / Field | Type | Constraints / Notes |
|---|---|---|
| `id` | `UUID` | Primary key |
| `conversation_id` | `UUID` | `NOT NULL`, FK -> `ai_conversations(id)` |
| `tenant_id` | `UUID` | `NOT NULL` (defense-in-depth denormalization for tenant-scoped queries) |
| `sequence_no` | `INTEGER` | `NOT NULL`, unique per `(conversation_id, sequence_no)` |
| `role` | `VARCHAR(16)` | `USER`, `ASSISTANT`, `SYSTEM_SUMMARY` |
| `content_text` | `TEXT` | `NOT NULL`, raw user prompt or assistant markdown summary |
| `structured_payload_json` | `TEXT` | Nullable validated JSON preview attached to assistant turn |
| `generated_proposal_id` | `UUID` | Nullable reference to immutable `AiOrganizationProposal.id` |
| `generated_proposal_version` | `INTEGER` | Nullable snapshot version number |
| `provider_name` | `VARCHAR(64)` | e.g., `gemini-2.5-pro` |
| `prompt_tokens` | `INTEGER` | Non-negative telemetry counter |
| `completion_tokens` | `INTEGER` | Non-negative telemetry counter |
| `latency_ms` | `BIGINT` | End-to-end provider call duration |
| `redaction_applied` | `BOOLEAN` | `NOT NULL DEFAULT false` — indicates PII scrubbing ran prior to LLM egress |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `updatable = false` |

### 2.3 Proposed Indexes & Flyway Table Sketch
- `UNIQUE (conversation_id, sequence_no)` prevents race conditions or out-of-order turns when two tabs post concurrently (optimistic/serial locking on `ai_conversations.id`).
- `INDEX idx_ai_conv_tenant_owner_last (tenant_id, owner_user_id, status, last_message_at DESC)` enables fast user sidebar loading.
- `INDEX idx_ai_msg_tenant_conv_seq (tenant_id, conversation_id, sequence_no ASC)` ensures deterministic replay without cross-tenant leakage.

---

## 3. Tenant & User Ownership Model

1. **Strict Tenant Boundary:** Every query (`findByIdAndTenantIdAndOwnerUserId`) predicates on both `tenantId` and `actorId` from `TenantContext.requireTenantPrincipal()`.
2. **Thread Privacy vs. Organizational Governance:**
   - **Draft / Conversational Turns:** Owned by `owner_user_id`. Other users (even in the same tenant) **cannot read or append** to another user's private `AiConversation`.
   - **Generated Proposals (`AiOrganizationProposal`):** Once the user converts a conversation turn into a formal proposal, that proposal enters the shared tenant governance queue visible to authorized reviewers (`TENANT_ORG_ADMIN` or explicitly scoped `AI_PROPOSAL_REVIEWER`).
3. **Document Scoping:** Referenced `IngestedDocument` IDs must be verified against `tenant_id` before any document chunks are injected into LLM context (preventing cross-tenant RAG leakage).
4. **Role & Transfer Lifecycle:** If an employee is suspended/deactivated, existing conversations become read-only/archived; proposals already approved/published remain audited independently.

---

## 4. Conversation History & Messaging API Contracts

All endpoints require `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` (or permitted `AI_CONFIGURATOR_USE` authority):

| Method & Path | Purpose | Security & Request/Response Notes |
|---|---|---|
| `GET /api/ai/conversations` | List current user's conversations (`status=ACTIVE`) | Paginated (`page`, `size`), returns `id`, `title`, `contextType`, `lastMessageAt`, `latestProposalId`. |
| `POST /api/ai/conversations` | Create new conversation | Body: `{ title?, contextType, documentIds[] }`; validates all `documentIds` belong to tenant. |
| `GET /api/ai/conversations/{id}/messages` | Fetch chronological messages | Enforces `tenantId` + `ownerUserId`; returns `AiMessageDto[]` + linked proposal statuses. |
| `POST /api/ai/conversations/{id}/messages` | Send turn & generate assistant reply / draft | Acquires row lock on `ai_conversations(id)`, persists `USER` turn, invokes `AiModelProvider` outside DB write lock (two-phase or async), persists `ASSISTANT` turn, optionally creates/updates immutable `AiOrganizationProposal`. Supports `Idempotency-Key` header. |
| `POST /api/ai/conversations/{id}/archive` | Soft-archive thread | Sets `status = ARCHIVED`, `archived_at = now`. |
| `POST /api/ai/proposals/{proposalId}/regenerate-from-turn` | Spawn a new proposal version | Never mutates an existing approved/reviewed proposal; creates `version + 1` or new proposal linked to conversation. |

---

## 5. Live LLM Provider Abstraction (`AiModelProvider`)

To prevent vendor lock-in and guarantee deterministic H2/CI testability alongside live cloud inference:

```java
public interface AiModelProvider {
    String providerId(); // e.g., "gemini", "openai", "deterministic-rules"
    boolean isAvailable();
    AiGenerationResult generate(AiGenerationCommand command);
}
```

### 5.1 Provider Implementations (Profile / Config Selected)
1. **`GeminiAiModelProvider`** (`@ConditionalOnProperty(name = "flownexus.ai.provider", havingValue = "gemini")`):
   - Calls Google Gemini API via Spring `RestClient`/`WebClient` with strict timeout (`connect=5s`, `read=45s`), retry-safe idempotency, and **JSON Schema constrained output** (`response_mime_type = application/json`).
   - API key injected strictly via environment variable (`GEMINI_API_KEY`) — never persisted in DB or frontend bundle.
2. **`DeterministicRuleAiModelProvider`** (existing parser fallback / default in `test` and offline `dev` modes):
   - Uses existing regex/keyword parser from `aiconfigurator` when external LLM credentials are absent or disabled per tenant policy.

### 5.2 Execution Flow & Transaction Discipline (CR-01 Aligned)
1. **Tx 1 (Validate & Persist User Turn):** Lock `AiConversation`, verify ownership & tenant status, attach redacted context summary from `document-intelligence`, persist `USER` message (`sequence_no = max + 1`), commit.
2. **External HTTP Call (Outside DB Transaction):** Invoke `AiModelProvider.generate(...)` with bounded conversation history window (last 12 turns + rolling summary) and tenant schema constraints (existing departments/roles/BOM conventions, excluding sensitive secrets).
3. **Deterministic Validation:** Run `DeterministicConfigurationValidator` (same validator currently guarding `AiOrganizationProposal`) on the LLM's structured output. Malformed or policy-violating outputs (e.g., invalid RBAC grants, unapproved reporting lines under `OS-DEC-09`) are rejected or flagged with concrete validation diagnostics before reaching the UI.
4. **Tx 2 (Persist Assistant Turn & Optional Draft Proposal):** Persist `ASSISTANT` message and—if valid structured items were produced—create a **new immutable `DRAFT` / `PENDING_REVIEW` proposal** record. Commit.

---

## 6. Integration with Immutable Proposal Approval Lifecycle (CR-04 / CONF-01 / AI-WF-DEC-01)

The conversational AI layer strictly feeds—and never bypasses—FlowNexus's governance state machine:

```text
[AiConversation Turn]
   │
   ▼  (Structured Extraction + Deterministic Validation)
[AiOrganizationProposal (status = PENDING_REVIEW, version = N, contentHash = SHA-256)]
   │
   ├──► Any structural edit invalidates prior approval -> creates version N+1 (CR-04)
   │
   ▼  (Explicit Human Review & Approve by Org Admin / Authorized Reviewer)
[AiOrganizationProposal (status = APPROVED)]
   │
   ▼  (Explicit Idempotent Publish Action within Single PostgreSQL Transaction)
[Live Entities: departments / teams / designations / roles / workflow_definitions]
   └──► Recorded in AuditService (actorId = human approver, source = AI_PROPOSAL_PUBLISH)
```

- **No Auto-Publish:** Even if the user types *"approve and apply this immediately"* in chat, `AiModelProvider` has **no runtime tool or permission** to approve or publish proposals. Only the human-triggered authenticated `POST /api/ai/proposals/{id}/approve` and `POST /api/ai/proposals/{id}/publish` endpoints execute state transitions.
- **Content Integrity:** Every `AiOrganizationProposal` persists an immutable payload snapshot (`proposalJson` + hash). Continuing a chat **never mutates an already `PENDING_REVIEW` or `APPROVED` proposal**; instead, refinements generate a linked successor version (`supersedesProposalId`).

---

## 7. Data Privacy, Security & Retention Controls

1. **Pre-Egress PII & Secret Redaction:** Before sending prompts or extracted document snippets to an external `AiModelProvider`, a `PromptSanitizer` replaces emails, phone numbers, tax IDs, API keys/tokens, and employee PII with deterministic placeholders (`[EMAIL_1]`, `[ID_1]`), re-hydrating display labels locally if required.
2. **No Training on Tenant Data:** External provider requests include API-level no-retention / no-training headers where supported, and tenant-level setting `aiExternalInferenceEnabled` allows regulated manufacturing tenants to lock AI execution to local/deterministic mode.
3. **Audit Logging Hygiene (`AuditService`):** Conversation creation, proposal generation, approval, and publication record `AuditEvent` entries (`entityType = AI_CONVERSATION` / `AI_PROPOSAL`, `actorId`, `action`, `source`), **without** logging raw user prompts, uploaded PDF binaries, or decrypted document text inside shared audit tables.
4. **Prompt-Injection Defense:** Uploaded document text (`IngestedDocument`) is wrapped in strict XML/delimiter data tags inside system instructions so untrusted text inside SOPs/PDFs cannot override system constraints or exfiltrate sibling tenant metadata.
5. **Retention & Purge Policy:**
   - Active conversations follow configurable tenant retention (default `180 days` post-archival; configurable `30–365 days`).
   - Approved/published `AiOrganizationProposal` snapshots and `AuditEvent` lineage remain intact even after source chat messages expire (`generated_proposal_id` retains governance traceability without keeping raw chat transcripts).
