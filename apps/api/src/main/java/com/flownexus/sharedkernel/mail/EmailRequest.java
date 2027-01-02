package com.flownexus.sharedkernel.mail;

import java.util.UUID;

public record EmailRequest(
        UUID eventId,
        String emailType,
        String toEmail,
        String toName,
        String subject,
        String htmlBody,
        String textBody
) {}
