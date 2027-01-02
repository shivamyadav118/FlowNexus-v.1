# FlowNexus — Phase P-2 (Document Intelligence & AI Configurator) Implementation-Readiness Report

**Phase:** `P-2` — Document Intelligence & AI Configurator  
**Date:** `2026-12-30`  
**Status:** `READINESS_COMPLETE_AWAITING_PO_CONFIRMATION`  
**Recommended Decisions Used (Pending Explicit PO Confirmation):**
- `AI-WF-DEC-01` (Option A): AI-generated workflows require mandatory human review & explicit publication authorization.
- `CONF-01` (Option A): Zero auto-publication; 100% of AI proposals require human approval regardless of confidence.
- `INFRA-DEC-01` (Option A): PostgreSQL 16.14 (`JSONB` + `tsvector`) + `ObjectStoragePort` (Local FS in `dev`, S3-compatible in `prod`); **no MongoDB**.
- `ARCH-DEC-04`: Generic publication ports (`OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, `DashboardConfigPublicationPort`).

---

## 1. Implementation Scope

### A. `document-intelligence` Module (`com.flownexus.modules.documentintelligence`)
- **Domain & Storage:** `UploadedDocument`, `DocumentExtraction`, `DocumentChunk`, `ObjectStoragePort` (local/S3 abstraction), file type/size validation, malware scan status hook (`PENDING`/`CLEAN`/`INFECTED`), PDF/DOCX/XLSX/plain-text extraction & chunking, tenant-scoped retrieval.
- **Events:** Emits `DocumentParsedEvent` via Outbox (`notifications` / `OutboxEnvelope`).
- **Dependencies:** `sharedkernel` only (zero dependencies on `organization`, `workflowdefinition`, `manufacturing`, `dashboard-engine`).

### B. `ai-configurator` Module (`com.flownexus.modules.aiconfigurator`)
- **Domain & Provider Abstraction:**
  - `AiProviderConfig` (platform/tenant provider & model config), `AiPromptTemplate` (prompt versioning), `AiUsageLog` (token usage & cost analytics), `AiProposal`, `AiProposalVersion` (immutable snapshots: `PENDING_REVIEW`, `APPROVED`, `REJECTED`, `SUPERSEDED`, `PUBLISHED`).
  - `AiProviderClient` abstraction (`Mock/Deterministic` for offline tests + OpenAI/Gemini HTTP `RestClient` adapter for live environments, never holding DB transactions across LLM calls per `CR-15`).
- **Governance & Deterministic Validation (`CR-04`, `OS-DEC-09`, `CONF-01`, `AI-WF-DEC-01`):**
  - Any edit to a proposal creates `vN+1` and invalidates prior approvals.
  - Deterministic validator rejects invalid codes, duplicate names, and **blocks `OS-DEC-09` reporting-line (`manager_user_id`) candidates from publication**.
  - Publication executes idempotently via generic ports:
    - `OrganizationStructurePublicationPort` (implemented in `organization`)
    - `WorkflowDefinitionPublicationPort` (implemented in `workflowdefinition`)
    - `DashboardConfigPublicationPort` (generic contract in `sharedkernel`/port; wired in `P-3` when `dashboard-engine` is built)
- **APIs & Frontend (`apps/web`):**
  - Tenant endpoints (`/api/v1/documents/**`, `/api/v1/ai/proposals/**`) + Platform AI usage/provider endpoints (`/api/platform/ai/**`).
  - Org Admin UI tab (`AI Configurator`): Upload SOP/Org Chart, inspect extracted proposal versions, review validation warnings (`OS-DEC-09`), approve/reject, and publish.

---

## 2. Proposed Database Migration (`V23__document_intelligence_and_ai_configurator.sql`)

- `V1`–`V22` remain untouched.
- `V23` (H2 + PostgreSQL 16.14 compatible):
  - `uploaded_documents` (`id`, `tenant_id`, `organization_id`, `file_name`, `content_type`, `size_bytes`, `storage_key`, `scan_status`, `parse_status`, `uploaded_by`, `created_at`)
  - `document_chunks` (`id`, `tenant_id`, `document_id`, `chunk_index`, `content_text`, `metadata_json`, `created_at`)
  - `ai_provider_configs` & `ai_prompt_templates`
  - `ai_proposals` & `ai_proposal_versions` (`id`, `tenant_id`, `proposal_id`, `version_number`, `status`, `proposal_json`, `validation_report_json`, `approved_by`, `approved_at`, `published_at`, `idempotency_key`)
  - `ai_usage_logs` (`id`, `tenant_id`, `provider`, `model`, `prompt_tokens`, `completion_tokens`, `estimated_cost_usd`, `created_at`)

---

## 3. Verification Plan

- `ModuleBoundaryTest` (ArchUnit): `document-intelligence` depends only on `sharedkernel`; `ai-configurator` has zero dependencies on `dashboard-engine` internals, `workflowruntime`, or `manufacturing`.
- `PhaseP2AiConfiguratorTest` (H2): Upload -> extraction -> immutable `ProposalVersion` -> edit invalidates approval -> `OS-DEC-09` reporting-line rejection -> human approval -> idempotent publication via `OrganizationStructurePublicationPort` & `WorkflowDefinitionPublicationPort` -> cross-tenant `404` & non-admin `403`.
- `PostgresP2AiConfiguratorTest` (PostgreSQL 16.14): `V23` migration + JSONB/constraint verification.
- `apps/web` (`npm run build`): TypeScript & Vite build.
