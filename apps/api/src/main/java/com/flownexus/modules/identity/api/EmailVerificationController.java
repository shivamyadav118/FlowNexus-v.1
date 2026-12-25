package com.flownexus.modules.identity.api;

import com.flownexus.modules.identity.application.EmailVerificationService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class EmailVerificationController {

    private final EmailVerificationService verificationService;

    public EmailVerificationController(EmailVerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @PostMapping("/verify-email")
    public EmailVerificationService.VerifyEmailResult verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request,
            HttpServletRequest servletReq
    ) {
        return verificationService.verifyEmail(request.token(), extractClientIp(servletReq));
    }

    @PostMapping("/resend-verification")
    public MessageResponse resendVerification(
            @Valid @RequestBody ResendVerificationRequest request,
            HttpServletRequest servletReq
    ) {
        verificationService.resendVerification(request.orgCode(), request.email(), extractClientIp(servletReq));
        return new MessageResponse("If an unverified account exists for that email, a verification link has been sent.");
    }

    @GetMapping("/verification-status")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public EmailVerificationService.VerificationStatusResult verificationStatus() {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        return verificationService.getVerificationStatus(principal.tenantId(), principal.actorId());
    }

    private static String extractClientIp(HttpServletRequest req) {
        return req.getRemoteAddr();
    }

    public record VerifyEmailRequest(@NotBlank String token) {}

    public record ResendVerificationRequest(@NotBlank String orgCode, @NotBlank @Email String email) {}

    public record MessageResponse(String message) {}
}
