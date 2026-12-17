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
        stateDeltas();
        System.out.println("PASS: RSSI boundaries, bands, JSON framing, privacy, clear snapshot, verified state deltas, guard outcome and retention");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static JSONObject last(Diagnostics log) throws Exception {
        String[] lines = log.snapshot().split("\\n");
        return new JSONObject(lines[lines.length-1].substring("IZI_EVENT ".length()));
    }

    private static void stateDeltas() throws Exception {
        Diagnostics log = new Diagnostics("test", "", value -> {});
        AirconFrame on = AirconFrame.demo(null, java.util.Collections.emptyMap());
        AirconFrame warmer = AirconFrame.demo(on, java.util.Collections.singletonMap(AirconFrame.Field.TEMPERATURE, 24));
        AirconFrame off = AirconFrame.demo(warmer, java.util.Collections.singletonMap(AirconFrame.Field.POWER, 0));
        check(on.verifiedStatus && warmer.verifiedStatus && off.verifiedStatus, "valid fixtures");
        log.state(Diagnostics.StateStage.RECEIVED, on, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        check(last(log).getBoolean("initial"), "first baseline");
        String initial = log.snapshot();
        for (int i=0;i<100;i++)
            log.state(Diagnostics.StateStage.RECEIVED, on, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        check(initial.equals(log.snapshot()), "unchanged polls are quiet");
        log.state(Diagnostics.StateStage.RECEIVED, warmer, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        JSONObject changes = last(log).getJSONObject("changes");
        check(changes.length()==1 && changes.getJSONObject("setpointC").getDouble("old")==22
            && changes.getJSONObject("setpointC").getDouble("new")==24, "setpoint-only delta");
        log.state(Diagnostics.StateStage.RECEIVED, off, "USER_COMMAND", "PREFLIGHT", "test-command", true, false);
        JSONObject observed = last(log);
        check(observed.getJSONObject("changes").getJSONObject("power").getBoolean("old")
            && !observed.getJSONObject("changes").getJSONObject("power").getBoolean("new")
            && observed.getString("phase").equals("PREFLIGHT"), "preflight off observation");
        log.request(true,false,false,5);
        log.rejectedGuard("USER_COMMAND","test-command","unit.invalid_state","POWER_OFF",off);
        JSONObject guard = last(log);
        check(guard.getString("eventType").equals("COMMAND_GUARD_REJECTED")
            && guard.getString("outcome").equals("NOT_SENT")
            && guard.getString("commandId").equals("test-command")
            && guard.getBoolean("verifiedObservation")
            && !guard.getJSONObject("observed").getBoolean("power")
            && guard.getString("rejectionKey").equals("unit.invalid_state")
            && guard.has("observationAgeMs")
            && log.summary().contains("Requests: 1 · successful: 1 · failed: 0"), "successful read separate from rejected command");
        log.state(Diagnostics.StateStage.APPLIED, off, "USER_COMMAND", "LAST_KNOWN_APPLIED", null, false, false);
        check(!last(log).getJSONObject("changes").getJSONObject("current").getBoolean("new"), "stale frame not labeled current");
        log.state(Diagnostics.StateStage.DETAIL_BUILT, off, "UI", "VIEW_BUILT", null, false, true);
        check(last(log).getJSONObject("changes").getJSONObject("pendingIntent").getBoolean("new"), "optimistic view marker");
        log.state(Diagnostics.StateStage.OVERVIEW_BUILT, off, "UI", "VIEW_BUILT", null, false, false);
        check(last(log).getString("stage").equals("OVERVIEW_BUILT"), "independent view stages");
        byte[] broken = new byte[46]; broken[39]=1;
        AirconFrame invalid = new AirconFrame(broken);
        check(!invalid.verifiedStatus, "invalid fixture");
        String before = log.snapshot();
        log.state(Diagnostics.StateStage.RECEIVED, invalid, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        check(before.equals(log.snapshot()), "unverified changes omitted");
        AirconFrame daikin = new AirconFrame(true, AirconFrame.HEAT, Double.NaN, -1,
            20, 10, null, false, false);
        log.state(Diagnostics.StateStage.RECEIVED, daikin, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        JSONObject daikinDelta=last(log).getJSONObject("changes");
        check(daikinDelta.getJSONObject("setpointC").isNull("new") && daikinDelta.getJSONObject("fan").isNull("new"),
            "unsupported values remain unknown");
        String export = Diagnostics.forExport(log.snapshot(),false,"Device_01");
        check(export.contains("STATE_DELTA") && export.contains("COMMAND_GUARD_REJECTED")
            && !export.contains("serviceDiagnostic") && !export.contains("airconStat"), "state deltas contain no wire payload");
        for (int i=0;i<600;i++)
            log.state(Diagnostics.StateStage.RECEIVED, i%2==0?on:off, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        check(log.snapshot().split("\\n").length==480, "bounded ring");
        log.clear();
        log.state(Diagnostics.StateStage.RECEIVED, off, "STATUS_REFRESH", "STATUS_READ", null, true, false);
        check(log.snapshot().split("\\n").length==1 && last(log).getBoolean("initial"), "clear restarts diagnostic baseline");
    }
}
