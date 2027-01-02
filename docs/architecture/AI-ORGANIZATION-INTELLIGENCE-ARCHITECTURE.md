# FlowNexus — AI Organization Intelligence Platform Architecture

## 1. Overview

FlowNexus has been upgraded into an AI-powered **Organization Intelligence Platform** using a backend-only Google Gemini integration (`GeminiAiProviderClient` + `GeminiOrchestrationService`), PostgreSQL-backed knowledge and proposal lifecycle management (`V34__ai_knowledge_and_blueprint_lifecycle.sql`), live capability grounding via `OperationCatalogPort`, deterministic validation (`BlueprintValidator`), and a structured **AI Organization Studio** (`AiConfiguratorPanel.tsx`).

All Gemini API credentials (`GEMINI_API_KEY`) remain strictly on the backend and are never exposed to the browser.

## 2. Gemini Orchestration & Security Hardening

- **Centralized Orchestration:** `GeminiOrchestrationService` (`apps/api/src/main/java/com/flownexus/modules/aiconfigurator/application/GeminiOrchestrationService.java`) coordinates system instruction loading, knowledge/capability grounding, prompt-injection sanitization, provider invocation, and telemetry logging (`provider`, `model`, `template`, `latencyMs`, `promptTokens`, `completionTokens`) without logging raw tenant document payloads.
- **Versioned System Instructions:** `AiPromptTemplate` (`ORG_ARCHITECT_SYSTEM`) is loaded via `AiPromptTemplateRepository` and passed via Gemini `system_instruction`.
- **Resilience & Retry:** `GeminiAiProviderClient` implements exponential backoff retries on HTTP `429`, `5xx`, and `IOException` before falling back (when enabled) to `DeterministicAiProviderClient` via `RoutingAiProviderClient`.
- **Prompt-Injection Neutralization:** Untrusted organization documents and user prompts are wrapped in `<untrusted_organization_document>` / `<untrusted_user_prompt>` boundaries with embedded tag neutralization.

## 3. FlowNexus Knowledge & Capability Registry Integration

- **PostgreSQL Knowledge Store (`ai_knowledge_entries`, Flyway `V34`):** Replaces any unconfigured MongoDB assumption by storing global (`tenant_id IS NULL`) and tenant-scoped (`tenant_id = :tenantId`) architectural patterns, governance rules, and industry templates in PostgreSQL via `AiKnowledgeEntry` and `FlowNexusKnowledgeService`.
- **Document Chunk Retrieval:** Uploaded SOPs/org charts (PDF, DOCX, XLSX, TXT) are chunked into `document_chunks` and retrieved into the prompt context alongside knowledge entries.
- **Live Capability Grounding:** `CapabilityContextService` queries `OperationCatalogPort.listAuthorizedOperationsForCaller(...)` so AI only discovers read-only, tenant-enabled, caller-authorized operations (e.g., `MFG_INVENTORY_AVAILABILITY_CHECK`).

## 4. `OrganizationBlueprintV1` Schema & Validation

`OrganizationBlueprintV1` defines a versioned (`schemaVersion: "1.0"`), strictly structured blueprint:
- `organizationSummary`
- `departments` (`code`, `name`, `parentDepartmentCode`, `teams`, `responsibilities`, `rationale`)
- `roles` (`code`, `name`, `scopeType`, `permissions`)
- `workflows` (`name`, `departmentCode`, `description`, `phases` with `phaseType` / `operationCode`)
- `communicationEdges` (`fromDepartment`, `toDepartment`, `purpose`, `slaHours`)
- `assumptions`, `warnings`, `sourceReferences`

`BlueprintValidator` enforces:
1. Non-empty blueprint with at least one department.
2. No duplicate department or role codes, and no circular `parentDepartmentCode` hierarchies.
3. Valid `communicationEdges` referencing existing blueprint or active tenant departments.
4. `OS-DEC-09` guard: blocks unauthorized live reporting-hierarchy fields (`manager_user_id`, `reporting_line`).
5. `BUSINESS_OPERATION` workflow phases must reference an authorized, active operation in `OperationCatalogPort`.
6. Role/permission checks and warnings for privileged administrative permissions.

## 5. Controlled Lifecycle & Idempotent Publication

Proposal versions follow a governed state machine (`ProposalStatus`):

`DRAFT` / `AI_GENERATED` / `PENDING_REVIEW` -> `VALIDATED` (or `FAILED`) -> `PENDING_APPROVAL` -> `APPROVED` -> `APPLIED` (or `REJECTED`)

- **Endpoints (`AiConfiguratorController`):**
  - `GET /api/v1/ai/capabilities`
  - `GET /api/v1/ai/knowledge`
  - `POST /api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/validate`
  - `POST /api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/submit-approval`
  - `POST /api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/approve`
  - `POST /api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/reject`
  - `POST /api/v1/ai/proposals/{proposalId}/versions/{versionNumber}/apply` (supports `Idempotency-Key`)
- **Publication Adapters:** `OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, and `RolePermissionPublicationPort` (`IdentityRolePublicationAdapter`) apply validated structures atomically and idempotently while skipping privileged admin permissions (`RBAC_ROLE_MANAGE`, `ORG_EMPLOYEE_MANAGE`, `OPERATION_CONFIG_MANAGE`).

## 6. Frontend Organization Studio

`AiConfiguratorPanel.tsx` provides:
- Multi-turn AI conversation and document upload (`.pdf`, `.docx`, `.xlsx`, `.txt`, `.csv`, `.md`, `.json`).
- Live provider, authorized capability count, and knowledge count badges.
- Structured review tabs: **Departments**, **Roles**, **Workflows**, **Validation & Notes**, and **Blueprint JSON** editor (`Save New Version`).
- Governed lifecycle action bar: **Validate** -> **Submit for Approval** -> **Approve** / **Reject** -> **Apply Blueprint**.
