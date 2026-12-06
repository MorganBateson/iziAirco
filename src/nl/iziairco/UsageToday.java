package nl.iziairco;

import java.time.Instant;
import java.time.ZoneId;

// Conservative observed intervals only; never bridge pauses, restarts or long gaps.
final class UsageToday {
    String day = "";
    long runtimeMillis, energyQuarters;
    boolean hasRuntime, hasEnergy;
    private long lastWall, lastElapsed;
    private boolean lastOn, linked;
    private Integer lastEnergy;

    void ensureDay(long wall, ZoneId zone) {
        String key = Instant.ofEpochMilli(wall).atZone(zone).toLocalDate() + "@" + zone.getId();
        if (!key.equals(day)) {
            day = key;
            runtimeMillis = energyQuarters = 0;
            hasRuntime = hasEnergy = false;
            breakObservation();
        }
    }

    void breakObservation() { linked = false; lastEnergy = null; }

    void observe(long wall, long elapsed, ZoneId zone, boolean on, Integer energy) {
        ensureDay(wall, zone);
        long dt = elapsed - lastElapsed;
        boolean continuous = linked && dt > 0 && dt <= 45000
            && Math.abs((wall - lastWall) - dt) < 2000;
        if (continuous) {
            hasRuntime = true;
            if (lastOn && on) runtimeMillis += dt;
            if (lastEnergy != null && energy != null) {
                hasEnergy = true;
                if (energy >= lastEnergy) energyQuarters += energy - lastEnergy;
            }
        }
        lastWall = wall;
        lastElapsed = elapsed;
        lastOn = on;
        lastEnergy = energy;
        linked = true;
    }

    String save() { return day + "|" + runtimeMillis + "|" + energyQuarters + "|" + hasRuntime + "|" + hasEnergy; }
    void restore(String saved) {
        if (saved == null) return;
        try {
            String[] fields = saved.split("\\|", -1);
            if (fields.length != 5) return;
            day = fields[0];
            runtimeMillis = Math.max(0, Long.parseLong(fields[1]));
            energyQuarters = Math.max(0, Long.parseLong(fields[2]));
            hasRuntime = Boolean.parseBoolean(fields[3]);
            hasEnergy = Boolean.parseBoolean(fields[4]);
        } catch (RuntimeException ignored) {
            day = "";
            runtimeMillis = energyQuarters = 0;
            hasRuntime = hasEnergy = false;
        }
        breakObservation();
    }
}
