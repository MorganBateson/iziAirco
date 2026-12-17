package nl.iziairco;

import org.json.JSONObject;

public final class DiagnosticsSmoke {
    public static void main(String[] args) throws Exception {
        int[] levels = {-30,-31,-50,-51,-60,-61,-67,-68,-75,-76};
        String[] names = {"EXCELLENT","VERY_GOOD","VERY_GOOD","GOOD","GOOD","FAIR","FAIR","WEAK","WEAK","VERY_WEAK"};
        for (int i = 0; i < levels.length; i++) {
            if (!names[i].equals(NetworkDiagnostics.quality(levels[i]))) throw new AssertionError(levels[i]);
        }
        if (!"2.4_GHZ".equals(NetworkDiagnostics.band(2412))
                || !"5_GHZ".equals(NetworkDiagnostics.band(5180))
                || !"6_GHZ".equals(NetworkDiagnostics.band(5955))
                || NetworkDiagnostics.band(-1) != null) throw new AssertionError("frequency bands");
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
        JSONObject signal = new JSONObject().put("wifiRssiDbm",-78).put("wifiSsid","private-network")
            .put("wifiBssid","AA:BB:CC:DD:EE:FF").put("wifiFrequencyMHz",2412).put("wifiLinkSpeedMbps",144)
            .put("wifiTxLinkSpeedMbps",72).put("wifiRxLinkSpeedMbps",144);
        String signalExport=Diagnostics.forExportReport("IZI_EVENT "+signal,false);
        JSONObject signalParsed=new JSONObject(signalExport.substring("IZI_EVENT ".length()));
        if(signalParsed.optInt("wifiRssiDbm")!=-78||signalParsed.has("wifiSsid")||signalParsed.has("wifiBssid")
            ||signalParsed.optInt("wifiFrequencyMHz")!=2412||signalParsed.optInt("wifiLinkSpeedMbps")!=144
            ||signalParsed.optInt("wifiTxLinkSpeedMbps")!=72||signalParsed.optInt("wifiRxLinkSpeedMbps")!=144)
            throw new AssertionError("Wi-Fi signal/link metrics are not network identifiers");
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
        String sample="password=secret123 token=abc123 Local IP: 192.168.1.2 MAC: AA:BB:CC:DD:EE:FF";
        String anonymous=Diagnostics.redactText(sample,false), identified=Diagnostics.redactText(sample,true);
        if(anonymous.contains("secret123")||anonymous.contains("abc123")||anonymous.contains("192.168.1.2")||anonymous.contains("AA:BB:CC:DD:EE:FF")
            ||identified.contains("secret123")||!identified.contains("192.168.1.2"))throw new AssertionError("credential/identity redaction");
        JSONObject sensitive=new JSONObject().put("password","secret123").put("message","token=abc123").put("host","192.168.1.2");
        String complete=Diagnostics.forExportReport("IZI_EVENT "+sensitive,false);
        JSONObject parsed=new JSONObject(complete.substring("IZI_EVENT ".length()));
        if(parsed.has("password")||complete.contains("abc123")||complete.contains("192.168.1.2"))throw new AssertionError("complete report");
        System.out.println("PASS: RSSI boundaries, bands, stable JSON framing, SSID removal and legacy migration, malformed events and clear snapshot");
    }
}
