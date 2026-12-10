package nl.iziairco;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class AirconStore {
    private static final String INDEX = "unit.ids";
    private static final String LEGACY_SENSOR = "iziairco.tapo.hub";
    private final SharedPreferences prefs;

    AirconStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    static String key(String id, String field) {
        return "unit." + id + "." + field;
    }

    static final class Connection {
        final String device, mac, pin, scheme, brand;
        final boolean preferHttp;

        Connection(String device, String mac, String pin) {
            this(device, mac, pin, null);
        }

        Connection(String device, String mac, String pin, String scheme) {
            this(device, mac, pin, scheme, false);
        }

        Connection(String device, String mac, String pin, String scheme, boolean preferHttp) {
            this(device,mac,pin,scheme,preferHttp,"MHI");
        }

        Connection(String device,String mac,String pin,String scheme,boolean preferHttp,String brand) {
            this.brand="DAIKIN".equals(brand)?"DAIKIN":"MHI";
            this.device = device;
            this.mac = mac;
            this.pin = pin;
            this.preferHttp = preferHttp;
            this.scheme = daikin()?"http":"http".equals(scheme) && (preferHttp || pin == null) ? "http"
                : pin != null || "https".equals(scheme) ? "https" : null;
        }

        boolean daikin() { return "DAIKIN".equals(brand); }

        Connection transport(String value, boolean preferHttp) {
            return new Connection(device, mac, pin, value, preferHttp, brand);
        }

        boolean sameModule(Connection other) {
            return brand.equals(other.brand) && (sameIdentifier(mac, other.mac) || sameIdentifier(device, other.device)
                || sameIdentifier(mac, other.device) || sameIdentifier(device, other.mac));
        }

        boolean identified() {
            return device != null || mac != null;
        }

        private static boolean sameIdentifier(String a, String b) {
            return a != null && b != null && a.replace(":", "").equalsIgnoreCase(b.replace(":", ""));
        }
    }

    // Migrate positional legacy settings atomically to stable unit IDs before reading current state.
    boolean migrate() {
        if (prefs.contains(INDEX)) return true;
        Map<String, ?> old = prefs.getAll();
        List<Integer> positions = new ArrayList<>();
        for (String key : old.keySet()) {
            if (key.matches("address\\.[0-9]{1,9}")) positions.add(Integer.parseInt(key.substring(8)));
        }
        positions.sort(Integer::compare);
        List<String> ids = new ArrayList<>();
        SharedPreferences.Editor edit = prefs.edit();
        for (int position : positions) {
            String address = prefs.getString("address." + position, "");
            if (!LocalAircon.isPrivateAddress(address)) continue;
            String id = UUID.randomUUID().toString();
            ids.add(id);
            edit.putString(key(id, "address"), address)
                .putString(key(id, "device"), prefs.getString("device." + address, null))
                .putString(key(id, "tls"), prefs.getString("tls." + address, null));
            for (String field : new String[]{"name", "diagnostics", "sensor.id", "sensor.name"}) {
                edit.putString(key(id, field), prefs.getString(field + "." + position, null));
            }
            String sensor = prefs.getString(LEGACY_SENSOR + "." + position, null);
            if (sensor == null && prefs.contains("sensor.id." + position)) {
                sensor = prefs.getString(LEGACY_SENSOR, null);
            }
            edit.putString(key(id, "sensor.config"), sensor);
        }
        for (String key : old.keySet()) {
            if (key.matches("(address|name|diagnostics|sensor\\.id|sensor\\.name|iziairco\\.tapo\\.hub)\\.[0-9]+")
                    || key.startsWith("device.") || key.startsWith("tls.")) edit.remove(key);
        }
        return edit.putString(INDEX, String.join(",", ids)).commit();
    }

    Set<String> ids() {
        Set<String> ids = new LinkedHashSet<>();
        for (String value : prefs.getString(INDEX, "").split(",")) {
            if (value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) ids.add(value);
        }
        return ids;
    }

    String get(String id, String field) {
        return prefs.getString(key(id, field), null);
    }

    Connection connection(String id) {
        return new Connection(get(id, "device"), get(id, "mac"), get(id, "tls"), get(id, "scheme"), prefs.getBoolean(key(id, "prefer.http"), false),get(id,"brand"));
    }

    void save(String id, String name, String address, Connection connection) {
        Set<String> ids = ids();
        ids.add(id);
        putConnection(prefs.edit(), id, connection)
            .putString(key(id, "name"), name).putString(key(id, "address"), address)
            .putString(INDEX, String.join(",", ids)).apply();
    }

    boolean reorder(List<String> order) {
        if (!OverviewOrder.isPermutation(ids(),order)) return false;
        return prefs.edit().putString(INDEX,String.join(",",order)).commit();
    }

    void rename(String id, String name) {
        prefs.edit().putString(key(id, "name"), name).apply();
    }

    boolean relocate(String id, String oldAddress, String newAddress, Connection verified) {
        Connection previous = connection(id);
        if (!java.util.Objects.equals(oldAddress, get(id, "address")) || !previous.sameModule(verified)
                || !java.util.Objects.equals(previous.pin, verified.pin)
                || !java.util.Objects.equals(previous.scheme, verified.scheme)
                || previous.preferHttp != verified.preferHttp) return false;
        prefs.edit().putString(key(id, "address"), newAddress).apply();
        return true;
    }

    void remember(String id, Connection connection) {
        Connection previous = connection(id);
        if (!java.util.Objects.equals(previous.device, connection.device)
                || !java.util.Objects.equals(previous.mac, connection.mac)
                || !java.util.Objects.equals(previous.pin, connection.pin)
                || !java.util.Objects.equals(previous.scheme, connection.scheme)
                || previous.preferHttp != connection.preferHttp) {
            putConnection(prefs.edit(), id, connection).apply();
        }
    }

    private SharedPreferences.Editor putConnection(SharedPreferences.Editor edit, String id, Connection connection) {
        return edit.putString(key(id,"brand"),connection.brand).putString(key(id, "device"), connection.device)
            .putString(key(id, "mac"), connection.mac)
            .putString(key(id, "tls"), connection.pin)
            .putString(key(id, "scheme"), connection.scheme)
            .putBoolean(key(id, "prefer.http"), connection.preferHttp);
    }

    void remove(String id) {
        Set<String> ids = ids();
        ids.remove(id);
        SharedPreferences.Editor edit = prefs.edit().putString(INDEX, String.join(",", ids));
        String prefix = key(id, "");
        for (String key : prefs.getAll().keySet()) if (key.startsWith(prefix)) edit.remove(key);
        edit.apply();
    }
}
