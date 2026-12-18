package com.reque.printer.relay;

/** What is kept on the phone after sign-in. Never the password. */
public class RelayConfig {
    public final String serverUrl;
    public final String branchId;
    public final String branchName;
    public final String relayId;
    public final String token;

    public RelayConfig(String serverUrl, String branchId, String branchName, String relayId, String token) {
        this.serverUrl = serverUrl;
        this.branchId = branchId;
        this.branchName = branchName;
        this.relayId = relayId;
        this.token = token;
    }
}
