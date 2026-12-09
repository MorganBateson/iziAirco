package nl.iziairco;

import org.json.JSONObject;

public final class DiagnosticsSmoke {
    public static void main(String[] args) throws Exception {
        Diagnostics log = new Diagnostics("test", "", value -> {});
        JSONObject event = Diagnostics.event("REQUEST_BODY_TIMEOUT", "WARN");
        String syntheticName = "ExampleWiFi \"ñ\",\n6";
        Diagnostics.put(event, "networkStart", new JSONObject().put("wifiSsid", syntheticName)
            .put("wifiSsidStatus", "AVAILABLE").put("wifiRssiDbm", -78));
        Diagnostics.put(event, "networkEnd", new JSONObject().put("wifiSsid", syntheticName)
            .put("wifiSsidStatus", "AVAILABLE").put("wifiRssiDbm", -80));
        log.structured(event, false);
        String exact = log.snapshot();
        if (exact.split("\\n").length != 1) throw new AssertionError("line framing");
        String shared = Diagnostics.forExport(exact, true, "Device_01");
        String hidden = Diagnostics.forExport(exact + "\nIZI_EVENT unparseable ExampleWiFi", false, "Device_01");
        if (exact.contains("ExampleWiFi") || shared.contains("ExampleWiFi") || hidden.contains("ExampleWiFi")
                || shared.contains("wifiSsid") || hidden.contains("wifiSsid")
                || !hidden.contains("wifiRssiDbm") || !hidden.contains("Device_01")) {
            throw new AssertionError("export privacy");
        }
        String old = "IZI_EVENT " + event.toString();
        String[] migrated = {null};
        Diagnostics legacy = new Diagnostics("test", old, value -> migrated[0] = value);
        if (legacy.snapshot().contains("ExampleWiFi") || legacy.snapshot().contains("wifiSsid")
                || migrated[0] == null || !migrated[0].equals(legacy.snapshot())
                || !legacy.snapshot().contains("wifiRssiDbm")
                || Diagnostics.forExport(old, true, "Device_01").contains("ExampleWiFi")) {
            throw new AssertionError("legacy SSID migration");
        }
        if (!log.snapshot().equals(exact)) throw new AssertionError("raw snapshot must be immutable for clear");
        log.clearExported(exact);
        if (!log.snapshot().isEmpty()) throw new AssertionError("clear exported machine events");
        System.out.println("PASS: Historical metrics preserved, stable JSON framing, SSID removal and legacy migration, malformed events and clear snapshot");
    }
}
