package com.reque.printer.relay;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class RelayProtocolTest {
    private static final String BILL = "{\"jobId\":\"j1\",\"orderId\":\"o1234567890\",\"branchId\":\"b\",\"stationId\":\"s1\",\"stationName\":\"Kitchen\","
            + "\"connectionType\":\"network_ip\",\"targetAddress\":\"192.168.1.50\",\"port\":9101,\"kind\":\"bill\",\"items\":[],\"escposBase64\":\"G0A=\",\"createdAt\":\"\"}";

    private static PrintJob job(String json) throws Exception {
        List<PrintJob> l = RelayProtocol.parseJobs(new JSONArray("[" + json + "]"));
        assertEquals(1, l.size());
        return l.get(0);
    }

    @Test public void parsesBillJobIgnoringUnknownFields() throws Exception {
        PrintJob j = job(BILL);
        assertEquals("bill", j.kind);
        assertEquals(9101, j.port);
        assertEquals("G0A=", j.escposBase64);
        assertNull(RelayProtocol.rejection(j));
    }

    @Test public void missingPortDefaultsTo9100() throws Exception {
        assertEquals(9100, job("{\"jobId\":\"j\",\"stationId\":\"s\",\"connectionType\":\"network_ip\",\"targetAddress\":\"10.0.0.5\",\"escposBase64\":\"AA==\"}").port);
        assertEquals(9100, job("{\"jobId\":\"j\",\"stationId\":\"s\",\"port\":null,\"escposBase64\":\"AA==\"}").port);
        assertEquals(9100, job("{\"jobId\":\"j\",\"stationId\":\"s\",\"port\":0,\"escposBase64\":\"AA==\"}").port);
    }

    @Test public void badJobsAreSkipped() throws Exception {
        JSONArray a = new JSONArray("[5, {\"jobId\":\"x\"}, " + BILL + "]");
        assertEquals(1, RelayProtocol.parseJobs(a).size());
        assertTrue(RelayProtocol.parseJobs("nope").isEmpty());
    }

    @Test public void nonNetworkStationsAreRejected() throws Exception {
        for (String t : new String[]{"usb_driver", "bluetooth_serial", ""}) {
            PrintJob j = job("{\"jobId\":\"j\",\"stationId\":\"s\",\"connectionType\":\"" + t + "\",\"targetAddress\":\"EPSON\",\"escposBase64\":\"AA==\"}");
            assertEquals("This phone can only print to network printers", RelayProtocol.rejection(j));
        }
    }

    @Test public void ackJson() throws Exception {
        PrintJob j = job(BILL);
        JSONObject ok = RelayProtocol.ack(j, null);
        assertEquals("j1", ok.getString("jobId"));
        assertEquals("s1", ok.getString("stationId"));
        assertEquals("success", ok.getString("status"));
        JSONObject f = RelayProtocol.ack(j, "timed out");
        assertEquals("failed", f.getString("status"));
        assertEquals("timed out", f.getString("error"));
        assertFalse(RelayProtocol.ack(j, null).has("error"));
    }

    @Test public void statusPayload() throws Exception {
        JSONObject p = RelayProtocol.statusPayload(Collections.singletonList(new String[]{"s1", RelayProtocol.stateOf(false)}));
        assertEquals("offline", p.getJSONArray("statuses").getJSONObject(0).getString("state"));
        assertEquals("ready", RelayProtocol.stateOf(true));
    }

    @Test public void decodesSuperjsonSuccessAndIgnoresMeta() throws Exception {
        Object v = RelayProtocol.decodeResponse("{\"result\":{\"data\":{\"json\":[{\"branchId\":\"b1\",\"name\":\"Main\",\"archivedAt\":null}],\"meta\":{\"values\":{\"0.createdAt\":[\"Date\"]}}}}}");
        assertEquals("b1", ((JSONArray) v).getJSONObject(0).getString("branchId"));
    }

    @Test public void decodesServerError() {
        try {
            RelayProtocol.decodeResponse("{\"error\":{\"json\":{\"message\":\"Invalid credentials.\",\"code\":-32001,\"data\":{\"code\":\"UNAUTHORIZED\"}}}}");
            fail();
        } catch (RelayException e) {
            assertEquals("Invalid credentials.", e.getMessage());
            assertTrue(e.needsSignIn);
        }
        try { RelayProtocol.decodeResponse("<html>"); fail(); } catch (RelayException e) { assertFalse(e.needsSignIn); }
    }

    @Test public void loginAndBranchesAndToken() throws Exception {
        RelayProtocol.Login owner = RelayProtocol.parseLogin(RelayProtocol.decodeResponse("{\"result\":{\"data\":{\"json\":{\"token\":\"t\",\"role\":\"RestaurantAdmin\"}}}}"));
        Object bs = RelayProtocol.decodeResponse("{\"result\":{\"data\":{\"json\":[{\"branchId\":\"a\",\"name\":\"A\",\"archivedAt\":null},{\"branchId\":\"b\",\"name\":\"B\",\"archivedAt\":\"2026-01-01\"},{\"branchId\":\"c\",\"name\":\"C\",\"archivedAt\":null,\"isLocked\":true}]}}}");
        List<RelayProtocol.Branch> l = RelayProtocol.parseBranches(owner, bs);
        assertEquals(1, l.size());
        assertEquals("A", l.get(0).name);

        RelayProtocol.Login mgr = RelayProtocol.parseLogin(new JSONObject("{\"token\":\"t\",\"role\":\"Staff\",\"isManager\":true,\"branchId\":\"b9\",\"branchName\":\"Nine\"}"));
        assertTrue(mgr.isManager);
        l = RelayProtocol.parseBranches(mgr, null);
        assertEquals("b9", l.get(0).id);

        String[] t = RelayProtocol.parseRelayToken(RelayProtocol.decodeResponse("{\"result\":{\"data\":{\"json\":{\"relayId\":\"r1\",\"token\":\"tok\"}}}}"));
        assertEquals("r1", t[0]);
        assertEquals("tok", t[1]);
    }

    @Test public void bodyEnvelope() throws Exception {
        assertEquals("{\"json\":{\"a\":1}}", RelayProtocol.encodeBody(new JSONObject().put("a", 1)));
        assertEquals("{\"json\":null}", RelayProtocol.encodeBody(null));
    }

    @Test public void urlRules() throws Exception {
        assertEquals("https://reque.cloud", RelayProtocol.normalizeUrl(" reque.cloud/ "));
        assertEquals("http://10.0.2.2:3000", RelayProtocol.normalizeUrl("http://10.0.2.2:3000/"));
        assertEquals("http://192.168.1.5:3000", RelayProtocol.normalizeUrl("http://192.168.1.5:3000"));
        try { RelayProtocol.normalizeUrl("http://example.com"); fail(); } catch (RelayException ignored) {}
        try { RelayProtocol.normalizeUrl(""); fail(); } catch (RelayException ignored) {}
    }

    @Test public void stopAndReconnectDecisions() {
        assertEquals(RelayProtocol.Decision.STOP_REPLACED, RelayProtocol.onEvent("relay-replaced"));
        assertEquals(RelayProtocol.Decision.STOP_SIGNED_OUT, RelayProtocol.onEvent("relay-sign-out"));
        assertEquals(RelayProtocol.Decision.RECONNECT, RelayProtocol.onEvent("print-kot-job"));
        assertEquals(RelayProtocol.Decision.STOP_SIGNED_OUT, RelayProtocol.onConnectError("{\"message\":\"Unauthorized: this relay was signed out\"}"));
        assertEquals(RelayProtocol.Decision.STOP_SIGNED_OUT, RelayProtocol.onConnectError("Unauthorized: this relay token is out of date, sign in again"));
        assertEquals(RelayProtocol.Decision.STOP_SIGNED_OUT, RelayProtocol.onConnectError("Invalid authentication token"));
        assertEquals(RelayProtocol.Decision.RECONNECT, RelayProtocol.onConnectError("xhr poll error"));
        assertTrue(RelayProtocol.clearsToken(RelayProtocol.Decision.STOP_SIGNED_OUT));
        assertFalse(RelayProtocol.clearsToken(RelayProtocol.Decision.STOP_REPLACED));
    }
}
