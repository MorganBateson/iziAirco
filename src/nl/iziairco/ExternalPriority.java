package nl.iziairco;

import java.io.IOException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

/** Pure per-observation arbitration; no transport, timer, or remote identity assumptions. */
final class ExternalPriority {
    static final class Preempted extends IOException {
        final AirconFrame observation;
        final EnumSet<AirconFrame.Field> fields;
        Preempted(AirconFrame observation, EnumSet<AirconFrame.Field> fields) {
            super("Verified external state change before write");
            this.observation = observation;
            this.fields = fields.clone();
        }
    }

    /** Immutable dispatch snapshot. Current unsent intent is deliberately not in priorWrites. */
    static final class Context {
        final AirconFrame baseline;
        final Map<AirconFrame.Field,Integer> priorWrites;
        Context(AirconFrame baseline, Map<AirconFrame.Field,Integer> priorWrites) {
            this.baseline = baseline;
            EnumMap<AirconFrame.Field,Integer> copy = new EnumMap<>(AirconFrame.Field.class);
            copy.putAll(priorWrites);
            this.priorWrites = java.util.Collections.unmodifiableMap(copy);
        }
        void check(AirconFrame fresh) throws Preempted {
            EnumSet<AirconFrame.Field> external = unexplained(baseline, fresh, priorWrites);
            if (!external.isEmpty()) throw new Preempted(fresh, external);
        }
    }

    private static Double value(AirconFrame frame, AirconFrame.Field field) {
        if (frame == null || !frame.verifiedStatus) return null;
        switch (field) {
            case POWER: return frame.on ? 1d : 0d;
            case MODE: return (double)frame.mode;
            case TEMPERATURE: return frame.temperatureSupported && Double.isFinite(frame.setpoint) ? frame.setpoint : null;
            case FAN: return frame.fanSupported && frame.fan >= 0 ? (double)frame.fan : null;
            case VERTICAL: return !frame.reducedStatus && !Boolean.TRUE.equals(frame.entrust) && frame.vertical >= 0 ? (double)frame.vertical : null;
            case HORIZONTAL: return !frame.reducedStatus && !Boolean.TRUE.equals(frame.entrust) && frame.horizontal > 0 ? (double)frame.horizontal : null;
            case ENTRUST: return frame.entrust == null ? null : frame.entrust ? 1d : 0d;
            case SILENT: return frame.outdoorQuiet == null || frame.quietTailOutsideCrc ? null : frame.outdoorQuiet ? 1d : 0d;
            default: return null;
        }
    }

    static boolean matches(AirconFrame frame, AirconFrame.Field field, int target) {
        Double actual = value(frame, field);
        return actual != null && actual == target;
    }

    static EnumSet<AirconFrame.Field> unexplained(AirconFrame before, AirconFrame after,
                                                   Map<AirconFrame.Field,Integer> attempted) {
        EnumSet<AirconFrame.Field> result = EnumSet.noneOf(AirconFrame.Field.class);
        if (before == null || after == null || !before.verifiedStatus || !after.verifiedStatus
                || before.daikin != after.daikin) return result;
        EnumSet<AirconFrame.Field> matched = EnumSet.noneOf(AirconFrame.Field.class);
        for (Map.Entry<AirconFrame.Field,Integer> entry : attempted.entrySet())
            if (matches(after, entry.getKey(), entry.getValue())) matched.add(entry.getKey());
        // Power/mode can legitimately change device presets; ENTRUST can change vane state.
        // Exclude only plausible side effects of a genuinely observed, changed own target.
        boolean preset = changedOwn(before, after, matched, AirconFrame.Field.POWER)
            || changedOwn(before, after, matched, AirconFrame.Field.MODE);
        boolean direction = changedOwn(before, after, matched, AirconFrame.Field.VERTICAL)
            || changedOwn(before, after, matched, AirconFrame.Field.HORIZONTAL);
        boolean auto = changedOwn(before, after, matched, AirconFrame.Field.ENTRUST);
        for (AirconFrame.Field field : AirconFrame.Field.values()) {
            Double old = value(before, field), fresh = value(after, field);
            if (old == null || fresh == null || old.equals(fresh) || matched.contains(field)) continue;
            if (preset && field != AirconFrame.Field.POWER && field != AirconFrame.Field.MODE) continue;
            if (direction && field == AirconFrame.Field.ENTRUST) continue;
            if (auto && (field == AirconFrame.Field.VERTICAL || field == AirconFrame.Field.HORIZONTAL)) continue;
            result.add(field);
        }
        return result;
    }

    private static boolean changedOwn(AirconFrame before, AirconFrame after,
                                      EnumSet<AirconFrame.Field> matched, AirconFrame.Field field) {
        Double old = value(before, field), fresh = value(after, field);
        return matched.contains(field) && old != null && fresh != null && !old.equals(fresh);
    }

    private ExternalPriority() {}
}
