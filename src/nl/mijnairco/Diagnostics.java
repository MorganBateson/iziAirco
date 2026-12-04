package nl.mijnairco;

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

    synchronized void clear() {
        entries.clear();
        lastRoutineStatus = 0;
        save.accept("");
    }

    synchronized void recordRoutineStatus(String event) {
        long now = System.currentTimeMillis();
        if (now >= lastRoutineStatus && now - lastRoutineStatus < 120000L) return;
        lastRoutineStatus = now;
        record(event);
    }

    synchronized String snapshot() { return String.join("\n", entries); }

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
