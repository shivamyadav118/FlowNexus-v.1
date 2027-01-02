package com.flownexus.sharedkernel.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flownexus.mail")
public class MailProperties {

    private String provider = "BREVO";
    private String from = "";
    private String fromName = "FlowNexus";
    private String resetUrlBase = "http://localhost:5173/reset-password";
    private String orgActivationUrlBase = "http://localhost:5173/activate-organization";
    private String verifyEmailUrlBase = "http://localhost:5173/verify-email";
    private String invitationUrlBase = "http://localhost:5173/accept-invitation";
    private BrevoProperties brevo = new BrevoProperties();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getFromName() {
        return fromName;
    }

    public void setFromName(String fromName) {
        this.fromName = fromName;
    }

    public String getResetUrlBase() {
        return resetUrlBase;
    }

    public void setResetUrlBase(String resetUrlBase) {
        this.resetUrlBase = resetUrlBase;
    }

    public String getOrgActivationUrlBase() {
        return orgActivationUrlBase;
    }

    public void setOrgActivationUrlBase(String orgActivationUrlBase) {
        this.orgActivationUrlBase = orgActivationUrlBase;
    }

    public String getVerifyEmailUrlBase() {
        return verifyEmailUrlBase;
    }

    public void setVerifyEmailUrlBase(String verifyEmailUrlBase) {
        this.verifyEmailUrlBase = verifyEmailUrlBase;
    }

    public String getInvitationUrlBase() {
        return invitationUrlBase;
    }

    public void setInvitationUrlBase(String invitationUrlBase) {
        this.invitationUrlBase = invitationUrlBase;
    }

    public BrevoProperties getBrevo() {
        return brevo;
    }

    public void setBrevo(BrevoProperties brevo) {
        this.brevo = brevo;
    }

    public static class BrevoProperties {
        private String apiKey = "";
        private String baseUrl = "https://api.brevo.com";
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 10000;
        private int maxRetries = 3;
        private long retryBackoffMs = 500;

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public long getRetryBackoffMs() {
            return retryBackoffMs;
        }

        public void setRetryBackoffMs(long retryBackoffMs) {
            this.retryBackoffMs = retryBackoffMs;
        }
    }
}
