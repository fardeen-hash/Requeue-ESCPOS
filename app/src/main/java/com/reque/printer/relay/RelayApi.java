package com.reque.printer.relay;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Blocking tRPC-over-HTTP calls (superjson `{"json": ...}`). Call off the main thread. */
public class RelayApi {
    private static final MediaType JSON = MediaType.parse("application/json");
    private final OkHttpClient http = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build();
    private final String base;

    /** `base` comes from {@link RelayProtocol#normalizeUrl}. */
    public RelayApi(String base) {
        this.base = base;
    }

    private Object call(boolean mutation, String proc, JSONObject input, String token) throws RelayException {
        HttpUrl url = HttpUrl.parse(base + "/api/trpc/" + proc);
        if (url == null) throw new RelayException("That doesn't look like a valid address.", false);
        Request.Builder rb = new Request.Builder();
        if (mutation) {
            rb.url(url).post(RequestBody.create(JSON, RelayProtocol.encodeBody(input)));
        } else {
            rb.url(input == null ? url : url.newBuilder().addQueryParameter("input", RelayProtocol.encodeBody(input)).build());
        }
        if (token != null) rb.header("Authorization", "Bearer " + token);
        try (Response r = http.newCall(rb.build()).execute()) {
            return RelayProtocol.decodeResponse(r.body() == null ? "" : r.body().string());
        } catch (IOException e) {
            throw new RelayException("Couldn't reach " + base + ". Check the address and this phone's internet.", false);
        }
    }

    /** `identifier` is an email or phone; the server's field is called `phone`. */
    public RelayProtocol.Login login(String identifier, String password) throws RelayException {
        try {
            return RelayProtocol.parseLogin(call(true, "auth.login", new JSONObject().put("phone", identifier.trim()).put("password", password), null));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public List<RelayProtocol.Branch> branches(RelayProtocol.Login l) throws RelayException {
        return RelayProtocol.parseBranches(l, RelayProtocol.isOwner(l) ? call(false, "admin.getBranches", null, l.token) : null);
    }

    /** Returns {relayId, token}. */
    public String[] issueRelayToken(RelayProtocol.Login l, String branchId, String deviceName) throws RelayException {
        try {
            return RelayProtocol.parseRelayToken(call(true, "station.issueRelayToken", new JSONObject().put("branchId", branchId).put("deviceName", deviceName), l.token));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
