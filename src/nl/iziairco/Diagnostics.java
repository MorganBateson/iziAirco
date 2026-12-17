package nl.iziairco;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONObject;

final class Diagnostics {
    private static final int CAPACITY = 480;
    private static final String STRUCTURED = "IZI_EVENT ";
    private static final int SCHEMA_VERSION = 1;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX");

    private final ArrayDeque<String> entries = new ArrayDeque<>();
    private final Consumer<String> save;
    private final String appVersion;
    private long lastRoutineStatus;
    private java.util.function.Supplier<String> network;
    private Function<String, JSONObject> networkSnapshot;
    private long lastStructuredStatus;
    private static final long ROUTINE_SAMPLE_MS = 120000L;
    private final java.util.EnumMap<StateStage, java.util.Map<String,Object>> stateHistory =
        new java.util.EnumMap<>(StateStage.class);
    private AirconFrame lastReceivedFrame;
    private long lastReceivedNanos;
    enum StateStage { RECEIVED, APPLIED, OVERVIEW_BUILT, DETAIL_BUILT }
    private OffsetDateTime period = OffsetDateTime.now(), lastSuccess;
    private long attempts, successes, duration, limited, timeouts, recoveries;
    private final long[] transportDuration = new long[2], transportSuccesses = new long[2];

    Diagnostics(String appVersion, String saved, Consumer<String> save) {
        this.appVersion = appVersion;
        this.save = save;
        for (String line : saved.split("\n")) {
            if (!line.isEmpty()) append(line);
        }
        if (!snapshot().equals(saved)) save.accept(snapshot());
    }

    synchronized void record(String event) {
        append(OffsetDateTime.now().format(TIMESTAMP) + "  " + event);
        save.accept(String.join("\n", entries));
    }

    synchronized void appendTrace(String trace) {
        for (String line : trace.split("\n")) {
            if (!line.isEmpty()) append(line);
        }
        save.accept(String.join("\n", entries));
    }

    synchronized void clearExported(String exported) {
        java.util.ArrayList<String> old = new java.util.ArrayList<>(java.util.Arrays.asList(exported.split("\\n")));
        for (String line : old) if (!line.isEmpty()) entries.removeFirstOccurrence(line);
        lastRoutineStatus = lastStructuredStatus = 0;
        stateHistory.clear();
        lastReceivedFrame = null;
        save.accept(String.join("\n", entries));
    }

    synchronized void clear() {
        entries.clear();
        lastRoutineStatus = lastStructuredStatus = 0;
        stateHistory.clear();
        lastReceivedFrame = null;
        attempts = successes = duration = limited = timeouts = recoveries = 0;
        java.util.Arrays.fill(transportDuration, 0);
        java.util.Arrays.fill(transportSuccesses, 0);
        period = OffsetDateTime.now();
        lastSuccess = null;
        save.accept("");
    }

    synchronized void recordRoutineStatus(String event) {
        long now = System.currentTimeMillis();
        if (now >= lastRoutineStatus && now - lastRoutineStatus < ROUTINE_SAMPLE_MS) return;
        lastRoutineStatus = now;
        record(event);
    }

    synchronized String snapshot() { return String.join("\n", entries); }

    synchronized void network(java.util.function.Supplier<String> source) { network = source; }

    synchronized String networkAtStart() { return network == null ? "unknown" : network.get(); }

    synchronized void networkSnapshot(Function<String, JSONObject> source) { networkSnapshot = source; }

    JSONObject networkContext(String address) {
        Function<String, JSONObject> source;
        synchronized (this) { source = networkSnapshot; }
        if (source == null) return new JSONObject();
        try { return source.apply(address); }
        catch (RuntimeException unavailable) {
            JSONObject fallback = new JSONObject();
            put(fallback, "networkType", "UNKNOWN");
            return fallback;
        }
    }

    static JSONObject event(String type, String severity) {
        JSONObject event = new JSONObject();
        put(event, "schemaVersion", SCHEMA_VERSION);
        put(event, "eventId", java.util.UUID.randomUUID().toString());
        put(event, "timestamp", OffsetDateTime.now().toString());
        put(event, "eventType", type);
        put(event, "severity", severity);
        return event;
    }

    synchronized void structured(JSONObject event, boolean routine) {
        if (routine) {
            long now = System.currentTimeMillis();
            if (now >= lastStructuredStatus && now - lastStructuredStatus < ROUTINE_SAMPLE_MS) return;
            lastStructuredStatus = now;
        }
        append(STRUCTURED + event);
        save.accept(snapshot());
    }

    // Only decoded, validated fields; never include wire bytes or module identifiers.
    private static java.util.Map<String,Object> stateFields(AirconFrame frame) {
        java.util.Map<String,Object> fields = new java.util.LinkedHashMap<>();
        boolean full = !frame.reducedStatus;
        fields.put("power", frame.on);
        fields.put("modeCode", frame.mode);
        fields.put("setpointC", frame.temperatureSupported && Double.isFinite(frame.setpoint) ? frame.setpoint : null);
        fields.put("fan", frame.fanSupported && frame.fan >= 0 ? frame.fan : null);
        fields.put("vertical", full && frame.vertical >= 0 ? frame.vertical : null);
        fields.put("horizontal", full && frame.horizontal >= 0 ? frame.horizontal : null);
        fields.put("entrust", frame.entrust);
        // The legacy SILENT tail exception is not fully checksum-covered.
        fields.put("silent", frame.quietTailOutsideCrc ? null : frame.outdoorQuiet);
        fields.put("compressorRunning", frame.compressorRunning);
        fields.put("defrosting", frame.defrosting);
        fields.put("reducedStatus", frame.reducedStatus);
        return fields;
    }

    private static Object jsonValue(Object value) { return value == null ? JSONObject.NULL : value; }

    private static JSONObject changedFields(java.util.Map<String,Object> previous, java.util.Map<String,Object> next) {
        JSONObject delta = new JSONObject();
        for (String key : next.keySet()) {
            Object value = next.get(key);
            if (previous != null && previous.containsKey(key) && java.util.Objects.equals(previous.get(key), value)) continue;
            JSONObject pair = new JSONObject();
            put(pair, "old", jsonValue(previous == null ? null : previous.get(key)));
            put(pair, "new", jsonValue(value));
            put(delta, key, pair);
        }
        return delta;
    }

    // One bounded, change-only stream for each phase. Unchanged ordinary polls still
    // refresh the observation age without adding a diagnostic entry.
    synchronized void state(StateStage stage, AirconFrame frame, String origin, String phase,
                            String commandId, boolean current, boolean pendingIntent) {
        if (frame == null || !frame.verifiedStatus) return;
        long now = System.nanoTime();
        if (stage == StateStage.RECEIVED) {
            lastReceivedFrame = frame;
            lastReceivedNanos = now;
        }
        java.util.Map<String,Object> fields = stateFields(frame);
        if (stage != StateStage.RECEIVED) {
            fields.put("current", current);
            fields.put("pendingIntent", pendingIntent);
        }
        java.util.Map<String,Object> previous = stateHistory.get(stage);
        JSONObject delta = changedFields(previous, fields);
        if (delta.length() == 0) return;
        stateHistory.put(stage, fields);
        JSONObject event = event("STATE_DELTA", "INFO");
        put(event, "stage", stage.name());
        put(event, "phase", phase);
        put(event, "requestOrigin", origin);
        put(event, "commandId", commandId);
        put(event, "initial", previous == null);
        put(event, "changes", delta);
        if (lastReceivedFrame == frame) put(event, "observationAgeMs", Math.max(0L, (now - lastReceivedNanos) / 1000000L));
        structured(event, false);
    }

    // The guard outcome is distinct from transport success; no new read or write.
    synchronized void rejectedGuard(String origin, String commandId, String key, String reason, AirconFrame frame) {
        JSONObject event = event("COMMAND_GUARD_REJECTED", "WARN");
        put(event, "requestOrigin", origin);
        put(event, "commandId", commandId);
        put(event, "phase", "PREFLIGHT");
        put(event, "rejectionKey", key);
        put(event, "reason", reason);
        put(event, "outcome", "NOT_SENT");
        put(event, "verifiedObservation", frame != null && frame.verifiedStatus);
        if (frame != null && frame.verifiedStatus) {
            JSONObject observed = new JSONObject();
            for (java.util.Map.Entry<String,Object> field : stateFields(frame).entrySet())
                put(observed, field.getKey(), jsonValue(field.getValue()));
            put(event, "observed", observed);
            if (lastReceivedFrame == frame)
                put(event, "observationAgeMs", Math.max(0L, (System.nanoTime() - lastReceivedNanos) / 1000000L));
        }
        structured(event, false);
    }

    static String forExport(String entries, boolean identify, String deviceReference) {
        StringBuilder text = new StringBuilder();
        for (String line : entries.split("\n")) {
            if (line.isEmpty()) continue;
            if (line.startsWith(STRUCTURED)) {
                try {
                    JSONObject event = new JSONObject(line.substring(STRUCTURED.length()));
                    put(event, "deviceReference", deviceReference);
                    removeLegacyNetworkNames(event);
                    redactFields(event, identify);
                    // Malformed machine entries are omitted rather than exported without redaction.
                    line = STRUCTURED + event;
                } catch (org.json.JSONException invalid) { continue; }
            }
            if (text.length() > 0) text.append('\n');
            text.append(line.startsWith(STRUCTURED) ? line : redactText(line, identify));
        }
        return text.toString();
    }

    static void put(JSONObject json, String key, Object value) {
        try {
            json.put(key, value);
        } catch (org.json.JSONException invalid) {
            throw new IllegalArgumentException(key, invalid);
        }
    }

    synchronized void request(boolean success, boolean rateLimited, boolean timeout, long millis) {
        attempts++;
        if (success) {
            successes++;
            duration += millis;
            lastSuccess = OffsetDateTime.now();
        }
        if (rateLimited) limited++;
        if (timeout) timeouts++;
    }

    synchronized void statusTiming(String scheme, long millis) {
        int transport = "https".equals(scheme) ? 0 : 1;
        transportDuration[transport] += millis;
        transportSuccesses[transport]++;
    }

    synchronized Long meanStatusMillis(String scheme) {
        if (scheme == null) return null;
        int transport = "https".equals(scheme) ? 0 : 1;
        return transportSuccesses[transport] == 0 ? null : transportDuration[transport] / transportSuccesses[transport];
    }

    synchronized long statusSamples(String scheme) {
        return scheme == null ? 0 : transportSuccesses["https".equals(scheme) ? 0 : 1];
    }
    synchronized void recovery() { recoveries++; }

    synchronized String summary() {
        return "Measurements since " + period.format(TIMESTAMP)
            + "\nRequests: " + attempts + " · successful: " + successes + " · failed: " + (attempts - successes)
            + "\nMean successful request: " + (successes == 0 ? "—" : duration / successes + " ms")
            + " · HTTP 429: " + limited + " · timeouts: " + timeouts + " · IP recovery attempts: " + recoveries
            + "\nLast successful request: " + (lastSuccess == null ? "—" : lastSuccess.format(TIMESTAMP))
            + "\nRoutine status samples: at most once per 120 s per log format; request counters include all requests. "
            + "State deltas are change-only per stage; last " + CAPACITY + " log entries retained.";
    }

    synchronized String export(int unitNumber) {
        return "iziAirco " + appVersion + " — verbindingslog airco " + unitNumber
            + "\nGeëxporteerd: " + OffsetDateTime.now().format(TIMESTAMP) + "\n\n"
            + (entries.isEmpty() ? "Nog geen verbindingspogingen vastgelegd." : String.join("\n", entries))
            + "\n";
    }

    // Defense in depth: never export explicit credential fields, even in identified mode.
    static String redactText(String text, boolean identify) {
        String safe=text.replaceAll("(?i)(\\b(?:password|passwd|passphrase|token|secret|authorization|cookie|TP_SESSIONID|api[_-]?key|ssid|bssid)\\b[\\\"']?\\s*[:=]\\s*)(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;]+)", "$1[redacted]");
        if(!identify) {
            safe=safe.replaceAll("(?<![0-9])(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![0-9])","[IP]");
            safe=safe.replaceAll("(?i)(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])","[MAC]");
        }
        return safe;
    }

    static String forExportReport(String report, boolean identify) {
        StringBuilder safe=new StringBuilder();
        for(String line:report.split("\\n",-1)) {
            if(line.startsWith(STRUCTURED)) {
                try {
                    JSONObject event=new JSONObject(line.substring(STRUCTURED.length()));
                    redactFields(event,identify);
                    line=STRUCTURED+event;
                } catch(org.json.JSONException invalid) {continue;}
            } else line=redactText(line,identify);
            if(safe.length()>0)safe.append('\n');
            safe.append(line);
        }
        return safe.toString();
    }

    private static void redactFields(JSONObject event, boolean identify) {
        java.util.ArrayList<String> keys=new java.util.ArrayList<>();
        java.util.Iterator<String> iterator=event.keys();
        while(iterator.hasNext())keys.add(iterator.next());
        for(String key:keys) {
            // wifiRssiDbm is a signal-strength measurement, not an SSID.
            if(!"wifiRssiDbm".equals(key) && key.matches("(?i).*(password|passwd|passphrase|token|secret|authorization|cookie|api[_-]?key|ssid|bssid).*")) {
                event.remove(key);continue;
            }
            Object value=event.opt(key);
            if(value instanceof JSONObject)redactFields((JSONObject)value,identify);
            else if(value instanceof String)put(event,key,redactText((String)value,identify));
            else if(value instanceof org.json.JSONArray)event.remove(key); // no arrays in current diagnostic schema
        }
    }

    private static void removeLegacyNetworkNames(JSONObject event) {
        for (String field : new String[]{"networkStart", "networkEnd"}) {
            JSONObject context = event.optJSONObject(field);
            if (context == null) continue;
            context.remove("wifiSsid");
            context.remove("wifiSsidStatus");
        }
    }

    private void append(String line) {
        if (line.startsWith(STRUCTURED)) {
            try {
                JSONObject event = new JSONObject(line.substring(STRUCTURED.length()));
                removeLegacyNetworkNames(event);
                redactFields(event,true);
                line = STRUCTURED + event;
            } catch (org.json.JSONException invalid) { return; }
        }
        else line=redactText(line,true);
        if (entries.size() >= CAPACITY) entries.removeFirst();
        entries.addLast(line);
    }
}
