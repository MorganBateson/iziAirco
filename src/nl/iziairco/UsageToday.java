package nl.iziairco;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

// Conservative observed intervals only; never bridge pauses, restarts or long gaps.
final class UsageToday {
    String day = "";
    long runtimeMillis, energyQuarters, compressorMillis;
    boolean hasCompressor;
    private Boolean lastCompressor;
    boolean hasRuntime, hasEnergy;
    private long lastWall, lastElapsed;
    private ZoneId lastZone;
    private boolean lastOn, linked;
    private Integer lastEnergy;
    // Separate estimated on-session from conservative daily observed usage.
    private long sessionStartWall, sessionLastWall;
    private boolean sessionKnown;
    private static final long MAX_RUNTIME_INTERVAL = 75000L;

    private static LocalDate localDate(long wall, ZoneId zone) {
        return Instant.ofEpochMilli(wall).atZone(zone).toLocalDate();
    }

    private void clearDaily() {
        runtimeMillis = energyQuarters = compressorMillis = 0;
        hasCompressor = hasRuntime = hasEnergy = false;
    }

    void ensureDay(long wall, ZoneId zone) {
        String key = localDate(wall, zone) + "@" + zone.getId();
        if (!key.equals(day)) {
            day = key;
            clearDaily();
            // The info dialog may roll the displayed day before the next verified sample.
            // Retain a same-zone, forward observation anchor; observe() still enforces the
            // existing elapsed-time and clock-consistency limits before counting anything.
            if (linked && (!zone.equals(lastZone) || wall < lastWall)) breakObservation();
        }
    }

    void breakObservation() { linked = false; lastEnergy = null; lastCompressor = null; lastZone = null; }

    void observe(long wall, long elapsed, ZoneId zone, boolean on, Integer energy, Boolean compressor) {
        long dt = elapsed - lastElapsed;
        boolean clockConsistent = !linked || (dt >= 0 && Math.abs((wall - lastWall) - dt) < 2000);
        if (!sessionKnown || !on || sessionStartWall == 0 || wall < sessionLastWall || !clockConsistent)
            sessionStartWall = on ? wall : 0;
        sessionKnown = true;
        sessionLastWall = wall;
        ensureDay(wall, zone);
        boolean runtimeContinuous = linked && zone.equals(lastZone)
            && dt > 0 && dt <= MAX_RUNTIME_INTERVAL && clockConsistent;
        boolean sameDay = runtimeContinuous && localDate(lastWall, zone).equals(localDate(wall, zone));
        if (runtimeContinuous) {
            // Daily runtime is elapsed time, not wall-clock subtraction. On a continuous
            // midnight crossing, retain only the portion following this local day's start.
            // atStartOfDay(zone) also handles non-24-hour days and DST transitions.
            long start = localDate(wall, zone).atStartOfDay(zone).toInstant().toEpochMilli();
            long observedToday = sameDay ? dt : Math.min(dt, Math.max(0, wall - start));
            if (observedToday > 0) {
                hasRuntime = true;
                if (lastOn && on) runtimeMillis += observedToday;
            }
        }
        // Preserve the existing compressor/energy gate and do not apportion their
        // sampled counter changes across midnight.
        if (sameDay && dt <= 45000) {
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
        lastZone = zone;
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

    /** A different physical module cannot inherit daily counters or the session estimate. */
    void resetForReplacement() {
        day = "";
        clearDaily();
        resetSession();
        breakObservation();
    }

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
