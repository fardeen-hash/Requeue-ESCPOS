package com.reque.printer.relay;

import org.json.JSONObject;

/** One `print-kot-job` item (kitchen ticket or bill). Unknown fields (kind, items, ...) are ignored. */
public class PrintJob {
    public final String jobId;
    public final String orderId;
    public final String stationId;
    public final String stationName;
    public final String connectionType;
    public final String targetAddress;
    public final int port;
    public final String escposBase64;
    public final String kind;

    PrintJob(JSONObject o) {
        jobId = o.optString("jobId");
        orderId = o.optString("orderId");
        stationId = o.optString("stationId");
        stationName = o.optString("stationName");
        connectionType = o.optString("connectionType");
        targetAddress = o.optString("targetAddress");
        int p = o.optInt("port", 0);
        port = p <= 0 ? 9100 : p; // 0 / missing / null means 9100
        escposBase64 = o.optString("escposBase64");
        kind = o.optString("kind", "kot");
    }
}
