package com.flownexus.sharedkernel.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flownexus.mail")
public class MailProperties {

    private String from = "";
    private String fromName = "FlowNexus";
    private String resetUrlBase = "http://localhost:5173/reset-password";
    private String orgActivationUrlBase = "http://localhost:5173/activate-organization";
    private String verifyEmailUrlBase = "http://localhost:5173/verify-email";
    private String invitationUrlBase = "http://localhost:5173/accept-invitation";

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
}
