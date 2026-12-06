package nl.iziairco;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String OVERVIEW = "overview", DONATIONS = "donations", SETTINGS = "settings";
    private static final String SUPPORT_EMAIL = "hagipro@gmail.com";
    private static final int BLUE = 0xFF367DCE, BLUE_CARD = 0xFFF9FCFF;
    private static final int NAVY = 0xFF152C50, BLUE_LINK = 0xFF2865A8;
    private static final int CARD = BLUE_CARD, TEAL = BLUE_LINK;
    private static final int MUTED = Color.rgb(75,94,122), LINE = Color.rgb(208,220,237);
    private static final int[] MODES = {AirconFrame.COOL, AirconFrame.HEAT, AirconFrame.DRY};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final ExecutorService recoveryIo = Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String, Unit> units = new LinkedHashMap<>();
    private final LinkedHashMap<String,String> discovered = new LinkedHashMap<>();
    private final HashMap<String,NsdServiceInfo> activeServices = new HashMap<>();
    private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<>();
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;
    private boolean resolving;
    private boolean pairing, foreground;
    private android.net.wifi.WifiManager.MulticastLock multicast;
    private android.net.Network verifiedLan;
    private boolean dragging;
    private boolean redrawPending;
    private boolean destroyed;
    private boolean exporting;
    private static final int LOG_SHARE_REQUEST = 6201;
    private java.util.Map<Diagnostics,String> pendingLogSnapshot;
    private boolean showDirections;
    private int fanTransition;
    private static final int DETAIL_TRACK = 0xFFBDCCE1;
    private static final int MODE_INACTIVE = 0xFFF8FAFF;
    private static final int[] MODE_SELECTED = {0xFFB4CBEF, 0xFFFFC58D, 0xFFBFCDDF};
    private String page = OVERVIEW;
    private boolean touching;
    private long scrolledAt;
    private int restoreScrollY = -1;
    private final Runnable redrawPage = this::update;
    private AirconStore store;
    private SharedPreferences prefs;
    private Diagnostics tapoDiagnostics, discoveryDiagnostics;
    private Translations translations;
    private AppUpdates appUpdates;
    private long appVersionCode;
    private String pendingLanguage;
    private String operator;
    private ScrollView scroll;
    private LinearLayout content;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            long now = android.os.SystemClock.elapsedRealtime();
            for (Unit unit : units.values()) {
                // A just-verified or recently operated module already has a fresh status.
                if (unit.lastStatusAt == 0 || now - unit.lastStatusAt >= 10000) refresh(unit);
                if (OVERVIEW.equals(page)) updateUnit(unit);
            }
            ui.postDelayed(this, 15000);
        }
    };

    private static final class Unit {
        final String id;
        String name, address, error, commandError;
        Unit(String id) { this.id = id; }
        LocalAircon client;
        Diagnostics diagnostics;
        boolean busy, writing, testing;
        boolean verifyingCommand;
        String entrustMessage;
        boolean recovering;
        int reachabilityFailures, recoveryAttempts;
        long nextRecovery;
        android.net.Network recoveryLan;
        final CommandBuffer commands = new CommandBuffer();
        Runnable commandFlush;
        int horizontal = -1;
        String sensorId, sensorName;
        double sensorTemperature = Double.NaN;
        boolean readingSensor;
        int sensorReadGeneration;
        AirconFrame frame;
        Boolean lastEntrust, lastOutdoorQuiet;
        String airflowProfile;
        long lastStatusAt, externalUntil, retryAfter, lastOwnCommand, externalNoticeUntil;
        Integer lastFault;
        TextView externalNotice;
        boolean transientLoss;
        final UsageToday usage = new UsageToday();
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("airco", MODE_PRIVATE);
        try { appVersionCode = getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); }
        catch (android.content.pm.PackageManager.NameNotFoundException failure) { throw new IllegalStateException(failure); }
        tapoDiagnostics = new Diagnostics(getString(R.string.app_version), prefs.getString("diagnostics.tapo", ""),
            log -> prefs.edit().putString("diagnostics.tapo", log).apply());
        discoveryDiagnostics = new Diagnostics(getString(R.string.app_version), prefs.getString("diagnostics.wfrac", ""),
            log -> prefs.edit().putString("diagnostics.wfrac", log).apply());
        String[] languageFiles;
        try { languageFiles = getAssets().list("languages"); }
        catch (IOException error) { languageFiles = new String[0]; }
        translations = new Translations(languageFiles == null ? new String[0] : languageFiles,
            name -> getAssets().open("languages/" + name), prefs.getString("app.language", "en"));
        pendingLanguage = saved == null ? translations.selected().code
            : saved.getString("pending.language", translations.selected().code);
        appUpdates = new AppUpdates(this, prefs);
        operator = prefs.getString("operator", null);
        if (operator == null) {
            operator = UUID.randomUUID().toString();
            prefs.edit().putString("operator", operator).apply();
        }
        nsd = getSystemService(NsdManager.class);
        store = new AirconStore(prefs);
        if (!store.migrate()) Toast.makeText(this, t("unit.store_failed"), Toast.LENGTH_LONG).show();
        for (String id : store.ids()) {
            Unit unit = loadUnit(id);
            units.put(id, unit);
        }
        if (saved != null) {
            String destination = saved.getString("destination", OVERVIEW);
            if (units.containsKey(destination) || SETTINGS.equals(destination) || DONATIONS.equals(destination)) {
                page = destination;
            }
        }
        draw(false);
        Unit selected = units.get(page);
        if (selected != null) readSensor(selected);
    }

    private Unit loadUnit(String id) {
        Unit unit = new Unit(id);
        unit.name = store.get(id, "name");
        unit.usage.restore(store.get(id, "usage.today"));
        unit.sensorId = store.get(id, "sensor.id");
        unit.sensorName = store.get(id, "sensor.name");
        unit.diagnostics = new Diagnostics(getString(R.string.app_version), java.util.Objects.toString(store.get(id, "diagnostics"), ""), log ->
            ui.post(() -> {
                if (destroyed || units.get(id) != unit) return;
                prefs.edit().putString(AirconStore.key(id, "diagnostics"), unit.diagnostics.snapshot()).apply();
            }));
        unit.diagnostics.network(() -> LanScope.describe(this));
        configure(unit, store.get(id, "address"), store.connection(id));
        return unit;
    }

    private String unitName(Unit unit) { return unit.name == null ? t("unit.unnamed") : unit.name; }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("destination", page);
        state.putString("pending.language", pendingLanguage);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        ui.removeCallbacks(poll);
        ui.post(poll);
        appUpdates.resume();
    }

    @Override protected void onPause() {
        foreground = false;
        for (Unit unit : units.values()) unit.usage.breakObservation();
        appUpdates.pause();
        ui.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        appUpdates.close();
        stopDiscovery();
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
        recoveryIo.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!OVERVIEW.equals(page)) navigate(OVERVIEW);
        else super.onBackPressed();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        appUpdates.finishInstall(request, result);
        if (request == LOG_SHARE_REQUEST && pendingLogSnapshot != null) {
            java.util.Map<Diagnostics,String> snapshot = pendingLogSnapshot; pendingLogSnapshot = null;
            askClearLogs(snapshot);
        }
    }

    String updateText(String key, Object... args) { return t(key, args); }
    java.util.Locale updateLocale() { return translations.selected().locale; }

    private void configure(Unit unit, String address, AirconStore.Connection connection) {
        unit.address = address;
        unit.retryAfter = unit.externalUntil = 0;
        unit.transientLoss = false;
        unit.usage.breakObservation();
        unit.frame = null;
        unit.lastStatusAt = 0;
        unit.busy = false;
        unit.recovering = false;
        unit.reachabilityFailures = unit.recoveryAttempts = 0;
        unit.nextRecovery = 0;
        unit.recoveryLan = null;
        unit.writing = false;
        clearPending(unit);
        unit.error = null;
        unit.commandError = null;
        unit.verifyingCommand = false;
        unit.entrustMessage = null;
        unit.horizontal = -1;
        unit.client = new LocalAircon(address, operator, connection, unit.diagnostics);
    }

    private void refresh(Unit unit) {
        if (android.os.SystemClock.elapsedRealtime() < unit.retryAfter) return;
        if (!unit.testing && !unit.busy && !unit.recovering && !unit.client.throttled()
                && (!unit.commands.hasQueued() || !online(unit))) submit(unit, null);
    }

    private void recoverAddress(Unit unit) {
        AirconStore.Connection saved = store.connection(unit.id);
        if (!foreground || unit.testing || unit.recovering || !saved.identified() || saved.scheme == null
                || ("https".equals(saved.scheme) && saved.pin == null)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < unit.nextRecovery) return;
        LanScope lan = LanScope.current(this);
        if (lan == null) {
            unit.nextRecovery = now + 120000;
            unit.diagnostics.record("WF-RAC · IP recovery skipped · unsuitable LAN · " + LanScope.describe(this));
            return;
        }
        if (!lan.network.equals(unit.recoveryLan)) {
            unit.recoveryLan = lan.network;
            unit.recoveryAttempts = 0;
        }
        if (unit.recoveryAttempts >= 3) return;
        unit.recoveryAttempts++;
        unit.nextRecovery = now + 120000;
        unit.recovering = true;
        unit.diagnostics.recovery();
        unit.diagnostics.record("WF-RAC · Endpoint unavailable · IP recovery started · mDNS · "
            + LanScope.describe(this));
        LocalAircon previous = unit.client;
        String oldAddress = unit.address;
        startDiscovery();
        ui.postDelayed(() -> {
            if (destroyed || units.get(unit.id) != unit || unit.client != previous) {
                stopRecoveryDiscovery();
                return;
            }
            if (!foreground || !sameLan(lan)) {
                finishRecovery(unit, previous, lan, null, null, null);
                return;
            }
            java.util.LinkedHashSet<String> hosts = new java.util.LinkedHashSet<>();
            discovered.forEach((service, host) -> {
                if (matchesAnnouncement(service, saved)) hosts.add(host);
            });
            hosts.addAll(discovered.values());
            java.util.Set<String> used = new java.util.HashSet<>();
            for (Unit existing : units.values()) if (existing != unit) used.add(existing.address);
            hosts.removeIf(host -> !lan.contains(host) || host.equals(oldAddress) || used.contains(host));
            ArrayList<String> candidates = new ArrayList<>();
            for (String host : hosts) if (candidates.size() < 5) candidates.add(host);
            if (lan.network.equals(verifiedLan) && lan.contains(oldAddress)) {
                for (String host : nearbyAddresses(oldAddress)) {
                    if (lan.contains(host) && !used.contains(host) && !candidates.contains(host)) candidates.add(host);
                }
            } else {
                unit.diagnostics.record("WF-RAC · Nearby addresses skipped · LAN not previously verified");
            }
            recoveryIo.execute(() -> {
                for (String host : candidates) {
                    LanScope active = LanScope.current(this);
                    if (active == null || !active.network.equals(lan.network)
                            || Thread.currentThread().isInterrupted() || previous.throttled()) break;
                    if (!active.contains(host)) continue;
                    unit.diagnostics.record("WF-RAC · Recovery candidate found · "
                        + (hosts.contains(host) ? "mDNS" : "nearby address"));
                    ConnectionCheck check = new ConnectionCheck(host, operator, saved, unit.diagnostics,
                        url -> (java.net.HttpURLConnection) lan.network.openConnection(url, java.net.Proxy.NO_PROXY));
                    try {
                        ConnectionCheck.Verified result = check.connect(saved.preferHttp);
                        result.client.recoveryNetwork(null);
                        ui.post(() -> finishRecovery(unit, previous, lan, host, result.client, result.frame));
                        return;
                    } catch (LocalAircon.RateLimited limited) {
                        break;
                    } catch (LocalAircon.LinkFailure failure) {
                        unit.diagnostics.record("WF-RAC · Candidate rejected · " + failure.key);
                    } catch (Exception failure) {
                        unit.diagnostics.record("WF-RAC · Candidate unavailable · " + failure.getClass().getSimpleName());
                    }
                }
                ui.post(() -> finishRecovery(unit, previous, lan, null, null, null));
            });
        }, 4000);
    }

    private boolean sameLan(LanScope original) {
        LanScope current = LanScope.current(this);
        return current != null && original.network.equals(current.network);
    }

    private static boolean matchesAnnouncement(String service, AirconStore.Connection known) {
        String name = service.replaceAll("[^A-Fa-f0-9]", "").toLowerCase(java.util.Locale.ROOT);
        return java.util.stream.Stream.of(known.mac, known.device).filter(java.util.Objects::nonNull)
            .anyMatch(id -> name.endsWith(id.replace(":", "").toLowerCase(java.util.Locale.ROOT)));
    }

    static List<String> nearbyAddresses(String address) {
        int dot = address.lastIndexOf('.');
        int last = Integer.parseInt(address.substring(dot + 1));
        List<String> nearby = new ArrayList<>();
        for (int delta : new int[]{1, -1, 2, -2}) {
            int candidate = last + delta;
            if (candidate > 0 && candidate < 255) nearby.add(address.substring(0, dot + 1) + candidate);
        }
        return nearby;
    }

    private void finishRecovery(Unit unit, LocalAircon previous, LanScope lan, String address,
                                LocalAircon candidate, AirconFrame status) {
        if (destroyed) return;
        if (units.get(unit.id) == unit && unit.client == previous) {
            unit.recovering = false;
            LanScope current = LanScope.current(this);
            if (candidate != null && current != null && current.network.equals(lan.network)
                    && current.contains(address) && matchingUnit(unit, address, candidate.connection()) == null
                    && store.relocate(unit.id, unit.address, address, candidate.connection())) {
                previous.cancel();
                unit.address = address;
                unit.error = null;
                unit.reachabilityFailures = unit.recoveryAttempts = 0;
                unit.nextRecovery = 0;
                unit.horizontal = -1;
                unit.client = candidate;
                unit.frame = status;
                if (!status.on) unit.commands.discardSettings();
                rememberAirflow(unit, status);
                unit.lastStatusAt = android.os.SystemClock.elapsedRealtime();
                verifiedLan = lan.network;
                unit.diagnostics.record("WF-RAC · Identity verified · IP changed · status refreshed");
                sendPending(unit);
            } else {
                unit.diagnostics.record("WF-RAC · IP recovery unsuccessful");
            }
            updateUnit(unit);
        }
        stopRecoveryDiscovery();
    }

    private void stopRecoveryDiscovery() {
        if (!pairing && units.values().stream().noneMatch(unit -> unit.recovering)) stopDiscovery();
    }

    private void change(Unit unit, AirconFrame.Field field, int value) {
        if (!available(unit)) return;
        if (field != AirconFrame.Field.POWER && !operatingControls(unit)) return;
        if (field == AirconFrame.Field.FAN && mode(unit) == AirconFrame.DRY) return;
        if (field == AirconFrame.Field.POWER && value == 0) unit.commands.discardSettings();
        unit.commandError = null;
        if (field == AirconFrame.Field.ENTRUST || field == AirconFrame.Field.VERTICAL
                || field == AirconFrame.Field.HORIZONTAL) unit.entrustMessage = null;
        long now = android.os.SystemClock.elapsedRealtime();
        unit.diagnostics.record("WF-RAC · User changed desired state · " + field + "=" + value);
        boolean queued = unit.commands.request(field, value, confirmedValue(unit, field), now);
        unit.diagnostics.record("WF-RAC · " + (queued ? "Command buffered" : "Unchanged command cancelled") + " · " + field);
        sendPending(unit);
        updateUnit(unit);
    }

    private void sendPending(Unit unit) {
        if (unit.commandFlush != null) ui.removeCallbacks(unit.commandFlush);
        unit.commandFlush = null;
        if (externalRemaining(unit) > 0) { clearPending(unit); return; }
        if (!unit.commands.hasQueued() || unit.busy || unit.recovering || unit.testing) return;
        long delay = Math.max(unit.commands.remaining(android.os.SystemClock.elapsedRealtime()), unit.client.cooldownRemaining());
        if (delay > 0) {
            unit.commandFlush = () -> {
                if (!destroyed && units.get(unit.id) == unit) sendPending(unit);
            };
            ui.postDelayed(unit.commandFlush, Math.min(delay, 60000));
            return;
        }
        if (!online(unit)) return;
        if (!unit.frame.on || !power(unit)) unit.commands.discardSettings();
        CommandBuffer.Batch batch = unit.commands.begin(android.os.SystemClock.elapsedRealtime(),
            unit.client.canCombine(), field -> confirmedValue(unit, field));
        if (batch == null) {
            unit.diagnostics.record("WF-RAC · Unchanged buffered command cancelled");
            updateUnit(unit);
            return;
        }
        if (batch.settings.size() > 1) unit.diagnostics.record("WF-RAC · Commands combined · #" + batch.generation);
        submit(unit, batch);
    }

    private void clearPending(Unit unit) {
        if (unit.commandFlush != null) ui.removeCallbacks(unit.commandFlush);
        unit.commandFlush = null;
        unit.commands.clear();
    }

    private void submit(Unit unit, CommandBuffer.Batch batch) {
        LocalAircon client = unit.client;
        unit.busy = true;
        unit.writing = batch != null;
        if (batch != null) unit.lastOwnCommand = android.os.SystemClock.elapsedRealtime();
        if (unit.writing) updateUnit(unit);
        io.execute(() -> {
            AirconFrame next = null;
            Exception failure = null;
            LanScope before = LanScope.current(this);
            try {
                next = batch == null ? client.read() : client.apply(batch.settings, () -> ui.post(() -> {
                    if (!destroyed && units.get(unit.id) == unit && unit.client == client) {
                        unit.verifyingCommand = true;
                        updateUnit(unit);
                    }
                }));
            } catch (Exception problem) {
                if (problem instanceof LocalAircon.Unconfirmed) next = ((LocalAircon.Unconfirmed) problem).lastStatus;
                failure = problem;
            }
            AirconFrame result = next;
            AirconStore.Connection connection = client.connection();
            Exception problem = failure;
            ui.post(() -> {
                if (destroyed || units.get(unit.id) != unit || unit.client != client) return;
                store.remember(unit.id, connection);
                unit.busy = unit.writing = unit.verifyingCommand = false;
                if (problem instanceof LocalAircon.SeparateCommands) {
                    unit.commands.requeueSeparately(batch);
                    unit.diagnostics.record("WF-RAC · Module profile changed · sending single settings");
                    sendPending(unit);
                    updateUnit(unit);
                    return;
                }

                String previousError = unit.error;
                AirconFrame previous = unit.frame;
                boolean lost = LocalAircon.lostEndpoint(problem);
                boolean readTimeout = batch == null && problem instanceof java.net.SocketTimeoutException;
                boolean differentDevice = problem instanceof LocalAircon.LinkFailure
                    && "unit.changed_device".equals(((LocalAircon.LinkFailure) problem).key);
                if (batch != null) {
                    unit.commands.complete(batch);
                    showCommandOutcome(unit, batch, problem, result);
                }
                if (problem != null && result == null) unit.usage.breakObservation();
                if (problem == null || result != null) unit.error = null;
                else if (batch == null || lost) unit.error = controlError(problem);
                if (result != null) {
                    unit.reachabilityFailures = unit.recoveryAttempts = 0;
                    unit.retryAfter = 0;
                    unit.transientLoss = false;
                    unit.nextRecovery = 0;
                    LanScope after = LanScope.current(this);
                    if (connection.identified() && before != null && after != null
                            && before.network.equals(after.network) && after.contains(unit.address)) {
                        verifiedLan = after.network;
                    }
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (batch != null) unit.lastOwnCommand = now;
                    if (batch == null && previous != null && previous.verifiedStatus && result.verifiedStatus
                        && !unit.commands.isPending() && previousError == null && now - unit.lastOwnCommand > 30000
                        && !LocalAircon.DEMO.equals(unit.address)
                        && (previous.on != result.on || previous.mode != result.mode || previous.setpoint != result.setpoint
                          || previous.fan != result.fan || previous.vertical != result.vertical || previous.horizontal != result.horizontal)) {
                        unit.externalNoticeUntil = now + 8000;
                        unit.diagnostics.record("WF-RAC · Settings changed externally (inferred)");
                        ui.postDelayed(() -> { if (!destroyed && units.get(unit.id) == unit) updateUnit(unit); }, 8100);
                    }
                    unit.frame = result;
                    if (!result.on) unit.commands.discardSettings();
                    rememberAirflow(unit, result);
                    if (batch != null && problem == null && batch.settings.containsKey(AirconFrame.Field.ENTRUST)) {
                        unit.lastEntrust = result.entrust;
                    }
                    unit.lastStatusAt = android.os.SystemClock.elapsedRealtime();
                    if (batch != null && problem == null && batch.settings.containsKey(AirconFrame.Field.HORIZONTAL)) {
                        unit.horizontal = batch.settings.get(AirconFrame.Field.HORIZONTAL);
                    }
                }
                if (differentDevice) recoverAddress(unit);
                else if (batch == null && (lost || readTimeout)) {
                    if (++unit.reachabilityFailures >= 2) { unit.transientLoss = false; if (lost) recoverAddress(unit); }
                    else {
                        unit.transientLoss = true;
                        unit.retryAfter = android.os.SystemClock.elapsedRealtime() + 10000;
                        unit.error = t("info.reconnecting");
                        clearPending(unit);
                        ui.postDelayed(() -> { if (!destroyed && foreground && units.get(unit.id) == unit) refresh(unit); }, 10000);
                    }
                }
                if (externalRemaining(unit) > 0) { clearPending(unit); updateUnit(unit); }
                if (batch == null && !lost && !readTimeout) unit.reachabilityFailures = 0;
                sendPending(unit);
                if (batch != null || !java.util.Objects.equals(previousError, unit.error)
                        || (result != null && !result.sameDisplay(previous))) updateUnit(unit);
            });
        });
    }

    private void showCommandOutcome(Unit unit, CommandBuffer.Batch batch, Exception problem, AirconFrame result) {
        boolean entrust = batch.settings.containsKey(AirconFrame.Field.ENTRUST);
        if (batch.settings.keySet().stream().allMatch(unit.commands::hasNewer)) return;
        String message = problem == null ? null : controlError(problem);
        if (entrust) {
            unit.entrustMessage = message == null && result != null
                ? t("airflow.confirmed", airflowState(result.entrust)) : message;
        } else {
            unit.commandError = message;
            if (message != null && batch.settings.containsKey(AirconFrame.Field.SILENT))
                Toast.makeText(this, t("quiet.failed"), Toast.LENGTH_LONG).show();
        }
    }

    private Integer confirmedValue(Unit unit, AirconFrame.Field field) {
        AirconFrame frame = unit.frame;
        if (frame == null || !frame.verifiedStatus) return null;
        switch (field) {
            case POWER: return frame.on ? 1 : 0;
            case MODE: return frame.mode;
            case TEMPERATURE: return frame.setpoint == (int) frame.setpoint ? (int) frame.setpoint : null;
            case FAN: return frame.fan;
            case VERTICAL: return Boolean.TRUE.equals(frame.entrust) ? null : frame.vertical;
            case HORIZONTAL: return !Boolean.TRUE.equals(frame.entrust) && unit.client.knowsHorizontalPosition(frame)
                ? frame.horizontal : null;
            case SILENT: return frame.outdoorQuiet == null ? null : frame.outdoorQuiet ? 1 : 0;
            case ENTRUST: Boolean entrust = confirmedEntrust(unit); return entrust == null ? null : entrust ? 1 : 0;
            default: return null;
        }
    }

    private int desiredOr(Unit unit, AirconFrame.Field field, int fallback) {
        Integer desired = unit.commands.desired(field);
        return desired == null ? fallback : desired;
    }

    private String pendingLabel(Unit unit) {
        if (unit.verifyingCommand) return t("command.verifying");
        if (unit.writing) return t("unit.sending");
        return t(unit.client.throttled() ? "command.cooldown" : !online(unit) ? "command.waiting_status" : "command.queued");
    }

    private void navigate(String destination) {
        page = destination;
        scrolledAt = 0;
        touching = false;
        ui.removeCallbacks(redrawPage);
        if (SETTINGS.equals(page)) pendingLanguage = translations.selected().code;
        showDirections = false;
        fanTransition = 0;
        dragging = false;
        draw(false);
        Unit selected = units.get(destination);
        if (selected != null) readSensor(selected);
    }

    private void updateUnit(Unit unit) {
        if (OVERVIEW.equals(page) || unit.id.equals(page)) update();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) touching = true;
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                touching = false;
                if (redrawPending) update();
            }
        }
    }

    private void scheduleRedraw() {
        ui.removeCallbacks(redrawPage);
        ui.postDelayed(redrawPage, 180);
    }

    private void update() {
        if (DONATIONS.equals(page) || SETTINGS.equals(page)) return;
        if (touching || dragging) {
            redrawPending = true;
        } else if (android.os.SystemClock.uptimeMillis() - scrolledAt < 180) {
            redrawPending = true;
            scheduleRedraw();
        } else {
            draw(true);
        }
    }

    private void draw(boolean preserveScroll) {
        if (!preserveScroll || scroll == null) {
            restoreScrollY = -1;
            scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            getWindow().setStatusBarColor(Color.WHITE);
            getWindow().setNavigationBarColor(Color.WHITE);
            scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xFFE2F0FF,0xFFF5FAFF,0xFFE7F2FE}));
            scroll.setClipToPadding(false);
            content = column();
            content.setPadding(dp(16), dp(12), dp(16), dp(12));
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            setContentView(scroll);
            ScrollView current = scroll;
            current.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
                if (current == scroll && y != oldY && restoreScrollY < 0) {
                    scrolledAt = android.os.SystemClock.uptimeMillis();
                    if (redrawPending) scheduleRedraw();
                }
            });
        } else {
            ScrollView current = scroll;
            if (restoreScrollY < 0) {
                restoreScrollY = current.getScrollY();
                current.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        current.getViewTreeObserver().removeOnPreDrawListener(this);
                        if (current == scroll) {
                            current.scrollTo(0, restoreScrollY);
                            restoreScrollY = -1;
                        }
                        return true;
                    }
                });
            }
            content.removeAllViews();
        }
        if (SETTINGS.equals(page)) settings();
        else if (DONATIONS.equals(page)) donations();
        else if (units.containsKey(page)) detail(units.get(page));
        else overview();
        addPageWaves();
        redrawPending = false;
    }

    private String t(String key, Object... args) { return translations.text(key, args); }

    private String releaseLabel() {
        String date = java.time.LocalDate.parse(getString(R.string.release_date))
            .format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                .withLocale(translations.locale()));
        return t("app.version", getString(R.string.app_version), date);
    }

    private void settings() {
        LinearLayout top=row(); styleHeader(top);
        TextView back=button("‹",30,Color.TRANSPARENT,Color.WHITE);
        back.setOnClickListener(v->navigate(OVERVIEW));add(top,back,40,44);
        weight(top,label(t("settings.title"),24,true,Color.WHITE));
        add(content,top,-1,-2);
        gap(content, 16);
        add(content, label(t("settings.language"), 15, true, BLUE_LINK), -1, -2);
        gap(content, 8);

        RadioGroup group = new RadioGroup(this);
        group.setOrientation(LinearLayout.VERTICAL);
        LinkedHashMap<Integer, Translations.Language> choices = new LinkedHashMap<>();
        for (Translations.Language language : translations.languages()) {
            RadioButton radio = new RadioButton(this);
            radio.setId(View.generateViewId());
            radio.setText(language.flag + "   " + language.name);
            radio.setTextLocale(language.locale);
            radio.setTextColor(NAVY);
            radio.setTextSize(17);
            radio.setButtonTintList(ColorStateList.valueOf(BLUE_LINK));
            radio.setPadding(dp(13), dp(10), dp(13), dp(10));
            radio.setMinHeight(dp(54));
            RadioGroup.LayoutParams params = new RadioGroup.LayoutParams(-1, -2);
            params.bottomMargin = dp(8);
            group.addView(radio, params);
            choices.put(radio.getId(), language);
            if (language.code.equals(pendingLanguage)) group.check(radio.getId());
        }
        group.setOnCheckedChangeListener((view, id) -> {
            Translations.Language selection = choices.get(id);
            if (selection != null) {
                pendingLanguage = selection.code;
                updateLanguageRows(group);
            }
        });
        updateLanguageRows(group);
        add(content, group, -1, -2);
        gap(content, 8);
        TextView updates = button(t("update.check"), 16, BLUE_CARD, NAVY);
        updates.setOnClickListener(v -> appUpdates.check(true));
        add(content, updates, -1, 48);

        gap(content, 12);
        add(content, label(t("log.title"), 15, true, BLUE_LINK), -1, -2);
        gap(content, 7);
        TextView send = button(t("log.send"), 16, BLUE_CARD, NAVY);
        send.setOnClickListener(v -> sendLog());
        add(content, send, -1, 48);
        gap(content, 5);
        TextView reset = button(t("log.reset"), 16, Color.TRANSPARENT, BLUE_LINK);
        reset.setOnClickListener(v -> dialogBuilder().setTitle(t("log.reset"))
            .setMessage(t("log.reset_confirm")).setNegativeButton(t("common.cancel"), null)
            .setPositiveButton(t("log.reset"), (dialog, which) -> {
                for (Unit unit : units.values()) unit.diagnostics.clear();
                tapoDiagnostics.clear();
                discoveryDiagnostics.clear();
                Toast.makeText(this, t("log.reset_done"), Toast.LENGTH_SHORT).show();
            }).show());
        add(content, reset, -1, 48);

        gap(content, 16);
        add(content, label(t("tapo.title"), 15, true, BLUE_LINK), -1, -2);
        gap(content, 7);
        boolean hasTapoData = TapoSettings.hasData(prefs);
        TextView clearTapo = button(t("tapo.clear"), 16, hasTapoData ? BLUE_CARD : 0xFFEDEFF3,
            hasTapoData ? NAVY : 0xFF687582);
        clearTapo.setMinHeight(dp(48));
        clearTapo.setPadding(dp(12), dp(10), dp(12), dp(10));
        clearTapo.setEnabled(hasTapoData);
        clearTapo.setOnClickListener(v -> confirmClearTapo());
        add(content, clearTapo, -1, -2);

        gap(content, 16);
        add(content, label(t("settings.community"), 15, true, BLUE_LINK), -1, -2);
        gap(content, 7);
        LinearLayout beta = detailPanel();
        beta.setBackground(touch(BLUE_CARD, 20));
        beta.setFocusable(true);
        beta.setOnClickListener(v -> openBrowser(getString(R.string.beta_url)));
        add(beta, label(t("settings.beta_title"), 16, true, NAVY), -1, -2);
        gap(beta, 5);
        add(beta, label(t("settings.beta_body"), 14, false, BLUE_LINK), -1, -2);
        add(content, beta, -1, -2);

        gap(content, 8);
        TextView privacy = button(t("settings.privacy"), 16, Color.TRANSPARENT, BLUE_LINK);
        privacy.setMinHeight(dp(48));
        privacy.setOnClickListener(v -> openBrowser(getString(R.string.privacy_url)));
        add(content, privacy, -1, -2);

        content.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        gap(content, 16);
        TextView version = label(releaseLabel(), 14, false, BLUE_LINK);
        version.setGravity(Gravity.CENTER);
        add(content, version, -1, -2);
        TextView about = button(t("settings.about", SUPPORT_EMAIL), 14, Color.TRANSPARENT, BLUE_LINK);
        about.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", SUPPORT_EMAIL, null))); }
            catch (ActivityNotFoundException e) {
                Toast.makeText(this, t("log.no_mail"), Toast.LENGTH_LONG).show();
            }
        });
        about.setMinHeight(dp(44));
        about.setPadding(dp(6), dp(6), dp(6), dp(6));
        add(content, about, -1, -2);
        TextView close = button(t("common.close"), 16, BLUE, NAVY);
        close.setOnClickListener(v -> {
            translations.select(pendingLanguage);
            prefs.edit().putString("app.language", translations.selected().code).apply();
            navigate(OVERVIEW);
        });
        add(content, close, -1, 50);
    }

    private void confirmClearTapo() {
        dialogBuilder().setTitle(t("tapo.clear"))
            .setMessage(t("tapo.clear_confirm"))
            .setNegativeButton(t("common.cancel"), null)
            .setPositiveButton(t("tapo.clear_action"), (dialog, which) -> clearTapo())
            .show();
    }

    private void clearTapo() {
        boolean cleared;
        try {
            cleared = TapoSettings.clear(prefs);
        } catch (Exception error) {
            cleared = false;
        }
        for (Unit unit : units.values()) {
            unit.sensorReadGeneration++;
            unit.readingSensor = false;
            unit.sensorTemperature = Double.NaN;
            unit.sensorId = store.get(unit.id, "sensor.id");
            unit.sensorName = store.get(unit.id, "sensor.name");
        }
        if (cleared) tapoDiagnostics.record(t("tapo.cleared"));
        Toast.makeText(this, t(cleared ? "tapo.cleared" : "tapo.clear_failed"), Toast.LENGTH_LONG).show();
        draw(true);
    }

    private void updateLanguageRows(RadioGroup group) {
        for (int index = 0; index < group.getChildCount(); index++) {
            RadioButton item = (RadioButton) group.getChildAt(index);
            item.setBackground(shape(item.isChecked() ? BLUE_CARD : Color.WHITE, 14,
                item.isChecked() ? BLUE : DETAIL_TRACK));
        }
    }

    private String controlError(Exception error) {
        if (error instanceof LocalAircon.DeviceError) {
            LocalAircon.DeviceError failure = (LocalAircon.DeviceError) error;
            String phase = failure.command.equals("updateAccountInfo") ? "unit.register"
                : failure.command.equals("setAirconStat") ? "unit.command" : "unit.read";
            String message = t("unit.refusal", t(phase), failure.code, failure.useV2 ? 2 : 1);
            if (!failure.firmware.isEmpty()) message += "\n" + failure.firmware;
            if (failure.command.equals("updateAccountInfo") && failure.code == 2 && !failure.useV2
                    && failure.accountCount >= 4) message += "\n" + t("unit.full_slots");
            if (failure.command.equals("setAirconStat") && (failure.code == 1 || failure.code == 11 || failure.code == 12)) {
                message += "\n" + t("unit.retry_wait");
            }
            return message;
        }
        if (error instanceof LocalAircon.RateLimited) return t("unit.rate_limited");
        if (error instanceof LocalAircon.Unconfirmed) return t("command.unconfirmed");
        if (error instanceof LocalAircon.WriteLocked) return t("unit.write_locked", ((LocalAircon.WriteLocked) error).seconds);
        if (error instanceof LocalAircon.LinkFailure) return t(((LocalAircon.LinkFailure) error).key);
        if (error instanceof IllegalStateException) return t("unit.invalid_state");
        return t("unit.no_connection");
    }

    private String logText(Unit unit, int number, boolean identify, String lines) {
        String version = getString(R.string.app_version);
        String time = java.time.OffsetDateTime.now().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX"));
        return t("log.unit_header", version, number) + "\n" + t("log.generated", time) + "\n\n"
            + t("log.version_code", appVersionCode) + " · Android " + android.os.Build.VERSION.RELEASE
            + " · API " + android.os.Build.VERSION.SDK_INT + "\n"
            + (identify ? "Name: " + unitName(unit).replaceAll("[\\r\n]", " ") + "\nLocal IP: " + (LocalAircon.DEMO.equals(unit.address) ? "—" : unit.address) + "\nMAC: " + java.util.Objects.toString(unit.client.connection().mac, "—") + "\n" : "")
            + "WF-RAC: " + (unit.client.profile().isEmpty() ? "—" : unit.client.profile())
            + "\nCurrent status: " + (online(unit) ? "current" : unit.frame == null ? "unknown" : "stale")
            + "\n" + unit.diagnostics.summary() + "\n\n"
            + (lines.isEmpty() ? t("log.empty") : lines) + "\n";
    }

    private void askClearLogs(java.util.Map<Diagnostics,String> snapshot) {
        dialogBuilder().setTitle(t("log.clear_after"))
            .setMessage(t("log.clear_after_note")).setNegativeButton(t("common.no"),null)
            .setPositiveButton(t("common.yes"),(d,w)->snapshot.forEach(Diagnostics::clearExported)).show();
    }

    private static final class LogDraft {
        final String text;
        final java.util.Map<Diagnostics,String> snapshot;
        LogDraft(String text, java.util.Map<Diagnostics,String> snapshot) { this.text=text; this.snapshot=snapshot; }
    }
    private LogDraft prepareLog(Unit only, int unitNumber, boolean identify) {
        java.util.Map<Diagnostics,String> snapshot = new java.util.LinkedHashMap<>();
        StringBuilder report = new StringBuilder(releaseLabel()).append('\n').append(t("log.version_code",appVersionCode)).append("\n\n");
        int number=1;
        for(Unit unit:units.values()) {
            if(only!=null && unit!=only) continue;
            String events=unit.diagnostics.snapshot(); snapshot.put(unit.diagnostics,events);
            report.append(logText(unit,only==null?number++:unitNumber,identify,events)).append('\n');
        }
        String tapo=tapoDiagnostics.snapshot(); snapshot.put(tapoDiagnostics,tapo);
        if(!tapo.isEmpty()) report.append(t("tapo.title")).append('\n').append(tapo).append('\n');
        if(only==null) {
            String discovery=discoveryDiagnostics.snapshot(); snapshot.put(discoveryDiagnostics,discovery);
            if(!discovery.isEmpty()) report.append(t("unit.verifying")).append('\n').append(discovery).append('\n');
        }
        return new LogDraft(report.toString(),snapshot);
    }
    private void sendLog() { if (!exporting) chooseLogPrivacy(null,0,this::sendLog); }
    private void chooseLogPrivacy(Unit only,int number,java.util.function.Consumer<LogDraft> action) {
        LinearLayout form=column(); form.setPadding(dp(20),dp(8),dp(20),dp(12));
        add(form,label(t("log.privacy_intro"),15,false,NAVY),-1,-2); gap(form,12);
        android.widget.CheckBox identify=new android.widget.CheckBox(this);
        identify.setText(t("log.identify")); identify.setTextColor(NAVY); identify.setChecked(true);
        add(form,identify,-1,-2); gap(form,12);
        add(form,label(t("log.privacy_note"),14,false,NAVY),-1,-2); gap(form,12);
        final LogDraft[] draft={null};
        identify.setOnCheckedChangeListener((v,checked)->draft[0]=null);
        TextView view=button(t("log.preview"),15,BLUE_CARD,BLUE_LINK);
        add(form,view,-1,48);
        view.setOnClickListener(v->{
            if(draft[0]==null) draft[0]=prepareLog(only,number,identify.isChecked());
            ScrollView scroll=new ScrollView(this);
            TextView log=label(draft[0].text,12,false,NAVY); log.setTypeface(Typeface.MONOSPACE); log.setTextIsSelectable(true);
            log.setPadding(dp(16),dp(12),dp(16),dp(12)); scroll.addView(log);
            dialogBuilder().setTitle(t("log.preview")).setView(scroll).setPositiveButton(t("common.close"),null).show();
        });
        ScrollView body=new ScrollView(this); body.addView(form);
        dialogBuilder().setTitle(t("log.privacy_title")).setView(body).setNegativeButton(t("common.cancel"),null)
            .setPositiveButton(t("log.continue"),(d,w)->{
                if(draft[0]==null) draft[0]=prepareLog(only,number,identify.isChecked());
                action.accept(draft[0]);
            }).show();
    }
    private void sendLog(LogDraft draft) {
        if (exporting) return;
        Intent emailOnly = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", SUPPORT_EMAIL, null));
        if (emailOnly.resolveActivity(getPackageManager()) == null) {
            Toast.makeText(this, t("log.no_mail"), Toast.LENGTH_LONG).show();
            return;
        }
        exporting = true;
        String subject = t("log.mail_subject", getString(R.string.app_version));
        String title = t("log.send");
        String failure = t("log.save_failed");
        java.util.Map<Diagnostics,String> snapshot=draft.snapshot;
        byte[] reportBytes=draft.text.getBytes(StandardCharsets.UTF_8);
        io.execute(() -> {
            Uri attachment = null;
            try {
                File directory = new File(getCacheDir(), LogAttachment.DIRECTORY);
                if (!directory.exists() && !directory.mkdirs()) throw new IOException();
                File[] stored = directory.listFiles();
                if (stored != null) {
                    // Keep the latest draft available, while pruning older exports.
                    java.util.Arrays.sort(stored, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (int i = 0; i < stored.length; i++) {
                        if (i >= 4 || System.currentTimeMillis() - stored[i].lastModified() > 86400000L) stored[i].delete();
                    }
                }
                String name = "iziAirco-log-" + UUID.randomUUID().toString().replace("-", "") + ".txt";
                try (OutputStream out = new FileOutputStream(new File(directory, name))) {
                    out.write(reportBytes);
                }
                attachment = new Uri.Builder().scheme("content").authority(getPackageName() + ".logs")
                    .appendPath(name).build();
            } catch (IOException ignored) { /* Report a localized error below. */ }
            Uri uri = attachment;
            ui.post(() -> {
                if (destroyed) return;
                exporting = false;
                if (uri == null) {
                    Toast.makeText(this, failure, Toast.LENGTH_LONG).show();
                    return;
                }
                Intent message = new Intent(Intent.ACTION_SEND).setType("text/plain");
                message.putExtra(Intent.EXTRA_EMAIL, new String[]{SUPPORT_EMAIL});
                message.putExtra(Intent.EXTRA_SUBJECT, subject);
                message.putExtra(Intent.EXTRA_STREAM, uri);
                message.setClipData(ClipData.newRawUri("iziAirco log", uri));
                message.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ArrayList<Intent> handlers = new ArrayList<>();
                java.util.HashSet<String> packages = new java.util.HashSet<>();
                for (android.content.pm.ResolveInfo info : getPackageManager().queryIntentActivities(emailOnly, 0)) {
                    String target = info.activityInfo.packageName;
                    if (!packages.add(target)) continue;
                    Intent candidate = new Intent(message).setPackage(target);
                    if (candidate.resolveActivity(getPackageManager()) != null) handlers.add(candidate);
                }
                if (handlers.isEmpty()) {
                    Toast.makeText(this, t("log.no_mail"), Toast.LENGTH_LONG).show();
                    return;
                }
                Intent chooser = Intent.createChooser(handlers.remove(0), title);
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, handlers.toArray(new Intent[0]));
                chooser.setClipData(message.getClipData());
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { pendingLogSnapshot = snapshot; startActivityForResult(chooser, LOG_SHARE_REQUEST); }
                catch (ActivityNotFoundException e) {
                    pendingLogSnapshot = null;
                    Toast.makeText(this, t("log.no_mail"), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private GradientDrawable headerGradient() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF419CEB,0xFF286DC0,0xFF163765});
        g.setCornerRadius(dp(22)); return g;
    }
    private void styleHeader(LinearLayout header) {
        header.setBackground(headerGradient());
        header.setPadding(dp(12),dp(10),dp(12),dp(10));
    }
    private View brandMark() {
        LinearLayout brand=row();
        TextView izi=label("izi",27,true,Color.WHITE);
        izi.setGravity(Gravity.CENTER);
        GradientDrawable badge=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF8BCCFF,0xFF246BB8,0xFF164D93});
        badge.setCornerRadius(dp(13)); badge.setStroke(dp(1),0xFFB8DEFF);
        izi.setBackground(badge); add(brand,izi,54,44);
        add(brand,new View(this),8,1);
        add(brand,label("Airco",26,true,Color.WHITE),-2,-2);
        return brand;
    }
    private void addPageWaves() {
        content.addView(new View(this),new LinearLayout.LayoutParams(0,0,1));
        add(content,new View(this) {
            private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float w=getWidth(),h=getHeight();
                for(int i=0;i<3;i++){
                    p.setColor(new int[]{0xFFB6D8F9,0xFF75B3ED,0xFF327BC9}[i]);
                    android.graphics.Path path=new android.graphics.Path();
                    float y=h*(.24f+i*.21f);
                    path.moveTo(0,y);path.cubicTo(w*.28f,y-h*.35f,w*.69f,y+h*.45f,w,y-h*.08f);
                    path.lineTo(w,h);path.lineTo(0,h);path.close();c.drawPath(path,p);
                }
            }
        },-1,70);
    }
    private void overview() {
        LinearLayout header = row();
        styleHeader(header);
        add(header, brandMark(), -2, 48);
        // The spacer only distributes width. A wrap-content View can consume the viewport height.
        weight(header, new View(this), 0);
        ImageView gear = new ImageView(this);
        gear.setImageResource(R.drawable.settings);
        gear.setColorFilter(Color.WHITE);
        gear.setPadding(dp(10), dp(10), dp(10), dp(10));
        gear.setBackground(touch(Color.TRANSPARENT, 12));
        gear.setContentDescription(t("settings.title"));
        gear.setFocusable(true);
        gear.setOnClickListener(v -> navigate(SETTINGS));
        add(header, gear, 46, 46);
        add(content, header, -1, -2);
        gap(content, 17);
        if (units.isEmpty()) {
            LinearLayout empty = column();
            empty.setPadding(dp(20), dp(24), dp(20), dp(24));
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setBackground(shape(BLUE_CARD, 20, 0));
            add(empty, new AirconIcon(false), 96, 54);
            TextView headline = label(t("unit.empty_title"), 22, true, NAVY);
            headline.setGravity(Gravity.CENTER);
            add(empty, headline, -1, -2);
            gap(empty, 8);
            TextView help = label(t("unit.empty_hint"), 16, false, BLUE_LINK);
            help.setGravity(Gravity.CENTER);
            add(empty, help, -1, -2);
            gap(empty, 16);
            addAddButton(empty);
            add(content, empty, -1, -2);
        } else {
            addAddButton(content);
            gap(content, 12);
            for (Unit unit : units.values()) overviewCard(unit);
        }
        gap(content, 8);
        content.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        LinearLayout donation = column();
        donation.setGravity(Gravity.CENTER_HORIZONTAL);
        donation.setPadding(dp(12), dp(5), dp(12), dp(10));
        donation.setBackground(touch(Color.TRANSPARENT, 15));
        donation.setFocusable(true);
        donation.setContentDescription(t("donate.prompt"));
        donation.setOnClickListener(v -> navigate(DONATIONS));
        ImageView illustration = new ImageView(this);
        illustration.setImageResource(R.drawable.donation);
        add(donation, illustration, 100, 58);
        TextView prompt = label(t("donate.prompt"), 17, true, BLUE_LINK);
        prompt.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        prompt.setGravity(Gravity.CENTER_HORIZONTAL);
        add(donation, prompt, -1, -2);
        add(content, donation, -1, -2);
        String release = releaseLabel();
        TextView footer = button(release, 14, Color.TRANSPARENT, BLUE_LINK);
        footer.setContentDescription(t("repository.open", release));
        footer.setPaintFlags(footer.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        footer.setOnClickListener(v -> openRepository());
        add(content, footer, -1, 48);
    }

    private void donations() {
        LinearLayout header = row();
        styleHeader(header);
        TextView back = button("‹", 32, Color.TRANSPARENT, Color.WHITE);
        back.setContentDescription(t("common.back", getString(R.string.app_name)));
        back.setOnClickListener(v -> navigate(OVERVIEW));
        add(header, back, 44, 49);
        weight(header, label(t("donate.title"), 24, true, Color.WHITE));
        add(content, header, -1, -2);
        gap(content, 12);

        ImageView heart=new ImageView(this);heart.setImageResource(R.drawable.donation);heart.setAdjustViewBounds(true);
        LinearLayout hero=detailPanel();hero.setGravity(Gravity.CENTER_HORIZONTAL);add(hero,heart,150,90);add(content,hero,-1,-2);gap(content,12);
        addDonationButton();
        gap(content, 11);

        TextView paragraph = label(t("donate.body"), 16, false, NAVY);
        paragraph.setTextLocale(translations.locale());
        paragraph.setLineSpacing(dp(3), 1f);
        paragraph.setPadding(dp(16), dp(15), dp(16), dp(15));
        paragraph.setBackground(shape(BLUE_CARD, 18, 0));
        add(content, paragraph, -1, -2);
        gap(content, 11);
    }

    private void addDonationButton() {
        TextView donate = button(t("donate.button"), 16, BLUE, NAVY);
        donate.setOnClickListener(view -> openBrowser(getString(R.string.donation_gofundme_url)));
        add(content, donate, -1, 48);
    }

    private void openRepository() {
        openBrowser(getString(R.string.repository_url));
    }

    private void openBrowser(String url) {
        Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(browser);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, t("browser.unavailable"), Toast.LENGTH_SHORT).show();
        }
    }

    private void addAddButton(LinearLayout parent) {
        TextView addUnit = button("+ " + t("unit.add"), 16, BLUE, NAVY);
        addUnit.setOnClickListener(v -> setup(null));
        add(parent, addUnit, -1, 50);
    }

    private void overviewCard(Unit unit) {
        LinearLayout card = row();
        card.setPadding(dp(15), dp(9), dp(12), dp(9));
        card.setBackground(shape(Color.WHITE, 20, 0));
        card.setElevation(dp(2));

        LinearLayout left = column();
        AirconIcon icon = new AirconIcon(power(unit));
        icon.setContentDescription(t("unit.open", unitName(unit)));
        icon.setFocusable(true);
        icon.setOnClickListener(v -> navigate(unit.id));
        add(left, icon, -1, 54);
        add(left, powerSwitch(unit), -1, 43);
        add(card, left, 126, -2);

        LinearLayout info = row();
        info.setPadding(dp(12), dp(4), dp(1), dp(4));
        info.setBackground(touch(Color.TRANSPARENT, 12));
        info.setOnClickListener(v -> navigate(unit.id));

        LinearLayout words = column();
        add(words, label(unitName(unit), 24, true, NAVY), -1, -2);
        if (!online(unit)) add(words, label(connectionLabel(unit), 15, false, BLUE_LINK), -1, -2);
        if (power(unit)) {
            add(words, label(modeLabel(mode(unit)), 17, false, BLUE_LINK), -1, -2);
            add(words, label(format(temperature(unit)), 19, true, NAVY), -1, -2);
        }
        if (unit.writing || unit.commands.isPending()) {
            addProgress(words, pendingLabel(unit));
        } else if (online(unit)) {
            String status = unit.commandError == null ? t("unit.wifi") : t("unit.command_denied");
            add(words, label(status, 13, false, BLUE_LINK), -1, -2);
        }
        weight(info, words);
        TextView arrow = label("›", 32, false, NAVY);
        arrow.setGravity(Gravity.CENTER);
        add(info, arrow, 21, -2);
        weight(card, info);
        add(content, card, -1, -2);
        gap(content, 11);
    }

    private void showUnitInfo(Unit unit) {
        AirconStore.Connection link = unit.client.connection();
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(12), dp(20), dp(16));
        infoRow(panel, t("common.name"), unitName(unit));
        boolean demo = LocalAircon.DEMO.equals(unit.address);
        infoRow(panel, "IP", demo ? null : unit.address);
        infoRow(panel, "MAC", link.mac);
        infoRow(panel, "WF-RAC", unit.client.profile());
        infoRow(panel, t("transport.title"), link.scheme == null ? null : protocol(link.scheme));
        infoRow(panel, t("info.connection"), demo ? t("demo.simulated") : online(unit) ? t("unit.wifi") : connectionLabel(unit));
        Long mean = unit.diagnostics.meanStatusMillis(link.scheme);
        infoRow(panel, t("info.latency"), mean == null ? null : mean + " ms (n=" + unit.diagnostics.statusSamples(link.scheme) + ")");
        unit.usage.ensureDay(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        long minutes = unit.usage.runtimeMillis / 60000;
        TextView runtimeView = infoRow(panel, t("info.runtime"), unit.usage.hasRuntime ? String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60) : null);
        long cm = unit.usage.compressorMillis / 60000;
        TextView compressorView = infoRow(panel, t("info.compressor_time"), unit.usage.hasCompressor ? String.format(java.util.Locale.ROOT, "%02d:%02d", cm / 60, cm % 60) : null);
        AirconFrame live = online(unit) ? unit.frame : null;
        infoRow(panel, t("info.compressor"), live == null || live.compressorRunning == null ? null : t(live.compressorRunning ? "common.on" : "common.off"));
        infoRow(panel, t("info.frequency"), live == null || live.compressorHz == null ? null : String.format(translations.locale(), "%.1f Hz", live.compressorHz));
        infoRow(panel, t("info.current"), live == null || live.operatingAmps == null ? null : String.format(translations.locale(), "%.2f A", live.operatingAmps));
        infoRow(panel, t("info.power"), t("info.unavailable"));
        infoRow(panel, t("info.energy"), unit.usage.hasEnergy ? String.format(translations.locale(), "%.2f kWh", unit.usage.energyQuarters / 4.0) : null);
        infoRow(panel, t("info.run_energy"), online(unit) && unit.frame.energyQuarters != null
            ? String.format(translations.locale(), "%.2f kWh", unit.frame.energyQuarters / 4.0) : null);
        add(panel, label(t("info.note"), 13, false, MUTED), -1, -2);
        ScrollView body = new ScrollView(this);
        body.addView(panel);
        AlertDialog info = dialogBuilder().setTitle(t("info.title")).setView(body)
            .setPositiveButton(t("common.close"), null).show();
        ui.postDelayed(new Runnable() { public void run() {
            if (destroyed || !info.isShowing()) return;
            unit.usage.ensureDay(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
            runtimeView.setText(durationText(unit.usage.hasRuntime, unit.usage.runtimeMillis));
            compressorView.setText(durationText(unit.usage.hasCompressor, unit.usage.compressorMillis));
            ui.postDelayed(this, 1000);
        } }, 1000);
    }

    private String durationText(boolean known, long millis) {
        long minutes = millis / 60000;
        return known ? String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60) : "—";
    }
    private TextView infoRow(LinearLayout panel, String key, String value) {
        add(panel, label(key, 13, false, MUTED), -1, -2);
        TextView text = label(value == null || value.isEmpty() ? "—" : value, 16, true, NAVY);
        text.setTextIsSelectable(true);
        add(panel, text, -1, -2);
        gap(panel, 9);
        return text;
    }

    private void detail(Unit unit) {
        LinearLayout header = row();
        TextView back = button("‹", 32, Color.TRANSPARENT, NAVY);
        back.setContentDescription(t("common.back", getString(R.string.app_name)));
        back.setOnClickListener(v -> navigate(OVERVIEW));
        add(header, back, 44, 49);
        styleHeader(header);
        back.setTextColor(Color.WHITE);
        TextView name = label(unitName(unit), 23, true, Color.WHITE);
        weight(header, name);
        TextView gear=button("⚙",24,Color.TRANSPARENT,Color.WHITE);gear.setContentDescription(t("settings.title"));gear.setOnClickListener(v->navigate(SETTINGS));add(header,gear,40,44);
        add(content, header, -1, -2);
        gap(content,10);
        LinearLayout identity=row();weight(identity,label(unitName(unit),23,true,NAVY));add(identity,powerSwitch(unit),101,48);add(content,identity,-1,-2);
        String module = unit.client.profile().split(" · ", 2)[0];
        TextView moduleInfo = button((module.isEmpty() ? "WF-RAC" : module) + "  ⓘ", 14, Color.TRANSPARENT, BLUE_LINK);
        moduleInfo.setContentDescription(t("info.title"));
        moduleInfo.setOnClickListener(v -> showUnitInfo(unit));
        LinearLayout moduleRow = row();
        add(moduleRow, moduleInfo, -2, 36);
        if (online(unit) && Boolean.TRUE.equals(unit.frame.compressorRunning)) {
            TextView bolt = label("⚡", 19, true, 0xFFE5AF27);
            bolt.setContentDescription(t("info.compressor"));
            add(moduleRow, bolt, 30, -2);
        }
        if (online(unit) && Boolean.TRUE.equals(unit.frame.defrosting)) {
            TextView snow = label("❄", 19, true, BLUE_LINK);
            snow.setContentDescription(t("info.defrost"));
            add(moduleRow, snow, 30, -2);
        }
        add(content, moduleRow, -1, 36);
        if (android.os.SystemClock.elapsedRealtime() < unit.externalNoticeUntil)
            add(content, label(t("info.external_notice"), 14, true, BLUE_LINK), -1, -2);
        long remaining = externalRemaining(unit);
        if (remaining > 0) {
            TextView notice = label(t("info.external", (remaining + 999)/1000), 14, true, NAVY);
            add(content, notice, -1, -2);
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (destroyed || !foreground || !unit.id.equals(page) || !notice.isAttachedToWindow()) return;
                    long left = externalRemaining(unit);
                    if (left <= 0) { updateUnit(unit); return; }
                    notice.setText(t("info.external", (left + 999)/1000));
                    ui.postDelayed(this, 1000);
                }
            }, 1000);
        }
        TextView manage = button(t("unit.manage"), 14, BLUE_CARD, BLUE_LINK);
        manage.setOnClickListener(v -> manageUnit(unit));
        add(content, manage, -1, 44);
        gap(content, 12);

        if (!online(unit)) {
            add(content, label(connectionLabel(unit), 15, false, BLUE_LINK), -1, -2);
            if (unit.error != null) {
                if (unit.frame != null && !unit.error.equals(connectionLabel(unit))) add(content, label(unit.error, 14, false, BLUE_LINK), -1, -2);
                TextView retry = button(t("unit.retry"), 15, BLUE_CARD, BLUE_LINK);
                retry.setEnabled(!unit.client.throttled());
                retry.setOnClickListener(v -> refresh(unit));
                add(content, retry, -1, 44);
            }
            gap(content, 10);
        }

        LinearLayout connectionProgress = column();
        connectionProgress.setPadding(dp(7), 0, dp(7), dp(6));
        addProgress(connectionProgress, unit.writing || unit.commands.isPending() ? pendingLabel(unit) : t("unit.connecting"));
        if (!unit.writing && !unit.commands.isPending() && (!unit.busy || unit.frame != null)) {
            connectionProgress.setVisibility(View.INVISIBLE);
        }
        add(content, connectionProgress, -1, -2);

        LinearLayout readings = detailPanel();
        LinearLayout hero=row();
        add(hero,new AirconIcon(power(unit)),126,54);
        LinearLayout heroStatus=column();
        add(heroStatus,label(LocalAircon.DEMO.equals(unit.address)?t("demo.simulated"):online(unit)?t("unit.wifi"):connectionLabel(unit),13,true,BLUE_LINK),-1,-2);
        add(heroStatus,label(modeLabel(mode(unit)),16,true,NAVY),-1,-2);
        weight(hero,heroStatus);add(readings,hero,-1,-2);gap(readings,10);
        LinearLayout readingsRow = row();
        LinearLayout inside = column();
        LinearLayout outside = column();
        temperatureReading(inside, t("temperature.inside"), indoor(unit));
        temperatureReading(outside, t("temperature.outside"), outdoor(unit));
        weight(readingsRow, inside);
        weight(readingsRow, outside);
        add(readings, readingsRow, -1, -2);
        if (unit.sensorId != null) {
            gap(readings, 7);
            String measurement = unit.readingSensor ? t("sensor.reading")
                : Double.isFinite(unit.sensorTemperature) ? format(unit.sensorTemperature) : t("sensor.unavailable");
            add(readings, label(t("sensor.measurement", unit.sensorName, measurement), 14, true, BLUE_LINK), -1, -2);
        }
        add(content, readings, -1, -2);
        gap(content,10);

        boolean controls = operatingControls(unit);
        LinearLayout modePanel = detailPanel();
        add(modePanel, label(t("mode.title"), 20, true, NAVY), -1, -2);
        gap(modePanel, 7);
        LinearLayout modes = row();
        String[] glyph = {"❄", "♨", "💧"};
        int activeMode = mode(unit);
        if (online(unit)) add(modePanel, label(t("mode.current", modeLabel(activeMode)), 14, true, BLUE_LINK), -1, -2);
        for (int i = 0; i < MODES.length; i++) {
            int value = MODES[i];
            boolean active = activeMode == value;
            TextView option = button(glyph[i] + "\n" + modeLabel(value), 12,
                active ? MODE_SELECTED[i] : MODE_INACTIVE, NAVY);
            option.setMinLines(2);
            option.setSelected(active);
            option.setContentDescription(modeLabel(value));
            option.setEnabled(controls);
            option.setOnClickListener(v -> change(unit, AirconFrame.Field.MODE, value));
            weight(modes, option, 59);
            if (i < MODES.length - 1) add(modes, new View(this), 5, 1);
        }
        add(modePanel, modes, -1, -2);
        if (!controls) modePanel.setAlpha(.45f);
        add(content, modePanel, -1, -2);
        gap(content, 10);

        LinearLayout tempPanel = detailPanel();
        add(tempPanel, label(t("temperature.title"), 20, true, NAVY), -1, -2);
        LinearLayout tempRow = row();
        double actual = temperature(unit);
        int target = Math.max(18, Math.min(30, (int) Math.round(actual)));
        TextView minus = button("−", 28, BLUE_CARD, NAVY);
        minus.setContentDescription(t("temperature.down"));
        minus.setEnabled(controls && actual > 18);
        minus.setOnClickListener(v -> change(unit, AirconFrame.Field.TEMPERATURE,
            Math.max(18, (int) Math.ceil(temperature(unit)) - 1)));
        add(tempRow, minus, 48, 47);
        TextView degrees = label(unit.frame != null ? format(actual) : "—", 46, true, NAVY);
        degrees.setGravity(Gravity.CENTER);
        weight(tempRow, degrees);
        TextView plus = button("+", 28, BLUE_CARD, NAVY);
        plus.setContentDescription(t("temperature.up"));
        plus.setEnabled(controls && actual < 30);
        plus.setOnClickListener(v -> change(unit, AirconFrame.Field.TEMPERATURE,
            Math.min(30, (int) Math.floor(temperature(unit)) + 1)));
        add(tempRow, plus, 48, 47);
        add(tempPanel, tempRow, -1, 61);
        SeekBar temperature = slider(12, target - 18, controls, t("temperature.title"), 4,
            value -> degrees.setText(format(value + 18)),
            value -> change(unit, AirconFrame.Field.TEMPERATURE, value + 18));
        // Keep the existing accessible temperature slider in the first redesign candidate.
        add(tempPanel, temperature, -1, 40);
        LinearLayout limits = row();
        weight(limits, label(format(18), 14, false, BLUE_LINK));
        add(limits, label(format(30), 14, false, BLUE_LINK), -2, -2);
        add(tempPanel, limits, -1, -2);
        if (!controls) tempPanel.setAlpha(.45f);
        add(content, tempPanel, -1, -2);
        gap(content, 10);

        View fanPanel = fanControls(unit, controls);
        if (!controls) fanPanel.setAlpha(.45f);
        add(content, fanPanel, -1, -2);
        gap(content, 10);
        TextView stats=button("▥  "+t("info.stats"),15,BLUE_CARD,BLUE_LINK);stats.setOnClickListener(v->showUnitInfo(unit));add(content,stats,-1,48);gap(content,10);
        add(content, additionalAirflowControls(unit), -1, -2);
        gap(content, 10);

        if (unit.commandError != null) {
            gap(content, 7);
            TextView details = button(t("unit.details"), 14, Color.TRANSPARENT, BLUE_LINK);
            details.setOnClickListener(v -> showCommandError(unit));
            add(content, details, -1, 42);
        }
        gap(content, 7);
        TextView sensor = button(unit.sensorId == null ? t("sensor.link") : t("sensor.unlink"), 15,
            unit.sensorId == null ? BLUE : 0xFFF8FAFF, NAVY);
        if (unit.sensorId != null) sensor.setBackground(shape(0xFFF8FAFF, 13, BLUE));
        sensor.setOnClickListener(v -> {
            if (unit.sensorId == null) setupSensor(unit);
            else confirmUnlinkSensor(unit);
        });
        add(content, sensor, -1, 46);
        gap(content, 7);
        TextView download = button(t("log.download"), 14, Color.TRANSPARENT, BLUE_LINK);
        download.setEnabled(!exporting);
        int unitNumber = new ArrayList<>(units.keySet()).indexOf(unit.id) + 1;
        download.setOnClickListener(v -> exportLog(unit, unitNumber));
        add(content, download, -1, 48);
    }

    private void temperatureReading(LinearLayout view, String title, double value) {
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        add(view, label(title, 14, false, BLUE_LINK), -2, -2);
        gap(view, 4);
        add(view, label(format(value), 21, true, NAVY), -2, -2);
    }

    private void addProgress(LinearLayout parent, String message) {
        TextView text = label(message, 13, true, BLUE_LINK);
        text.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(parent, text, -1, -2);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(BLUE));
        add(parent, bar, -1, 5);
    }

    private void switchFan() {
        showDirections = !showDirections;
        fanTransition = showDirections ? 1 : -1;
        update();
    }

    private View fanControls(Unit unit, boolean controls) {
        SwipePanel container = new SwipePanel(this, this::switchFan);
        LinearLayout body = showDirections ? directionControls(unit, controls) : speedControls(unit, controls);
        int slide = fanTransition;
        if (slide != 0) {
            fanTransition = 0;
            View previous = showDirections ? speedControls(unit, controls) : directionControls(unit, controls);
            previous.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            container.addView(previous, new FrameLayout.LayoutParams(-1, -2));
            body.setVisibility(View.INVISIBLE);
            body.post(() -> {
                int distance = body.getWidth() * slide;
                body.setTranslationX(distance);
                body.setVisibility(View.VISIBLE);
                body.animate().translationX(0).setDuration(245).start();
                previous.animate().translationX(-distance).setDuration(245)
                    .withEndAction(() -> container.removeView(previous)).start();
            });
        }
        container.addView(body, new FrameLayout.LayoutParams(-1, -2));
        return container;
    }

    private LinearLayout speedControls(Unit unit, boolean controls) {
        controls = controls && mode(unit) != AirconFrame.DRY;
        LinearLayout fanPanel = detailPanel();
        LinearLayout fanHeader = row();
        weight(fanHeader, label(t("fan.speed"), 18, true, NAVY));
        int fan = fan(unit);
        boolean automatic = unit.frame != null && fan == 0;
        TextView auto = button(t("fan.auto"), 15, automatic ? BLUE : 0xFFF8FAFF, NAVY);
        auto.setSelected(automatic);
        auto.setEnabled(controls);
        auto.setOnClickListener(v -> change(unit, AirconFrame.Field.FAN, 0));
        add(fanHeader, auto, 51, 43);
        add(fanHeader, new View(this), 5, 1);
        TextView direction = button(t("fan.direction"), 13, 0xFFF8FAFF, BLUE_LINK);
        direction.setEnabled(operatingControls(unit));
        direction.setOnClickListener(v -> switchFan());
        add(fanHeader, direction, 74, 43);
        add(fanPanel, fanHeader, -1, -2);
        SeekBar fanSlider = slider(3, Math.max(0, fan - 1), controls, t("fan.slider"), 4,
            value -> {}, value -> change(unit, AirconFrame.Field.FAN, value + 1));
        if (fan <= 0) {
            fanSlider.setThumbTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            fanSlider.setProgressTintList(ColorStateList.valueOf(LINE));
        }
        fanSlider.setTag("fan-slider");
        add(fanPanel, fanSlider, -1, 43);
        LinearLayout steps = row();
        for (int i = 1; i <= 4; i++) {
            final int speed = i;
            TextView step = button(String.valueOf(i), 16, fan == i && unit.frame != null ? 0xFFD3E1F7 : BLUE_CARD, NAVY);
            step.setSelected(fan == speed && unit.frame != null);
            step.setContentDescription(t("fan.level", i));
            step.setEnabled(controls);
            step.setOnClickListener(v -> change(unit, AirconFrame.Field.FAN, speed));
            weight(steps, step, 39);
        }
        add(fanPanel, steps, -1, 39);
        return fanPanel;
    }

    private LinearLayout directionControls(Unit unit, boolean controls) {
        LinearLayout panel = detailPanel();
        LinearLayout header = row();
        weight(header, label(t("direction.title"), 19, true, NAVY));
        TextView speed = button(t("fan.speed_short"), 13, 0xFFF8FAFF, BLUE_LINK);
        speed.setEnabled(operatingControls(unit));
        speed.setOnClickListener(v -> switchFan());
        add(header, speed, 84, 37);
        add(panel, header, -1, 43);
        boolean automatic = Boolean.TRUE.equals(displayedEntrust(unit));
        boolean reported = unit.frame != null && unit.client.knowsHorizontalPosition(unit.frame);
        addDirection(panel, unit, t("direction.vertical"), AirconFrame.Field.VERTICAL, 4,
            directionValue(unit, AirconFrame.Field.VERTICAL), controls);
        addDirection(panel, unit, t("direction.horizontal"), AirconFrame.Field.HORIZONTAL, 7,
            directionValue(unit, AirconFrame.Field.HORIZONTAL), controls);
        if (unit.frame != null && !reported && !automatic && unit.commands.desired(AirconFrame.Field.HORIZONTAL) == null) {
            add(panel, label(t(unit.horizontal < 0 ? "direction.unknown" : "direction.last"), 12, false, BLUE_LINK), -1, -2);
        }
        return panel;
    }

    private void rememberAirflow(Unit unit, AirconFrame status) {
        if (status.faultCode != null && !java.util.Objects.equals(unit.lastFault, status.faultCode)) {
            if (status.faultCode != 0 || unit.lastFault != null)
                unit.diagnostics.record("WF-RAC · Device fault raw code " + status.faultCode);
            unit.lastFault = status.faultCode;
        }
        if (foreground && status.verifiedStatus) {
            unit.usage.observe(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(),
                java.time.ZoneId.systemDefault(), status.on, status.energyQuarters, status.compressorRunning);
            prefs.edit().putString(AirconStore.key(unit.id, "usage.today"), unit.usage.save()).apply();
        }
        String profile = unit.client.capabilityProfile();
        if (!profile.isEmpty() && !profile.equals(unit.airflowProfile)) {
            unit.airflowProfile = profile;
            unit.lastEntrust = unit.lastOutdoorQuiet = null;
        }
        if (!profile.isEmpty() && Boolean.TRUE.equals(status.entrust) && !entrustVerified(unit)) {
            prefs.edit().putString(AirconStore.key(unit.id, "entrust.profile"), profile).apply();
            unit.diagnostics.record("WF-RAC · 3D Auto verified by active state with valid frame checksum");
        }
        if (entrustVerified(unit) && status.entrust != null) unit.lastEntrust = status.entrust;
        if (status.outdoorQuiet != null) unit.lastOutdoorQuiet = status.outdoorQuiet;
    }

    private boolean entrustVerified(Unit unit) {
        String profile = unit.client.capabilityProfile();
        return !profile.isEmpty() && profile.equals(store.get(unit.id, "entrust.profile"));
    }

    private Boolean confirmedEntrust(Unit unit) {
        return online(unit) && (LocalAircon.DEMO.equals(unit.address) || entrustVerified(unit) || java.util.Objects.equals(unit.lastEntrust, unit.frame.entrust))
            ? unit.frame.entrust : null;
    }

    private Boolean displayedEntrust(Unit unit) {
        Integer desired = unit.commands.desired(AirconFrame.Field.ENTRUST);
        if (unit.commands.hasNewerDirection()) return Boolean.FALSE;
        if (desired != null) return desired == 1;
        if (unit.commands.desired(AirconFrame.Field.VERTICAL) != null
                || unit.commands.desired(AirconFrame.Field.HORIZONTAL) != null) return Boolean.FALSE;
        return confirmedEntrust(unit);
    }

    private boolean entrustCanStart(Unit unit) {
        int mode = mode(unit);
        return power(unit) && (mode == 0 || mode == AirconFrame.COOL || mode == AirconFrame.HEAT);
    }

    private int directionValue(Unit unit, AirconFrame.Field field) {
        if (unit.frame == null || Boolean.TRUE.equals(displayedEntrust(unit))) return -1;
        int confirmed = field == AirconFrame.Field.VERTICAL ? unit.frame.vertical
            : unit.client.knowsHorizontalPosition(unit.frame) ? unit.frame.horizontal : unit.horizontal;
        return desiredOr(unit, field, confirmed);
    }

    private void addEntrust(LinearLayout panel, Unit unit) {
        Boolean confirmed = confirmedEntrust(unit);
        Boolean displayed = displayedEntrust(unit);
        Integer desired = unit.commands.hasNewerDirection() ? null : unit.commands.desired(AirconFrame.Field.ENTRUST);
        LinearLayout row = row();
        add(row, new AirflowIcon(), 44, 44);
        weight(row, label(t("direction.entrust"), 16, true, NAVY));
        add(row, label(airflowState(displayed), 14, true, BLUE_LINK), -2, -2);
        add(panel, row, -1, -2);
        LinearLayout actions = row();
        for (int value : new int[]{1, 0}) {
            TextView action = button(t(value == 1 ? "airflow.enable" : "airflow.disable"), 14, BLUE_CARD, NAVY);
            action.setEnabled(operatingControls(unit) && (value == 0 || entrustCanStart(unit)));
            action.setSelected(Boolean.valueOf(value == 1).equals(displayed));
            if (!action.isEnabled()) action.setAlpha(.55f);
            action.setOnClickListener(v -> {
                if (!available(unit)) return;
                change(unit, AirconFrame.Field.ENTRUST, value);
            });
            actions.addView(action, new LinearLayout.LayoutParams(0, dp(44), 1));
            if (value == 1) add(actions, new View(this), 8, 1);
        }
        add(panel, actions, -1, -2);
        String feedback = desired != null
            ? t(unit.verifyingCommand && !unit.commands.hasNewer(AirconFrame.Field.ENTRUST)
                ? "airflow.verifying" : "airflow.requested", airflowState(desired == 1))
            : unit.entrustMessage != null ? unit.entrustMessage
            : available(unit) && !entrustCanStart(unit) ? t("direction.entrust_mode")
            : t("direction.entrust_help");
        add(panel, label(feedback, 12, false, BLUE_LINK), -1, -2);
        if (confirmed == null && unit.lastEntrust != null) {
            add(panel, label(t("airflow.last_confirmed", airflowState(unit.lastEntrust)), 12, false, BLUE_LINK), -1, -2);
        }
    }

    private String airflowState(Boolean active) {
        return t(active == null ? "direction.entrust_unknown" : active
            ? "direction.entrust_on" : "direction.entrust_off");
    }

    private View additionalAirflowControls(Unit unit) {
        LinearLayout panel = detailPanel();
        addEntrust(panel, unit);
        gap(panel, 8);
        Boolean confirmed = online(unit) ? unit.frame.outdoorQuiet : null;
        LinearLayout row = row();
        add(row, new QuietIcon(confirmed), 44, 44);
        weight(row, label(t("quiet.title"), 16, true, NAVY));
        TextView status = button(quietState(confirmed), 13,
            Boolean.TRUE.equals(confirmed) ? BLUE_CARD : 0xFFF8FAFF, BLUE_LINK);
        status.setContentDescription(t("quiet.title") + " · " + status.getText());
        status.setEnabled(operatingControls(unit));
        status.setOnClickListener(v -> showOutdoorQuiet(unit));
        add(row, status, -2, 44);
        add(panel, row, -1, -2);
        if (!operatingControls(unit)) panel.setAlpha(.45f);
        return panel;
    }

    private String quietState(Boolean active) {
        return active == null ? airflowState(null) : t(active ? "quiet.active" : "quiet.normal");
    }

    private void showOutdoorQuiet(Unit unit) {
        Boolean confirmed = online(unit) ? unit.frame.outdoorQuiet : null;
        String detail = t("quiet.help") + "\n\n" + t("airflow.current", quietState(confirmed));
        if (confirmed != null && unit.frame.quietTailOutsideCrc) detail += "\n" + t("quiet.tail_note");
        if (confirmed == null && unit.lastOutdoorQuiet != null) {
            detail += "\n" + t("airflow.last_confirmed", quietState(unit.lastOutdoorQuiet));
        }
        AlertDialog.Builder dialog = dialogBuilder().setTitle(t("quiet.title"))
            .setMessage(detail + "\n\n" + t("quiet.experimental"))
            .setNeutralButton(t("common.close"), null);
        if (operatingControls(unit) && !unit.frame.reducedStatus && entrustCanStart(unit)) {
            dialog.setPositiveButton(t("airflow.enable"), (d, w) -> change(unit, AirconFrame.Field.SILENT, 1));
            dialog.setNegativeButton(t("airflow.disable"), (d, w) -> change(unit, AirconFrame.Field.SILENT, 0));
        }
        dialog.show();
    }

    private final class QuietIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int waves;

        QuietIcon(Boolean confirmed) {
            super(MainActivity.this);
            waves = confirmed == null ? 0 : confirmed ? 1 : 3;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth() / 44f, getHeight() / 44f);
            paint.setColor(waves == 0 ? MUTED : BLUE_LINK);
            paint.setStyle(Paint.Style.FILL);
            android.graphics.Path speaker = new android.graphics.Path();
            speaker.moveTo(6, 18);
            speaker.lineTo(12, 18);
            speaker.lineTo(20, 11);
            speaker.lineTo(20, 33);
            speaker.lineTo(12, 26);
            speaker.lineTo(6, 26);
            speaker.close();
            canvas.drawPath(speaker, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < waves; i++) {
                int radius = 8 + i * 5;
                canvas.drawArc(19 - radius, 22 - radius, 19 + radius, 22 + radius, -42, 84, false, paint);
            }
            canvas.restore();
        }
    }

    private final class AirflowIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        AirflowIcon() { super(MainActivity.this); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth() / 44f, getHeight() / 44f);
            paint.setColor(BLUE_LINK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawRoundRect(10, 7, 34, 17, 3, 3, paint);
            for (int i = -1; i <= 1; i++) {
                float end = 22 + i * 13;
                android.graphics.Path arrow = new android.graphics.Path();
                arrow.moveTo(22 + i * 6, 21);
                arrow.quadTo(22 + i * 7, 28, end, 35);
                arrow.moveTo(end - 4, 33);
                arrow.lineTo(end, 35);
                arrow.lineTo(end + 1, 31);
                canvas.drawPath(arrow, paint);
            }
            canvas.restore();
        }
    }

    private void addDirection(LinearLayout panel, Unit unit, String name, AirconFrame.Field field,
                              int count, int value, boolean controls) {
        LinearLayout row = row();
        weight(row, label(name, 14, true, NAVY));
        TextView previous = button("‹", 24, 0xFFF8FAFF, BLUE_LINK);
        previous.setContentDescription(t("direction.previous", name));
        previous.setEnabled(controls);
        previous.setOnClickListener(v -> {
            int currentValue = directionValue(unit, field);
            change(unit, field, currentValue < 0 ? count : (currentValue + count) % (count + 1));
        });
        add(row, previous, 41, 38);
        TextView current = label(value < 0 ? "—" : value == 0 ? t("direction.swing") : count == 7 && value >= 6
            ? t(value == 6 ? "direction.wide" : "direction.spot") : t("direction.position", value, count), 13, true, BLUE_LINK);
        current.setGravity(Gravity.CENTER);
        LinearLayout selection = row();
        add(selection, new DirectionIcon(count, value), 43, 30);
        add(selection, current, 67, 38);
        add(row, selection, 110, 38);
        TextView next = button("›", 24, 0xFFF8FAFF, BLUE_LINK);
        next.setContentDescription(t("direction.next", name));
        next.setEnabled(controls);
        next.setOnClickListener(v -> {
            int currentValue = directionValue(unit, field);
            change(unit, field, currentValue < 0 ? 1 : (currentValue + 1) % (count + 1));
        });
        add(row, next, 41, 38);
        add(panel, row, -1, 42);
    }

    private final class DirectionIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int count, position;

        DirectionIcon(int count, int position) {
            super(MainActivity.this);
            this.count = count;
            this.position = position;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.scale(getWidth() / 43f, getHeight() / 30f);
            if (count == 7) {
                drawHorizontal(canvas);
                canvas.restore();
                return;
            }
            paint.setStrokeWidth(2.5f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(NAVY);
            canvas.drawLine(12, 6, 34, 6, paint);
            for (int i = 0; i < count; i++) {
                double angle = Math.toRadians(count == 4 ? -65 + i * 19 : -58 + i * 19);
                paint.setColor(position == 0 || position == i + 1 ? BLUE_LINK : DETAIL_TRACK);
                float fromX = 23 + (float) Math.sin(angle) * 5;
                float fromY = 8 + (float) Math.cos(angle) * 5;
                canvas.drawLine(fromX, fromY, 23 + (float) Math.sin(angle) * 17,
                    8 + (float) Math.cos(angle) * 17, paint);
            }
            canvas.restore();
        }

        private void drawHorizontal(Canvas canvas) {
            paint.setColor(NAVY);
            canvas.drawRoundRect(4, 3, 39, 9, 2.5f, 2.5f, paint);
            paint.setStrokeWidth(2.1f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int group = 0; group < 2; group++) {
                float centre = group == 0 ? 13 : 30;
                for (int ray = -1; ray <= 1; ray++) {
                    int active = position == 6 ? (group == 0 ? -1 : 1)
                        : position == 7 ? (group == 0 ? 1 : -1) : Integer.compare(position, 3);
                    boolean selected = position == 0 || (position > 0 && active == ray);
                    paint.setColor(selected ? BLUE_LINK : DETAIL_TRACK);
                    float strength = (position == 1 || position == 5) && selected ? 9 : 6;
                    float x = centre + ray * 2.7f;
                    canvas.drawLine(x, 12, x + ray * strength, 20, paint);
                }
            }
            if (position == 0) {
                paint.setColor(BLUE_LINK);
                paint.setStrokeWidth(1.6f);
                paint.setStyle(Paint.Style.STROKE);
                android.graphics.Path sweep = new android.graphics.Path();
                sweep.moveTo(5, 23);
                sweep.quadTo(21.5f, 30, 38, 23);
                canvas.drawPath(sweep, paint);
                canvas.drawLine(5, 23, 8, 23, paint);
                canvas.drawLine(5, 23, 6, 26, paint);
                canvas.drawLine(38, 23, 35, 23, paint);
                canvas.drawLine(38, 23, 37, 26, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    private LinearLayout detailPanel() {
        LinearLayout panel = column();
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        panel.setBackground(shape(Color.WHITE, 20, 0));
        panel.setElevation(dp(2));
        return panel;
    }

    private void setupSensor(Unit unit) {
        long epoch = TapoSettings.generation();
        LinearLayout form = column();
        form.setPadding(dp(20), dp(12), dp(20), dp(12));
        EditText email = sensorField(t("sensor.email"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        add(form, email, -1, 49);
        LinearLayout passwordRow = row();
        EditText password = sensorField(t("sensor.password"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSaveEnabled(false);
        password.setTransformationMethod(PasswordTransformationMethod.getInstance());
        weight(passwordRow, password, 49);
        ImageView eye = new ImageView(this);
        eye.setImageResource(R.drawable.password_eye);
        eye.setContentDescription(t("sensor.show_password"));
        eye.setBackground(touch(Color.TRANSPARENT, 12));
        eye.setPadding(dp(12), dp(12), dp(12), dp(12));
        eye.setFocusable(true);
        eye.setOnClickListener(v -> {
            boolean reveal = password.getTransformationMethod() != null;
            int selection = password.getSelectionEnd();
            password.setTransformationMethod(reveal ? null : PasswordTransformationMethod.getInstance());
            if (selection >= 0) password.setSelection(selection);
            eye.setContentDescription(reveal ? t("sensor.hide_password") : t("sensor.show_password"));
            eye.setImageResource(reveal ? R.drawable.password_eye_off : R.drawable.password_eye);
        });
        add(passwordRow, eye, 48, 48);
        add(form, passwordRow, -1, -2);
        gap(form, 10);
        add(form, label(t("sensor.hub_ip"), 14, true, NAVY), -1, -2);
        LinearLayout ipRow = row();
        EditText[] octets = new EditText[4];
        for (int i = 0; i < octets.length; i++) {
            if (i > 0) add(ipRow, label(".", 18, true, NAVY), -2, -2);
            EditText part = sensorField("", InputType.TYPE_CLASS_NUMBER);
            part.setContentDescription(t("sensor.ip_part", i + 1));
            part.setGravity(Gravity.CENTER);
            part.setFilters(new InputFilter[] {new InputFilter.LengthFilter(3)});
            octets[i] = part;
            weight(ipRow, part, 48);
        }
        add(form, ipRow, -1, -2);
        gap(form, 8);
        LinearLayout status = column();
        add(form, status, -1, -2);
        LinearLayout choices = column();
        add(form, choices, -1, -2);
        ScrollView viewport = new ScrollView(this);
        viewport.addView(form);
        AlertDialog dialog = dialogBuilder().setTitle(t("sensor.setup"))
            .setView(viewport).setNegativeButton(t("common.cancel"), null).setPositiveButton(t("sensor.save"), null).create();
        dialog.show();
        View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable check = () -> save.setEnabled(Patterns.EMAIL_ADDRESS.matcher(email.getText().toString().trim()).matches()
            && password.length() != 0 && sensorAddress(octets) != null);
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                choices.removeAllViews();
                check.run();
            }
            @Override public void afterTextChanged(Editable value) {}
        };
        email.addTextChangedListener(watcher);
        password.addTextChangedListener(watcher);
        for (EditText part : octets) part.addTextChangedListener(watcher);
        io.execute(() -> {
            TapoSettings stored = null;
            try { stored = TapoSettings.load(prefs, null); }
            catch (Exception ignored) { /* Fresh input is still available if the key is gone. */ }
            TapoSettings last = stored;
            ui.post(() -> {
                if (destroyed || !TapoSettings.isCurrent(epoch) || !dialog.isShowing() || last == null || email.length() > 0 || password.length() > 0) return;
                for (EditText part : octets) if (part.length() > 0) return;
                email.setText(last.email);
                password.setText(last.password);
                String[] parts = last.address.split("\\.");
                for (int i = 0; i < octets.length; i++) octets[i].setText(parts[i]);
            });
        });
        check.run();
        save.setOnClickListener(v -> {
            String address = sensorAddress(octets);
            if (!TapoSettings.isCurrent(epoch) || address == null || password.length() == 0
                    || !Patterns.EMAIL_ADDRESS.matcher(email.getText().toString().trim()).matches()) return;
            TapoSettings config = new TapoSettings(address, email.getText().toString().trim(), password.getText().toString());
            save.setEnabled(false);
            email.setEnabled(false);
            password.setEnabled(false);
            eye.setEnabled(false);
            for (EditText part : octets) part.setEnabled(false);
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(form.getWindowToken(), 0);
            choices.removeAllViews();
            status.removeAllViews();
            addProgress(status, t("sensor.connecting"));
            Diagnostics diagnostics = unit.diagnostics;
            TapoSettings.record(epoch, diagnostics, "Tapo H100 · Sign-in started");
            io.execute(() -> {
                List<TapoHub.Sensor> sensors = null;
                String failure = null;
                try {
                    TapoHub hub = config.connect(epoch, event -> TapoSettings.record(epoch, diagnostics, event));
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · Sign-in accepted");
                    ui.post(() -> {
                        if (destroyed || !TapoSettings.isCurrent(epoch) || !dialog.isShowing()) return;
                        status.removeAllViews();
                        addProgress(status, t("sensor.search"));
                    });
                    sensors = hub.sensors();
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · T310 sensors found: " + sensors.size());
                    if (!config.saveHub(prefs, epoch)) throw new TapoHub.Failure("sensor.store_failed", 0);
                } catch (java.net.SocketTimeoutException error) {
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · Setup timed out");
                    failure = t("sensor.timeout");
                } catch (java.net.ConnectException error) {
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · No local connection");
                    failure = t("sensor.unreachable");
                } catch (TapoHub.Failure error) {
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · " + error.key + " · code " + error.status);
                    failure = t(error.key, error.status);
                } catch (IOException error) {
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · Setup failed · " + error.getClass().getSimpleName());
                    failure = t("sensor.connection_failed");
                } catch (Exception error) {
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · Setup failed · " + error.getClass().getSimpleName());
                    failure = t("sensor.lookup_failed");
                }
                if (failure != null) TapoSettings.record(epoch, diagnostics, "Tapo H100 · Setup did not complete");
                List<TapoHub.Sensor> found = failure == null ? sensors : null;
                String message = failure;
                ui.post(() -> {
                    if (destroyed || !TapoSettings.isCurrent(epoch) || !dialog.isShowing()) return;
                    status.removeAllViews();
                    email.setEnabled(true);
                    password.setEnabled(true);
                    eye.setEnabled(true);
                    for (EditText part : octets) part.setEnabled(true);
                    check.run();
                    if (found == null || found.isEmpty()) {
                        String error = found != null ? t("sensor.none")
                            : message == null || message.isEmpty() ? t("sensor.connection_failed") : message;
                        add(status, label(error, 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    add(choices, label(t("sensor.choose"), 15, true, NAVY), -1, -2);
                    gap(choices, 7);
                    for (TapoHub.Sensor item : found) {
                        TextView option = button(item.name, 14, BLUE_CARD, NAVY);
                        add(choices, option, -1, 44);
                        gap(choices, 5);
                        option.setOnClickListener(clicked -> nameSensor(dialog, unit, config, item, epoch));
                    }
                });
            });
        });
    }

    private EditText sensorField(String hint, int inputType) {
        EditText field = new EditText(this);
        field.setTextSize(15);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setHint(hint);
        field.setTextColor(NAVY);
        return field;
    }

    private String sensorAddress(EditText[] octets) {
        StringBuilder address = new StringBuilder();
        try {
            for (EditText part : octets) {
                String digits = part.getText().toString();
                if (!digits.matches("[0-9]{1,3}")) return null;
                int value = Integer.parseInt(digits);
                if (value > 255) return null;
                if (address.length() > 0) address.append('.');
                address.append(value);
            }
        } catch (NumberFormatException ignored) { return null; }
        return LocalAircon.isPrivateAddress(address.toString()) ? address.toString() : null;
    }

    private void nameSensor(AlertDialog setup, Unit unit, TapoSettings config, TapoHub.Sensor sensor, long epoch) {
        LinearLayout form = column();
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        EditText name = sensorField(t("sensor.name_hint"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(sensor.name);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(40)});
        add(form, name, -1, 49);
        AlertDialog dialog = dialogBuilder().setTitle(t("sensor.name_title"))
            .setView(form).setNegativeButton(t("common.cancel"), null).setPositiveButton(t("sensor.link_action"), null).create();
        dialog.show();
        View confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setOnClickListener(v -> {
            String alias = name.getText().toString().trim();
            if (alias.isEmpty()) { name.setError(t("sensor.name_required")); return; }
            confirm.setEnabled(false);
            io.execute(() -> {
                SharedPreferences.Editor settings = null;
                try {
                    settings = config.prepareSensor(prefs, unit.id, epoch);
                    if (settings != null) settings.putString(AirconStore.key(unit.id, "sensor.id"), sensor.id)
                        .putString(AirconStore.key(unit.id, "sensor.name"), alias);
                } catch (Exception ignored) { /* Do not show credentials or raw transport errors. */ }
                SharedPreferences.Editor pending = settings;
                ui.post(() -> {
                    if (destroyed || !TapoSettings.isCurrent(epoch) || units.get(unit.id) != unit || !dialog.isShowing()) return;
                    if (pending == null) {
                        if (!dialog.isShowing()) return;
                        confirm.setEnabled(true);
                        name.setError(t("sensor.link_failed"));
                        return;
                    }
                    pending.apply();
                    unit.diagnostics.record("Tapo H100 · Sensor linked");
                    unit.sensorId = sensor.id;
                    unit.sensorName = alias;
                    unit.sensorTemperature = Double.NaN;
                    unit.sensorReadGeneration++;
                    unit.readingSensor = false;
                    dialog.dismiss();
                    setup.dismiss();
                    readSensor(unit);
                });
            });
        });
    }

    private void readSensor(Unit unit) {
        String id = unit.sensorId;
        if (id == null || unit.readingSensor) return;
        unit.readingSensor = true;
        int generation = ++unit.sensorReadGeneration;
        long epoch = TapoSettings.generation();
        if (page.equals(unit.id)) update();
        io.execute(() -> {
            double temperature = Double.NaN;
            try {
                TapoSettings config = TapoSettings.load(prefs, unit.id);
                if (config != null) temperature = config.connect(epoch, event -> TapoSettings.record(epoch, unit.diagnostics, event)).temperature(id);
            } catch (Exception error) {
                String reason = error instanceof TapoHub.Failure
                    ? ((TapoHub.Failure) error).key + " · code " + ((TapoHub.Failure) error).status
                    : error.getClass().getSimpleName();
                TapoSettings.record(epoch, unit.diagnostics, "Tapo H100 · Temperature read failed · " + reason);
            }
            double result = temperature;
            ui.post(() -> {
                if (destroyed || !TapoSettings.isCurrent(epoch) || units.get(unit.id) != unit || generation != unit.sensorReadGeneration) return;
                unit.sensorTemperature = result;
                unit.readingSensor = false;
                if (page.equals(unit.id)) update();
            });
        });
    }

    private void confirmUnlinkSensor(Unit unit) {
        dialogBuilder().setTitle(t("sensor.unlink"))
            .setMessage(t("sensor.unlink_confirm", unit.sensorName, unitName(unit)))
            .setNegativeButton(t("common.cancel"), null).setPositiveButton(t("sensor.unlink_action"), (dialog, which) -> {
                TapoSettings.remove(prefs, unit.id).remove(AirconStore.key(unit.id, "sensor.id")).remove(AirconStore.key(unit.id, "sensor.name")).apply();
                unit.diagnostics.record("Tapo H100 · Sensor unlinked");
                unit.sensorReadGeneration++;
                unit.sensorId = null;
                unit.sensorName = null;
                unit.sensorTemperature = Double.NaN;
                unit.readingSensor = false;
                update();
            }).show();
    }

    private void exportLog(Unit unit, int unitNumber) { if (!exporting) chooseLogPrivacy(unit,unitNumber,draft -> exportLog(unit,unitNumber,draft)); }
    private void exportLog(Unit unit, int unitNumber, LogDraft draft) {
        if (exporting) return;
        exporting = true;
        update();
        String filename = getString(R.string.app_name) + "-log-" + unitNumber + "-"
            + LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss")) + ".txt";
        java.util.Map<Diagnostics,String> snapshot=draft.snapshot;
        String report=draft.text;
        io.execute(() -> {
            boolean saved;
            try {
                saveDownload(filename, report);
                saved = true;
            } catch (IOException | RuntimeException error) {
                saved = false;
            }
            boolean success = saved;
            ui.post(() -> {
                if (destroyed) return;
                exporting = false;
                update();
                if (success) {
                    dialogBuilder().setTitle(t("log.saved"))
                        .setMessage(t("log.saved_path") + "\n\n" + filename)
                        .setPositiveButton(t("common.close"), (d,w)->askClearLogs(snapshot)).show();
                } else {
                    Toast.makeText(this, t("log.save_failed"), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void saveDownload(String filename, String text) throws IOException {
        ContentResolver resolver = getContentResolver();
        ContentValues metadata = new ContentValues();
        metadata.put(MediaStore.Downloads.DISPLAY_NAME, filename);
        metadata.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
        metadata.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        metadata.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri file = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, metadata);
        if (file == null) throw new IOException("Downloads niet beschikbaar");
        boolean published = false;
        try {
            try (OutputStream output = resolver.openOutputStream(file)) {
                if (output == null) throw new IOException("Bestand kon niet worden geopend");
                output.write(text.getBytes(StandardCharsets.UTF_8));
            }
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.Downloads.IS_PENDING, 0);
            published = resolver.update(file, complete, null, null) == 1;
            if (!published) throw new IOException("Bestand kon niet worden gepubliceerd");
        } finally {
            if (!published) resolver.delete(file, null, null);
        }
    }

    private void manageUnit(Unit unit) {
        String[] actions = {t("unit.edit"), t("unit.remove")};
        dialogBuilder().setTitle(unitName(unit)).setItems(actions, (dialog, selected) -> {
            if (selected == 0) setup(unit);
            else confirmRemove(unit);
        }).setNegativeButton(t("common.close"), null).show();
    }

    private void confirmRemove(Unit unit) {
        dialogBuilder().setTitle(t("unit.remove"))
            .setMessage(t("unit.remove_confirm", unitName(unit)))
            .setNegativeButton(t("common.cancel"), null)
            .setPositiveButton(t("unit.remove"), (dialog, which) -> {
                unit.client.cancel();
                units.remove(unit.id);
                store.remove(unit.id);
                navigate(OVERVIEW);
            }).show();
    }

    private Unit matchingUnit(Unit current, String address, AirconStore.Connection connection) {
        for (Unit other : units.values()) {
            if (other != current && (other.address.equals(address)
                    || (connection != null && connection.sameModule(store.connection(other.id))))) return other;
        }
        return null;
    }

    private void setup(Unit unit) {
        if (unit != null && LocalAircon.DEMO.equals(unit.address)) {
            EditText name = new EditText(this); name.setText(unit.name);
            dialogBuilder().setTitle(t("common.name")).setView(name).setNegativeButton(t("common.cancel"),null)
                .setPositiveButton(t("common.save"),(d,w)->{String n=name.getText().toString().trim(); if(!n.isEmpty()){store.rename(unit.id,n);unit.name=n;update();}}).show();
            return;
        }
        if (unit != null && (unit.recovering || unit.writing || unit.commands.isPending())) {
            Toast.makeText(this, t("transport.wait"), Toast.LENGTH_SHORT).show();
            return;
        }
        AirconStore.Connection expected = unit == null
            ? new AirconStore.Connection(null, null, null) : store.connection(unit.id);
        LinearLayout form = column();
        form.setPadding(dp(22), dp(6), dp(22), dp(12));
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint(t("common.name"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (unit != null) name.setText(unit.name);
        add(form, name, -1, 50);
        EditText address = new EditText(this);
        address.setSingleLine(true);
        address.setHint(t("unit.local_ip"));
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        if (unit != null) address.setText(unit.address);
        add(form, address, -1, 50);
        TextView discoverButton = button(t("unit.scan"), 15, CARD, TEAL);
        discoverButton.setOnClickListener(v -> showDiscovered(address, unit));
        add(form, discoverButton, -1, 45);
        gap(form, 9);
        add(form, label(t("unit.ip_hint"), 14, false, MUTED), -1, -2);
        gap(form, 14);
        add(form, label(t("transport.title"), 18, true, NAVY), -1, -2);
        if (unit != null) {
            add(form, label(t("transport.active", protocol(expected.scheme)), 14, false, NAVY), -1, -2);
            Long mean = unit.diagnostics.meanStatusMillis(expected.scheme);
            add(form, label(t("transport.average", mean == null ? "—" : t("transport.ms", mean)), 14, false, NAVY), -1, -2);
        }
        android.widget.CheckBox preferHttp = new android.widget.CheckBox(this);
        preferHttp.setText(t("transport.prefer_http"));
        preferHttp.setTextColor(NAVY);
        preferHttp.setChecked(expected.preferHttp);
        add(form, preferHttp, -1, -2);
        add(form, label(t("transport.warning"), 13, false, MUTED), -1, -2);
        gap(form, 8);
        TextView test = button(t("transport.test"), 15, BLUE_CARD, NAVY);
        TextView both = button(t("transport.test_both"), 15, BLUE_CARD, NAVY);
        add(form, test, -1, 44);
        gap(form, 6);
        add(form, both, -1, 44);
        gap(form, 8);
        LinearLayout status = column();
        add(form, status, -1, -2);
        ScrollView formScroll = new ScrollView(this);
        formScroll.addView(form);
        ConnectionCheck[] activeCheck = new ConnectionCheck[1];
        Diagnostics probeLog = unit == null
            ? new Diagnostics(getString(R.string.app_version), "", log -> {}) : unit.diagnostics;
        if (unit == null) probeLog.network(() -> LanScope.describe(this));
        boolean[] savedNew = {false};
        AlertDialog dialog = dialogBuilder().setTitle(t(unit == null ? "unit.add" : "unit.edit"))
            .setView(formScroll).setNegativeButton(t("common.cancel"), null)
            .setPositiveButton(t("common.save"), null).create();
        pairing = true;
        if (unit != null) unit.testing = true;
        dialog.setOnDismissListener(d -> {
            pairing = false;
            if (unit != null) unit.testing = false;
            stopRecoveryDiscovery();
            if (activeCheck[0] != null) activeCheck[0].cancel();
            if (unit == null && !savedNew[0]) discoveryDiagnostics.appendTrace(probeLog.snapshot());
            if (unit != null) updateUnit(unit);
        });
        dialog.show();
        if (unit == null && matchingUnit(null, LocalAircon.DEMO, null) == null) {
            TextView demo = button(t("demo.add"), 16, BLUE_CARD, NAVY);
            demo.setOnClickListener(v -> {
                if (matchingUnit(null, LocalAircon.DEMO, null) != null) return;
                String id = UUID.randomUUID().toString();
                store.save(id, t("demo.name"), LocalAircon.DEMO, new AirconStore.Connection(null,null,null));
                Unit added = loadUnit(id); units.put(id,added); savedNew[0]=true;
                dialog.dismiss(); refresh(added); update();
            });
            demo.setTextColor(Color.WHITE);
            demo.setBackground(touch(BLUE, 13));
            LinearLayout.LayoutParams demoParams = new LinearLayout.LayoutParams(-1, dp(48));
            demoParams.setMargins(0,dp(8),0,dp(8));
            form.addView(demo, 2, demoParams);
        }
        View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        View[] inputs = {save, name, address, discoverButton, preferHttp, test, both};
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        address.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                status.removeAllViews();
            }
            @Override public void afterTextChanged(android.text.Editable value) {}
        });
        preferHttp.setOnCheckedChangeListener((view, checked) -> status.removeAllViews());
        View.OnClickListener action = click -> {
            boolean saving = click == save;
            boolean benchmark = click == both;
            String enteredName = name.getText().toString().trim();
            String ip = address.getText().toString().trim();
            boolean prefer = preferHttp.isChecked();
            status.removeAllViews();
            if (saving && enteredName.isEmpty()) { name.setError(t("unit.name_required")); return; }
            if (!LocalAircon.isPrivateAddress(ip)) { address.setError(t("unit.invalid_ip")); return; }
            if (saving && unit != null && unit.address.equals(ip) && prefer == expected.preferHttp) {
                store.rename(unit.id, enteredName);
                unit.name = enteredName;
                dialog.dismiss();
                return;
            }
            Unit duplicate = matchingUnit(unit, ip, null);
            if (duplicate != null) {
                address.setError(t("unit.duplicate_ip", unitName(duplicate)));
                return;
            }
            for (View input : inputs) input.setEnabled(false);
            addProgress(status, t(benchmark ? "transport.benchmarking" : "unit.verifying"));
            ConnectionCheck check = new ConnectionCheck(ip, operator, expected, probeLog);
            activeCheck[0] = check;
            io.execute(() -> {
                ConnectionCheck.Verified verified = null;
                ConnectionCheck.Benchmark timings = null;
                Exception failure = null;
                try {
                    if (benchmark) timings = check.benchmark(prefer);
                    else verified = check.connect(prefer);
                } catch (Exception problem) {
                    failure = problem;
                }
                ConnectionCheck.Verified result = verified;
                ConnectionCheck.Benchmark measured = timings;
                Exception failed = failure;
                ui.post(() -> {
                    if (destroyed || !dialog.isShowing() || activeCheck[0] != check) return;
                    activeCheck[0] = null;
                    status.removeAllViews();
                    for (View input : inputs) input.setEnabled(true);
                    if (failed != null) {
                        add(status, label(controlError(failed), 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    if (benchmark) {
                        showBenchmark(status, measured);
                        return;
                    }
                    AirconStore.Connection connection = result.client.connection();
                    Unit conflict = matchingUnit(unit, ip, connection);
                    if (conflict != null) {
                        probeLog.record("WF-RAC · Verification rejected · module already paired");
                        address.setError(t("unit.duplicate_module", unitName(conflict)));
                        return;
                    }
                    if (!saving) {
                        add(status, label(t("transport.single", protocol(connection.scheme),
                            result.client.lastStatusMillis()), 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    String id = unit == null ? UUID.randomUUID().toString() : unit.id;
                    store.save(id, enteredName, ip, connection);
                    Unit saved = unit == null ? loadUnit(id) : unit;
                    if (unit != null) {
                        saved.client.cancel();
                        configure(saved, ip, connection);
                    } else {
                        savedNew[0] = true;
                        result.client.keepVerificationLog(saved.diagnostics);
                        saved.diagnostics.statusTiming(connection.scheme, result.client.lastStatusMillis());
                    }
                    saved.name = enteredName;
                    saved.frame = result.frame;
                    saved.lastStatusAt = android.os.SystemClock.elapsedRealtime();
                    saved.client = result.client;
                    rememberAirflow(saved, result.frame);
                    units.put(id, saved);
                    dialog.dismiss();
                    update();
                });
            });
        };
        save.setOnClickListener(action);
        test.setOnClickListener(action);
        both.setOnClickListener(action);
        startDiscovery();
    }

    private String protocol(String scheme) {
        return scheme == null ? "—" : scheme.toUpperCase(java.util.Locale.ROOT);
    }

    private void showBenchmark(LinearLayout status, ConnectionCheck.Benchmark benchmark) {
        showTransportSample(status, "HTTPS", benchmark.https, false);
        showTransportSample(status, "HTTP", benchmark.http, benchmark.httpSkipped);
        if (benchmark.https.count == 3 && benchmark.http.count == 3) {
            long https = benchmark.https.followUpMean(), http = benchmark.http.followUpMean();
            String key = https - http >= Math.max(100, https / 5)
                ? "transport.recommend_faster" : "transport.recommend_https";
            add(status, label(t(key), 14, true, NAVY), -1, -2);
        } else if (benchmark.https.count == 3 && benchmark.http.count == 0) {
            add(status, label(t("transport.recommend_verified"), 14, true, NAVY), -1, -2);
        } else if (benchmark.https.count == 0 && benchmark.https.error instanceof LocalAircon.LinkFailure
                && "transport.unsupported".equals(((LocalAircon.LinkFailure) benchmark.https.error).key)
                && benchmark.http.count == 3) {
            add(status, label(t("transport.recommend_http"), 14, true, NAVY), -1, -2);
        }
    }

    private void showTransportSample(LinearLayout status, String scheme, ConnectionCheck.Sample sample, boolean skipped) {
        String result;
        if (skipped) result = t("transport.skipped");
        else if (sample.count == 0) result = controlError(sample.error);
        else {
            result = t("transport.sample", sample.count, sample.initial,
                sample.count < 2 ? "—" : t("transport.ms", sample.followUpMean()));
            if (sample.error != null) result += "\n" + controlError(sample.error);
        }
        add(status, label(t("transport.result", scheme, result), 14, false, BLUE_LINK), -1, -2);
        gap(status, 6);
    }

    private void showDiscovered(EditText address, Unit current) {
        ArrayList<String> hosts = new ArrayList<>();
        ArrayList<String> choices = new ArrayList<>();
        for (java.util.Map.Entry<String,String> entry : discovered.entrySet()) {
            if (matchingUnit(current, entry.getValue(), null) != null || hosts.contains(entry.getValue())) continue;
            hosts.add(entry.getValue()); choices.add(entry.getValue() + "  ·  " + entry.getKey());
        }
        if (hosts.isEmpty()) { Toast.makeText(this,t("demo.no_new"),Toast.LENGTH_SHORT).show(); return; }
        dialogBuilder().setTitle(t("unit.found"))
            .setItems(choices.toArray(new String[0]), (dialog, selected) -> address.setText(hosts.get(selected)))
            .setNegativeButton(t("common.close"), null).show();
    }

    private void startDiscovery() {
        if (nsd == null || discovery != null) return;
        discovered.clear();
        activeServices.clear();
        resolveQueue.clear();
        discovery = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) {}
            @Override public void onDiscoveryStopped(String type) {}
            @Override public void onStartDiscoveryFailed(String type, int error) {
                ui.post(() -> { if (discovery == this) stopDiscovery(); });
            }
            @Override public void onStopDiscoveryFailed(String type, int error) {}
            @Override public void onServiceFound(NsdServiceInfo service) {
                ui.post(() -> {
                    if (discovery != this || activeServices.containsKey(service.getServiceName())) return;
                    activeServices.put(service.getServiceName(), service);
                    resolveQueue.add(service);
                    resolveNext();
                });
            }
            @Override public void onServiceLost(NsdServiceInfo service) {
                ui.post(() -> {
                    if (discovery != this) return;
                    activeServices.remove(service.getServiceName());
                    String lostName = service.getServiceName();
                    ui.postDelayed(() -> {
                        if (discovery == this && !activeServices.containsKey(lostName)) discovered.remove(lostName);
                    }, 10000);
                });
            }
        };
        try {
            android.net.wifi.WifiManager wifi = getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
            if (wifi != null && android.os.Build.VERSION.SDK_INT <= 33) {
                multicast = wifi.createMulticastLock("iziairco:discovery");
                multicast.setReferenceCounted(false);
                multicast.acquire();
            }
            nsd.discoverServices("_beaver._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            stopDiscovery();
        }
    }

    private void resolveNext() {
        if (resolving || discovery == null || resolveQueue.isEmpty()) return;
        NsdServiceInfo service = resolveQueue.remove();
        if (activeServices.get(service.getServiceName()) != service) {
            resolveNext();
            return;
        }
        resolving = true;
        NsdManager.DiscoveryListener origin = discovery;
        try {
            nsd.resolveService(service, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo info, int error) { finish(null); }
                @Override public void onServiceResolved(NsdServiceInfo info) { finish(info); }
                private void finish(NsdServiceInfo info) {
                    ui.post(() -> {
                        resolving = false;
                        if (discovery == origin && info != null && info.getPort() == 51443
                                && activeServices.get(service.getServiceName()) == service) {
                            InetAddress host = info.getHost();
                            if (host != null && LocalAircon.isPrivateAddress(host.getHostAddress())) {
                                discovered.put(info.getServiceName(), host.getHostAddress());
                            }
                        }
                        resolveNext();
                    });
                }
            });
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            resolving = false;
            resolveNext();
        }
    }

    private void stopDiscovery() {
        if (multicast != null) {
            if (multicast.isHeld()) multicast.release();
            multicast = null;
        }
        if (discovery == null) return;
        NsdManager.DiscoveryListener previous = discovery;
        discovery = null;
        resolveQueue.clear();
        try { nsd.stopServiceDiscovery(previous); }
        catch (IllegalArgumentException | IllegalStateException ignored) {}
    }

    private View powerSwitch(Unit unit) {
        LinearLayout control = row();
        Switch toggle = new Switch(this);
        toggle.setSwitchMinWidth(dp(46));
        toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        toggle.setTrackTintList(new ColorStateList(
            new int[][] {{android.R.attr.state_checked}, {}},
            new int[] {BLUE, 0xFFA7B3C5}));
        toggle.setContentDescription(t("unit.power", unitName(unit)));
        boolean isOn = power(unit);
        toggle.setChecked(isOn);
        toggle.setEnabled(available(unit));
        toggle.setOnCheckedChangeListener((button, checked) -> change(unit, AirconFrame.Field.POWER, checked ? 1 : 0));
        add(control, toggle, 50, -1);
        TextView state = label(unit.frame != null ? (isOn ? t("common.on") : t("common.off")) : "—", 15, true, NAVY);
        state.setPadding(dp(6), 0, 0, 0);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.setOnClickListener(v -> { if (toggle.isEnabled()) toggle.toggle(); });
        add(control, state, -1, -1);
        return control;
    }

    private interface ValueAction { void onValue(int value); }

    private SeekBar slider(int max, int value, boolean enabled, String name, int inset,
                           ValueAction preview, ValueAction commit) {
        SeekBar seek = new SeekBar(this) {
            @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
                if (max == 3) setPadding(w / 8, 0, w / 8, 0);
                super.onSizeChanged(w, h, oldWidth, oldHeight);
            }
        };
        seek.setMax(max);
        seek.setProgress(value);
        seek.setEnabled(enabled);
        seek.setPadding(dp(inset + 8), 0, dp(inset + 8), 0);
        seek.setThumbTintList(ColorStateList.valueOf(BLUE));
        seek.setProgressTintList(ColorStateList.valueOf(BLUE));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(DETAIL_TRACK));
        seek.setContentDescription(name);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                commit.onValue(bar.getProgress());
                if (redrawPending) update();
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                bar.setThumbTintList(ColorStateList.valueOf(BLUE));
                bar.setProgressTintList(ColorStateList.valueOf(BLUE));
                preview.onValue(progress);
                if (!dragging) commit.onValue(progress);
            }
        });
        return seek;
    }

    private void showCommandError(Unit unit) {
        dialogBuilder().setTitle(unitName(unit))
            .setMessage(unit.commandError).setPositiveButton(t("common.close"), null).show();
    }

    private boolean operatingControls(Unit unit) {
        return available(unit) && unit.frame.verifiedStatus && unit.frame.on && power(unit)
            && unit.commands.desired(AirconFrame.Field.POWER) == null;
    }
    private long externalRemaining(Unit unit) {
        return Math.max(unit.client.foreignLockRemaining(), Math.max(0, unit.externalUntil - android.os.SystemClock.elapsedRealtime()));
    }
    private boolean available(Unit unit) { return online(unit) && unit.frame.verifiedStatus && !unit.recovering && !unit.testing && externalRemaining(unit) == 0; }
    private boolean online(Unit unit) { return unit.frame != null && unit.error == null; }
    private boolean power(Unit unit) { return desiredOr(unit, AirconFrame.Field.POWER, unit.frame != null && unit.frame.on ? 1 : 0) == 1; }
    private int mode(Unit unit) { return desiredOr(unit, AirconFrame.Field.MODE, unit.frame == null ? -1 : unit.frame.mode); }
    private int fan(Unit unit) { return desiredOr(unit, AirconFrame.Field.FAN, unit.frame == null ? -1 : unit.frame.fan); }
    private double temperature(Unit unit) {
        Integer desired = unit.commands.desired(AirconFrame.Field.TEMPERATURE);
        return desired != null ? desired : unit.frame == null ? 18 : unit.frame.setpoint;
    }
    private double indoor(Unit unit) {
        if (unit.frame == null) return Double.NaN;
        return Temperatures.indoor(unit.frame.indoor);
    }
    private double outdoor(Unit unit) {
        if (LocalAircon.DEMO.equals(unit.address)) return 6.0;
        if (unit.frame == null) return Double.NaN;
        return Temperatures.outdoor(unit.frame.outdoor);
    }
    private String connectionLabel(Unit unit) {
        if (unit.transientLoss) return t("info.reconnecting");
        if (unit.recovering) return t("unit.recovering");
        if (unit.frame != null && unit.error != null) return t("unit.stale");
        if (unit.busy || unit.error == null) return t("common.connecting");
        return OVERVIEW.equals(page) ? t("common.offline") : unit.error;
    }
    private String modeLabel(int mode) {
        switch (mode) {
            case AirconFrame.COOL: return t("mode.cool");
            case AirconFrame.HEAT: return t("mode.heat");
            case AirconFrame.DRY: return t("mode.dry");
            case 0: return t("mode.auto");
            case 12: return t("mode.fan");
            default: return t("mode.unknown");
        }
    }
    private String format(double temperature) {
        if (!Double.isFinite(temperature)) return "—";
        NumberFormat format = NumberFormat.getNumberInstance(translations.locale());
        format.setMaximumFractionDigits(1);
        return t("temperature.celsius", format.format(temperature));
    }

    private AlertDialog.Builder dialogBuilder() {
        return new AlertDialog.Builder(this) {
            @Override public AlertDialog create() {
                AlertDialog dialog = super.create();
                dialog.setOnShowListener(ignored -> {
                    if (dialog.getWindow() != null) {
                        dialog.getWindow().setBackgroundDrawable(shape(0xFFF3F7FD, 22, 0));
                        dialog.getWindow().getDecorView().setPadding(dp(10),dp(10),dp(10),dp(10));
                    }
                    int titleId = getResources().getIdentifier("alertTitle","id","android");
                    View title = titleId == 0 ? null : dialog.findViewById(titleId);
                    if (title instanceof TextView) ((TextView)title).setTextColor(NAVY);
                    for(int id : new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}) {
                        android.widget.Button b = dialog.getButton(id);
                        if (b == null) continue;
                        boolean primary = id == AlertDialog.BUTTON_POSITIVE;
                        b.setAllCaps(false); b.setTextColor(primary ? Color.WHITE : BLUE_LINK);
                        b.setBackground(primary ? touch(BLUE,13) : shape(Color.WHITE,13,BLUE));
                        b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48)); b.setPadding(dp(12),dp(8),dp(12),dp(8));
                        b.setTranslationY(0);
                        if(b.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                            android.view.ViewGroup.MarginLayoutParams lp=(android.view.ViewGroup.MarginLayoutParams)b.getLayoutParams();
                            lp.height = -2; lp.setMargins(dp(4),dp(8),dp(4),dp(8)); b.setLayoutParams(lp);
                        }
                        if(b.getParent() instanceof android.view.ViewGroup) {
                            android.view.ViewGroup parent=(android.view.ViewGroup)b.getParent();
                            parent.setClipChildren(false); parent.setClipToPadding(false);
                            parent.setPadding(parent.getPaddingLeft(),dp(12),parent.getPaddingRight(),dp(12));
                        }
                    }
                });
                return dialog;
            }
        };
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout row() {
        LinearLayout linear = new LinearLayout(this);
        linear.setGravity(Gravity.CENTER_VERTICAL);
        return linear;
    }
    private LinearLayout column() {
        LinearLayout linear = new LinearLayout(this);
        linear.setOrientation(LinearLayout.VERTICAL);
        return linear;
    }
    private void add(LinearLayout parent, View child, int width, int height) {
        parent.addView(child, new LinearLayout.LayoutParams(width < 0 ? width : dp(width), height < 0 ? height : dp(height)));
    }
    private void gap(LinearLayout parent, int size) { add(parent, new View(this), 1, size); }
    private void weight(LinearLayout parent, View child) { weight(parent, child, -2); }
    private void weight(LinearLayout parent, View child, int height) {
        parent.addView(child, new LinearLayout.LayoutParams(0, height < 0 ? height : dp(height), 1f));
    }
    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }
    private RippleDrawable touch(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x25688CC8), shape(fill, radius, 0),
            shape(Color.WHITE, radius, 0));
    }
    private TextView label(String text, int size, boolean bold, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextLocale(translations.locale());
        label.setTextSize(size);
        label.setIncludeFontPadding(false);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return label;
    }
    private TextView button(String text, int size, int fill, int color) {
        TextView button = label(text, size, true, fill == BLUE ? Color.WHITE : color);
        button.setGravity(Gravity.CENTER);
        button.setBackground(touch(fill, 13));
        button.setFocusable(true);
        return button;
    }

    private final class AirconIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean on;
        AirconIcon(boolean on) { super(MainActivity.this); this.on = on; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth() / 126f, getHeight() / 54f);
            paint.setColor(0x1C223B68);
            canvas.drawRoundRect(2, 15, 123, 51, 9, 9, paint);
            paint.setShader(new LinearGradient(0, 7, 0, 46, 0xFFFBFDFF, 0xFFD7E1EF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(2, 9, 123, 47, 8, 8, paint);
            paint.setShader(null);
            paint.setColor(0xFFA8B7CC);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            canvas.drawRoundRect(2, 9, 123, 47, 8, 8, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF263849);
            canvas.drawRoundRect(8, 38, 117, 44, 3, 3, paint);
            paint.setColor(0xFF728AA3);
            canvas.drawRoundRect(9, 42, 116, 44, 1, 1, paint);
            paint.setColor(on ? BLUE : 0xFFA8B2AB);
            canvas.drawRoundRect(97, 19, 110, 21, 1, 1, paint);
            canvas.restore();
        }
    }
}
