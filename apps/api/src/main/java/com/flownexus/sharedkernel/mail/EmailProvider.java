package com.flownexus.sharedkernel.mail;

public interface EmailProvider {

    String providerName();

    EmailResponse send(EmailRequest request);
}
