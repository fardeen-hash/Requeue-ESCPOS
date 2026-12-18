package com.reque.printer.relay;

import com.reque.printer.transport.TcpTransport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import io.socket.client.IO;
import io.socket.client.Socket;

/** The socket.io relay client (same events as the desktop app). No Android imports. */
public class RelayClient {
    /** Sends the job's bytes to the printer. Returns null on success, else the error message. */
    public interface Printer {
        String print(PrintJob job);
    }

    /** Called once when the relay must not reconnect (replaced, or token refused / signed out). */
    public interface FinalListener {
        void onFinal(RelayProtocol.Decision why);
    }

    private final RelayConfig cfg;
    private final RelayState state;
    private final Printer printer;
    private final FinalListener onFinal;
    private final Map<String, ExecutorService> lanes = new HashMap<>(); // one worker per printer: strict order, others keep going
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private volatile List<JSONObject> watched = Collections.emptyList();
    private volatile boolean stopped;
    private volatile boolean finalised;
    private Socket socket;
    private int retryDelayMs = 1000;

    public RelayClient(RelayConfig cfg, RelayState state, Printer printer, FinalListener onFinal) {
        this.cfg = cfg;
        this.state = state;
        this.printer = printer;
        this.onFinal = onFinal;
    }

    public void start() throws URISyntaxException {
        IO.Options o = new IO.Options();
        Map<String, String> auth = new HashMap<>();
        auth.put("relayBranchId", cfg.branchId);
        auth.put("token", cfg.token);
        o.auth = auth;
        o.reconnection = true;
        o.reconnectionDelay = 1000;
        o.reconnectionDelayMax = 30000;
        socket = IO.socket(cfg.serverUrl, o);
        state.set(RelayState.Status.CONNECTING, "");

        socket.on(Socket.EVENT_CONNECT, a -> {
            if (finalised) return;
            retryDelayMs = 1000;
            state.set(RelayState.Status.ONLINE, "");
            emit("join-relay", json("branchId", cfg.branchId));
        });
        socket.on(Socket.EVENT_DISCONNECT, a -> {
            if (finalised || stopped) return;
            state.set(RelayState.Status.OFFLINE, "Connection lost. Reconnecting...");
            // The client only reconnects by itself after transport drops; a server-side disconnect needs a nudge.
            if (a.length > 0 && "io server disconnect".equals(String.valueOf(a[0]))) retryLater();
        });
        Socket.Listener connectError = a -> onConnectError(a.length > 0 ? a[0] : null);
        socket.on(Socket.EVENT_CONNECT_ERROR, connectError);
        socket.on("error", connectError); // v4 middleware errors can arrive as "error" in older clients
        socket.on("relay-replaced", a -> finish(RelayProtocol.onEvent("relay-replaced")));
        socket.on("relay-sign-out", a -> finish(RelayProtocol.onEvent("relay-sign-out")));
        socket.on("print-kot-job", a -> {
            if (a.length == 0) return;
            for (PrintJob j : RelayProtocol.parseJobs(a[0])) enqueue(j);
        });
        socket.on("printer-health-request", a -> {
            watched = a.length > 0 && a[0] instanceof JSONArray ? objects((JSONArray) a[0]) : Collections.<JSONObject>emptyList();
            timer.execute(this::reportHealth);
        });
        socket.on("scan-printers-request", a -> {
            // Not supported on the phone: answer an empty list so the web page stops waiting.
            JSONObject d = a.length > 0 && a[0] instanceof JSONObject ? (JSONObject) a[0] : new JSONObject();
            JSONObject r = json("branchId", d.optString("branchId", cfg.branchId));
            try { r.put("printers", new JSONArray()); } catch (JSONException ignored) {}
            emit("scan-printers-response", r);
        });
        timer.scheduleWithFixedDelay(this::reportHealth, 60, 60, TimeUnit.SECONDS);
        socket.connect();
    }

    private void onConnectError(Object arg) {
        if (finalised || stopped) return;
        String msg = String.valueOf(arg);
        RelayProtocol.Decision d = RelayProtocol.onConnectError(msg);
        if (d != RelayProtocol.Decision.RECONNECT) {
            finish(d);
            return;
        }
        if (socket.connected()) return; // an ordinary "error" event on a live connection
        state.set(RelayState.Status.OFFLINE, "Can't connect: " + (arg instanceof JSONObject ? ((JSONObject) arg).optString("message", msg) : msg));
        // A server-sent refusal (not a transport exception) is not retried by the client itself.
        if (!(arg instanceof Exception)) retryLater();
    }

    private void retryLater() {
        if (stopped || finalised) return;
        int d = retryDelayMs;
        retryDelayMs = Math.min(retryDelayMs * 2, 30000);
        timer.schedule(() -> {
            if (!stopped && !finalised && socket != null && !socket.connected()) socket.connect();
        }, d, TimeUnit.MILLISECONDS);
    }

    private void finish(RelayProtocol.Decision d) {
        if (finalised) return;
        finalised = true;
        state.set(d == RelayProtocol.Decision.STOP_REPLACED ? RelayState.Status.REPLACED : RelayState.Status.SIGNED_OUT,
                d == RelayProtocol.Decision.STOP_REPLACED ? "Another device took over printing for this branch." : "Sign in again.");
        close();
        onFinal.onFinal(d);
    }

    /** Leaves the socket and ends the workers. Keeps the saved sign-in. */
    public void stop() {
        stopped = true;
        close();
    }

    private void close() {
        timer.shutdownNow();
        synchronized (lanes) {
            for (ExecutorService e : lanes.values()) e.shutdown();
        }
        if (socket != null) {
            socket.off();
            socket.disconnect();
        }
    }

    /** Tells the server to revoke this relay, then stops. Blocking (about half a second). Returns whether the server was told. */
    public boolean signOut() {
        boolean sent = socket != null && socket.connected();
        if (sent) {
            socket.emit("relay-sign-out", new JSONObject());
            try { Thread.sleep(500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        stop();
        return sent;
    }

    // ---- printing ----

    private void enqueue(PrintJob j) {
        String key = j.targetAddress + ":" + j.port;
        ExecutorService lane;
        synchronized (lanes) {
            lane = lanes.get(key);
            if (lane == null) {
                lane = Executors.newSingleThreadExecutor();
                lanes.put(key, lane);
            }
        }
        try {
            lane.execute(() -> process(j));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // stopped
        }
    }

    private void process(PrintJob j) {
        String err = RelayProtocol.rejection(j);
        if (err == null) err = printer.print(j);
        emit("print-job-ack", RelayProtocol.ack(j, err));
        if (RelayProtocol.rejection(j) == null) { // a finished ticket also tells the printer's health
            emit("printer-status", RelayProtocol.statusPayload(Collections.singletonList(new String[]{j.stationId, RelayProtocol.stateOf(err == null)})));
        }
        state.addJob(j.stationName.isEmpty() ? j.stationId : j.stationName, err == null, err);
    }

    // ---- health ----

    private void reportHealth() {
        if (state.status() != RelayState.Status.ONLINE) return;
        List<String[]> states = new ArrayList<>();
        for (JSONObject p : watched) {
            String type = p.optString("connectionType");
            String host = p.optString("targetAddress");
            if (!("network_ip".equals(type) || "network_hostname".equals(type)) || host.isEmpty()) continue; // phone can't see USB/Bluetooth ones
            int port = p.optInt("port", 0);
            states.add(new String[]{p.optString("stationId"), RelayProtocol.stateOf(probe(host, port <= 0 ? 9100 : port))});
        }
        if (!states.isEmpty()) emit("printer-status", RelayProtocol.statusPayload(states));
    }

    private static boolean probe(String host, int port) {
        TcpTransport t = new TcpTransport(host, port);
        try {
            t.connect();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            t.close();
        }
    }

    // ---- helpers ----

    private void emit(String event, JSONObject data) {
        Socket s = socket;
        if (s != null && s.connected()) s.emit(event, data);
    }

    private static JSONObject json(String k, String v) {
        try { return new JSONObject().put(k, v); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private static List<JSONObject> objects(JSONArray a) {
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) l.add(o);
        }
        return l;
    }
}
