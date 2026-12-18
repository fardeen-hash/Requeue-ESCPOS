package com.reque.printer.relay;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

import com.reque.printer.transport.TcpTransport;

import org.junit.Test;

import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs against tools/mock-socket-server.cjs (reque-relay repo), skipped unless RELAY_MOCK_URL is set:
 * `RELAY_MOCK_URL=http://127.0.0.1:3999 ./gradlew testDebugUnitTest --tests '*RelayClientLiveTest'`
 */
public class RelayClientLiveTest {
    private static final String URL = System.getenv("RELAY_MOCK_URL");

    private static String print(PrintJob j) {
        TcpTransport t = new TcpTransport(j.targetAddress, j.port);
        try {
            t.connect();
            t.write(Base64.getDecoder().decode(j.escposBase64));
            return null;
        } catch (Exception e) {
            return "Can't reach the printer at " + j.targetAddress + ":" + j.port;
        } finally {
            t.close();
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier c) throws Exception {
        for (int i = 0; i < 100 && !c.getAsBoolean(); i++) Thread.sleep(100);
    }

    @Test public void jobIsHandledAndAcked() throws Exception {
        assumeNotNull(URL);
        RelayState st = new RelayState();
        RelayClient c = new RelayClient(new RelayConfig(URL, "branch-1", "Main", "r", "test-relay-token"), st, RelayClientLiveTest::print, d -> {});
        c.start();
        waitFor(() -> st.total() >= 1);
        c.stop();
        assertEquals(1, st.total());
        assertEquals("Kitchen", st.jobs().get(0).station);
    }

    @Test public void refusedTokenEndsAsSignedOut() throws Exception {
        assumeNotNull(URL);
        RelayState st = new RelayState();
        AtomicReference<RelayProtocol.Decision> got = new AtomicReference<>();
        RelayClient c = new RelayClient(new RelayConfig(URL, "branch-1", "Main", "r", "revoked"), st, RelayClientLiveTest::print, got::set);
        c.start();
        waitFor(() -> got.get() != null);
        assertEquals(RelayProtocol.Decision.STOP_SIGNED_OUT, got.get());
        assertEquals(RelayState.Status.SIGNED_OUT, st.status());
    }
}
