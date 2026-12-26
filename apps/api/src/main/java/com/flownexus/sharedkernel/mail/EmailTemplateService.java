package com.flownexus.sharedkernel.mail;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;

/**
 * Generates responsive, brand-consistent HTML and plain-text email bodies
 * without external image dependencies.
 */
@Service
public class EmailTemplateService {

    public record RenderedEmail(String subject, String htmlBody, String textBody) {}

    public RenderedEmail renderEmailVerification(
            String displayName,
            String organizationName,
            String orgCode,
            String verificationUrl,
            long expiryHours
    ) {
        String safeName = escape(displayName == null || displayName.isBlank() ? "there" : displayName);
        String safeOrg = escape(organizationName);
        String safeCode = escape(orgCode);
        String safeUrl = escape(verificationUrl);

        String subject = "Verify Your FlowNexus Email Address";
        String html = buildShell(
                "Verify Your Email Address",
                "Welcome to FlowNexus, " + safeName + ".",
                "<p style=\"margin:0 0 16px;\">Your account in <strong>" + safeOrg + "</strong> (<code>" + safeCode
                        + "</code>) requires email verification before you continue.</p>"
                        + "<p style=\"margin:0 0 24px;\">Click the button below to verify your email address. "
                        + "This verification link expires in <strong>" + expiryHours + " hours</strong>.</p>",
                "Verify Email Address",
                safeUrl,
                "If you did not create or request a FlowNexus account, you can safely ignore this email."
        );

        String text = "Hello " + (displayName == null ? "there" : displayName) + ",\n\n"
                + "Welcome to FlowNexus. Please verify your email address for " + organizationName
                + " (" + orgCode + ").\n\n"
                + "Open the following link to verify your email (expires in " + expiryHours + " hours):\n"
                + verificationUrl + "\n\n"
                + "If you did not initiate this request, you can safely ignore this email.";

        return new RenderedEmail(subject, html, text);
    }

    public RenderedEmail renderOrganizationActivation(
            String adminDisplayName,
            String organizationName,
            String orgCode,
            String activationUrl,
            Instant expiresAt
    ) {
        String safeName = escape(adminDisplayName == null || adminDisplayName.isBlank() ? "Administrator" : adminDisplayName);
        String safeOrg = escape(organizationName);
        String safeCode = escape(orgCode);
        String safeUrl = escape(activationUrl);

        String subject = "Activate your FlowNexus Organization (" + orgCode + ")";
        String html = buildShell(
                "Activate Your Organization",
                "Hello " + safeName + ",",
                "<p style=\"margin:0 0 16px;\">Your organization <strong>" + safeOrg + "</strong> (<code>" + safeCode
                        + "</code>) has been provisioned on FlowNexus.</p>"
                        + "<p style=\"margin:0 0 24px;\">Click the button below to verify your email, set your Organization Admin password, "
                        + "and activate your workspace. Link expires at <strong>" + escape(expiresAt.toString()) + "</strong>.</p>",
                "Activate Organization",
                safeUrl,
                "If you were not expecting this email, please ignore it."
        );

        String text = "Hello " + (adminDisplayName == null ? "Administrator" : adminDisplayName) + ",\n\n"
                + "Your organization " + organizationName + " (" + orgCode + ") has been provisioned on FlowNexus.\n\n"
                + "Use the following link to verify your email, set your Organization Admin password, "
                + "and activate your organization (expires at " + expiresAt + "):\n"
                + activationUrl + "\n\n"
                + "If you were not expecting this email, please ignore it.";

        return new RenderedEmail(subject, html, text);
    }

    public RenderedEmail renderPasswordReset(
            String displayName,
            String organizationName,
            String orgCode,
            String resetUrl,
            Instant expiresAt
    ) {
        String safeName = escape(displayName == null || displayName.isBlank() ? "there" : displayName);
        String safeOrg = escape(organizationName);
        String safeCode = escape(orgCode);
        String safeUrl = escape(resetUrl);

        String subject = "FlowNexus Password Reset (" + orgCode + ")";
        String html = buildShell(
                "Reset Your Password",
                "Hello " + safeName + ",",
                "<p style=\"margin:0 0 16px;\">A password reset was requested for your FlowNexus account in <strong>"
                        + safeOrg + "</strong> (<code>" + safeCode + "</code>).</p>"
                        + "<p style=\"margin:0 0 24px;\">Click the button below to set a new password. "
                        + "This link expires at <strong>" + escape(expiresAt.toString()) + "</strong>.</p>",
                "Reset Password",
                safeUrl,
                "If you did not request a password reset, you can safely ignore this email."
        );

        String text = "Hello " + (displayName == null ? "there" : displayName) + ",\n\n"
                + "A password reset was requested for your FlowNexus account in organization "
                + organizationName + " (" + orgCode + ").\n\n"
                + "Use the following link to set a new password (expires at " + expiresAt + "):\n"
                + resetUrl + "\n\n"
                + "If you did not request this reset, you can safely ignore this email.";

        return new RenderedEmail(subject, html, text);
    }

    public RenderedEmail renderEmployeeInvitation(
            String displayName,
            String roleCode,
            String acceptUrl,
            Instant expiresAt
    ) {
        String safeName = escape(displayName == null || displayName.isBlank() ? "there" : displayName);
        String safeRole = escape(roleCode == null ? "EMPLOYEE" : roleCode);
        String safeUrl = escape(acceptUrl);

        String subject = "You're invited to join FlowNexus";
        String html = buildShell(
                "Workspace Invitation",
                "Hello " + safeName + ",",
                "<p style=\"margin:0 0 16px;\">You have been invited to join your organization's FlowNexus workspace with role <code>"
                        + safeRole + "</code>.</p>"
                        + "<p style=\"margin:0 0 24px;\">Click the button below to accept your invitation and activate your account. "
                        + "This link expires at <strong>" + escape(expiresAt.toString()) + "</strong>.</p>",
                "Accept Invitation",
                safeUrl,
                "If you were not expecting this invitation, you can safely ignore this email."
        );

        String text = "Hello " + (displayName == null ? "there" : displayName) + ",\n\n"
                + "You have been invited to join FlowNexus with role " + (roleCode == null ? "EMPLOYEE" : roleCode) + ".\n\n"
                + "Accept your invitation here (expires at " + expiresAt + "):\n"
                + acceptUrl + "\n\n"
                + "If you were not expecting this invitation, please ignore this email.";

        return new RenderedEmail(subject, html, text);
    }

    private static String buildShell(
            String heading,
            String greeting,
            String bodyHtml,
            String ctaLabel,
            String ctaUrl,
            String securityNotice
    ) {
        String template = """
                <!DOCTYPE html>
                <html lang="en">
                <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0"></head>
                <body style="margin:0;padding:24px;background-color:#f8fafc;font-family:Inter,Arial,sans-serif;color:#0f172a;">
                  <table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="max-width:600px;margin:0 auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;">
                    <tr>
                      <td style="padding:24px 28px;background:linear-gradient(135deg,#0f172a,#1e293b);color:#ffffff;">
                        <div style="font-size:20px;font-weight:700;letter-spacing:-0.01em;">FlowNexus</div>
                        <div style="font-size:13px;color:#cbd5e1;margin-top:4px;">{{HEADING}}</div>
                      </td>
                    </tr>
                    <tr>
                      <td style="padding:28px;font-size:15px;line-height:1.6;">
                        <p style="margin:0 0 14px;font-weight:600;">{{GREETING}}</p>
                        {{BODY}}
                        <p style="margin:0 0 24px;">
                          <a href="{{CTA_URL}}" style="display:inline-block;padding:12px 22px;background:#2563eb;color:#ffffff;text-decoration:none;border-radius:8px;font-weight:600;font-size:14px;">{{CTA_LABEL}}</a>
                        </p>
                        <p style="margin:0 0 8px;font-size:12px;color:#64748b;">If the button above does not work, copy and paste this URL into your browser:</p>
                        <p style="margin:0 0 20px;font-size:12px;word-break:break-all;"><a href="{{CTA_URL}}" style="color:#2563eb;">{{CTA_URL}}</a></p>
                        <hr style="border:none;border-top:1px solid #e2e8f0;margin:20px 0;">
                        <p style="margin:0;font-size:12px;color:#64748b;">{{SECURITY_NOTICE}}</p>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """;
        return template
                .replace("{{HEADING}}", escape(heading))
                .replace("{{GREETING}}", greeting)
                .replace("{{BODY}}", bodyHtml)
                .replace("{{CTA_URL}}", ctaUrl)
                .replace("{{CTA_LABEL}}", escape(ctaLabel))
                .replace("{{SECURITY_NOTICE}}", escape(securityNotice));
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
