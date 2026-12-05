package nl.iziairco;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.function.Consumer;

final class Diagnostics {
    private static final int CAPACITY = 480;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX");

    private final ArrayDeque<String> entries = new ArrayDeque<>();
    private final Consumer<String> save;
    private final String appVersion;
    private long lastRoutineStatus;
    private java.util.function.Supplier<String> network;
    private OffsetDateTime period = OffsetDateTime.now(), lastSuccess;
    private long attempts, successes, duration, limited, timeouts, recoveries;

    Diagnostics(String appVersion, String saved, Consumer<String> save) {
        this.appVersion = appVersion;
        this.save = save;
        for (String line : saved.split("\n")) {
            if (!line.isEmpty()) append(line);
        }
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

    synchronized void clear() {
        entries.clear();
        lastRoutineStatus = 0;
        attempts = successes = duration = limited = timeouts = recoveries = 0;
        period = OffsetDateTime.now();
        lastSuccess = null;
        save.accept("");
    }

    synchronized void recordRoutineStatus(String event) {
        long now = System.currentTimeMillis();
        if (now >= lastRoutineStatus && now - lastRoutineStatus < 120000L) return;
        lastRoutineStatus = now;
        record(event);
    }

    synchronized String snapshot() { return String.join("\n", entries); }

    synchronized void network(java.util.function.Supplier<String> source) { network = source; }

    synchronized String networkAtStart() { return network == null ? "unknown" : network.get(); }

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

    synchronized void recovery() { recoveries++; }

    synchronized String summary() {
        return "Measurements since " + period.format(TIMESTAMP)
            + "\nRequests: " + attempts + " · successful: " + successes + " · failed: " + (attempts - successes)
            + "\nMean successful request: " + (successes == 0 ? "—" : duration / successes + " ms")
            + " · HTTP 429: " + limited + " · timeouts: " + timeouts + " · IP recovery attempts: " + recoveries
            + "\nLast successful request: " + (lastSuccess == null ? "—" : lastSuccess.format(TIMESTAMP));
    }

    synchronized String export(int unitNumber) {
        return "iziAirco " + appVersion + " — verbindingslog airco " + unitNumber
            + "\nGeëxporteerd: " + OffsetDateTime.now().format(TIMESTAMP) + "\n\n"
            + (entries.isEmpty() ? "Nog geen verbindingspogingen vastgelegd." : String.join("\n", entries))
            + "\n";
    }

    private void append(String line) {
        if (entries.size() >= CAPACITY) entries.removeFirst();
        entries.addLast(line);
    }
}
