package nl.iziairco;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable panel identifiers and saved zero-based ranks; independent of Android views. */
final class DetailPanelOrder {
    static final List<String> DEFAULT = Collections.unmodifiableList(Arrays.asList(
        "readings", "modes", "temperature", "fan", "flow", "entrust",
        "silent", "sensor", "log"));
    private static final List<String> RETIRED = Arrays.asList("high_power", "economy");
    static boolean retired(String id) { return RETIRED.contains(id); }
    private final List<String> visible = new ArrayList<>();
    private final Map<String,Integer> hidden = new LinkedHashMap<>();

    DetailPanelOrder(String saved) {
        if (saved != null) {
            String[] parts = saved.split(";", -1);
            if (parts.length == 2) {
                // Accept the old rank range for the retired IDs actually present
                // (RC12 or the intermediate HIGH POWER removal). Neither ID is restored.
                int legacySize = DEFAULT.size();
                for (String id : RETIRED) {
                    if (Arrays.asList(parts[0].split(",")).contains(id)
                        || Arrays.stream(parts[1].split(",")).anyMatch(item -> item.startsWith(id+":")))
                        legacySize++;
                }
                for (String id : parts[0].split(",")) if (DEFAULT.contains(id) && !visible.contains(id)) visible.add(id);
                for (String item : parts[1].split(",")) {
                    String[] pair = item.split(":", -1);
                    if (pair.length != 2 || !DEFAULT.contains(pair[0]) || visible.contains(pair[0])) continue;
                    try {
                        int rank = Integer.parseInt(pair[1]);
                        if (rank >= 0 && rank < legacySize)
                            hidden.put(pair[0],Math.min(rank,DEFAULT.size()-1));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        for (String id : DEFAULT) if (!visible.contains(id) && !hidden.containsKey(id)) visible.add(id);
    }

    List<String> visible() { return new ArrayList<>(visible); }
    List<String> hidden() { return new ArrayList<>(hidden.keySet()); }

    boolean move(String id, int slot) {
        List<String> next = OverviewOrder.move(visible,id,slot);
        if (next.equals(visible)) return false;
        visible.clear();
        visible.addAll(next);
        return true;
    }

    boolean hide(String id) {
        int rank = visible.indexOf(id);
        if (rank < 0) return false;
        visible.remove(rank);
        hidden.put(id,rank);
        return true;
    }

    boolean restore(String id) {
        Integer rank = hidden.remove(id);
        if (rank == null) return false;
        // If a visible panel occupies the saved position, insert just behind it.
        int index = rank < visible.size() ? rank + 1 : visible.size();
        visible.add(index,id);
        return true;
    }

    String save() {
        List<String> removed = new ArrayList<>();
        for (Map.Entry<String,Integer> item : hidden.entrySet()) removed.add(item.getKey()+":"+item.getValue());
        return String.join(",",visible)+";"+String.join(",",removed);
    }
}
