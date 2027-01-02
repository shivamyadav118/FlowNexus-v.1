package com.flownexus.sharedkernel.mail;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(MailProperties.class)
public class MailConfiguration {

    @Bean
    @Profile("prod")
    public RestClient brevoRestClient(RestClient.Builder builder, MailProperties properties) {
        MailProperties.BrevoProperties brevo = properties.getBrevo();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(brevo.getConnectTimeoutMs());
        requestFactory.setReadTimeout(brevo.getReadTimeoutMs());
        return builder
                .baseUrl(brevo.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
