package com.reque.printer.relay;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/** Relay token + server URL + branch, encrypted (Keystore-backed). The password is never stored. */
public class RelayStore {
    private final Context ctx;

    public RelayStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    private SharedPreferences prefs() throws Exception {
        MasterKey key = new MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();
        return EncryptedSharedPreferences.create(ctx, "relay_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    /** null if nothing is saved (or the keystore can't open it: then the user signs in again). */
    public synchronized RelayConfig load() {
        try {
            SharedPreferences p = prefs();
            String token = p.getString("token", "");
            if (token.isEmpty()) return null;
            return new RelayConfig(p.getString("url", ""), p.getString("branchId", ""), p.getString("branchName", ""), p.getString("relayId", ""), token);
        } catch (Exception e) {
            return null;
        }
    }

    public synchronized boolean save(RelayConfig c, boolean enabled) {
        try {
            prefs().edit().putString("url", c.serverUrl).putString("branchId", c.branchId).putString("branchName", c.branchName)
                    .putString("relayId", c.relayId).putString("token", c.token).putBoolean("enabled", enabled).commit();
            ctx.getSharedPreferences("relay_plain", Context.MODE_PRIVATE).edit().putString("lastUrl", c.serverUrl).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** "The user wants it running" (survives reboot). */
    public synchronized boolean enabled() {
        try { return prefs().getBoolean("enabled", false); } catch (Exception e) { return false; }
    }

    public synchronized void setEnabled(boolean on) {
        try { prefs().edit().putBoolean("enabled", on).commit(); } catch (Exception ignored) {}
    }

    public synchronized void clear() {
        try { prefs().edit().clear().commit(); } catch (Exception ignored) {}
    }

    public String lastUrl() {
        return ctx.getSharedPreferences("relay_plain", Context.MODE_PRIVATE).getString("lastUrl", "https://reque.cloud");
    }
}
