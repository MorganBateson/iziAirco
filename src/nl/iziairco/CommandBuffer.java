package nl.iziairco;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** One instance per unit, confined to the UI thread. */
final class CommandBuffer {
    static final long DEBOUNCE_MS = 2000;

    static final class Batch {
        final long generation;
        final Map<AirconFrame.Field, Integer> settings;
        // UI thread invalidates a recovery token; workers only read this volatile flag.
        private volatile boolean retryCurrent = true;
        boolean retryCurrent() { return retryCurrent; }
        private void invalidateRetry() { retryCurrent = false; }

        Batch(long generation, LinkedHashMap<AirconFrame.Field, Integer> settings) {
            this.generation = generation;
            this.settings = Collections.unmodifiableMap(settings);
        }
    }

    private final LinkedHashMap<AirconFrame.Field, Integer> pending = new LinkedHashMap<>();
    private long deadline, generation;
    private Batch inFlight;

    boolean hasQueued() { return !pending.isEmpty(); }
    boolean isPending() { return hasQueued() || inFlight != null; }
    boolean hasNewer(AirconFrame.Field field) { return pending.containsKey(field); }
    long remaining(long now) { return Math.max(0, deadline - now); }

    Integer desired(AirconFrame.Field field) {
        return pending.containsKey(field) ? pending.get(field)
            : inFlight == null ? null : inFlight.settings.get(field);
    }

    boolean request(AirconFrame.Field field, int value, Integer confirmed, long now) {
        if (inFlight != null) inFlight.invalidateRetry();
        deadline = now + ((field == AirconFrame.Field.POWER || field == AirconFrame.Field.FAN) && pending.isEmpty() ? 500 : DEBOUNCE_MS);
        pending.remove(field);
        if (field == AirconFrame.Field.VERTICAL || field == AirconFrame.Field.HORIZONTAL) {
            pending.remove(AirconFrame.Field.ENTRUST);
        }
        if (inFlight == null && pending.isEmpty() && Integer.valueOf(value).equals(confirmed)) return false;
        pending.put(field, value);
        return true;
    }

    Batch begin(long now, boolean combine, Function<AirconFrame.Field, Integer> confirmed) {
        if (inFlight != null || remaining(now) > 0) return null;
        LinkedHashMap<AirconFrame.Field, Integer> selected = new LinkedHashMap<>();
        java.util.Iterator<Map.Entry<AirconFrame.Field, Integer>> queue = pending.entrySet().iterator();
        Map.Entry<AirconFrame.Field, Integer> first;
        do {
            if (!queue.hasNext()) return null;
            first = queue.next();
            queue.remove();
        } while (first.getValue().equals(confirmed.apply(first.getKey())));
        selected.put(first.getKey(), first.getValue());
        if (combine && independent(first.getKey()) && queue.hasNext()) {
            Map.Entry<AirconFrame.Field, Integer> next = queue.next();
            if (independent(next.getKey())) {
                if (!next.getValue().equals(confirmed.apply(next.getKey()))) selected.put(next.getKey(), next.getValue());
                queue.remove();
            }
        }
        inFlight = new Batch(++generation, selected);
        return inFlight;
    }

    private static boolean independent(AirconFrame.Field field) {
        return field == AirconFrame.Field.TEMPERATURE || field == AirconFrame.Field.FAN;
    }

    boolean hasNewerDirection() {
        AirconFrame.Field last = null;
        for (AirconFrame.Field field : pending.keySet()) {
            if (field == AirconFrame.Field.ENTRUST || field == AirconFrame.Field.VERTICAL
                    || field == AirconFrame.Field.HORIZONTAL) last = field;
        }
        return last == AirconFrame.Field.VERTICAL || last == AirconFrame.Field.HORIZONTAL;
    }

    boolean complete(Batch batch) {
        if (batch == null || inFlight != batch) return false;
        batch.invalidateRetry();
        inFlight = null;
        return true;
    }

    void requeueSeparately(Batch batch) {
        if (!complete(batch)) return;
        LinkedHashMap<AirconFrame.Field, Integer> restored = new LinkedHashMap<>(batch.settings);
        pending.forEach((field, value) -> {
            restored.remove(field);
            restored.put(field, value);
        });
        pending.clear();
        pending.putAll(restored);
    }

    void discardSettings() {
        pending.keySet().removeIf(field -> field != AirconFrame.Field.POWER);
    }

    void clear() {
        if (inFlight != null) inFlight.invalidateRetry();
        pending.clear();
        inFlight = null;
        deadline = 0;
    }
}
