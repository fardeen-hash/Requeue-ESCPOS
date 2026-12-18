package com.reque.printer.relay;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Wire rules of the ReQue print relay. No Android imports, so it is unit-tested on the JVM. */
public final class RelayProtocol {
    private RelayProtocol() {}

    public static final String NETWORK_ONLY = "This phone can only print to network printers";

    public enum Decision { RECONNECT, STOP_REPLACED, STOP_SIGNED_OUT }

    public static class Login {
        public String token, role, branchId, branchName;
        public boolean isManager;
    }

    public static class Branch {
        public final String id, name;
        public Branch(String id, String name) { this.id = id; this.name = name; }
        @Override public String toString() { return name; }
    }

    // ---- tRPC (superjson) envelope ----

    public static String encodeBody(JSONObject input) {
        try {
            return new JSONObject().put("json", input == null ? JSONObject.NULL : input).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** `{"result":{"data":{"json":X}}}` gives X (JSONObject, JSONArray or null). `{"error":{"json":{message}}}` throws the server's message. */
    public static Object decodeResponse(String body) throws RelayException {
        JSONObject v;
        try {
            v = new JSONObject(body);
        } catch (JSONException e) {
            throw new RelayException("That address answered, but it doesn't look like a ReQue server.", false);
        }
        JSONObject err = v.optJSONObject("error");
        if (err != null) {
            JSONObject j = err.optJSONObject("json");
            if (j == null) j = err;
            JSONObject data = j.optJSONObject("data");
            boolean unauthorized = data != null && "UNAUTHORIZED".equals(data.optString("code"));
            throw new RelayException(j.optString("message", "The server refused the request."), unauthorized);
        }
        JSONObject res = v.optJSONObject("result");
        JSONObject data = res == null ? null : res.optJSONObject("data");
        if (data == null || !data.has("json")) {
            throw new RelayException("That address answered, but it doesn't look like a ReQue server.", false);
        }
        Object x = data.opt("json");
        return x == JSONObject.NULL ? null : x;
    }

    public static Login parseLogin(Object json) throws RelayException {
        if (!(json instanceof JSONObject) || ((JSONObject) json).optString("token").isEmpty()) {
            throw new RelayException("Sign-in worked but the server sent no session.", false);
        }
        JSONObject o = (JSONObject) json;
        Login l = new Login();
        l.token = o.optString("token");
        l.role = o.optString("role");
        l.isManager = o.optBoolean("isManager", false);
        l.branchId = o.isNull("branchId") ? "" : o.optString("branchId");
        l.branchName = o.isNull("branchName") ? "" : o.optString("branchName");
        return l;
    }

    public static boolean isOwner(Login l) {
        return "RestaurantAdmin".equals(l.role);
    }

    /** Owner: `admin.getBranches` minus archived/locked. Others: the one branch from the login. */
    public static List<Branch> parseBranches(Login l, Object getBranchesJson) {
        List<Branch> out = new ArrayList<>();
        if (isOwner(l)) {
            if (getBranchesJson instanceof JSONArray) {
                JSONArray a = (JSONArray) getBranchesJson;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject b = a.optJSONObject(i);
                    if (b == null || !b.isNull("archivedAt") || b.optBoolean("isLocked", false)) continue;
                    String id = b.optString("branchId");
                    if (!id.isEmpty()) out.add(new Branch(id, b.optString("name")));
                }
            }
        } else if (l.branchId != null && !l.branchId.isEmpty()) {
            out.add(new Branch(l.branchId, l.branchName));
        }
        return out;
    }

    /** Returns {relayId, token}. */
    public static String[] parseRelayToken(Object json) throws RelayException {
        JSONObject o = json instanceof JSONObject ? (JSONObject) json : new JSONObject();
        String token = o.optString("token");
        if (token.isEmpty()) throw new RelayException("The server sent something unexpected. Is the app up to date?", false);
        return new String[]{o.optString("relayId"), token};
    }

    // ---- server address ----

    /** https anywhere; http only for localhost and private LAN addresses (as the desktop app). Returns scheme://host[:port]. */
    public static String normalizeUrl(String raw) throws RelayException {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) throw new RelayException("Enter the ReQue server address.", false);
        if (!s.contains("://")) s = "https://" + s;
        URI u;
        try {
            u = new URI(s);
        } catch (Exception e) {
            throw new RelayException("That doesn't look like a valid address.", false);
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String host = u.getHost();
        if (host == null || (!scheme.equals("http") && !scheme.equals("https"))) {
            throw new RelayException("That doesn't look like a valid address.", false);
        }
        if (scheme.equals("http") && !isPrivateHost(host)) {
            throw new RelayException("Use https:// (http:// is only allowed for a local or LAN address).", false);
        }
        return scheme + "://" + host + (u.getPort() == -1 ? "" : ":" + u.getPort());
    }

    static boolean isPrivateHost(String h) {
        if (h.equals("localhost")) return true;
        return h.matches("10\\.\\d+\\.\\d+\\.\\d+|127\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+");
    }

    // ---- jobs, acks, status ----

    /** Bad items are skipped, as the desktop app does. */
    public static List<PrintJob> parseJobs(Object arr) {
        List<PrintJob> out = new ArrayList<>();
        if (!(arr instanceof JSONArray)) return out;
        JSONArray a = (JSONArray) arr;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            PrintJob j = new PrintJob(o);
            if (!j.jobId.isEmpty() && !j.stationId.isEmpty() && !j.escposBase64.isEmpty()) out.add(j);
        }
        return out;
    }

    /** null when this phone can print the job, else the failure message. */
    public static String rejection(PrintJob j) {
        boolean network = "network_ip".equals(j.connectionType) || "network_hostname".equals(j.connectionType);
        if (!network || j.targetAddress.trim().isEmpty()) return NETWORK_ONLY;
        return null;
    }

    public static JSONObject ack(PrintJob j, String error) {
        try {
            JSONObject o = new JSONObject().put("jobId", j.jobId).put("stationId", j.stationId).put("status", error == null ? "success" : "failed");
            if (error != null) o.put("error", error);
            return o;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Server state names; a TCP probe only tells ready or offline. */
    public static String stateOf(boolean reachable) {
        return reachable ? "ready" : "offline";
    }

    public static JSONObject statusPayload(List<String[]> idAndState) {
        try {
            JSONArray a = new JSONArray();
            for (String[] s : idAndState) a.put(new JSONObject().put("stationId", s[0]).put("state", s[1]));
            return new JSONObject().put("statuses", a);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- stop / reconnect rules ----

    /** A token the server refuses never recovers by retrying. */
    public static boolean isPermanentAuthFailure(String msg) {
        return msg != null && (msg.contains("signed out") || msg.contains("Invalid authentication token") || msg.contains("out of date"));
    }

    public static Decision onConnectError(String msg) {
        return isPermanentAuthFailure(msg) ? Decision.STOP_SIGNED_OUT : Decision.RECONNECT;
    }

    public static Decision onEvent(String event) {
        if ("relay-replaced".equals(event)) return Decision.STOP_REPLACED;
        if ("relay-sign-out".equals(event)) return Decision.STOP_SIGNED_OUT;
        return Decision.RECONNECT;
    }

    public static boolean clearsToken(Decision d) {
        return d == Decision.STOP_SIGNED_OUT;
    }
}
