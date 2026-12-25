package com.flownexus.sharedkernel.mail;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class BrevoEmailConfigurationAndServiceTest {

    @Autowired Environment env;
    @Autowired EmailTemplateService templateService;
    @Autowired MailProperties mailProperties;

    @Test
    void brevoDefaultSmtpPropertiesAreLoadedWithStartTlsEnabled() {
        assertThat(env.getProperty("spring.mail.host")).isEqualTo("smtp-relay.brevo.com");
        assertThat(env.getProperty("spring.mail.port")).isEqualTo("587");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.auth")).isEqualTo("true");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.starttls.enable")).isEqualTo("true");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.starttls.required")).isEqualTo("true");
        assertThat(mailProperties.getFromName()).isEqualTo("FlowNexus");
        assertThat(mailProperties.getVerifyEmailUrlBase()).endsWith("/verify-email");
    }

    @Test
    void missingSenderAddressFailsSafelyWithClearMessage() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MailProperties props = new MailProperties();
        props.setFrom("");
        EmailService service = new EmailService(mailSender, props);

        EmailTemplateService.RenderedEmail email = templateService.renderEmailVerification(
                "Alice", "Acme", "ORG-1234", "http://localhost:5173/verify-email?token=abc", 24
        );

        assertThatThrownBy(() -> service.sendHtmlEmail("alice@acme.io", email))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIL_FROM");
    }

    @Test
    void htmlVerificationTemplateContainsBrandingButtonFallbackAndExpiry() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mime);

        MailProperties props = new MailProperties();
        props.setFrom("verified@gmail.com");
        props.setFromName("FlowNexus");

        EmailService service = new EmailService(mailSender, props);
        EmailTemplateService.RenderedEmail rendered = templateService.renderEmailVerification(
                "Alice", "Acme Corp", "ORG-8F2K9P1A", "http://localhost:5173/verify-email?token=tok123", 24
        );

        assertThat(rendered.subject()).isEqualTo("Verify Your FlowNexus Email Address");
        assertThat(rendered.htmlBody()).contains("FlowNexus", "Alice", "Verify Email Address", "24 hours");
        assertThat(rendered.htmlBody()).contains("http://localhost:5173/verify-email?token=tok123");
        assertThat(rendered.textBody()).contains("http://localhost:5173/verify-email?token=tok123");

        service.sendHtmlEmail("alice@acme.io", rendered);
        verify(mailSender).send(mime);
        assertThat(mime.getFrom()[0].toString()).contains("FlowNexus").contains("verified@gmail.com");
    }
}
