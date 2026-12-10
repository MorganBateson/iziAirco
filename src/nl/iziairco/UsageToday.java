package nl.iziairco;

import java.time.Instant;
import java.time.ZoneId;

// Conservative observed intervals only; never bridge pauses, restarts or long gaps.
final class UsageToday {
    String day = "";
    long runtimeMillis, energyQuarters, compressorMillis;
    boolean hasCompressor;
    private Boolean lastCompressor;
    boolean hasRuntime, hasEnergy;
    private long lastWall, lastElapsed;
    private boolean lastOn, linked;
    private Integer lastEnergy;
    // Separate estimated on-session from conservative daily observed usage.
    private long sessionStartWall, sessionLastWall;
    private boolean sessionKnown;
    private static final long MAX_RUNTIME_INTERVAL = 75000L;

    void ensureDay(long wall, ZoneId zone) {
        String key = Instant.ofEpochMilli(wall).atZone(zone).toLocalDate() + "@" + zone.getId();
        if (!key.equals(day)) {
            day = key;
            runtimeMillis = energyQuarters = compressorMillis = 0;
            hasCompressor = false;
            hasRuntime = hasEnergy = false;
            breakObservation();
        }
    }

    void breakObservation() { linked = false; lastEnergy = null; }

    void observe(long wall, long elapsed, ZoneId zone, boolean on, Integer energy, Boolean compressor) {
        long dt = elapsed - lastElapsed;
        boolean clockConsistent = !linked || (dt >= 0 && Math.abs((wall - lastWall) - dt) < 2000);
        if (!sessionKnown || !on || sessionStartWall == 0 || wall < sessionLastWall || !clockConsistent)
            sessionStartWall = on ? wall : 0;
        sessionKnown = true;
        sessionLastWall = wall;
        ensureDay(wall, zone);
        boolean runtimeContinuous = linked && dt > 0 && dt <= MAX_RUNTIME_INTERVAL && clockConsistent;
        if (runtimeContinuous) {
            hasRuntime = true;
            if (lastOn && on) runtimeMillis += dt;
        }
        // Keep the existing stricter limit for compressor and energy measurements.
        if (runtimeContinuous && dt <= 45000) {
            if (lastCompressor != null && compressor != null) {
                hasCompressor = true;
                if (lastCompressor && compressor) compressorMillis += dt;
            }
            if (lastEnergy != null && energy != null) {
                hasEnergy = true;
                if (energy >= lastEnergy) energyQuarters += energy - lastEnergy;
            }
        }
        lastWall = wall;
        lastElapsed = elapsed;
        lastOn = on;
        lastCompressor = compressor;
        lastEnergy = energy;
        linked = true;
    }

    boolean hasSession() { return sessionKnown; }
    long sessionMillis(long wall, boolean live) {
        if (!sessionKnown || sessionStartWall == 0) return 0;
        // While disconnected, freeze at the last confirmed observation.
        long end = live && wall >= sessionLastWall ? wall : sessionLastWall;
        return Math.max(0, end - sessionStartWall);
    }

    void resetSession() { sessionKnown = false; sessionStartWall = sessionLastWall = 0; }

    String save() { return day + "|" + runtimeMillis + "|" + energyQuarters + "|" + hasRuntime + "|" + hasEnergy + "|" + compressorMillis + "|" + hasCompressor + "|" + sessionKnown + "|" + sessionStartWall + "|" + sessionLastWall; }
    void restore(String saved) {
        if (saved == null) return;
        try {
            String[] fields = saved.split("\\|", -1);
            if (fields.length != 5 && fields.length != 7 && fields.length != 10) return;
            day = fields[0];
            runtimeMillis = Math.max(0, Long.parseLong(fields[1]));
            energyQuarters = Math.max(0, Long.parseLong(fields[2]));
            hasRuntime = Boolean.parseBoolean(fields[3]);
            hasEnergy = Boolean.parseBoolean(fields[4]);
            if (fields.length >= 7) { compressorMillis = Math.max(0, Long.parseLong(fields[5])); hasCompressor = Boolean.parseBoolean(fields[6]); }
            if (fields.length == 10) {
                sessionKnown = Boolean.parseBoolean(fields[7]);
                sessionStartWall = Long.parseLong(fields[8]);
                sessionLastWall = Long.parseLong(fields[9]);
                if (!sessionKnown || sessionStartWall < 0 || sessionLastWall <= 0 || sessionStartWall > sessionLastWall) resetSession();
            }
        } catch (RuntimeException ignored) {
            day = "";
            runtimeMillis = energyQuarters = 0;
            hasRuntime = hasEnergy = hasCompressor = false;
            compressorMillis = 0;
            resetSession();
        }
        breakObservation();
    }
}
