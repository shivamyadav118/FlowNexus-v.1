# 11 — AI and Document Ingestion Readiness (Phase A Audit)

**Status:** Read-Only Readiness Assessment  
**Inspected:** `AttachmentService.java`, `Attachment.java`, `ScanStatus.java`, `OutboxEvent.java`, `NotificationService.java`, `V6__phase6_sla_notifications_attachments.sql`

---

## 1. Document Storage & Malware Scanning Readiness

| Capability | Status | Current Repository Evidence | Gap for Policy Document Ingestion |
|---|---|---|---|
| Metadata registration & opaque storage key | `PARTIALLY_SUPPORTED` | `AttachmentService.registerAttachment()` (`AttachmentService.java:49-70`) generates `tenants/{tenantId}/instances/{instanceId}/{uuid}` | Tied to `workflow_instances(id)` (`V6:72`); no binary file upload endpoint (`MultipartFile`) or object storage adapter (`S3` / local encrypted store). |
| MIME type & size validation | `PARTIALLY_SUPPORTED` | `AttachmentService.java:29-31` (`10 MB`, `application/pdf`, `image/png`, `image/jpeg`, `text/plain`) | Missing `DOCX` (`application/vnd.openxmlformats-officedocument.wordprocessingml.document`) and `CSV`/`XLSX` for org charts & approval matrices. |
| Malware scan lifecycle (`UPLOADED -> QUARANTINED -> SCANNING -> CLEAN / REJECTED`) | `PARTIALLY_SUPPORTED` | `ScanStatus.java` (`PENDING`, `CLEAN`, `INFECTED`), `AttachmentService.java:117-119` blocks download unless `CLEAN` | Missing `UPLOADED`, `QUARANTINED`, `SCANNING`, `REJECTED` states and actual scanner integration (e.g., ClamAV adapter). |
| Signed download URLs | `SUPPORTED` (Pattern Reusable) | `AttachmentService.issueSignedDownloadUrl()` (`AttachmentService.java:79-110`) uses HMAC-SHA256 + 5-min TTL | Reusable pattern for `discovery_documents` download/preview. |
| Document text extraction & parsing | `NOT_SUPPORTED` | No PDFBox, Apache POI, or Tika dependencies in `apps/api/pom.xml` | Must add isolated text extraction adapters (PDF, DOCX, CSV/XLSX) gated on `scanStatus == CLEAN`. |

---

## 2. Asynchronous Job & AI Blueprint Readiness

| Capability | Status | Current Repository Evidence | Gap for AI Discovery |
|---|---|---|---|
| Background / Async execution | `NOT_SUPPORTED` | Zero `@Async`, `@Scheduled`, `@EnableAsync`, or `@EnableScheduling` in `apps/api/src/main/java` | Must enable Spring `@EnableAsync` / executor pool (or job poller) for `PENDING -> PROCESSING -> COMPLETED | FAILED | CANCELLED` jobs (`OD-3`). |
| Transactional outbox | `PARTIALLY_SUPPORTED` | `OutboxEvent.java`, `NotificationService.recordOutboxEvent()` (`V6:36-47`) | Records `PENDING`/`PUBLISHED`/`FAILED` rows, but has **no background retry worker**. |
| AI Provider abstraction (`BlueprintAnalyzer`) | `NOT_SUPPORTED` | No AI client, prompt template, or schema validator exists | Must introduce `BlueprintAnalyzer` interface, strict JSON schema validator, `permissions` allowlist filter, and `RULE_BASED_FALLBACK` implementation (`OD-3`). |
| Human review, provenance & audit | `PARTIALLY_SUPPORTED` | `AuditService.recordTenantEvent()` (`V1`) is ready | Blueprint review/approval UI, provenance model (`EXPLICIT_ANSWER`, `DOCUMENT_EXTRACTED`, `AI_INFERRED`, `RULE_BASED_FALLBACK`, `NEEDS_CLARIFICATION`), and `configuration_versions` must be built. |
