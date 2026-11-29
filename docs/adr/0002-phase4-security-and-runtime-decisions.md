# ADR 0002 — Phase 4 Security Conditions & Runtime Hardening

**Date:** 2026-11-29  
**Status:** Accepted

## Context

Phase 3 Security Remediation was conditionally accepted with five mandatory conditions before/during Phase 4:
1. Real password-reset email delivery (`P0`).
2. `LoggingPasswordResetEmailSender` restricted to `dev`/`test` profiles.
3. Development PostgreSQL migrated from `V9` to `V11` without data/volume loss.
4. Distributed rate limiting and trusted proxy IP configuration tracked before multi-instance production.
5. Admin-confirmed identity-verification limitation documented.

## Decisions

### 1. Password-Reset Email Delivery
- `SmtpPasswordResetEmailSender` (`@Profile("!dev & !test")`) uses Spring's `JavaMailSender` (`spring-boot-starter-mail`) with env-driven `FLOW_NEXUS_SMTP_*` and `flownexus.mail.*` settings. Raw reset tokens are never logged.
- `LoggingPasswordResetEmailSender` is restricted via `@Profile({"dev", "test"})` so it cannot be activated in production.

### 2. Employee Reactivation Identity Verification Limitation
- `EmployeeLifecycleService.reactivate()` validates `verifiedIdentity` server-side against `user.getNormalizedEmail()` or `user.getUserCode()`.
- **Known limitation:** Because `verifiedIdentity` is supplied by the authorized admin/manager performing the reactivation rather than an out-of-band employee proof (OTP/email challenge), it serves as a deliberate confirmation gate rather than independent cryptographic proof of employee presence. Out-of-band OTP verification is deferred to future hardening.

### 3. Multi-Instance Rate Limiting & Proxy IP Trust
- `LoginRateLimiter` currently uses an in-memory `ConcurrentHashMap` sliding window (single-instance only). Before horizontal scaling / multi-instance production deployment, it must be replaced with a distributed store (e.g., Redis / Bucket4j).
- `AuthController.extractClientIp()` reads `X-Forwarded-For` first; production ingress/reverse proxies must strip/overwrite untrusted `X-Forwarded-For` headers (or configure Spring `ForwardedHeaderFilter` with trusted proxy CIDRs).

### 4. Phase 4 Runtime Validation & Authorization
- `WorkflowRuntimeService.submit()` and `resubmit()` validate `formDataJson` against `WorkflowFormField` definitions on the pinned `WorkflowVersion` (required fields and `number`/`amount`/`date`/`dropdown` types).
- `claimTask`, `approveTask`, `rejectTask`, and `sendBackTask` enforce server-side department, `ROLE_*` queue, and assignee/manager authorization.
