package com.flownexus.sharedkernel.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final java.util.Set<String> DESIGNATION_CONFLICT_CONSTRAINTS = java.util.Set.of(
            "uq_designations_tenant_code",
            "uq_designations_tenant_name_ci",
            "uq_emp_desig_history_current",
            "ex_edh_no_overlap"
    );
    private static final java.util.Set<String> ORG_STRUCTURE_CONFLICT_CONSTRAINTS = java.util.Set.of(
            "uq_business_units_tenant_code",
            "uq_bu_tenant_name_lower",
            "uq_branches_tenant_code",
            "uq_branch_tenant_name_lower",
            "uq_locations_tenant_code",
            "uq_location_tenant_name_lower",
            "uq_dept_loc_tenant",
            "uq_membership_history_current",
            "ex_mh_no_overlap"
    );
    private static final java.util.Set<String> OPERATION_REGISTRY_CONFLICT_CONSTRAINTS = java.util.Set.of(
            "uq_biz_op_cfg_tenant_code",
            "uq_biz_op_cfg_enabled_pg",
            "uq_biz_op_exec_idem",
            "uq_biz_op_exec_idem_pg",
            "uq_biz_op_bind_wf_node",
            "uq_biz_op_bind_enabled_pg"
    );

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ResourceNotFoundException ex, HttpServletRequest req) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), req);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleDenied(AccessDeniedException ex, HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied", req);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, Object>> handleAuth(AuthenticationException ex, HttpServletRequest req) {
        return build(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication failed", req);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage(), req);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(IllegalStateException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "CONFLICT", ex.getMessage(), req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Validation failed", req);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<Map<String, Object>> handleRateLimit(RateLimitExceededException ex, HttpServletRequest req) {
        return build(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", ex.getMessage(), req);
    }

    @ExceptionHandler(EmailVerificationRequiredException.class)
    public ResponseEntity<Map<String, Object>> handleEmailVerificationRequired(EmailVerificationRequiredException ex, HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "EMAIL_VERIFICATION_REQUIRED", ex.getMessage(), req);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest req) {
        String constraint = extractConstraintName(ex);
        String sqlState = extractSqlState(ex);
        String correlationId = MDC.get("correlationId");

        if (("ex_edh_no_overlap".equalsIgnoreCase(constraint) || "ex_mh_no_overlap".equalsIgnoreCase(constraint))
                && "23P01".equals(sqlState)) {
            return build(HttpStatus.CONFLICT, "CONFLICT", "Conflicting historical interval", req);
        }
        if (constraint != null && DESIGNATION_CONFLICT_CONSTRAINTS.contains(constraint.toLowerCase(java.util.Locale.ROOT))) {
            return build(HttpStatus.CONFLICT, "CONFLICT", "Designation conflict with an existing record", req);
        }
        if (constraint != null && ORG_STRUCTURE_CONFLICT_CONSTRAINTS.contains(constraint.toLowerCase(java.util.Locale.ROOT))) {
            return build(HttpStatus.CONFLICT, "CONFLICT", "Organization structure conflict with an existing record", req);
        }
        if (constraint != null && OPERATION_REGISTRY_CONFLICT_CONSTRAINTS.contains(constraint.toLowerCase(java.util.Locale.ROOT))) {
            return build(HttpStatus.CONFLICT, "CONFLICT", "Business operation configuration or idempotency conflict", req);
        }

        log.error("Unhandled data integrity violation correlationId={} path={}", correlationId, req.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected data integrity error occurred", req);
    }

    private static String extractConstraintName(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof ConstraintViolationException cve && cve.getConstraintName() != null) {
                return stripSchemaPrefix(cve.getConstraintName());
            }
            cur = cur.getCause();
        }
        return null;
    }

    private static String extractSqlState(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof java.sql.SQLException sqlEx && sqlEx.getSQLState() != null) {
                return sqlEx.getSQLState();
            }
            cur = cur.getCause();
        }
        return null;
    }

    private static String stripSchemaPrefix(String raw) {
        int dot = raw.lastIndexOf('.');
        String trimmed = dot >= 0 ? raw.substring(dot + 1) : raw;
        return trimmed.replace("\"", "").trim();
    }

    private ResponseEntity<Map<String, Object>> build(HttpStatus status, String code, String message, HttpServletRequest req) {
        String correlationId = MDC.get("correlationId");
        return ResponseEntity.status(status).body(Map.of(
                "timestamp", Instant.now().toString(),
                "status", status.value(),
                "error", code,
                "message", message == null ? status.getReasonPhrase() : message,
                "path", req.getRequestURI(),
                "correlationId", correlationId == null ? "" : correlationId
        ));
    }
}
