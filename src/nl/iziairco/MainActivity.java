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
import android.graphics.drawable.GradientDrawable;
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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
    private static final int MUTED = Color.rgb(75,94,122), LINE = Color.rgb(208,220,237);
    private static final int[] MODES = {AirconFrame.COOL, AirconFrame.HEAT, AirconFrame.DRY};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final ExecutorService recoveryIo = Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String, Unit> units = new LinkedHashMap<>();
    private final LinkedHashMap<String,String> discovered = new LinkedHashMap<>();
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;
    private MhiDiscoverySession<NsdServiceInfo> nsdSession;
    private final MhiDiscoverySession.ResolveGate<NsdServiceInfo> resolveGate=new MhiDiscoverySession.ResolveGate<>();
    private boolean pairing;
    private BulkAdd activeBulk;
    private String deferredBulkSummary;
    private Runnable deferredOnboarding;
    private volatile long discoveryEpoch;
    private boolean explicitSearch, daikinScan;
    private final java.util.Set<String> daikinHosts=new java.util.HashSet<>();
    private final LinkedHashMap<String,String> brandHosts=new LinkedHashMap<>();
    private long brandHostsGeneration=-1;
    private AlertDialog brandDialog;
    private static final String DETECTED_BRAND="pairing.detected_brand";
    private volatile boolean foreground;
    private android.net.wifi.WifiManager.MulticastLock multicast;
    private android.net.Network verifiedLan;
    private android.net.ConnectivityManager connectivity;
    private volatile long routeGeneration;
    private LanScope localRoute;
    private boolean mobileOnly;
    private org.json.JSONObject lastNetworkContext;
    private final Runnable networkRefresh = this::refreshLocalRoute;
    private final android.net.ConnectivityManager.NetworkCallback networkCallback = networkMonitor();
    private final android.net.ConnectivityManager.NetworkCallback localNetworkCallback = networkMonitor();
    private boolean watchingNetwork, watchingLocalNetworks;

    private android.net.ConnectivityManager.NetworkCallback networkMonitor() {
        return new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network network) { ui.post(networkRefresh); }
            @Override public void onLost(android.net.Network network) { ui.post(networkRefresh); }
            @Override public void onCapabilitiesChanged(android.net.Network network, android.net.NetworkCapabilities caps) {
                ui.post(networkRefresh);
            }
            @Override public void onLinkPropertiesChanged(android.net.Network network, android.net.LinkProperties links) {
                ui.post(networkRefresh);
            }
        };
    }

    private boolean dragging;
    private boolean redrawPending;
    private boolean destroyed;
    private boolean welcomeActive;
    private boolean exporting;
    private static final int LOG_SHARE_REQUEST = 6201;
    private java.util.Map<Diagnostics,String> pendingLogSnapshot;
    private boolean showDirections;
    private static final int DETAIL_TRACK = 0xFFBDCCE1;
    private static final int[] MODE_SELECTED = {0xFFB4CBEF, 0xFFFFC58D, 0xFFBFCDDF};
    private String page = OVERVIEW;
    private long lastInteractionAt;
    private boolean touching;
    private long scrolledAt;
    private int restoreScrollY = -1;
    private final Runnable redrawPage = this::update;
    private AirconStore store;
    private SharedPreferences prefs;
    private Diagnostics tapoDiagnostics, discoveryDiagnostics;
    private Translations translations;
    private long appVersionCode;
    private String pendingLanguage;
    private String operator;
    private ScrollView scroll;
    private LinearLayout content;
    private boolean wideLayout;
    private ScrollView overviewScroll;
    private LinearLayout overviewContent, detailContent;
    private View activeDragCard;
    private DragCards<?> activeDragList;
    private InteractionSounds interactionSounds;
    private int overviewScrollY;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if(!communicationAllowed()) {
                stopDiscovery();
                if(foreground) ui.postDelayed(this,15000L);
                return;
            }
            refreshLocalRoute();
            long now = android.os.SystemClock.elapsedRealtime();
            for (Unit unit : units.values()) {
                // The selected affected HTTPS module stays fresher; other devices poll less often.
                // A per-installation jitter reduces synchronized requests without coordinating across phones.
                long interval=pollInterval(unit);
                // IZ-045: an unattended client lengthens only its own local 429 backoff for this unit.
                if(!LocalAircon.DEMO.equals(unit.address))
                    unit.client.idleObserver(PollPolicy.idle(now,lastInteractionAt)
                        && !PollPolicy.recentCommand(now,unit.lastCommandAt));
                long cooling=rateLimitRemaining(unit);
                if(cooling>0) {
                    // Do not advance to another polling interval merely because a cooldown blocks a read.
                    unit.nextPollAt=Math.max(unit.nextPollAt,PollPolicy.deadline(now,cooling));
                } else if(now>=unit.nextPollAt) {
                    unit.nextPollAt=PollPolicy.deadline(now,interval);
                    if(PollPolicy.statusDue(now,unit.lastStatusAt,interval,unit.rateLimitRetryAt!=0)) refresh(unit);
                    else unit.nextPollAt=PollPolicy.deadline(unit.lastStatusAt,interval);
                }
                boolean limited=cooling>0 || unit.rateLimitRetryAt!=0;
                if(limited) unit.usage.breakObservation();
                if((limited || unit.cooldownShown) && (wideLayout || OVERVIEW.equals(page) || unit.id.equals(page))) updateUnit(unit);
                unit.cooldownShown=limited;
                boolean externallyLocked=externalRemaining(unit)>0;
                if (externallyLocked != unit.externalLockShown) updateUnit(unit);
                unit.externalLockShown=externallyLocked;
            }
            if(foreground) ui.postDelayed(this,5000L);
        }
    };

    private static final class Unit {
        final String id;
        String name, address, error, commandError;
        Unit(String id) { this.id = id; }
        LocalAircon client;
        Diagnostics diagnostics;
        boolean busy, writing, testing;
        boolean routeConfirmed;
        final java.util.EnumMap<AirconFrame.Field,Integer> ownChanges = new java.util.EnumMap<>(AirconFrame.Field.class);
        boolean verifyingCommand;
        ConnectionFeedback.Command commandFeedback;
        String entrustMessage;
        boolean recovering;
        int reachabilityFailures, recoveryAttempts;
        long nextRecovery, lastCommandAt;
        android.net.Network recoveryLan;
        final CommandBuffer commands = new CommandBuffer();
        Runnable commandFlush;
        int horizontal = -1;
        String sensorId, sensorName;
        double sensorTemperature = Double.NaN, sensorHumidity = Double.NaN;
        boolean readingSensor, sensorStale;
        int sensorReadGeneration;
        AirconFrame frame;
        Boolean lastEntrust, lastOutdoorQuiet;
        boolean quietStatusStale;
        long quietObservedAt;
        // IZ-012: a SILENT write that was sent but never verified (e.g. app paused) stays visible as unconfirmed.
        Boolean pendingQuiet;
        long pendingQuietAt;
        String airflowProfile;
        long lastStatusAt, nextPollAt, lastUserInputAt, externalUntil, retryAfter, lastOwnCommand, externalNoticeUntil;
        Integer lastFault;
        boolean transientLoss, cooldownShown, externalLockShown;
        long rateLimitRetryAt;
        final UsageToday usage = new UsageToday();
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("airco", MODE_PRIVATE);
        // One-way cleanup of retired updater state; no update checks or network requests.
        prefs.edit().remove("update.file").remove("update.code").remove("update.digest")
            .remove("update.check_at").remove("update.retry_at").remove("update.later").apply();
        java.io.File retiredCache = new java.io.File(getCacheDir(), "official-update");
        java.io.File[] retiredFiles = retiredCache.listFiles();
        if (retiredFiles != null) {
            for (java.io.File file : retiredFiles)
                if (file.getName().matches("iziairco-[0-9]+\\.apk")) file.delete();
            retiredCache.delete();
        }
        try { appVersionCode = getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); }
        catch (android.content.pm.PackageManager.NameNotFoundException failure) { throw new IllegalStateException(failure); }
        tapoDiagnostics = new Diagnostics(getString(R.string.app_version), prefs.getString("diagnostics.tapo", ""),
            log -> prefs.edit().putString("diagnostics.tapo", log).apply());
        discoveryDiagnostics = new Diagnostics(getString(R.string.app_version), prefs.getString("diagnostics.wfrac", ""),
            log -> prefs.edit().putString("diagnostics.wfrac", log).apply());
        tapoDiagnostics.networkSnapshot(address -> NetworkDiagnostics.capture(this, address));
        discoveryDiagnostics.networkSnapshot(address -> NetworkDiagnostics.capture(this, address));
        String[] languageFiles;
        try { languageFiles = getAssets().list("languages"); }
        catch (IOException error) { languageFiles = new String[0]; }
        translations = new Translations(languageFiles == null ? new String[0] : languageFiles,
            name -> getAssets().open("languages/" + name), prefs.getString("app.language", "en"));
        pendingLanguage = saved == null ? translations.selected().code
            : saved.getString("pending.language", translations.selected().code);
        try { interactionSounds = new InteractionSounds(this); } catch (RuntimeException unavailable) { /* optional sound */ }
        operator = prefs.getString("operator", null);
        if (operator == null) {
            operator = UUID.randomUUID().toString();
            prefs.edit().putString("operator", operator).apply();
        }
        nsd = getSystemService(NsdManager.class);
        connectivity = getSystemService(android.net.ConnectivityManager.class);
        localRoute = LanScope.current(this);
        mobileOnly = LanScope.mobileOnly(this);
        lastNetworkContext = discoveryDiagnostics.networkContext(null);
        discoveryDiagnostics.record("INTERNET · " + lastNetworkContext.optString("internetStatus", "UNKNOWN"));
        if (connectivity != null) {
            try {
                connectivity.registerDefaultNetworkCallback(networkCallback);
                watchingNetwork = true;
                android.net.NetworkRequest local = new android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
                connectivity.registerNetworkCallback(local, localNetworkCallback);
                watchingLocalNetworks = true;
            } catch (SecurityException unavailable) {
                // The foreground poll still checks whether Android permits local access.
            }
        }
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
        if (saved == null) showWelcome(); else draw(false);
        Unit selected = units.get(page);
        if (selected != null) readSensor(selected);
    }

    // API35+ enforces edge-to-edge. Keep artwork behind the status bar while
    // reserving the navigation/cutout safe area for interactive content.
    private int safeTop(android.view.WindowInsets insets) {
        if(android.os.Build.VERSION.SDK_INT>=30)
            return insets.getInsets(android.view.WindowInsets.Type.systemBars()
                | android.view.WindowInsets.Type.displayCutout()).top;
        return insets.getSystemWindowInsetTop();
    }

    private void installSafeInsets(View screen) {
        if (android.os.Build.VERSION.SDK_INT < 35) return;
        screen.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets safe=insets.getInsets(
                android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(safe.left,0,safe.right,safe.bottom);
            return insets;
        });
        screen.requestApplyInsets();
    }

    private void applyEdgeToEdgeBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(0xFFD3EBFF);
    }

    private void showWelcome() {
        welcomeActive = true;
        applyEdgeToEdgeBars();
        FrameLayout screen = new FrameLayout(this);
        SplashArtwork artwork = new SplashArtwork(this);
        screen.addView(artwork, new FrameLayout.LayoutParams(-1,-1));
        FrameLayout glass = new FrameLayout(this);
        glass.setBackground(artwork.glassBackground(glass,dp(32)));
        glass.setElevation(dp(2));
        glass.setOutlineAmbientShadowColor(0xFF529BDA);
        glass.setOutlineSpotShadowColor(0xFF438CCB);
        glass.setPadding(dp(20),dp(38),dp(20),dp(38));
        TextView greeting = label(t(StartupGreeting.key(java.time.LocalTime.now().getHour())).replaceAll("[!,。！、]+$",""),28,true,Color.BLACK);
        greeting.setGravity(Gravity.CENTER);
        greeting.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        glass.addView(greeting,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        FrameLayout.LayoutParams centered = new FrameLayout.LayoutParams(dp(Math.min(360,Math.max(180,availableWidthDp()-48))),-2,Gravity.CENTER);
        glass.setAlpha(0f);
        screen.addView(glass,centered);
        setContentView(screen);
            installSafeInsets(screen);
        ui.postDelayed(() -> {
            if (destroyed || !welcomeActive) return;
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) glass.animate().alpha(1f).setDuration(1000L).start();
            else glass.setAlpha(1f);
        },500L);
        ui.postDelayed(() -> {
            if (destroyed || !welcomeActive) return;
            welcomeActive = false;
            glass.animate().cancel();
            draw(false);
        },4500L);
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
        unit.diagnostics.networkSnapshot(address -> NetworkDiagnostics.capture(this, address));
        configure(unit, store.get(id, "address"), store.connection(id));
        return unit;
    }

    private String unitName(Unit unit) { return unit.name == null ? t("unit.unnamed") : unit.name; }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("destination", page);
        state.putString("pending.language", pendingLanguage);
        super.onSaveInstanceState(state);
    }

    // Gate every local command and poll on the actual interactive foreground state.
    private boolean communicationAllowed() {
        if(!foreground || destroyed) return false;
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        android.app.KeyguardManager keyguard=getSystemService(android.app.KeyguardManager.class);
        return LifecyclePolicy.allows(foreground,power!=null && power.isInteractive(),keyguard!=null && !keyguard.isKeyguardLocked());
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        lastInteractionAt = android.os.SystemClock.elapsedRealtime();
        if (deferredBulkSummary != null) {
            Toast.makeText(this, deferredBulkSummary, Toast.LENGTH_LONG).show();
            deferredBulkSummary = null;
        }
        if (deferredOnboarding != null) {
            Runnable ask = deferredOnboarding;
            deferredOnboarding = null;
            ask.run();
        }
        discoveryDiagnostics.record("APP_RESUMED · polling enabled");
        ui.removeCallbacks(poll);
        ui.post(poll);
        if (!welcomeActive) {
            if(content!=null) update();
        }
        if(communicationAllowed()) for(Unit unit:units.values())
            if(LocalAircon.DEMO.equals(unit.address)) readSensor(unit);
    }

    // Invalidate route and sensor generations before outstanding callbacks can publish stale results.
    @Override protected void onPause() {
        cancelCardDrag();
        foreground = false;
        routeGeneration++;
        if (activeBulk != null) activeBulk.finish();
        verifiedLan=null;
        stopDiscovery();
        discoveryDiagnostics.record("APP_PAUSED · polling/discovery stopped · queued commands discarded");
        for (Unit unit : units.values()) {
            unit.usage.breakObservation();
            clearPending(unit);
            unit.sensorReadGeneration++;
            unit.readingSensor=false;
            unit.sensorStale=unit.sensorId!=null;
            if(LocalAircon.DEMO.equals(unit.address)) continue;
            if(unit.busy || unit.writing || unit.recovering) {
                unit.client.cancel();
                unit.client=new LocalAircon(unit.address,operator,store.connection(unit.id),unit.diagnostics);
            }
            unit.busy=unit.writing=unit.recovering=unit.verifyingCommand=false;
            unit.routeConfirmed=false;
            unit.lastStatusAt=0;
            unit.nextPollAt=0;
        }
        ui.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        routeGeneration++;
        if (activeBulk != null) activeBulk.finish();
        if (watchingNetwork) connectivity.unregisterNetworkCallback(networkCallback);
        if (watchingLocalNetworks) connectivity.unregisterNetworkCallback(localNetworkCallback);
        if (interactionSounds != null) interactionSounds.close();
        stopDiscovery();
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
        recoveryIo.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (wideLayout && units.containsKey(page)) super.onBackPressed();
        else if (!OVERVIEW.equals(page)) navigate(OVERVIEW);
        else super.onBackPressed();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        cancelCardDrag();
        touching = false;
        draw(false);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == LOG_SHARE_REQUEST && pendingLogSnapshot != null) {
            java.util.Map<Diagnostics,String> snapshot = pendingLogSnapshot; pendingLogSnapshot = null;
            askClearLogs(snapshot);
        }
    }


    private void configure(Unit unit, String address, AirconStore.Connection connection) {
        unit.address = address;
        unit.retryAfter = unit.externalUntil = unit.rateLimitRetryAt = 0;
        unit.transientLoss = unit.cooldownShown = unit.externalLockShown = false;
        unit.usage.breakObservation();
        unit.frame = null;
        unit.ownChanges.clear();
        unit.lastStatusAt = 0;
        unit.nextPollAt=0;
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
        unit.lastOutdoorQuiet = null;
        unit.quietObservedAt = 0;
        unit.pendingQuiet = null;
        unit.pendingQuietAt = 0;
        unit.quietStatusStale = true;
        unit.airflowProfile = null;
        unit.horizontal = -1;
        unit.routeConfirmed = false;
        unit.client = new LocalAircon(address, operator, connection, unit.diagnostics);
    }

    private boolean routeAllows(Unit unit) {
        return LocalAircon.DEMO.equals(unit.address) || localRoute != null && localRoute.contains(unit.address);
    }

    private boolean routeCurrent(LanScope route, long generation, String address) {
        return communicationAllowed() && route != null && LifecyclePolicy.sameEpoch(routeGeneration,generation)
            && LanScope.same(route, LanScope.current(this)) && route.contains(address);
    }

    private LocalAircon.ConnectionFactory boundRoute(LanScope route, long generation) {
        return url -> {
            if (!routeCurrent(route, generation, url.getHost())) throw new java.net.NoRouteToHostException();
            return route.open(url);
        };
    }

    private String noRouteMessage() {
        org.json.JSONObject state=lastNetworkContext;
        if(state!=null && "ACTIVE".equals(state.optString("vpnStatus"))) return t("rc4.vpn_lan");
        if(state!=null && "AVAILABLE".equals(state.optString("wifiStatus"))) return t("rc4.wifi_lan");
        if(state==null || "UNKNOWN".equals(state.optString("wifiStatus","UNKNOWN"))) return t("rc4.lan_unknown");
        return t(mobileOnly ? "rc3.mobile" : "rc3.no_lan");
    }

    private void refreshLocalRoute() {
        if (destroyed) return;
        LanScope next = LanScope.current(this);
        boolean mobile = LanScope.mobileOnly(this);
        boolean sameRoute = LanScope.same(localRoute, next);
        org.json.JSONObject previous = lastNetworkContext;
        org.json.JSONObject current = discoveryDiagnostics.networkContext(null);
        lastNetworkContext = current;
        boolean networkChanged=!sameRoute;
        for(String field:new String[]{"networkType","localNetworkType","internetStatus","vpnStatus","wifiStatus","defaultTransports","lanRouteStatus"})
            networkChanged |= !previous.optString(field).equals(current.optString(field));
        if (networkChanged) {
            org.json.JSONObject transition = Diagnostics.event("NETWORK_TRANSITION", "INFO");
            Diagnostics.put(transition, "networkStart", previous);
            Diagnostics.put(transition, "networkEnd", current);
            discoveryDiagnostics.structured(transition, false);
        }
        if (sameRoute) {
            if (mobileOnly != mobile || networkChanged) {
                mobileOnly = mobile;
                if (content != null && !SETTINGS.equals(page) && !DONATIONS.equals(page)) draw(true);
            }
            return;
        }
        localRoute = next;
        mobileOnly = mobile;
        routeGeneration++;
        if (activeBulk != null) activeBulk.finish();
        verifiedLan = null;
        stopDiscovery();
        discovered.clear();daikinHosts.clear();brandHosts.clear();brandHostsGeneration=-1;
        discoveryDiagnostics.record(next == null ? "LAN · Local requests paused" : "LAN · Route changed; fresh status required");
        for (Unit unit : units.values()) {
            unit.sensorReadGeneration++;
            unit.readingSensor = false;
            unit.sensorStale = unit.sensorId != null;
            if (LocalAircon.DEMO.equals(unit.address)) continue;
            unit.client.cancel();
            unit.client = new LocalAircon(unit.address, operator, store.connection(unit.id), unit.diagnostics);
            if (unit.commands.isPending()) unit.diagnostics.record("WF-RAC · Network changed · buffered commands discarded");
            clearPending(unit);
            unit.busy = unit.writing = unit.recovering = unit.verifyingCommand = unit.transientLoss = false;
            unit.routeConfirmed = false;
            unit.lastStatusAt = unit.nextPollAt = unit.retryAfter = unit.nextRecovery = unit.externalNoticeUntil = unit.externalUntil = 0;
            unit.ownChanges.clear();
            unit.reachabilityFailures = unit.recoveryAttempts = 0;
            unit.error = unit.commandError = unit.entrustMessage = null;
            unit.usage.breakObservation();
        }
        if (content != null && !SETTINGS.equals(page) && !DONATIONS.equals(page)) update();
        if (communicationAllowed() && localRoute != null) {
            for (Unit unit : units.values()) {
                refresh(unit);
                readSensor(unit);
            }
        }
    }

    private void showRouteBanner() {
        Unit selected = units.get(page);
        if (selected != null ? routeAllows(selected) : units.isEmpty() ? localRoute!=null && !localRoute.vpnExcludedRoute()
                : units.values().stream().allMatch(this::routeAllows)) return;
        LinearLayout banner = compactCard();
        add(banner, new Rc2Artwork(this, "info", BLUE_LINK), 21, 21);
        add(banner, new View(this), 8, 1);
        weight(banner, label(noRouteMessage(), 14, false, NAVY));
        add(content, banner, -1, -2);
        // Keep one inline status on the screen. No toast or per-unit error dialog.
        gap(content, 10);
    }

    private long pollInterval(Unit unit) {
        boolean sensitive=unit.client.profile().startsWith("WF-RAC-HTTPS · wifi 33 · MCU 222");
        long now=android.os.SystemClock.elapsedRealtime();
        return PollPolicy.interval(sensitive,unit.id.equals(page),PollPolicy.recentCommand(now,unit.lastCommandAt),
            PollPolicy.idle(now,lastInteractionAt),operator,unit.id);
    }

    // IZ-045: renewed activity after an idle period returns at once to the active cadence.
    // Only the schedule is advanced; statusDue and existing cooldowns still decide whether a read is sent.
    private void noteInteraction() {
        long now=android.os.SystemClock.elapsedRealtime();
        boolean wasIdle=PollPolicy.idle(now,lastInteractionAt);
        lastInteractionAt=now;
        if(!wasIdle) return;
        for(Unit unit:units.values()) {
            if(!LocalAircon.DEMO.equals(unit.address)) unit.client.idleObserver(false);
            unit.nextPollAt=Math.min(unit.nextPollAt,now);
        }
        if(foreground) { ui.removeCallbacks(poll); ui.post(poll); }
    }

    private void refresh(Unit unit) {
        if (!communicationAllowed() || !routeAllows(unit)) return;
        if (!LocalAircon.DEMO.equals(unit.address) && !store.connection(unit.id).identified()) {
            if (unit.error == null) { unit.error = t("rc3.verify_pairing"); updateUnit(unit); }
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < unit.retryAfter || !PollPolicy.refreshAllowed(now,unit.rateLimitRetryAt,unit.client.cooldownRemaining())) return;
        if (!unit.testing && !unit.busy && !unit.recovering
                && (!unit.commands.hasQueued() || !online(unit))) submit(unit, null);
    }

    private void recoverAddress(Unit unit) {
        if(unit.client.isDaikin()) {unit.retryAfter=android.os.SystemClock.elapsedRealtime()+30000;return;}
        AirconStore.Connection saved = store.connection(unit.id);
        if (!communicationAllowed() || unit.testing || unit.recovering || !saved.identified() || saved.scheme == null
                || ("https".equals(saved.scheme) && saved.pin == null)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < unit.nextRecovery) return;
        LanScope lan = LanScope.current(this);
        if (lan == null || lan.vpnExcludedRoute()) {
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
        long generation = routeGeneration;
        String oldAddress = unit.address;
        startDiscovery();
        ui.postDelayed(() -> {
            if (destroyed || units.get(unit.id) != unit || unit.client != previous) {
                stopRecoveryDiscovery();
                return;
            }
            if (!communicationAllowed() || routeGeneration!=generation || !sameLan(lan)) {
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
                    if (!communicationAllowed() || routeGeneration!=generation || active == null || !active.network.equals(lan.network)
                            || Thread.currentThread().isInterrupted() || previous.throttled()) break;
                    if (!active.contains(host)) continue;
                    unit.diagnostics.record("WF-RAC · Recovery candidate found · "
                        + (hosts.contains(host) ? "mDNS" : "nearby address"));
                    ConnectionCheck check = new ConnectionCheck(host, operator, saved, unit.diagnostics,
                        boundRoute(lan, generation),true,()->routeCurrent(lan,generation,host));
                    try {
                        ConnectionCheck.Verified result = check.connect(saved.preferHttp);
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
        return LanScope.same(original, current);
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
            if (communicationAllowed() && candidate != null && current != null && LanScope.same(current,lan)
                    && current.contains(address) && matchingUnit(unit, address, candidate.connection()) == null
                    && store.relocate(unit.id, unit.address, address, candidate.connection())) {
                previous.cancel();
                unit.address = address;
                unit.error = null;
                unit.reachabilityFailures = unit.recoveryAttempts = 0;
                unit.nextRecovery = 0;
                unit.horizontal = -1;
                unit.client = candidate;
                unit.routeConfirmed = true;
                unit.frame = status;
                if (!status.on) unit.commands.discardSettings();
                rememberAirflow(unit, status);
                unit.lastStatusAt = android.os.SystemClock.elapsedRealtime();
                verifiedLan = lan.network;
                unit.diagnostics.record("WF-RAC · Identity verified · IP changed · status refreshed");
                sendPending(unit);
            } else {
                unit.diagnostics.record("WF-RAC · IP recovery unsuccessful");
                org.json.JSONObject event = Diagnostics.event("IP_RECOVERY_FAILED", "WARN");
                Diagnostics.put(event, "networkEnd", unit.diagnostics.networkContext(unit.address));
                unit.diagnostics.structured(event, false);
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
        if(unit.client.isDaikin()){
            if(field==AirconFrame.Field.TEMPERATURE&&!unit.frame.temperatureSupported)return;
            if(field==AirconFrame.Field.FAN&&!unit.frame.fanSupported)return;
            if(field!=AirconFrame.Field.POWER&&field!=AirconFrame.Field.MODE&&field!=AirconFrame.Field.TEMPERATURE&&field!=AirconFrame.Field.FAN)return;
        }
        if (field == AirconFrame.Field.TEMPERATURE && !TemperatureLimits.valid(value)) return;
        if (field != AirconFrame.Field.POWER && !operatingControls(unit)) return;
        if (field == AirconFrame.Field.FAN && mode(unit) == AirconFrame.DRY) return;
        if (field == AirconFrame.Field.POWER && value == 0) unit.commands.discardSettings();
        unit.commandError = null;
        if (field == AirconFrame.Field.ENTRUST || field == AirconFrame.Field.VERTICAL
                || field == AirconFrame.Field.HORIZONTAL) unit.entrustMessage = null;
        long now = android.os.SystemClock.elapsedRealtime();
        unit.lastUserInputAt=now;
        unit.diagnostics.record("WF-RAC · User changed desired state · " + field + "=" + value);
        boolean queued = unit.commands.request(field, value, confirmedValue(unit, field), now);
        unit.diagnostics.record("WF-RAC · " + (queued ? "Command buffered" : "Unchanged command cancelled") + " · " + field);
        sendPending(unit);
        updateUnit(unit);
    }

    private void sendPending(Unit unit) {
        if (!communicationAllowed()) { clearPending(unit); return; }
        if (unit.commandFlush != null) ui.removeCallbacks(unit.commandFlush);
        unit.commandFlush = null;
        if (!routeAllows(unit) || externalRemaining(unit) > 0) { clearPending(unit); return; }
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
        unit.lastCommandAt = android.os.SystemClock.elapsedRealtime();
        Integer quietRequest = batch.settings.get(AirconFrame.Field.SILENT);
        if (quietRequest != null) setPendingQuiet(unit, quietRequest == 1);
        submit(unit, batch);
    }

    private void clearPending(Unit unit) {
        if (unit.commandFlush != null) ui.removeCallbacks(unit.commandFlush);
        unit.commandFlush = null;
        unit.commands.clear();
    }

    // Capture the route, client and generation together; reject results from a superseded connection.
    private void submit(Unit unit, CommandBuffer.Batch batch) {
        if (!communicationAllowed() || !routeAllows(unit)) return;
        LocalAircon client = unit.client;
        client.requestOrigin(batch==null?"STATUS_REFRESH":"USER_COMMAND");
        LanScope before = localRoute;
        long generation = routeGeneration;
        if (!LocalAircon.DEMO.equals(unit.address)) {
            String address = unit.address;
            client.lanNetwork(boundRoute(before, generation), () -> routeCurrent(before, generation, address));
        }
        unit.busy = true;
        unit.writing = batch != null;
        ConnectionFeedback.Command feedback = batch == null ? null : new ConnectionFeedback.Command();
        unit.commandFeedback = feedback;
        long dispatchTime = android.os.SystemClock.elapsedRealtime();
        if (dispatchTime - unit.lastOwnCommand > 120000) unit.ownChanges.clear();
        // Only previously attempted, still unconfirmed targets can explain a fresh
        // preflight change. The new, unsent batch is never an explanation.
        ExternalPriority.Context external = new ExternalPriority.Context(unit.frame, unit.ownChanges);
        if (unit.writing) {
            if(unit.lastUserInputAt>0) unit.diagnostics.record("WF-RAC · Latest input to dispatch · "
                +Math.max(0,android.os.SystemClock.elapsedRealtime()-unit.lastUserInputAt)+" ms");
            updateUnit(unit);
        }
        io.execute(() -> {
            AirconFrame next = null;
            Exception failure = null;
            try {
                next = batch == null ? client.read() : client.apply(batch.settings, () -> ui.post(() -> {
                    if (!destroyed && units.get(unit.id) == unit && unit.client == client) {
                        unit.verifyingCommand = true;
                        updateUnit(unit);
                    }
                }), batch::retryCurrent, feedback, external);
            } catch (Exception problem) {
                if (problem instanceof ExternalPriority.Preempted) next = ((ExternalPriority.Preempted) problem).observation;
                else if (problem instanceof LocalAircon.Unconfirmed) next = ((LocalAircon.Unconfirmed) problem).lastStatus;
                else if (feedback != null && (problem instanceof LocalAircon.LinkFailure
                        || problem instanceof LocalAircon.WriteLocked)) next = feedback.rejectedObservation();
                failure = problem;
            }
            AirconFrame result = next;
            AirconStore.Connection connection = client.connection();
            Exception reported = failure;
            boolean preempted = reported instanceof ExternalPriority.Preempted;
            // An explicit guard can reject a command after successfully reading a
            // verified frame. Its status and command outcome are independent.
            boolean freshRejected = reported != null && feedback != null && result != null
                && result == feedback.rejectedObservation();
            // Only status processing treats the explicit fresh guard as successful.
            // showCommandOutcome still receives the original rejection.
            Exception problem = preempted || freshRejected ? null : reported;
            boolean currentObservation = result != null && result.verifiedStatus && problem == null;
            ui.post(() -> {
                if (destroyed || units.get(unit.id) != unit || unit.client != client) return;
                if (!LocalAircon.DEMO.equals(unit.address) && !routeCurrent(before, generation, unit.address)) {
                    refreshLocalRoute();
                    unit.busy = unit.writing = unit.verifyingCommand = false;
                    clearPending(unit);
                    updateUnit(unit);
                    return;
                }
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
                boolean previousConfirmed=unit.routeConfirmed;
                AirconFrame previous = unit.frame;
                boolean quietWasStale = unit.quietStatusStale;
                boolean lost = LocalAircon.lostEndpoint(problem);
                boolean readTimeout = problem instanceof java.net.SocketTimeoutException;
                boolean invalidReply = problem instanceof LocalAircon.InvalidResponse;
                boolean differentDevice = problem instanceof LocalAircon.LinkFailure
                    && "unit.changed_device".equals(((LocalAircon.LinkFailure) problem).key);
                java.util.EnumMap<AirconFrame.Field,Integer> attempted = new java.util.EnumMap<>(AirconFrame.Field.class);
                attempted.putAll(external.priorWrites);
                if (batch != null && feedback.attempted()) attempted.putAll(batch.settings);
                java.util.EnumSet<AirconFrame.Field> externalFields = preempted
                    ? ((ExternalPriority.Preempted) reported).fields
                    : ExternalPriority.unexplained(external.baseline, result, attempted);
                boolean externalChange = !LocalAircon.DEMO.equals(unit.address) && !externalFields.isEmpty();
                if (batch != null) unit.commands.complete(batch);
                if (externalChange) {
                    // This unit is serialised by busy; no queued work can run until
                    // this result is handled. Clear the stale intents before redraw/sendPending.
                    clearPending(unit);
                    unit.ownChanges.clear();
                    unit.entrustMessage = null;
                    unit.externalNoticeUntil = android.os.SystemClock.elapsedRealtime() + 8000;
                    unit.diagnostics.record("WF-RAC · Settings changed externally (inferred) · " + externalFields
                        + " · stale pending intents discarded");
                    ui.postDelayed(() -> { if (!destroyed && units.get(unit.id) == unit) updateUnit(unit); }, 8100);
                } else {
                    if (batch != null && feedback.attempted() && problem != null) {
                        unit.lastOwnCommand = android.os.SystemClock.elapsedRealtime();
                        unit.ownChanges.putAll(batch.settings);
                    }
                    unit.ownChanges.entrySet().removeIf(entry ->
                        ExternalPriority.matches(result, entry.getKey(), entry.getValue()));
                }
                if (batch != null && batch.settings.containsKey(AirconFrame.Field.SILENT)
                        && feedback != null && !feedback.attempted() && unit.pendingQuiet != null
                        && Boolean.valueOf(batch.settings.get(AirconFrame.Field.SILENT) == 1).equals(unit.pendingQuiet))
                    setPendingQuiet(unit, null);
                if (batch != null) showCommandOutcome(unit, batch, reported, result, feedback);
                if (problem != null) {
                    unit.usage.breakObservation();
                    unit.routeConfirmed = false;
                    unit.error = batch != null && feedback.attempted()
                        && !(problem instanceof LocalAircon.DeviceError || problem instanceof LocalAircon.LinkFailure
                            || problem instanceof LocalAircon.RateLimited || problem instanceof LocalAircon.WriteLocked
                            || LocalAircon.lostEndpoint(problem))
                        ? t("command.uncertain")
                        : batch != null && invalidReply ? t("command.invalid_reply") : controlError(problem);
                    // An unconfirmed reply can carry a last observation, never a new current status.
                    if (result != null) unit.frame = result;
                    unit.transientLoss = false;
                } else unit.error = null;
                if (currentObservation) {
                    unit.routeConfirmed = true;
                    unit.reachabilityFailures = unit.recoveryAttempts = 0;
                    unit.retryAfter = 0;
                    unit.transientLoss = false;
                    unit.nextRecovery = 0;
                    LanScope after = LanScope.current(this);
                    if (connection.identified() && before != null && after != null
                            && before.network.equals(after.network) && after.contains(unit.address)) {
                        boolean newVerification = !after.network.equals(verifiedLan);
                        verifiedLan = after.network;
                        if (newVerification) {
                            for (Unit linked : units.values()) readSensor(linked);
                        }
                    }
                    unit.frame = result;
                    if (!result.on) unit.commands.discardSettings();
                    rememberAirflow(unit, result);
                    // Current verified state takes precedence over an earlier command outcome.
                    // Keep the outcome for the current ENTRUST request, not unrelated later reads.
                    if (batch == null && result.verifiedStatus && result.entrust != null
                            && unit.commands.desired(AirconFrame.Field.ENTRUST) == null) {
                        unit.entrustMessage = null;
                    }
                    unit.lastStatusAt = android.os.SystemClock.elapsedRealtime();
                    unit.nextPollAt=PollPolicy.deadline(unit.lastStatusAt,pollInterval(unit));
                    if (batch != null && !preempted && !freshRejected && problem == null && batch.settings.containsKey(AirconFrame.Field.HORIZONTAL)) {
                        unit.horizontal = batch.settings.get(AirconFrame.Field.HORIZONTAL);
                    }
                }
                // A verification read can receive 429 but report an Unconfirmed command.
                // Keep that outcome while treating the shared transport cooldown as authoritative.
                long cooling = client.cooldownRemaining();
                if(problem instanceof LocalAircon.RateLimited
                        || problem instanceof LocalAircon.Unconfirmed && problem.getCause() instanceof LocalAircon.RateLimited
                        || cooling>0) {
                    long delay=client.isDaikin()?PollPolicy.afterLimit(cooling,operator,unit.id):Math.max(1000L,cooling);
                    unit.rateLimitRetryAt=PollPolicy.deadline(android.os.SystemClock.elapsedRealtime(),delay);
                    unit.nextPollAt=unit.rateLimitRetryAt;
                    clearPending(unit);
                    unit.routeConfirmed=false;
                    unit.usage.breakObservation();
                    unit.error=t("unit.rate_limited");
                } else unit.rateLimitRetryAt=0;
                if (differentDevice) {
                    unit.routeConfirmed = false;
                    unit.retryAfter = android.os.SystemClock.elapsedRealtime() + 120000;
                    recoverAddress(unit);
                } else if (cooling==0 && (lost || readTimeout || invalidReply)) {
                    // IZ-024: one bounded read-only retry after 10 s; an invalid reply never triggers address recovery.
                    if (++unit.reachabilityFailures >= 2) { unit.transientLoss = false; if (lost) recoverAddress(unit); }
                    else {
                        unit.transientLoss = true;
                        unit.retryAfter = android.os.SystemClock.elapsedRealtime() + 10000;
                        unit.error = t(!invalidReply ? "info.reconnecting"
                            : batch != null ? "command.invalid_reply" : "unit.invalid_response");
                        clearPending(unit);
                        ui.postDelayed(() -> { if (!destroyed && foreground && units.get(unit.id) == unit) refresh(unit); }, 10000);
                    }
                }
                if (!LocalAircon.DEMO.equals(unit.address)) {
                    String origin = batch == null ? "STATUS_REFRESH" : "USER_COMMAND";
                    if (result != null)
                        unit.diagnostics.state(Diagnostics.StateStage.APPLIED, result, origin,
                            preempted ? "EXTERNAL_PREEMPTION_APPLIED" : freshRejected ? "GUARD_OBSERVATION_APPLIED"
                                : currentObservation ? "RESULT_APPLIED" : "LAST_KNOWN_APPLIED",
                            null, online(unit), unit.commands.isPending());
                    else if (batch != null && problem != null) {
                        org.json.JSONObject event = Diagnostics.event("UI_STATE_RETAINED", "WARN");
                        Diagnostics.put(event, "phase", "NO_RESULT_TO_APPLY");
                        Diagnostics.put(event, "requestOrigin", origin);
                        Diagnostics.put(event, "current", online(unit));
                        if (problem instanceof LocalAircon.LinkFailure)
                            Diagnostics.put(event, "rejectionKey", ((LocalAircon.LinkFailure) problem).key);
                        Diagnostics.put(event, "writeAttempted", feedback.attempted());
                        unit.diagnostics.structured(event, false);
                    }
                }
                if (externalRemaining(unit) > 0) { clearPending(unit); updateUnit(unit); }
                if (batch == null && !lost && !readTimeout) unit.reachabilityFailures = 0;
                sendPending(unit);
                if (externalChange || batch != null || previousConfirmed!=unit.routeConfirmed || !java.util.Objects.equals(previousError, unit.error)
                        || (result != null && (!result.sameDisplay(previous) || quietWasStale != unit.quietStatusStale))) updateUnit(unit);
            });
        });
    }

    private void showCommandOutcome(Unit unit, CommandBuffer.Batch batch, Exception problem, AirconFrame result,
                                    ConnectionFeedback.Command feedback) {
        boolean entrust = batch.settings.containsKey(AirconFrame.Field.ENTRUST);
        if (batch.settings.keySet().stream().allMatch(unit.commands::hasNewer)) return;
        ConnectionFeedback.Outcome outcome = feedback.outcome(problem != null);
        String message = outcome == ConnectionFeedback.Outcome.NONE ? null
            : t(outcome == ConnectionFeedback.Outcome.NOT_SENT ? "command.not_sent" : "command.uncertain");
        if (message != null && (problem instanceof LocalAircon.DeviceError || problem instanceof LocalAircon.LinkFailure
                || problem instanceof LocalAircon.RateLimited || problem instanceof LocalAircon.WriteLocked
                || LocalAircon.lostEndpoint(problem))) message += "\n" + controlError(problem);
        unit.commandError = message;
        if (entrust) {
            unit.entrustMessage = message == null && result != null
                ? t("airflow.confirmed", airflowState(result.entrust)) : message;
        } else {
            if (batch.settings.containsKey(AirconFrame.Field.SILENT) && message != null) {
                if (result == null && !(problem instanceof LocalAircon.DeviceError)) unit.quietStatusStale = true;
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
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
        if (unit.writing) return t(unit.commandFeedback != null && unit.commandFeedback.attempted()
            ? "unit.sending" : "command.waiting_status");
        return t(unit.client.throttled() ? "command.cooldown" : !online(unit) ? "command.waiting_status" : "command.queued");
    }

    private void navigate(String destination) {
        cancelCardDrag();
        page = destination;
        scrolledAt = 0;
        touching = false;
        ui.removeCallbacks(redrawPage);
        if (SETTINGS.equals(page)) pendingLanguage = translations.selected().code;
        showDirections = false;
        dragging = false;
        draw(false);
        Unit selected = units.get(page);
        if (selected != null) {
            readSensor(selected);
            if (!selected.commands.isPending() && android.os.SystemClock.elapsedRealtime() - selected.lastStatusAt >= 10000) {
                refresh(selected);
            }
        }
    }

    // This proves view construction, not a physical screen refresh or every visible
    // value: pending intents may overlay the confirmed frame.
    private void diagnosticViewBuilt(Unit unit, Diagnostics.StateStage stage) {
        if (LocalAircon.DEMO.equals(unit.address)) return;
        unit.diagnostics.state(stage, unit.frame, "UI", "VIEW_BUILT",
            null, online(unit), unit.commands.isPending());
    }

    private void updateUnit(Unit unit) {
        if (wideLayout || OVERVIEW.equals(page) || unit.id.equals(page)) {
            if(LocalAircon.DEMO.equals(unit.address) && (wideLayout || OVERVIEW.equals(page))) {
                redrawPending=true;
                scheduleRedraw();
            } else update();
        }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) { touching = true; noteInteraction(); }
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

    private int availableWidthDp() {
        int width = getResources().getConfiguration().screenWidthDp;
        return width > 0 ? width : Math.round(getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
    }

    private boolean wantsWideLayout() {
        return !SETTINGS.equals(page) && !DONATIONS.equals(page)
            && AdaptiveLayout.masterDetail(availableWidthDp(), getResources().getConfiguration().fontScale);
    }

    private boolean detailColumns() {
        return wideLayout && AdaptiveLayout.detailColumns(availableWidthDp(), getResources().getConfiguration().fontScale);
    }

    private void draw(boolean preserveScroll) {
        if (welcomeActive) { redrawPending = true; return; }
        if (dragging) { redrawPending = true; return; }
        if (wantsWideLayout()) {
            if (!units.isEmpty() && !units.containsKey(page)) page = units.keySet().iterator().next();
            drawWide(preserveScroll);
            return;
        }
        if (wideLayout) {
            if (overviewScroll != null) overviewScrollY = overviewScroll.getScrollY();
            wideLayout = false;
            overviewScroll = null; overviewContent = null; detailContent = null;
            preserveScroll = false;
        }
        if (!preserveScroll || scroll == null) {
            restoreScrollY = -1;
            LinearLayout screen = column();
            applyEdgeToEdgeBars();
            screen.setBackground(surface(0, 0xFFE0F0FF, 0xFFE8F4FF, 0xFFD3EBFF, 0));
            LinearLayout header = pageHeader();
            header.setBackground(headerGradient());
            header.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(dp(9), safeTop(insets), dp(9), 0);
                return insets;
            });
            add(screen, header, -1, -2);
            scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.setBackground(surface(20, 0xFFE0F0FF, 0xFFF7FBFF, 0xFFDCEFFF, 0));
            scroll.setClipToOutline(true);
            scroll.setVerticalScrollBarEnabled(false);
            LinearLayout pageBody = column();
            content = column();
            content.setPadding(dp(12), dp(12), dp(12), dp(5));
            int width = availableWidthDp();
            if (width > 640) {
                LinearLayout.LayoutParams centered = new LinearLayout.LayoutParams(dp(640), -2);
                centered.gravity = Gravity.CENTER_HORIZONTAL;
                pageBody.addView(content, centered);
            } else add(pageBody, content, -1, -2);
            pageBody.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
            add(pageBody, new Rc2Artwork(this, "waves", BLUE), -1, 81);
            scroll.addView(pageBody, new ScrollView.LayoutParams(-1, -2));
            // Paint exposed corner pixels to match the adjacent edge of the panel.
            FrameLayout panel = new FrameLayout(this);
            panel.setBackground(surface(0, 0xFFE0F0FF, 0xFFE8F4FF, 0xFFD3EBFF, 0));
            panel.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
            screen.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
            setContentView(screen);
            installSafeInsets(screen);
            header.requestApplyInsets();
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
        if (!SETTINGS.equals(page) && !DONATIONS.equals(page)) showRouteBanner();
        if (SETTINGS.equals(page)) settings();
        else if (DONATIONS.equals(page)) donations();
        else if (units.containsKey(page)) {
            Unit selected = units.get(page);
            detail(selected);
            diagnosticViewBuilt(selected, Diagnostics.StateStage.DETAIL_BUILT);
        } else overview();
        redrawPending = false;
    }

    // Wide screens retain a visible master list while operating the selected unit.
    private void drawWide(boolean preserveScroll) {
        boolean reuse = wideLayout && preserveScroll && overviewScroll != null && scroll != null;
        int leftY = wideLayout && overviewScroll != null ? overviewScroll.getScrollY() : overviewScrollY;
        int rightY = reuse ? scroll.getScrollY() : 0;
        wideLayout = true;
        restoreScrollY = -1;
        if (!reuse) {
            LinearLayout screen = column();
            applyEdgeToEdgeBars();
            screen.setBackground(surface(0,0xFFE0F0FF,0xFFF7FBFF,0xFFDCEFFF,0));
            LinearLayout header = pageHeader();
            header.setBackground(headerGradient());
            header.setOnApplyWindowInsetsListener((view,insets)->{
                view.setPadding(dp(9),safeTop(insets),dp(9),0);
                return insets;
            });
            add(screen,header,-1,-2);
            LinearLayout panes = row();
            panes.setGravity(Gravity.TOP);
            overviewScroll = new ScrollView(this);
            scroll = new ScrollView(this);
            overviewContent = column();
            detailContent = column();
            overviewContent.setPadding(dp(12),dp(12),dp(12),dp(8));
            detailContent.setPadding(dp(14),dp(12),dp(14),dp(8));
            configurePane(overviewScroll,overviewContent);
            configurePane(scroll,detailContent);
            panes.addView(overviewScroll,new LinearLayout.LayoutParams(dp(AdaptiveLayout.railWidth(availableWidthDp())),-1));
            View boundary = new View(this);
            boundary.setBackgroundColor(LINE);
            add(panes,boundary,1,-1);
            panes.addView(scroll,new LinearLayout.LayoutParams(0,-1,1f));
            screen.addView(panes,new LinearLayout.LayoutParams(-1,0,1f));
            add(screen,new Rc2Artwork(this,"waves",BLUE),-1,58);
            setContentView(screen);
            installSafeInsets(screen);
            header.requestApplyInsets();
        } else {
            overviewContent.removeAllViews();
            detailContent.removeAllViews();
        }
        content = overviewContent;
        add(content,label(t("unit.overview"),21,true,NAVY),-1,-2);
        gap(content,10);
        overview();
        content = detailContent;
        Unit selected = units.get(page);
        if (selected != null) {
            showRouteBanner();
            detail(selected);
            diagnosticViewBuilt(selected, Diagnostics.StateStage.DETAIL_BUILT);
        } else {
            add(content,label(t("unit.empty_hint"),17,false,BLUE_LINK),-1,-2);
        }
        restorePaneScroll(overviewScroll,leftY);
        restorePaneScroll(scroll,rightY);
        redrawPending = false;
    }

    private void configurePane(ScrollView pane, LinearLayout body) {
        pane.setFillViewport(true);
        pane.setClipToPadding(false);
        pane.setVerticalScrollBarEnabled(false);
        pane.addView(body,new ScrollView.LayoutParams(-1,-2));
        pane.setOnScrollChangeListener((view,x,y,oldX,oldY)->{
            if (y != oldY) {
                scrolledAt = android.os.SystemClock.uptimeMillis();
                if (redrawPending && !dragging) scheduleRedraw();
            }
        });
    }

    private void restorePaneScroll(ScrollView pane,int y) {
        if (y == 0) return;
        pane.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                pane.getViewTreeObserver().removeOnPreDrawListener(this);
                if (pane == scroll || pane == overviewScroll) pane.scrollTo(0,y);
                return true;
            }
        });
    }

    private String t(String key, Object... args) { return translations.text(key, args); }

    private String releaseLabel() {
        String date = java.time.LocalDate.parse(getString(R.string.release_date))
            .format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                .withLocale(translations.locale()));
        return t("app.version", getString(R.string.app_version), date);
    }

    private void settings() {
        LinearLayout language = compactCard();
        language.setMinimumHeight(dp(54));
        add(language,new Rc2Artwork(this,"globe",BLUE_LINK),27,27);
        add(language,new View(this),12,1);
        weight(language,label(t("rc.language"),16,true,NAVY));
        add(language,label(translations.selected().name,14,false,NAVY),-2,-2);
        add(language,new View(this),6,1);
        add(language,new Rc2Artwork(this,"chevron",NAVY),16,20);
        bindClick(language,t("rc.language") + " · " + translations.selected().name,this::chooseLanguage);
        add(content,language,-1,-2);gap(content,9);
        menuCard(content, "file", t("log.title"), null, this::logMenu);
        menuCard(content, "tapo", t("tapo.title"), t("tapo.clear"), this::tapoMenu);
        menuCard(content, "community", t("settings.community") + "\n" + t("settings.beta_title"),
            t("settings.beta_body"), () -> openBrowser(website("beta.html")));
        menuCard(content, "shield", t("rc.privacy"), null, () -> openBrowser(website("privacy.html")));
        menuCard(content, "file", t("licenses.title"), null, this::showLicenses);
        menuCard(content, "info", t("rc.about"), releaseLabel(), this::showAbout);
    }

    private void chooseLanguage() {
        java.util.List<Translations.Language> options = new java.util.ArrayList<>(translations.languages());
        String[] names = new String[options.size()];
        int selected = 0;
        for (int i=0;i<options.size();i++) {
            Translations.Language language = options.get(i);
            names[i] = language.flag + "  " + language.name;
            if (language.code.equals(translations.selected().code)) selected = i;
        }
        dialogBuilder().setTitle(t("rc.language")).setSingleChoiceItems(names, selected, (dialog, index) -> {
            translations.select(options.get(index).code);
            pendingLanguage = translations.selected().code;
            prefs.edit().putString("app.language", pendingLanguage).apply();
            dialog.dismiss();
            draw(false);
        }).setNegativeButton(t("common.cancel"), null).show();
    }

    private void logMenu() {
        LinearLayout form = dialogSection();
        AlertDialog menu = dialogBuilder().setTitle(t("log.title")).setView(dialogScroll(form))
            .setNegativeButton(t("common.close"), null).create();
        menuCard(form, "file", t("log.preview"), null, () -> {
            menu.dismiss();
            chooseLogPrivacy(null, 0, this::showLogPreview);
        });
        menuCard(form, "send", t("log.send"), null, () -> { menu.dismiss(); sendLog(); });
        menuCard(form, "trash", t("log.reset"), null, () -> {
            menu.dismiss();
            dialogBuilder().setTitle(t("log.reset")).setMessage(t("log.reset_confirm"))
                .setNegativeButton(t("common.cancel"), null).setPositiveButton(t("log.reset"), (ignored, button) -> {
                    for (Unit unit : units.values()) unit.diagnostics.clear();
                    tapoDiagnostics.clear();
                    discoveryDiagnostics.clear();
                    Toast.makeText(this, t("log.reset_done"), Toast.LENGTH_SHORT).show();
                }).show();
        });
        menu.show();
    }

    private LinearLayout dialogSection() {
        LinearLayout layout = column();
        // Elevated menu cards need to draw into the existing dialog padding.
        layout.setClipToPadding(false);
        layout.setClipChildren(false);
        layout.setPadding(dp(18), dp(10), dp(18), dp(12));
        return layout;
    }

    private ScrollView dialogScroll(View view) {
        ScrollView viewport = new ScrollView(this);
        viewport.setClipToPadding(false);
        viewport.setClipChildren(false);
        viewport.addView(view);
        return viewport;
    }

    private void tapoMenu() {
        AlertDialog.Builder menu = dialogBuilder().setTitle(t("tapo.title")).setMessage(t("tapo.clear_confirm"))
            .setNegativeButton(t("common.close"), null);
        if (TapoSettings.hasData(prefs)) menu.setPositiveButton(t("tapo.clear"), (d,w) -> confirmClearTapo());
        menu.show();
    }

    private void showLicenses() {
        LinearLayout form=dialogSection();
        add(form,label(t("licenses.summary"),14,false,NAVY),-1,-2);
        gap(form,12);
        String notices;
        try (java.io.InputStream in=getAssets().open("THIRD-PARTY-NOTICES.txt");
             java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096];
            for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);
            notices=new String(out.toByteArray(),StandardCharsets.UTF_8);
        } catch(IOException failure) {notices=t("licenses.unavailable");}
        TextView text=label(notices,13,false,NAVY);
        text.setTextIsSelectable(true);
        add(form,text,-1,-2);
        dialogBuilder().setTitle(t("licenses.title")).setView(dialogScroll(form))
            .setPositiveButton(t("common.close"),null).show();
    }

    private void showAbout() {
        LinearLayout form = dialogSection();
        LinearLayout brand = row();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.iziairco_launcher);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(brand, logo, 48, 48);
        add(brand, new View(this), 10, 1);
        weight(brand, label(getString(R.string.app_name), 23, true, NAVY));
        add(form, brand, -1, -2);
        gap(form, 10);
        add(form, label(releaseLabel(), 15, false, NAVY), -1, -2);
        gap(form, 7);
        add(form, label(t("rc3.author"), 15, false, NAVY), -1, -2);
        gap(form, 14);
        menuCard(form, "send", SUPPORT_EMAIL, null, () -> {
            try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", SUPPORT_EMAIL, null))); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, t("log.no_mail"), Toast.LENGTH_LONG).show(); }
        });
        menuCard(form, "globe", "iziairco.app", null, () -> openBrowser(website("")));
        dialogBuilder().setTitle(t("rc.about")).setView(dialogScroll(form))
            .setPositiveButton(t("common.close"), null).show();
    }

    private String website(String pagePath) {
        String language = translations.selected().locale.getLanguage();
        String path = "nl".equals(language) || "de".equals(language) || "ja".equals(language) ? language + "/" : "";
        return getString(R.string.website_url) + path + pagePath;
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
            unit.sensorTemperature = unit.sensorHumidity = Double.NaN;
            unit.sensorId = store.get(unit.id, "sensor.id");
            unit.sensorName = store.get(unit.id, "sensor.name");
        }
        if (cleared) tapoDiagnostics.record(t("tapo.cleared"));
        Toast.makeText(this, t(cleared ? "tapo.cleared" : "tapo.clear_failed"), Toast.LENGTH_LONG).show();
        draw(true);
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
        if (error instanceof LocalAircon.InvalidResponse) return t("unit.invalid_response");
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
            + (unit.client.isDaikin()?"Daikin: ":"WF-RAC: ") + (unit.client.profile().isEmpty() ? "—" : unit.client.profile())
            + (unit.client.isDaikin()?"\nPairing inventory:\n"+java.util.Objects.toString(store.get(unit.id,"daikin.inventory"),"—"):"")
            + "\nCurrent status: " + (online(unit) ? "current" : unit.frame == null ? "unknown" : "stale")
            + " · Connection: " + connectionState(unit).name()
            + "\nMeasurement window below; event history can include earlier sessions."
            + "\nNetwork snapshot: " + unit.diagnostics.networkContext(unit.address)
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
            int index = only == null ? number++ : unitNumber;
            report.append(logText(unit,index,identify,Diagnostics.forExport(events,identify,
                String.format(java.util.Locale.ROOT, "Device_%02d", index)))).append('\n');
        }
        String tapo=tapoDiagnostics.snapshot(); snapshot.put(tapoDiagnostics,tapo);
        if(!tapo.isEmpty()) report.append(t("tapo.title")).append('\n').append(Diagnostics.forExport(tapo,identify,"TAPO")).append('\n');
        if(only==null) {
            String discovery=discoveryDiagnostics.snapshot(); snapshot.put(discoveryDiagnostics,discovery);
            if(!discovery.isEmpty()) report.append(t("unit.verifying")).append('\n').append(Diagnostics.forExport(discovery,identify,"DISCOVERY")).append('\n');
        }
        return new LogDraft(Diagnostics.forExportReport(report.toString(),identify),snapshot);
    }
    private void sendLog() { if (!exporting) chooseLogPrivacy(null,0,this::sendLog); }
    private void chooseLogPrivacy(Unit only,int number,java.util.function.Consumer<LogDraft> action) {
        LinearLayout form=dialogSection();
        add(form,label(t("log.privacy_intro"),15,false,NAVY),-1,-2); gap(form,12);
        android.widget.CheckBox identify=new android.widget.CheckBox(this);
        identify.setText(t("log.identify")); identify.setTextColor(NAVY); identify.setChecked(false);
        add(form,identify,-1,-2); gap(form,12);
        for (String paragraph : t("log.privacy_note").split("\n\n")) {
            add(form,label(paragraph,14,false,NAVY),-1,-2);
            gap(form,12);
        }
        final LogDraft[] draft={null};
        identify.setOnCheckedChangeListener((v,checked)->draft[0]=null);
        menuCard(form, "file", t("log.preview"), null, () -> {
            if(draft[0]==null) draft[0]=prepareLog(only,number,identify.isChecked());
            showLogPreview(draft[0]);
        });
        ScrollView body=dialogScroll(form);
        dialogBuilder().setTitle(t("log.privacy_title")).setView(body).setNegativeButton(t("common.cancel"),null)
            .setPositiveButton(t("log.continue"),(d,w)->{
                if(draft[0]==null) draft[0]=prepareLog(only,number,identify.isChecked());
                action.accept(draft[0]);
            }).show();
    }
    private void showLogPreview(LogDraft draft) {
        ScrollView viewport = new ScrollView(this);
        TextView log = label(draft.text,12,false,NAVY);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        log.setPadding(dp(16),dp(12),dp(16),dp(12));
        viewport.addView(log);
        dialogBuilder().setTitle(t("log.preview")).setView(viewport)
            .setPositiveButton(t("common.close"),null).show();
    }

    private void sendLog(LogDraft draft) {
        if (exporting) return;
        Intent emailOnly = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", SUPPORT_EMAIL, null));
        exporting = true;
        String subject = t("log.mail_subject", getString(R.string.app_version));
        String failure = t("log.save_failed");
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
                if (!foreground) return;
                selectEmailClient(emailOnly,message,draft);
            });
        });
    }

    private void selectEmailClient(Intent emailOnly,Intent message,LogDraft draft) {
        android.content.pm.PackageManager pm=getPackageManager();
        java.util.Map<String,Intent> handlers=new java.util.LinkedHashMap<>();
        java.util.Map<String,String> names=new java.util.LinkedHashMap<>();
        try {
            // Query only mailto handlers (existing manifest visibility), then check attachment SEND in that package.
            for(android.content.pm.ResolveInfo info:pm.queryIntentActivities(emailOnly,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)) {
                if(info.activityInfo==null) continue;
                String pkg=info.activityInfo.packageName;
                if(handlers.containsKey(pkg)) continue;
                Intent candidate=new Intent(message).setPackage(pkg);
                if(candidate.resolveActivity(pm)==null) continue;
                handlers.put(pkg,candidate);
                names.put(pkg,info.loadLabel(pm).toString());
            }
            if(handlers.isEmpty()) { mailFallback(draft);return; }
            android.content.pm.ResolveInfo preferred=pm.resolveActivity(emailOnly,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            // Android's resolver is not an email package. Only trust a concrete matching candidate.
            String pkg=preferred==null||preferred.activityInfo==null?null:preferred.activityInfo.packageName;
            if(pkg!=null && handlers.containsKey(pkg)) { launchMail(handlers.get(pkg),draft);return; }
            if(handlers.size()==1) { launchMail(handlers.values().iterator().next(),draft);return; }
            List<String> packages=new ArrayList<>(handlers.keySet());
            packages.sort((a,b)->names.get(a).compareToIgnoreCase(names.get(b)));
            String[] labels=new String[packages.size()];
            for(int i=0;i<labels.length;i++) labels[i]=names.get(packages.get(i));
            dialogBuilder().setTitle(t("rc4.mail_choose"))
                .setItems(labels,(d,which)->launchMail(handlers.get(packages.get(which)),draft))
                .setNeutralButton(t("rc4.mail_save"),(d,w)->exportLog(null,0,draft))
                .setNegativeButton(t("common.cancel"),null).show();
        } catch(RuntimeException unavailable) { mailFallback(draft); }
    }

    private void launchMail(Intent intent,LogDraft draft) {
        try {
            pendingLogSnapshot=draft.snapshot;
            startActivityForResult(intent,LOG_SHARE_REQUEST);
        } catch(RuntimeException unavailable) {
            pendingLogSnapshot=null;
            mailFallback(draft);
        }
    }

    private void mailFallback(LogDraft draft) {
        dialogBuilder().setTitle(t("log.no_mail")).setMessage(t("rc4.mail_fallback"))
            .setPositiveButton(t("rc4.mail_save"),(d,w)->exportLog(null,0,draft))
            .setNegativeButton(t("common.cancel"),null).show();
    }

    private GradientDrawable surface(int radius, int top, int middle, int bottom, int stroke) {
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{top, middle, bottom});
        gradient.setCornerRadius(dp(radius));
        if (stroke != 0) gradient.setStroke(dp(1), stroke);
        return gradient;
    }

    private GradientDrawable headerGradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xFF0760B7,0xFF064587,0xFF072646});
    }

    private View brandMark() {
        LinearLayout brand = row();
        TextView izi = label("izi", 23, true, Color.WHITE);
        izi.setGravity(Gravity.CENTER);
        izi.setBackground(surface(10,0xFFA8ECFF,0xFF148CE6,0xFF075CB3,0xFF53C4FF));
        add(brand, izi, 47, 39);
        add(brand, new View(this), 7, 1);
        add(brand, label("Airco", 26, true, Color.WHITE), -2, -2);
        return brand;
    }

    private LinearLayout pageHeader() {
        LinearLayout inset = column();
        FrameLayout bar = new FrameLayout(this);
        if (!OVERVIEW.equals(page) && !wideLayout) {
            View back = iconAction("back", t("common.back", getString(R.string.app_name)), Color.WHITE,
                () -> navigate(OVERVIEW));
            bar.addView(back, new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.START | Gravity.CENTER_VERTICAL));
        }
        bar.addView(brandMark(), new FrameLayout.LayoutParams(-2,-2,wideLayout ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER));
        LinearLayout actions = row();
        add(actions, iconAction("stats",t("rc3.charts"),Color.WHITE,this::openStats), 48,48);
        FrameLayout settings = new FrameLayout(this);
        ImageView gear = new ImageView(this);
        gear.setImageResource(R.drawable.settings);
        gear.setColorFilter(Color.WHITE);
        settings.addView(gear,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        gear.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bindClick(settings,t("settings.title"),() -> { if (!SETTINGS.equals(page)) navigate(SETTINGS); });
        add(actions,settings,48,48);
        bar.addView(actions, new FrameLayout.LayoutParams(-2,-2,Gravity.END | Gravity.CENTER_VERTICAL));
        add(inset,bar,-1,62);
        return inset;
    }

    private void openStats() {
        dialogBuilder().setTitle(t("rc3.charts")).setMessage(t("rc3.charts_soon"))
            .setPositiveButton(t("common.close"), null).show();
    }

    private void bindClick(View view, String description, Runnable action) {
        if (description != null) view.setContentDescription(description);
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
    }

    private View iconAction(String icon, String name, int tint, Runnable action) {
        FrameLayout frame = new FrameLayout(this);
        frame.addView(new Rc2Artwork(this,icon,tint),new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER));
        bindClick(frame,name,action);
        return frame;
    }

    private void menuCard(LinearLayout parent, String icon, String title, String subtitle, Runnable action) {
        add(parent,menuCardView(icon,title,subtitle,action),-1,-2);
        gap(parent,9);
    }

    private LinearLayout menuCardView(String icon, String title, String subtitle, Runnable action) {
        LinearLayout card = compactCard();
        card.setMinimumHeight(dp(54));
        add(card,new Rc2Artwork(this,icon,BLUE_LINK),27,27);
        add(card,new View(this),12,1);
        LinearLayout words=column();
        add(words,label(title,16,true,NAVY),-1,-2);
        if(subtitle!=null) {
            gap(words,3);
            add(words,label(subtitle,13,false,BLUE_LINK),-1,-2);
        }
        weight(card,words);
        add(card,new Rc2Artwork(this,"chevron",NAVY),16,20);
        bindClick(card,null,action);
        return card;
    }

    private LinearLayout compactCard() {
        LinearLayout card = row();
        styleCard(card, 17);
        card.setPadding(dp(12),dp(7),dp(12),dp(7));
        return card;
    }

    private void styleCard(View card, int radius) {
        card.setBackground(surface(radius,0xFFFAFDFF,0xFFEAF5FF,0xFFDFEEFC,0xFFF9FDFF));
        card.setElevation(dp(6));
        card.setOutlineAmbientShadowColor(0xFF529BDA);
        card.setOutlineSpotShadowColor(0xFF438CCB);
    }

    private void overview() {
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
            OverviewCards cards = new OverviewCards();
            add(content,cards,-1,-2);
        }
        gap(content, 8);
        LinearLayout donation = column();
        donation.setGravity(Gravity.CENTER_HORIZONTAL);
        donation.setPadding(dp(12), dp(5), dp(12), dp(10));
        donation.setBackground(touch(Color.TRANSPARENT, 15));
        donation.setFocusable(true);
        donation.setContentDescription(t("donate.prompt"));
        donation.setOnClickListener(v -> navigate(DONATIONS));
        ImageView illustration = new ImageView(this);
        illustration.setImageResource(R.drawable.donation);
        add(donation, illustration, 112, 63);
        TextView prompt = label(t("donate.prompt"), 20, true, NAVY);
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
        LinearLayout hero = column();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView heart = new ImageView(this);
        heart.setImageResource(R.drawable.donation);
        add(hero,heart,170,103);
        TextView heading = label(t("rc.support"),32,true,NAVY);
        heading.setGravity(Gravity.CENTER);
        add(hero,heading,-1,-2);
        add(content,hero,-1,-2);
        gap(content,20);
        TextView paragraph=label(t("donate.body"),16,false,NAVY);
        paragraph.setLineSpacing(dp(4),1f);
        paragraph.setPadding(dp(16),dp(13),dp(16),dp(13));
        styleCard(paragraph,19);
        add(content,paragraph,-1,-2);
        gap(content,22);
        LinearLayout donation = row();
        primary(donation,18);
        donation.setPadding(dp(12),dp(7),dp(12),dp(7));
        TextView name=label("gofundme",17,true,Color.WHITE);
        add(donation,name,-2,-2);
        divider(donation,0x77FFFFFF,24);
        weight(donation,label(t("donate.button"),14,true,Color.WHITE));
        add(donation,new Rc2Artwork(this,"external",Color.WHITE),20,20);
        donation.setMinimumHeight(dp(54));
        bindClick(donation,t("donate.button"),()->openBrowser(getString(R.string.donation_gofundme_url)));
        add(content,donation,-1,-2);
        gap(content,22);
        LinearLayout charity=compactCard();
        add(charity,new Rc2Artwork(this,"leaf",BLUE_LINK),37,37);
        divider(charity,0xFFB2CCE5,38);
        LinearLayout words=column();
        add(words,label(t("rc.charity"),16,true,NAVY),-1,-2);
        gap(words,3);
        add(words,label(t("rc.charity_body"),14,false,NAVY),-1,-2);
        weight(charity,words);
        add(content,charity,-1,-2);
        gap(content,15);
    }

    private void divider(LinearLayout parent, int color, int height) {
        View divider = new View(this);
        divider.setBackgroundColor(color);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(dp(1),dp(height));
        params.setMargins(dp(9),0,dp(9),0);
        parent.addView(divider,params);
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
        addUnit.setOnClickListener(v -> startAdd());
        add(parent, addUnit, -1, 50);
    }

    private LinearLayout overviewCard(Unit unit) {
        LinearLayout card=compactCard();
        card.setPadding(dp(12),dp(8),dp(12),dp(8));
        LinearLayout left=column();
        add(left,new Rc2Artwork(this,"unit",NAVY),-1,wideLayout?40:45);
        if (!wideLayout) add(left,powerSwitch(unit),-1,38);
        add(card,left,wideLayout?52:110,-2);
        if (wideLayout) add(card,new View(this),7,1);
        else divider(card,0xFFD6E7F5,60);
        LinearLayout words=column();
        TextView title = label(unitName(unit),wideLayout?16:21,true,NAVY);
        if (wideLayout) { title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END); }
        add(words,title,-1,-2);
        add(words,connectionBadge(unit,wideLayout),-1,-2);
        if(power(unit) && unit.frame!=null) {
            gap(words,5);
            LinearLayout badge=row();
            badge.setPadding(dp(8),dp(3),dp(9),dp(3));
            badge.setBackground(surface(15,0xFFE2F2FF,0xFFD3E9FD,0xFFCAE5FF,0));
            add(badge,new Rc2Artwork(this,modeIcon(mode(unit)),mode(unit)==AirconFrame.HEAT?0xFFA84B12:mode(unit)==AirconFrame.DRY?MUTED:BLUE_LINK),20,20);
            add(badge,new View(this),5,1);
            add(badge,label(format(temperature(unit)),wideLayout?14:17,true,NAVY),-2,-2);
            LinearLayout.LayoutParams position=new LinearLayout.LayoutParams(-2,-2);
            position.gravity=Gravity.END;
            words.addView(badge,position);
        }
        if (externalRemaining(unit)>0 || android.os.SystemClock.elapsedRealtime()<unit.externalNoticeUntil) {
            TextView status=label(t("info.external_notice"),12,false,BLUE_LINK);
            status.setMaxLines(1);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(words,status,-1,-2);
        } else if(unit.writing || unit.commands.isPending()) add(words,label(pendingLabel(unit),12,false,BLUE_LINK),-1,-2);
        LinearLayout link=row();
        weight(link,words);
        add(link,new Rc2Artwork(this,"chevron",NAVY),19,21);
        bindClick(link,t("unit.open",unitName(unit)),()->navigate(unit.id));
        weight(card,link);
        if (wideLayout && unit.id.equals(page)) card.setBackground(surface(17,0xFFE5F3FF,0xFFD1E6FC,0xFFBBD8F8,BLUE));
        card.setTag(link);
        diagnosticViewBuilt(unit, Diagnostics.StateStage.OVERVIEW_BUILT);
        return card;
    }

    private void cancelCardDrag() {
        View card = activeDragCard;
        DragCards<?> list = activeDragList;
        if (list != null) list.abort();
        activeDragCard = null;
        activeDragList = null;
        dragging = false;
        if (card != null) card.cancelDragAndDrop();
    }

    private boolean moveOverviewUnit(Unit unit, int slot) {
        if (units.get(unit.id) != unit) return false;
        List<String> old = new ArrayList<>(units.keySet());
        List<String> next = OverviewOrder.move(old,unit.id,slot);
        if (next.equals(old)) return true;
        if (!store.reorder(next)) {
            Toast.makeText(this,t("unit.order_failed"),Toast.LENGTH_LONG).show();
            return false;
        }
        LinkedHashMap<String,Unit> reordered = new LinkedHashMap<>();
        for (String id : next) reordered.put(id,units.get(id));
        units.clear(); units.putAll(reordered);
        return true;
    }

    /** Shared RC2 drag-shadow, animated insertion-slot, edge-scroll and cancellation mechanics. */
    private abstract class DragCards<T> extends LinearLayout {
        final List<T> order;
        final List<View> cards = new ArrayList<>(), slots = new ArrayList<>();
        private final List<List<Integer>> rows = new ArrayList<>();
        private final boolean overview;
        private final FrameLayout trash;
        private final DragTrashArtwork trashIcon;
        private T source;
        private int sourceIndex = -1, target = -1, expanded;
        private android.animation.ValueAnimator animation, trashAnimation;
        private android.graphics.Bitmap ghost;
        private AlertDialog confirmation;
        private boolean trashDrop, finishing, committedTrash, locationSeen, moved, trashArmed;
        private float initialX, initialY;
        private int edgeDirection;
        private float lastX,lastY;
        private final Runnable edgeLoop = new Runnable() {
            @Override public void run() {
                if (source==null || edgeDirection==0 || activeDragList!=DragCards.this) return;
                ScrollView viewport=viewport();
                if (viewport==null) return;
                int before=viewport.getScrollY();
                viewport.scrollBy(0,edgeDirection*dp(12));
                int delta=viewport.getScrollY()-before;
                if(delta==0) return;
                lastY+=delta;
                showSlot(trashTarget(lastY)?-1:slotAt(lastX,lastY));
                ui.postDelayed(this,45);
            }
        };

        DragCards(List<T> order, boolean overview) {
            super(MainActivity.this);
            this.order=new ArrayList<>(order);
            this.overview=overview;
            setOrientation(VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);
            trash=new FrameLayout(MainActivity.this);
            trash.setBackground(shape(0xD6EAF5FF,12,0xFFB4CBEF));
            trashIcon=new DragTrashArtwork(MainActivity.this,BLUE_LINK);
            trash.addView(trashIcon,new FrameLayout.LayoutParams(dp(54),dp(54),Gravity.CENTER));
            trash.setVisibility(View.GONE);
            trash.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(trash,new LinearLayout.LayoutParams(-1,0));
            setOnDragListener((view,event)->handleDrag(event));
        }

        final void build(java.util.Map<T,View> views,List<List<T>> groups) {
            for(List<T> group:groups) {
                List<Integer> indices=new ArrayList<>();
                boolean multiple=group.size()>1;
                LinearLayout line=multiple?row():this;
                if(multiple) {
                    line.setGravity(Gravity.TOP);
                    line.setClipChildren(false);
                    line.setClipToPadding(false);
                    addView(line,new LinearLayout.LayoutParams(-1,-2));
                }
                for(T item:group) {
                    int i=cards.size();
                    if(!order.get(i).equals(item)) throw new IllegalArgumentException("panel group order");
                    indices.add(i);
                    LinearLayout parent=line;
                    if(multiple) {
                        if(!indices.isEmpty() && indices.size()>1) add(line,new View(MainActivity.this),7,1);
                        parent=column();
                        parent.setClipChildren(false);
                        parent.setClipToPadding(false);
                        weight(line,parent);
                    }
                    addSlot(i,parent);
                    View card=views.get(item);
                    cards.add(card);
                    parent.addView(card,new LinearLayout.LayoutParams(-1,-2));
                    attach(item,card);
                }
                rows.add(indices);
            }
            addSlot(order.size(),this);
        }
        abstract void attach(T item,View card);
        abstract boolean move(T item,int slot);
        abstract void droppedOnTrash(T item);
        boolean keepDragSpace() { return false; }
        int initialDropSlot() { return sourceIndex; }
        boolean stationaryDrop(T item) { return move(item,sourceIndex); }
        int dropSlotAt(float x,float y) { return slotAt(x,y); }
        void clearSpecialPreview() {}
        final T draggedItem() { return source; }
        final int dragHeight() { return expanded; }

        private ScrollView viewport() { return overview && wideLayout ? overviewScroll : scroll; }
        private int baseGap(int i) { return i==0?0:dp(overview?9:7); }
        private void addSlot(int i,LinearLayout parent) {
            View gap=new View(MainActivity.this);
            gap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            slots.add(gap);
            parent.addView(gap,new LinearLayout.LayoutParams(-1,baseGap(i)));
        }
        final boolean startMove(T item,View card) {
            if (dragging || !foreground || !order.contains(item)) return false;
            expanded=Math.max(dp(48),card.getHeight());
            activeDragCard=card;
            activeDragList=this;
            dragging=true;
            ghost=null;
            try {
                int w=card.getWidth(),h=card.getHeight();
                if(w>0 && h>0) {
                    float scale=Math.min(1f,512f/Math.max(w,h));
                    ghost=android.graphics.Bitmap.createBitmap(Math.max(1,Math.round(w*scale)),
                        Math.max(1,Math.round(h*scale)),android.graphics.Bitmap.Config.ARGB_8888);
                    Canvas snapshot=new Canvas(ghost);
                    snapshot.scale(scale,scale);
                    card.draw(snapshot);
                }
            } catch(RuntimeException | OutOfMemoryError unavailable) { ghost=null; }
            boolean started=card.startDragAndDrop(ClipData.newPlainText("", ""),new View.DragShadowBuilder(card),this,0);
            if(!started) { activeDragCard=null; activeDragList=null; dragging=false; ghost=null; }
            return started;
        }
        final android.graphics.Rect bounds(View view) {
            android.graphics.Rect rect=new android.graphics.Rect(0,0,view.getWidth(),view.getHeight());
            offsetDescendantRectToMyCoords(view,rect);
            return rect;
        }
        int slotAt(float x,float y) {
            // Single-column overview keeps the accepted RC2 midpoint rule.
            for(List<Integer> group:rows) {
                if(group.size()==1) {
                    int i=group.get(0);
                    if(i==sourceIndex) continue;
                    android.graphics.Rect r=bounds(cards.get(i));
                    if(y<r.exactCenterY()) return i;
                } else {
                    int chosen=-1; float distance=Float.MAX_VALUE;
                    int top=Integer.MAX_VALUE,bottom=Integer.MIN_VALUE;
                    for(int i:group) {
                        if(i==sourceIndex) continue;
                        android.graphics.Rect r=bounds(cards.get(i));
                        top=Math.min(top,r.top); bottom=Math.max(bottom,r.bottom);
                        float d=Math.abs(x-r.exactCenterX());
                        if(d<distance) { chosen=i; distance=d; }
                    }
                    if(chosen>=0 && y<bottom) {
                        android.graphics.Rect r=bounds(cards.get(chosen));
                        if(y<top) {
                            for(int i:group) if(i!=sourceIndex) return i;
                        }
                        return y<r.exactCenterY()?chosen:chosen+1;
                    }
                }
            }
            return cards.size();
        }
        final void height(View view,int height) {
            android.view.ViewGroup.LayoutParams lp=view.getLayoutParams();
            if(lp.height!=height) { lp.height=height; view.setLayoutParams(lp); }
        }
        private int destination(int slot) { return slot>sourceIndex?slot-1:slot; }
        void showSlot(int next) {
            if(target==next) return;
            if(target>=0 && next>=0 && destination(target)!=destination(next) && interactionSounds!=null)
                interactionSounds.slide();
            target=next;
            if(animation!=null) animation.cancel();
            int[] start=new int[slots.size()];
            for(int i=0;i<slots.size();i++) {
                start[i]=slots.get(i).getLayoutParams().height;
                slots.get(i).setBackground(i==next?shape(0x28688CC8,12,BLUE):null);
            }
            animation=android.animation.ValueAnimator.ofFloat(0,1);
            animation.setDuration(140);
            animation.addUpdateListener(a->{
                float f=(Float)a.getAnimatedValue();
                for(int i=0;i<slots.size();i++) {
                    int end=i==next?expanded:baseGap(i);
                    height(slots.get(i),Math.round(start[i]+(end-start[i])*f));
                }
            });
            animation.start();
        }
        private boolean overTrash(float y) {
            return trash.getVisibility()==View.VISIBLE && y>=trash.getTop() && y<trash.getBottom();
        }
        private boolean trashTarget(float y) {
            return overTrash(y) && moved && (trashArmed || y < initialY-dp(18));
        }
        private void noteLocation(float x,float y) {
            if(!locationSeen) {
                locationSeen=true;initialX=x;initialY=y;
                trashArmed=!overTrash(y);
            } else if(Math.abs(x-initialX)>dp(8) || Math.abs(y-initialY)>dp(8)) moved=true;
            if(!overTrash(y)) trashArmed=true;
        }
        private void edgeScroll(float x,float y) {
            ScrollView viewport=viewport();
            if(viewport==null) return;
            int[] listLocation=new int[2],viewportLocation=new int[2];
            getLocationOnScreen(listLocation); viewport.getLocationOnScreen(viewportLocation);
            float localY=y+listLocation[1]-viewportLocation[1];
            lastX=x;lastY=y;
            edgeDirection=localY<dp(38)?-1:localY>viewport.getHeight()-dp(38)?1:0;
            ui.removeCallbacks(edgeLoop);
            if(edgeDirection!=0) edgeLoop.run();
        }
        private boolean handleDrag(android.view.DragEvent event) {
            Object state=event.getLocalState();
            switch(event.getAction()) {
                case android.view.DragEvent.ACTION_DRAG_STARTED:
                    if(state!=this || !dragging || activeDragList!=this) return false;
                    sourceIndex=cards.indexOf(activeDragCard);
                    if(sourceIndex<0) return false;
                    source=order.get(sourceIndex);
                    trashDrop=false; committedTrash=false; locationSeen=false; moved=false; trashArmed=false;
                    trashIcon.openFraction(0);
                    height(trash,expanded);
                    trash.setVisibility(View.VISIBLE);
                    cards.get(sourceIndex).setVisibility(keepDragSpace()?View.INVISIBLE:View.GONE);
                    showSlot(initialDropSlot());
                    return true;
                case android.view.DragEvent.ACTION_DRAG_ENTERED:
                case android.view.DragEvent.ACTION_DRAG_LOCATION:
                    if(source==null || activeDragList!=this) return false;
                    noteLocation(event.getX(),event.getY());
                    showSlot(!moved?initialDropSlot():trashTarget(event.getY())?-1:slotAt(event.getX(),event.getY()));
                    if(moved) edgeScroll(event.getX(),event.getY());
                    return true;
                case android.view.DragEvent.ACTION_DRAG_EXITED:
                    edgeDirection=0;ui.removeCallbacks(edgeLoop);
                    if(source!=null) showSlot(-1);
                    return true;
                case android.view.DragEvent.ACTION_DROP:
                    if(source==null || !dragging || activeDragList!=this) return false;
                    noteLocation(event.getX(),event.getY());
                    if(!moved) return stationaryDrop(source);
                    if(trashTarget(event.getY())) { trashDrop=true; return true; }
                    return move(source,dropSlotAt(event.getX(),event.getY()));
                case android.view.DragEvent.ACTION_DRAG_ENDED:
                    edgeDirection=0;ui.removeCallbacks(edgeLoop);
                    if(source==null) return false;
                    if(trashDrop && event.getResult() && activeDragList==this && foreground) {
                        showSlot(-1);
                        droppedOnTrash(source);
                    } else finish(true);
                    return true;
                default: return true;
            }
        }
        final void confirmTrash(T item, java.util.function.BooleanSupplier deletion) {
            if(activeDragList!=this || !foreground || !isAttachedToWindow()) { finish(true);return; }
            confirmation=dialogBuilder().setTitle(t("drag.remove_title"))
                .setMessage(t("drag.remove_warning"))
                .setNegativeButton(t("common.cancel"),null)
                .setPositiveButton(t("unit.remove"),(dialog,which)->{
                    if(activeDragList!=this || !foreground || !isAttachedToWindow()) return;
                    if(deletion.getAsBoolean()) animateTrash();
                }).create();
            confirmation.setOnDismissListener(dialog->{
                confirmation=null;
                if(!committedTrash && !finishing) finish(true);
            });
            confirmation.show();
        }
        final void animateTrash() {
            if(activeDragList!=this) { finish(true); return; }
            committedTrash=true;
            ImageView image=null;
            if(ghost!=null) {
                image=new ImageView(MainActivity.this);
                image.setImageBitmap(ghost);
                int width=dp(118);
                int height=Math.max(dp(16),Math.min(expanded/2,Math.round(width*(float)ghost.getHeight()/ghost.getWidth())));
                trash.addView(image,0,new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
                image.setTranslationY(-dp(18));
                image.setAlpha(.85f);
            }
            final ImageView disappearing=image;
            trashAnimation=android.animation.ValueAnimator.ofFloat(0,1);
            trashAnimation.setDuration(360);
            trashAnimation.addUpdateListener(a->{
                float f=(Float)a.getAnimatedValue();
                trashIcon.openFraction(f<.25f?f/.25f:f>.70f?(1f-f)/.30f:1f);
                if(disappearing!=null) {
                    float progress=Math.max(0,Math.min(1,(f-.2f)/.5f));
                    disappearing.setTranslationY(-dp(18)+dp(26)*progress);
                    disappearing.setScaleX(1f-.9f*progress);
                    disappearing.setScaleY(1f-.9f*progress);
                    disappearing.setAlpha(.85f*(1-progress));
                }
            });
            trashAnimation.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animator) {
                    if(finishing || activeDragList!=DragCards.this) return;
                    if(foreground && interactionSounds!=null) interactionSounds.lid();
                    finish(true);
                }
            });
            trashAnimation.start();
        }
        final void abort() { finish(false); }
        final void discardDrop() { finish(true); }
        private void finish(boolean redraw) {
            if(finishing) return;
            finishing=true;
            edgeDirection=0;ui.removeCallbacks(edgeLoop);
            if(animation!=null) animation.cancel();
            if(trashAnimation!=null) trashAnimation.cancel();
            if(confirmation!=null) { AlertDialog dialog=confirmation; confirmation=null; dialog.dismiss(); }
            if(sourceIndex>=0 && sourceIndex<cards.size() && !committedTrash) cards.get(sourceIndex).setVisibility(View.VISIBLE);
            clearSpecialPreview();
            for(int i=0;i<slots.size();i++) { height(slots.get(i),baseGap(i));slots.get(i).setBackground(null); }
            trash.setVisibility(View.GONE);height(trash,0);
            while(trash.getChildCount()>1) trash.removeViewAt(0);
            ghost=null;
            if(activeDragList==this) {
                activeDragList=null;activeDragCard=null;dragging=false;touching=false;
                if(redraw) ui.post(()->{ if(!destroyed && !dragging && isAttachedToWindow()) MainActivity.this.draw(true); });
            }
            source=null;sourceIndex=-1;target=-1;trashDrop=false;committedTrash=false;finishing=false;
        }
    }

    private final class OverviewCards extends DragCards<Unit> {
        OverviewCards() {
            super(new ArrayList<>(units.values()),true);
            java.util.Map<Unit,View> views=new LinkedHashMap<>();
            List<List<Unit>> groups=new ArrayList<>();
            for(Unit unit:order) {
                views.put(unit,overviewCard(unit));
                groups.add(java.util.Collections.singletonList(unit));
            }
            build(views,groups);
        }
        @Override void attach(Unit unit,View card) {
            View link=(View)card.getTag();
            card.setTag(null);
            View.OnLongClickListener start=ignored->startMove(unit,card);
            card.setOnLongClickListener(start);
            link.setOnLongClickListener(start);
            link.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    int index=order.indexOf(unit);
                    if(index>0) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(0x010f0001,t("unit.move_up")));
                    if(index<order.size()-1) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(0x010f0002,t("unit.move_down")));
                }
                @Override public boolean performAccessibilityAction(View host,int action,Bundle args) {
                    int index=new ArrayList<>(units.values()).indexOf(unit);
                    if(!dragging && index>=0 && (action==0x010f0001 || action==0x010f0002)) {
                        int slot=action==0x010f0001?index-1:index+2;
                        if(slot>=0 && slot<=units.size() && moveOverviewUnit(unit,slot)) { update();return true; }
                    }
                    return super.performAccessibilityAction(host,action,args);
                }
            });
        }
        @Override boolean move(Unit unit,int slot) { return moveOverviewUnit(unit,slot); }
        @Override void droppedOnTrash(Unit unit) { confirmTrash(unit,()->removeUnitLocally(unit)); }
    }

    private DetailPanelOrder panelOrder(Unit unit) {
        return new DetailPanelOrder(store.get(unit.id,"detail.panels"));
    }

    private boolean savePanelOrder(Unit unit,DetailPanelOrder order) {
        if(units.get(unit.id)!=unit) return false;
        if(!prefs.edit().putString(AirconStore.key(unit.id,"detail.panels"),order.save()).commit()) {
            Toast.makeText(this,t("unit.order_failed"),Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    private String panelTitle(String id) {
        switch(id) {
            case "readings": return t("panel.readings");
            case "modes": return t("panel.modes");
            case "temperature": return t("rc.setpoint");
            case "fan": return t("rc.fan");
            case "flow": return t("rc.flow");
            case "entrust": return t("direction.entrust");
            case "silent": return "SILENT";
            case "sensor": return t("rc.tapo_sensor");
            case "log": return t("log.download");
            default: return id;
        }
    }

    private boolean featurePanel(String id) {
        return "entrust".equals(id)||"silent".equals(id);
    }

    private List<List<String>> detailGroups(List<String> order) {
        List<List<String>> groups=new ArrayList<>();
        boolean columns=detailColumns();
        int max=AdaptiveLayout.featureColumns(availableWidthDp(),getResources().getConfiguration().fontScale);
        for(int i=0;i<order.size();) {
            String id=order.get(i++);
            List<String> group=new ArrayList<>();
            group.add(id);
            if(columns && i<order.size()) {
                String next=order.get(i);
                if(("temperature".equals(id)&&"fan".equals(next))||("fan".equals(id)&&"temperature".equals(next))) {
                    group.add(next);i++;
                } else if(featurePanel(id)) {
                    while(i<order.size() && group.size()<max && featurePanel(order.get(i))) group.add(order.get(i++));
                }
            }
            groups.add(group);
        }
        return groups;
    }

    private TabletDetailLayout tabletLayout(Unit unit,DetailPanelOrder state) {
        String saved=store.get(unit.id,"detail.tablet");
        TabletDetailLayout layout=new TabletDetailLayout(saved,state);
        // Persist the initial migration once so future phone reordering cannot reshape the tablet.
        if(!layout.save().equals(saved)) prefs.edit().putString(AirconStore.key(unit.id,"detail.tablet"),layout.save()).commit();
        return layout;
    }

    private boolean saveTabletLayout(Unit unit,TabletDetailLayout layout) {
        if(units.get(unit.id)!=unit) return false;
        if(!prefs.edit().putString(AirconStore.key(unit.id,"detail.tablet"),layout.save()).commit()) {
            Toast.makeText(this,t("unit.order_failed"),Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    private final class DetailCards extends DragCards<String> {
        final Unit unit;
        final TabletDetailLayout tablet;
        final List<String> tabletVisible;
        final List<GridRow> gridRows=new ArrayList<>();
        final List<GridDrop> gridDrops=new ArrayList<>();
        int endGap,tabletTarget=-1;

        private final class GridDrop {
            final TabletDetailLayout.Target target;
            final FrameLayout view;
            GridDrop(TabletDetailLayout.Target target,FrameLayout view) { this.target=target;this.view=view; }
        }
        private final class GridRow {
            final TabletDetailLayout.Row row;
            final FrameLayout gap;
            final View line;
            final int gapIndex,cellIndex;
            GridRow(TabletDetailLayout.Row row,FrameLayout gap,View line,int gapIndex,int cellIndex) {
                this.row=row;this.gap=gap;this.line=line;this.gapIndex=gapIndex;this.cellIndex=cellIndex;
            }
        }

        DetailCards(Unit unit,DetailPanelOrder state,java.util.Map<String,View> panels,TabletDetailLayout tablet) {
            super(tablet==null?state.visible():tablet.visibleOrder(state.visible()),false);
            this.unit=unit;
            this.tablet=tablet;
            this.tabletVisible=state.visible();
            java.util.Map<String,View> views=new LinkedHashMap<>();
            for(String id:order) {
                FrameLayout wrapper=new FrameLayout(MainActivity.this);
                wrapper.setClipChildren(false);
                wrapper.setClipToPadding(false);
                wrapper.addView(panels.get(id),new FrameLayout.LayoutParams(-1,-2));
                views.put(id,wrapper);
            }
            if(tablet==null) build(views,detailGroups(order)); else buildGrid(views);
        }

        private int addGridGap(int row,FrameLayout gap) {
            gap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(gap,new LinearLayout.LayoutParams(-1,dp(7)));
            int index=gridDrops.size();
            gridDrops.add(new GridDrop(new TabletDetailLayout.Target(row,0,true),gap));
            gridDrops.add(new GridDrop(new TabletDetailLayout.Target(row,1,true),gap));
            return index;
        }

        private FrameLayout gridCell(String id,TabletDetailLayout.Kind type,java.util.Map<String,View> views) {
            FrameLayout cell=new FrameLayout(MainActivity.this);
            cell.setClipChildren(false);cell.setClipToPadding(false);
            if(type!=TabletDetailLayout.Kind.FULL) cell.setMinimumHeight(dp(type==TabletDetailLayout.Kind.TALL?110:44));
            if(id!=null) {
                View card=views.get(id);
                if(card==null || !order.get(cards.size()).equals(id)) throw new IllegalStateException("tablet order mismatch");
                cell.addView(card,new FrameLayout.LayoutParams(-1,-2));
                cards.add(card);attach(id,card);
            } else cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return cell;
        }

        private void buildGrid(java.util.Map<String,View> views) {
            for(TabletDetailLayout.Row item:tablet.visibleRows(tabletVisible)) {
                FrameLayout gap=new FrameLayout(MainActivity.this);
                int gapIndex=addGridGap(item.index,gap);
                View line;
                int cellIndex=-1;
                if(item.kind==TabletDetailLayout.Kind.FULL) {
                    line=gridCell(item.left,item.kind,views);
                } else {
                    LinearLayout pair=row();
                    pair.setGravity(Gravity.TOP);pair.setClipChildren(false);pair.setClipToPadding(false);
                    FrameLayout left=gridCell(item.left,item.kind,views),right=gridCell(item.right,item.kind,views);
                    weight(pair,left);add(pair,new View(MainActivity.this),7,1);weight(pair,right);
                    cellIndex=gridDrops.size();
                    gridDrops.add(new GridDrop(new TabletDetailLayout.Target(item.index,0,false),left));
                    gridDrops.add(new GridDrop(new TabletDetailLayout.Target(item.index,1,false),right));
                    line=pair;
                }
                addView(line,new LinearLayout.LayoutParams(-1,-2));
                gridRows.add(new GridRow(item,gap,line,gapIndex,cellIndex));
            }
            endGap=addGridGap(tablet.rowCount(),new FrameLayout(MainActivity.this));
        }

        @Override boolean keepDragSpace() { return tablet!=null; }
        @Override int initialDropSlot() { return tablet==null?super.initialDropSlot():-1; }
        @Override boolean stationaryDrop(String id) { return tablet==null?super.stationaryDrop(id):true; }
        @Override int dropSlotAt(float x,float y) { return tablet==null?super.dropSlotAt(x,y):tabletTarget; }
        @Override void clearSpecialPreview() { if(tablet!=null) showSlot(-1); }

        private int columnAt(String id,float x) {
            return TabletDetailLayout.kind(id)==TabletDetailLayout.Kind.FULL?0:x<getWidth()/2f?0:1;
        }
        @Override int slotAt(float x,float y) {
            if(tablet==null) return super.slotAt(x,y);
            String id=draggedItem();
            if(id==null) return -1;
            int column=columnAt(id,x);
            for(int k=0;k<gridRows.size();k++) {
                GridRow item=gridRows.get(k);
                android.graphics.Rect gap=bounds(item.gap),line=bounds(item.line);
                if(y<=gap.bottom) return item.gapIndex+column;
                if(y<line.bottom) {
                    int margin=Math.min(dp(12),line.height()/4);
                    if(item.cellIndex>=0 && TabletDetailLayout.kind(id)==item.row.kind
                            && y>=line.top+margin && y<=line.bottom-margin) {
                        int target=item.cellIndex+column;
                        if(tablet.accepts(id,gridDrops.get(target).target,tabletVisible)) return target;
                    }
                    int after=k+1<gridRows.size()?gridRows.get(k+1).gapIndex:endGap;
                    return (y<line.exactCenterY()?item.gapIndex:after)+column;
                }
            }
            return endGap+column;
        }
        @Override void showSlot(int next) {
            if(tablet==null) { super.showSlot(next);return; }
            String id=draggedItem();
            if(next>=0 && (next>=gridDrops.size() || !tablet.accepts(id,gridDrops.get(next).target,tabletVisible))) next=-1;
            if(next==tabletTarget) return;
            if(tabletTarget>=0) {
                GridDrop old=gridDrops.get(tabletTarget);
                if(old.target.insert) { old.view.removeAllViews();height(old.view,dp(7)); }
                else old.view.setForeground(null);
                if(next>=0 && interactionSounds!=null) interactionSounds.slide();
            }
            tabletTarget=next;
            if(next<0) return;
            GridDrop drop=gridDrops.get(next);
            if(drop.target.insert) {
                View preview=new View(MainActivity.this);
                preview.setBackground(shape(0x28688CC8,12,BLUE));
                preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                boolean full=TabletDetailLayout.kind(id)==TabletDetailLayout.Kind.FULL;
                int width=full?-1:Math.max(1,(getWidth()-dp(7))/2);
                FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(width,-1,
                    drop.target.column==0?Gravity.LEFT:Gravity.RIGHT);
                params.topMargin=dp(3);params.bottomMargin=dp(3);
                drop.view.addView(preview,params);
                height(drop.view,Math.max(dp(44),dragHeight())+dp(6));
            } else drop.view.setForeground(shape(0x30688CC8,12,BLUE));
        }

        private boolean moveAccessible(String id,int direction) {
            DetailPanelOrder state=panelOrder(unit);
            TabletDetailLayout current=tabletLayout(unit,state);
            if(!state.visible().equals(tabletVisible) || !current.save().equals(tablet.save())) return false;
            TabletDetailLayout.Target target=current.accessibleTarget(id,direction,state.visible());
            return target!=null && current.move(id,target,state.visible()) && saveTabletLayout(unit,current);
        }
        private void bindDrag(View view,View.OnLongClickListener start) {
            if(view.isEnabled() && view.isClickable() && !view.isLongClickable()) view.setOnLongClickListener(start);
            if(view instanceof android.view.ViewGroup) {
                android.view.ViewGroup parent=(android.view.ViewGroup)view;
                for(int i=0;i<parent.getChildCount();i++) bindDrag(parent.getChildAt(i),start);
            }
        }
        @Override void attach(String id,View card) {
            View.OnLongClickListener start=ignored->startMove(id,card);
            card.setOnLongClickListener(start);
            bindDrag(card,start);
            card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    int index=order.indexOf(id);
                    if(index>0) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(0x010f0001,t("unit.move_up")));
                    if(index<order.size()-1) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(0x010f0002,t("unit.move_down")));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(0x010f0003,t("panel.hide",panelTitle(id))));
                }
                @Override public boolean performAccessibilityAction(View host,int action,Bundle args) {
                    if(!dragging && units.get(unit.id)==unit) {
                        DetailPanelOrder state=panelOrder(unit);
                        int index=order.indexOf(id);
                        if(index>=0 && (action==0x010f0001 || action==0x010f0002)) {
                            int slot=action==0x010f0001?index-1:index+2;
                            boolean changed=tablet!=null?moveAccessible(id,action==0x010f0001?-1:1)
                                :slot>=0 && slot<=state.visible().size() && move(id,slot);
                            if(changed) { update();return true; }
                        } else if(action==0x010f0003 && state.hide(id) && savePanelOrder(unit,state)) {
                            if(interactionSounds!=null) interactionSounds.lid();
                            update();return true;
                        }
                    }
                    return super.performAccessibilityAction(host,action,args);
                }
            });
        }

        @Override boolean move(String id,int slot) {
            DetailPanelOrder state=panelOrder(unit);
            if(tablet==null) {
                if(!state.visible().equals(order)) return false;
                return !state.move(id,slot)||savePanelOrder(unit,state);
            }
            if(slot<0 || slot>=gridDrops.size() || !state.visible().equals(tabletVisible)) return false;
            TabletDetailLayout current=tabletLayout(unit,state);
            if(!current.save().equals(tablet.save())) return false;
            TabletDetailLayout.Target target=gridDrops.get(slot).target;
            if(!current.accepts(id,target,state.visible())) return false;
            return !current.move(id,target,state.visible()) || saveTabletLayout(unit,current);
        }
        @Override void droppedOnTrash(String id) {
            DetailPanelOrder state=panelOrder(unit);
            if(state.hide(id) && savePanelOrder(unit,state)) animateTrash(); else discardDrop();
        }
    }

    private void restorePanel(Unit unit,String id) {
        DetailPanelOrder state=panelOrder(unit);
        if(state.restore(id) && savePanelOrder(unit,state)) {
            if(interactionSounds!=null) interactionSounds.restore();
            update();
        }
    }

    private void chooseHiddenPanel(Unit unit) {
        List<String> hidden=panelOrder(unit).hidden();
        if(hidden.isEmpty()) return;
        if(hidden.size()==1) { restorePanel(unit,hidden.get(0));return; }
        String[] names=new String[hidden.size()];
        for(int i=0;i<names.length;i++) names[i]=panelTitle(hidden.get(i));
        dialogBuilder().setTitle(t("panel.add")).setItems(names,(dialog,index)->restorePanel(unit,hidden.get(index)))
            .setNegativeButton(t("common.cancel"),null).show();
    }

    private View connectionBadge(Unit unit, boolean detail) {
        boolean demo=LocalAircon.DEMO.equals(unit.address);
        boolean connected=online(unit);
        LinearLayout row=row();
        View light=new View(this);
        light.setBackground(shape(connected ? 0xFF18B838 : 0xFF8DA8BF, 8, 0));
        add(row,light,9,9);
        add(row,new View(this),5,1);
        String description = demo?t("demo.simulated"):connected?t(detail?"rc.online":"rc.wifi"):connectionLabel(unit);
        TextView status=label(description,12,false,NAVY);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setContentDescription(description);
        weight(row,status);
        return row;
    }

    private void showUnitInfo(Unit unit) {
        AirconStore.Connection link = unit.client.connection();
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(12), dp(20), dp(16));
        infoRow(panel, t("common.name"), unitName(unit));
        boolean demo = LocalAircon.DEMO.equals(unit.address);
        infoRow(panel, "IP", demo ? null : unit.address);
        infoRow(panel, "MAC", link.mac);
        infoRow(panel, unit.client.isDaikin()?"Daikin":"WF-RAC", unit.client.profile());
        infoRow(panel, t("transport.title"), link.scheme == null ? null : protocol(link.scheme));
        infoRow(panel, t("info.connection"), demo ? t("demo.simulated") : online(unit) ? t("unit.wifi") : connectionLabel(unit));
        Long mean = unit.diagnostics.meanStatusMillis(link.scheme);
        infoRow(panel, t("info.latency"), mean == null ? null : mean + " ms (n=" + unit.diagnostics.statusSamples(link.scheme) + ")");
        unit.usage.ensureDay(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        TextView runtimeView = infoRow(panel, t("info.runtime"), durationText(unit.usage.hasRuntime, unit.usage.runtimeMillis));
        TextView sessionView = infoRow(panel, t("info.session_runtime"), sessionRuntimeText(unit));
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
            .setNeutralButton(t("unit.manage"), (d,w) -> manageUnit(unit))
            .setPositiveButton(t("common.close"), null).show();
        ui.postDelayed(new Runnable() { public void run() {
            if (destroyed || !info.isShowing()) return;
            unit.usage.ensureDay(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
            runtimeView.setText(durationText(unit.usage.hasRuntime, unit.usage.runtimeMillis));
            sessionView.setText(sessionRuntimeText(unit));
            compressorView.setText(durationText(unit.usage.hasCompressor, unit.usage.compressorMillis));
            ui.postDelayed(this, 1000);
        } }, 1000);
    }

    private String sessionRuntimeText(Unit unit) {
        if (!unit.usage.hasSession()) return "—";
        boolean live = foreground && online(unit) && unit.frame.verifiedStatus;
        String value = durationText(true, unit.usage.sessionMillis(System.currentTimeMillis(), live));
        return live ? value : t("rc.last_reported", value);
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
        java.util.Map<String,View> panels=new LinkedHashMap<>();
        LinearLayout identity = row();
        LinearLayout words = column();
        TextView name = label(unitName(unit),21,true,NAVY);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(words,name,-1,-2);
        TextView module=label(LocalAircon.DEMO.equals(unit.address) ? t("demo.simulated") : unit.client.isDaikin()?"Daikin · BRP069  ›":"MHI WF-RAC  ›",
            12,false,NAVY);
        module.setMinHeight(dp(24));
        module.setGravity(Gravity.CENTER_VERTICAL);
        bindClick(module,t("info.title"),()->showUnitInfo(unit));
        add(words,module,-1,-2);
        if (!LocalAircon.DEMO.equals(unit.address)) add(words,connectionBadge(unit,true),-1,-2);
        weight(identity,words);
        FrameLayout hero=new FrameLayout(this);
        hero.addView(new Rc2Artwork(this,power(unit)?"air":"unit",BLUE),
            new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        weight(identity,hero,69);
        FrameLayout power = new FrameLayout(this);
        power.setBackground(power(unit) ? surface(26,0xFF71E64F,0xFF21C439,0xFF09892C,0xFFD3FFDE)
            : surface(26,0xFFFFFFFF,0xFFDDEAF5,0xFFB6CBDD,0xFFF9FDFF));
        power.setElevation(dp(3));
        power.addView(new Rc2Artwork(this,"power",power(unit)?Color.WHITE:BLUE_LINK),
            new FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER));
        bindClick(power,t("unit.power",unitName(unit)),()->change(unit,AirconFrame.Field.POWER,power(unit)?0:1));
        power.setEnabled(available(unit));
        power.setAlpha(power.isEnabled()?1f:.55f);
        add(identity,new View(this),7,1);
        add(identity,power,43,43);
        add(content,identity,-1,-2);
        gap(content,5);

        LinearLayout readings = compactCard();
        weight(readings,temperatureReading("home",t("temperature.inside"),indoor(unit)));
        divider(readings,0xFF9BBBDC,24);
        weight(readings,temperatureReading("cloud",t("temperature.outside"),outdoor(unit)));
        if (online(unit) && Boolean.TRUE.equals(unit.frame.compressorRunning)) {
            View bolt = new Rc2Artwork(this,"bolt",0xFF996017);
            bolt.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            bolt.setContentDescription(t("info.compressor"));
            add(readings,bolt,17,17);
        }
        if (online(unit) && Boolean.TRUE.equals(unit.frame.defrosting)) {
            View snow = new Rc2Artwork(this,"cool",BLUE_LINK);
            snow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            snow.setContentDescription(t("info.defrost"));
            add(readings,snow,17,17);
        }
        panels.put("readings",readings);

        add(content, detailFeedback(unit), -1, -2);

        boolean controls = operatingControls(unit);
        LinearLayout modes = compactCard();
        modes.setPadding(dp(4),dp(3),dp(4),dp(3));
        int[] modeValues = {AirconFrame.COOL,AirconFrame.HEAT,AirconFrame.DRY,AirconFrame.FAN_ONLY};
        for(int value:modeValues) {
            // IZ-085: Fan-only is an ordinary operating mode, like Cool/Heat/Dry (capability != state).
            boolean selected=mode(unit)==value;
            LinearLayout tile=column();
            tile.setSelected(selected);
            tile.setGravity(Gravity.CENTER);
            tile.setMinimumHeight(dp(43));
            tile.setPadding(dp(2),dp(4),dp(2),dp(4));
            if(selected) modeAccent(tile, value);
            int tint=selected && value!=AirconFrame.DRY ? Color.WHITE : NAVY;
            add(tile,new Rc2Artwork(this,modeIcon(value),tint),20,20);
            String wording = modeLabel(value);
            TextView caption=label(wording,11,selected,tint);
            caption.setGravity(Gravity.CENTER);
            add(tile,caption,-1,-2);
            String description=wording;
            if(selected && unit.commands.desired(AirconFrame.Field.MODE)!=null)
                description += " · " + t("command.queued");
            else if(selected && (!online(unit) || unit.frame==null || !unit.frame.verifiedStatus))
                description += " · " + t("unit.stale");
            bindClick(tile,description,()->change(unit,AirconFrame.Field.MODE,value));
            tile.setEnabled(controls);
            // Preserve any reported selected mode's accent without enabling blocked controls.
            tile.setAlpha((tile.isEnabled() || selected)?1f:.53f);
            weight(modes,tile);
        }
        panels.put("modes",modes);

        boolean pairControls=detailColumns();
        LinearLayout setpointPanel=detailPanel();
        setpointPanel.setMinimumHeight(dp(pairControls?110:74));
        setpointPanel.setPadding(dp(8),dp(8),dp(8),dp(8));
        if(pairControls) {
            add(setpointPanel,label(t("rc.setpoint"),14,true,NAVY),-1,-2);
            gap(setpointPanel,6);
        }
        LinearLayout setpoint=row();
        setpoint.setPadding(dp(pairControls?0:22),0,dp(pairControls?0:22),0);
        double value=temperature(unit);
        add(setpoint,tempAction("−","temperature.down",controls && unit.frame.temperatureSupported && TemperatureLimits.canStep(value,-1),
            ()->stepTemperature(unit,-1)),43,43);
        LinearLayout degrees=column();
        degrees.setGravity(Gravity.CENTER);
        TextView reading=label(unit.frame!=null?format(value):"—",pairControls?29:42,true,NAVY);
        reading.setGravity(Gravity.CENTER);
        add(degrees,reading,-1,-2);
        TextView caption=label(t("rc.setpoint"),12,false,NAVY);
        caption.setGravity(Gravity.CENTER);
        if (!pairControls) add(degrees,caption,-1,-2);
        weight(setpoint,degrees);
        add(setpoint,tempAction("+","temperature.up",controls && unit.frame.temperatureSupported && TemperatureLimits.canStep(value,1),
            ()->stepTemperature(unit,1)),43,43);
        add(setpointPanel,setpoint,-1,-2);
        panels.put("temperature",setpointPanel);
        panels.put("fan",compactFan(unit,controls,pairControls));
        panels.put("flow",compactFlow(unit,controls&&!unit.client.isDaikin()));
        List<LinearLayout> features=compactAirflow(unit,controls&&!unit.client.isDaikin());
        panels.put("entrust",features.get(0));
        panels.put("silent",features.get(1));

        LinearLayout sensor = compactCard();
        add(sensor,new Rc2Artwork(this,"tapo",BLUE_LINK),22,22);
        add(sensor,new View(this),9,1);
        LinearLayout sensorWords=column();
        add(sensorWords,label(t("rc.tapo_sensor"),14,true,NAVY),-1,-2);
        String sensorName = unit.sensorId == null ? t("sensor.link") : unit.sensorName;
        if (unit.sensorStale && Double.isFinite(unit.sensorTemperature)) sensorName += " · " + t("rc3.stale");
        add(sensorWords,label(sensorName,12,false,NAVY),-1,-2);
        weight(sensor,sensorWords);
        if (unit.sensorId!=null) {
            divider(sensor,0xFFB2CCE5,21);
            add(sensor,label(unit.readingSensor?t("sensor.reading"):
                Double.isFinite(unit.sensorTemperature)?format(unit.sensorTemperature):t("sensor.unavailable"),
                12,true,NAVY),-2,-2);
            if(!unit.readingSensor && Double.isFinite(unit.sensorHumidity)) {
                divider(sensor,0xFFB2CCE5,21);
                add(sensor,new Rc2Artwork(this,"drop",BLUE_LINK),14,15);
                add(sensor,label(NumberFormat.getPercentInstance(translations.locale()).format(unit.sensorHumidity/100),
                    12,true,NAVY),-2,-2);
            }
        }
        add(sensor,new Rc2Artwork(this,"chevron",NAVY),17,20);
        bindClick(sensor,t(unit.sensorId==null?"sensor.link":"sensor.unlink"),
            ()->{ if(unit.sensorId==null) setupSensor(unit); else confirmUnlinkSensor(unit); });
        panels.put("sensor",sensor);
        int number=new ArrayList<>(units.keySet()).indexOf(unit.id)+1;
        panels.put("log",menuCardView("file",t("log.download"),null,()->{ if (!exporting) exportLog(unit,number); }));
        DetailPanelOrder state=panelOrder(unit);
        add(content,new DetailCards(unit,state,panels,detailColumns()?tabletLayout(unit,state):null),-1,-2);
        if(!state.hidden().isEmpty()) menuCard(content,"plus",t("panel.add"),null,()->chooseHiddenPanel(unit));
    }

    // One fixed text line, including when empty. Formatting never changes command state.
    private LinearLayout detailFeedback(Unit unit) {
        LinearLayout slot = column();
        TextView notice = label("", 13, true, BLUE_LINK);
        notice.setSingleLine(true);
        notice.setLines(1);
        notice.setIncludeFontPadding(true);
        notice.setFallbackLineSpacing(false);
        notice.setEllipsize(android.text.TextUtils.TruncateAt.END);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(slot, notice, -1, -2);

        class Feedback {
            String message = "", details = "";
            boolean failed, canOpen;

            boolean reconnectAvailable() {
                return !destroyed && foreground && units.get(unit.id) == unit
                    && routeAllows(unit) && !online(unit) && unit.error != null
                    && rateLimitRemaining(unit)==0 && unit.rateLimitRetryAt==0;
            }

            void format() {
                int width = Math.max(0, notice.getWidth()
                    - notice.getCompoundPaddingLeft() - notice.getCompoundPaddingRight());
                StatusLine.Result result = StatusLine.fit(message, t("status.more"), width,
                    translations.locale(), text -> android.text.Layout.getDesiredWidth(text, notice.getPaint()));
                canOpen = !message.isEmpty() && (result.overflow || failed || !details.equals(message));
                if (!result.text.contentEquals(notice.getText())) notice.setText(result.text);
                if (notice.isClickable() != canOpen) notice.setClickable(canOpen);
                if (notice.isFocusable() != canOpen) notice.setFocusable(canOpen);
                int flags = notice.getPaintFlags();
                int desired = canOpen && !result.overflow ? flags | Paint.UNDERLINE_TEXT_FLAG
                    : flags & ~Paint.UNDERLINE_TEXT_FLAG;
                if (flags != desired) notice.setPaintFlags(desired);
                String description = canOpen ? details + "\n" + t("status.open") : null;
                if (!android.text.TextUtils.equals(description, notice.getContentDescription()))
                    notice.setContentDescription(description);
                int visibility = message.isEmpty() ? View.INVISIBLE : View.VISIBLE;
                if (notice.getVisibility() != visibility) notice.setVisibility(visibility);
            }

            void render() {
                long remaining = externalRemaining(unit);
                boolean pending = unit.commands.isPending() || unit.writing;
                failed = routeAllows(unit) && !online(unit) && unit.error != null;
                long cooling=routeAllows(unit)?rateLimitRemaining(unit):0;
                boolean stale = ConnectionFeedback.lastKnown(connectionState(unit), unit.frame != null);
                String connection = !online(unit) ? connectionLabel(unit) : "";
                message = cooling>0 ? t("rc4.cooldown", PollPolicy.secondsRemaining(cooling))
                    : remaining > 0 ? t("info.external", (remaining + 999)/1000)
                    : android.os.SystemClock.elapsedRealtime() < unit.externalNoticeUntil ? t("info.external_notice")
                    : unit.commandError != null ? unit.commandError.split("\\n", 2)[0]
                    : !connection.isEmpty() ? connection
                    : pending ? pendingLabel(unit) : "";
                details = message;
                if (cooling>0 && remaining>0) details += "\n\n" + t("info.external", (remaining+999)/1000);
                if (unit.commandError != null && !details.equals(unit.commandError))
                    details = message.equals(unit.commandError.split("\\n",2)[0]) ? unit.commandError : details + "\n\n" + unit.commandError;
                if (!connection.isEmpty() && !message.equals(connection)) details += "\n\n" + connection;
                if (stale) details += "\n\n" + t("unit.stale");
                if (failed && !details.contains(unit.error)) details += "\n\n" + unit.error;
                format();
            }

            void open() {
                if (!canOpen || destroyed || !foreground) return;
                // The dialog is a snapshot of the displayed message, not a later status.
                AlertDialog.Builder builder = dialogBuilder().setTitle(t("status.title"))
                    .setMessage(details).setPositiveButton(t("common.close"), null);
                if (failed && reconnectAvailable()) builder.setNeutralButton(t("unit.retry"), (d,w) -> {
                    if (reconnectAvailable()) refresh(unit);
                });
                builder.show();
            }
        }
        Feedback feedback = new Feedback();
        notice.setOnClickListener(v -> feedback.open());
        notice.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol) feedback.format();
        });
        feedback.render();
        ui.postDelayed(new Runnable() {
            private boolean wasLocked = externalRemaining(unit) > 0;
            private boolean wasThrottled = rateLimitRemaining(unit)>0;
            @Override public void run() {
                if (destroyed || !foreground || !unit.id.equals(page) || !slot.isAttachedToWindow()) return;
                boolean locked = externalRemaining(unit) > 0;
                boolean throttled = rateLimitRemaining(unit)>0;
                if ((wasLocked && !locked) || (wasThrottled && !throttled)) {
                    wasLocked = locked;
                    wasThrottled = throttled;
                    updateUnit(unit);
                }
                wasLocked = locked;
                wasThrottled = throttled;
                feedback.render();
                ui.postDelayed(this, 1000);
            }
        }, 1000);
        return slot;
    }

    private void stepTemperature(Unit unit,int direction) {
        double value=temperature(unit);
        if (!operatingControls(unit) || !TemperatureLimits.canStep(value,direction)) return;
        change(unit,AirconFrame.Field.TEMPERATURE,TemperatureLimits.step(value,direction));
    }

    private View tempAction(String text,String name,boolean enabled,Runnable action) {
        TextView button = button(text,26,BLUE_CARD,BLUE_LINK);
        button.setBackground(enabled?surface(24,0xFFF1FAFF,0xFFD7EDFF,0xFFC9E4FF,0xFFE9F7FF)
            :surface(24,0xFFE9EDF1,0xFFDCE2E9,0xFFD5DCE4,0xFFF0F2F4));
        button.setTextColor(enabled?BLUE_LINK:0xFF929EAA);
        button.setElevation(dp(enabled?2:0));
        bindClick(button,t(name),action);
        button.setEnabled(enabled);
        button.setClickable(enabled);
        return button;
    }

    private String modeIcon(int mode) {
        if(mode==AirconFrame.COOL) return "cool";
        if(mode==AirconFrame.HEAT) return "heat";
        if(mode==AirconFrame.DRY) return "drop";
        return "fan";
    }

    private View temperatureReading(String icon,String title,double value) {
        LinearLayout reading=row();
        reading.setGravity(Gravity.CENTER);
        add(reading,new Rc2Artwork(this,icon,NAVY),24,24);
        add(reading,new View(this),6,1);
        LinearLayout words=column();
        add(words,label(title,11,false,NAVY),-2,-2);
        add(words,label(format(value),16,true,NAVY),-2,-2);
        add(reading,words,-2,-2);
        return reading;
    }

    private View compactFan(Unit unit, boolean controls, boolean stacked) {
        LinearLayout card=stacked?detailPanel():compactCard();
        card.setPadding(dp(8),dp(stacked?8:3),dp(6),dp(stacked?8:3));
        LinearLayout heading=stacked?row():card;
        add(heading,new Rc2Artwork(this,"fan",BLUE_LINK),21,21);
        add(heading,new View(this),5,1);
        TextView fanHeading=label(t("rc.fan"),stacked?14:12,true,NAVY);
        if(mode(unit)==AirconFrame.DRY) {
            String restriction=t("rc.fan") + " · " + t("mode.dry") + " · " + t("info.unavailable");
            fanHeading.setContentDescription(restriction);
            fanHeading.setTooltipText(restriction);
        }
        add(heading,fanHeading,-2,-2);
        add(heading,new View(this),5,1);
        LinearLayout buttons=card;
        if(stacked) {
            card.setMinimumHeight(dp(110));
            add(card,heading,-1,-2); gap(card,6);
            buttons=row(); add(card,buttons,-1,-2);
        }
        int speed=fan(unit);
        boolean daikin=unit.client.isDaikin();
        int max=daikin?5:4;
        boolean quiet=daikin&&speed==DaikinProtocol.QUIET;
        int downValue=daikin&&speed==1?DaikinProtocol.QUIET:Math.max(1,speed-1);
        int upValue=quiet||speed<=0?1:Math.min(max,speed+1);
        boolean enabled=controls && mode(unit)!=AirconFrame.DRY && unit.frame.fanSupported;
        TextView auto=button(t("fan.auto"),12,speed==0?BLUE:Color.TRANSPARENT,NAVY);
        bindClick(auto,t("fan.auto"),()->change(unit,AirconFrame.Field.FAN,0));
        auto.setEnabled(enabled); auto.setAlpha(enabled?1f:.5f);
        add(buttons,auto,46,43);
        TextView down=button("‹",23,Color.TRANSPARENT,BLUE_LINK);
        bindClick(down,downValue==DaikinProtocol.QUIET?t("fan.quiet"):t("fan.level",downValue),()->change(unit,AirconFrame.Field.FAN,downValue));
        down.setEnabled(enabled && !quiet && speed>(daikin?0:1)); down.setAlpha(down.isEnabled()?1f:.35f);
        add(buttons,down,38,43);
        FanBars bars=new FanBars(this,max,quiet?0:speed);
        bars.setContentDescription(quiet?t("fan.quiet"):speed==0?t("fan.auto"):speed>0?t("fan.level",speed):"—");
        if(quiet) add(buttons,label(t("fan.quiet"),10,true,BLUE_LINK),-2,-2);
        bars.setAlpha(enabled?1f:.5f);
        weight(buttons,bars,43);
        TextView up=button("›",23,Color.TRANSPARENT,BLUE_LINK);
        bindClick(up,t("fan.level",upValue),()->change(unit,AirconFrame.Field.FAN,upValue));
        up.setEnabled(enabled && (quiet||speed<max)); up.setAlpha(up.isEnabled()?1f:.35f);
        add(buttons,up,38,43);
        return card;
    }

    private View compactFlow(Unit unit, boolean controls) {
        LinearLayout card=detailPanel();
        card.setPadding(dp(8),dp(3),dp(8),dp(3));
        LinearLayout head=row();
        add(head,new Rc2Artwork(this,"flow",BLUE_LINK),23,23);
        add(head,new View(this),6,1);
        LinearLayout words=column();
        add(words,label(t("rc.flow"),14,true,NAVY),-1,-2);
        add(words,label(t("rc.flow_summary",directionLabel(directionValue(unit,AirconFrame.Field.HORIZONTAL),7),
            directionLabel(directionValue(unit,AirconFrame.Field.VERTICAL),4)),11,false,BLUE_LINK),-1,-2);
        weight(head,words);
        add(head,new Rc2Artwork(this,showDirections?"up":"down",NAVY),18,20);
        head.setMinimumHeight(dp(44));
        bindClick(head,t("rc.flow"),()->{showDirections=!showDirections;update();});
        add(card,head,-1,-2);
        if(showDirections) {
            addDirection(card,unit,t("direction.horizontal"),AirconFrame.Field.HORIZONTAL,7,
                directionValue(unit,AirconFrame.Field.HORIZONTAL),controls);
            addDirection(card,unit,t("direction.vertical"),AirconFrame.Field.VERTICAL,4,
                directionValue(unit,AirconFrame.Field.VERTICAL),controls);
        }
        SwipePanel swipe=new SwipePanel(this,()->{showDirections=!showDirections;update();});
        swipe.addView(card,new FrameLayout.LayoutParams(-1,-2));
        return swipe;
    }

    private String directionLabel(int value,int total) {
        return value < 0 || value > total ? t("rc3.unknown") : value == 0 ? t("direction.swing") : value + " / " + total;
    }

    private List<LinearLayout> compactAirflow(Unit unit, boolean controls) {
        Boolean entrust=displayedEntrust(unit);
        String entrustStatus=unit.commands.desired(AirconFrame.Field.ENTRUST)!=null
            ? t(unit.verifyingCommand?"airflow.verifying":"airflow.requested",airflowState(entrust))
            : unit.entrustMessage==null?airflowState(entrust):unit.entrustMessage;
        List<LinearLayout> features=new ArrayList<>();
        features.add(featureCard("cube",t("direction.entrust"),entrustStatus,entrust,controls,()->showEntrust(unit)));
        Boolean actual=online(unit)&&!unit.quietStatusStale?unit.frame.outdoorQuiet:null;
        Integer requested=unit.commands.desired(AirconFrame.Field.SILENT);
        Boolean unconfirmed=unconfirmedQuiet(unit);
        String status=requested!=null?t(unit.verifyingCommand?"airflow.verifying":"airflow.requested",quietState(requested==1))
            : actual!=null?quietState(actual)
            : unconfirmed!=null?t("quiet.unconfirmed",quietState(unconfirmed))
            : unit.lastOutdoorQuiet==null?quietState(null):t("rc.last_reported",quietState(unit.lastOutdoorQuiet));
        features.add(featureCard("moon","SILENT",status,requested!=null?Boolean.valueOf(requested==1):actual,
            controls,()->showOutdoorQuiet(unit)));
        return features;
    }

    private LinearLayout featureCard(String icon,String title,String subtitle,Boolean value,boolean enabled,Runnable action) {
        LinearLayout card=compactCard();
        card.setPadding(dp(10),dp(3),dp(9),dp(3));
        card.setMinimumHeight(dp(44));
        add(card,new Rc2Artwork(this,icon,BLUE_LINK),24,24);
        add(card,new View(this),9,1);
        LinearLayout words=column();
        add(words,label(title,14,true,NAVY),-1,-2);
        add(words,label(subtitle,11,false,NAVY),-1,-2);
        weight(card,words);
        if(value!=null) {
            Switch toggle=accentSwitch(value);
            toggle.setClickable(false);
            toggle.setFocusable(false);
            toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            add(card,toggle,47,37);
        } else {
            add(card,new Rc2Artwork(this,action==null?"info":"chevron",BLUE_LINK),16,18);
        }
        if(action!=null) bindClick(card,title + " · " + subtitle,action);
        card.setEnabled(enabled);
        card.setAlpha(enabled?1f:.60f);
        return card;
    }

    private void showEntrust(Unit unit) {
        AlertDialog.Builder chooser=dialogBuilder().setTitle(t("direction.entrust"))
            .setMessage(t("direction.entrust_help")+"\n\n"+t("airflow.current",airflowState(confirmedEntrust(unit))))
            .setNeutralButton(t("common.close"),null);
        if(operatingControls(unit)) {
            chooser.setNegativeButton(t("airflow.disable"),(d,w)->change(unit,AirconFrame.Field.ENTRUST,0));
            if(entrustCanStart(unit)) chooser.setPositiveButton(t("airflow.enable"),(d,w)->change(unit,AirconFrame.Field.ENTRUST,1));
        }
        chooser.show();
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

    // Count only verified foreground observations; do not infer usage across disconnected intervals.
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
        } else {
            // Never join two verified samples across an intervening invalid or background status.
            unit.usage.breakObservation();
        }
        if(unit.client.isDaikin())return;
        String profile = unit.client.capabilityProfile();
        boolean profileChanged = !profile.isEmpty() && !profile.equals(unit.airflowProfile);
        if (profileChanged) {
            unit.airflowProfile = profile;
            unit.lastEntrust = null;
        }
        AirconStore.Connection identity = unit.client.connection();
        String quietKey = AirconStore.key(unit.id, "quiet.last");
        String quietPrefix = identity.identified() && !profile.isEmpty()
            ? identity.device + "/" + identity.mac + "/" + profile + "/" : null;
        if (profileChanged && status.verifiedStatus) {
            String remembered = store.get(unit.id, "quiet.last");
            unit.lastOutdoorQuiet = readRememberedQuiet(quietPrefix, remembered);
            unit.quietObservedAt = unit.lastOutdoorQuiet == null ? 0 : prefs.getLong(quietKey + ".time", 0);
            unit.pendingQuiet = readRememberedQuiet(quietPrefix, store.get(unit.id, "quiet.pending"));
            unit.pendingQuietAt = unit.pendingQuiet == null ? 0 : prefs.getLong(AirconStore.key(unit.id, "quiet.pending") + ".time", 0);
            unit.quietStatusStale = true;
        }
        if (!profile.isEmpty() && Boolean.TRUE.equals(status.entrust) && !entrustVerified(unit)) {
            prefs.edit().putString(AirconStore.key(unit.id, "entrust.profile"), profile).apply();
            unit.diagnostics.record("WF-RAC · 3D Auto verified by active state with valid frame checksum");
        }
        if (status.verifiedStatus && !status.reducedStatus && status.entrust != null) {
            if (!java.util.Objects.equals(unit.lastEntrust, status.entrust))
                unit.diagnostics.record("WF-RAC · 3D Auto observed · " + (status.entrust ? "ON" : "OFF"));
            unit.lastEntrust = status.entrust;
        }
        if (status.verifiedStatus && status.outdoorQuiet != null) {
            unit.lastOutdoorQuiet = status.outdoorQuiet;
            unit.quietObservedAt = System.currentTimeMillis();
            unit.quietStatusStale = false;
            if (unit.pendingQuiet != null) {
                unit.diagnostics.record("WF-RAC · SILENT unconfirmed request resolved by verified status · "
                    + (status.outdoorQuiet.equals(unit.pendingQuiet) ? "matches" : "differs"));
                setPendingQuiet(unit, null);
            }
            if (quietPrefix != null) {
                String observation = quietPrefix + (status.outdoorQuiet ? "ON" : "OFF");
                long persisted = prefs.getLong(quietKey + ".time", 0);
                if (!observation.equals(store.get(unit.id, "quiet.last"))
                        || unit.quietObservedAt - persisted >= 60000) {
                    prefs.edit().putString(quietKey, observation)
                        .putLong(quietKey + ".time", unit.quietObservedAt).apply();
                }
            }
        }
    }

    // IZ-012: persist only that a SILENT write was attempted and not yet verified; never a guessed state.
    private void setPendingQuiet(Unit unit, Boolean requested) {
        String key = AirconStore.key(unit.id, "quiet.pending");
        AirconStore.Connection identity = unit.client.connection();
        String profile = unit.client.capabilityProfile();
        String prefix = identity.identified() && profile != null && !profile.isEmpty()
            ? identity.device + "/" + identity.mac + "/" + profile + "/" : null;
        unit.pendingQuiet = requested;
        unit.pendingQuietAt = requested == null ? 0 : System.currentTimeMillis();
        if (requested == null || prefix == null) prefs.edit().remove(key).remove(key + ".time").apply();
        else prefs.edit().putString(key, prefix + (requested ? "ON" : "OFF")).putLong(key + ".time", unit.pendingQuietAt).apply();
    }

    private Boolean unconfirmedQuiet(Unit unit) {
        return unit.pendingQuiet != null && unit.pendingQuietAt > unit.quietObservedAt ? unit.pendingQuiet : null;
    }

    private static Boolean readRememberedQuiet(String prefix, String value) {
        if (prefix == null) return null;
        if ((prefix + "ON").equals(value)) return Boolean.TRUE;
        if ((prefix + "OFF").equals(value)) return Boolean.FALSE;
        return null;
    }

    private boolean entrustVerified(Unit unit) {
        String profile = unit.client.capabilityProfile();
        return !profile.isEmpty() && profile.equals(store.get(unit.id, "entrust.profile"));
    }

    private Boolean confirmedEntrust(Unit unit) {
        return online(unit) && unit.frame.verifiedStatus && !unit.frame.reducedStatus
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

    private String airflowState(Boolean active) {
        return t(active == null ? "direction.entrust_unknown" : active
            ? "direction.entrust_on" : "direction.entrust_off");
    }

    private String quietState(Boolean active) {
        return active == null ? airflowState(null) : t(active ? "quiet.active" : "quiet.normal");
    }

    private void showOutdoorQuiet(Unit unit) {
        Boolean confirmed = online(unit) && !unit.quietStatusStale ? unit.frame.outdoorQuiet : null;
        String detail = t("quiet.help") + "\n\n" + t("airflow.current", quietState(confirmed));
        if (confirmed != null && unit.frame.quietTailOutsideCrc) detail += "\n" + t("quiet.tail_note");
        Boolean unconfirmed = confirmed == null ? unconfirmedQuiet(unit) : null;
        if (unconfirmed != null) detail += "\n" + t("quiet.unconfirmed", quietState(unconfirmed));
        if (confirmed == null && unit.lastOutdoorQuiet != null) {
            detail += "\n" + t("rc.last_reported", quietState(unit.lastOutdoorQuiet));
            if (unit.quietObservedAt > 0) {
                java.text.DateFormat observation = java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, translations.locale());
                detail += " · " + observation.format(new java.util.Date(unit.quietObservedAt));
            }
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
                    // Original iziAirco ray art: fixed positions 2 and 4 have mixed vane angles.
                    int active = position == 2 ? (group == 0 ? -1 : 0)
                        : position == 4 ? (group == 0 ? 0 : 1)
                        : position == 6 ? (group == 0 ? -1 : 1)
                        : position == 7 ? (group == 0 ? 1 : -1) : Integer.compare(position, 3);
                    boolean selected = position == 0 || (position > 0 && active == ray);
                    paint.setColor(selected ? BLUE_LINK : DETAIL_TRACK);
                    // Position 1 uses the previous position-2 geometry; leave position 5 unchanged.
                    float strength = position == 5 && selected ? 9 : 6;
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
        styleCard(panel, 17);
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
            LanScope route = localRoute;
            long generation = routeGeneration;
            if (!routeCurrent(route, generation, address)) {
                status.removeAllViews();
                add(status, label(noRouteMessage(), 14, false, BLUE_LINK), -1, -2);
                return;
            }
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
                    TapoHub hub = config.connect(epoch, event -> TapoSettings.record(epoch, diagnostics, event),
                        () -> routeCurrent(route, generation, address), boundRoute(route, generation));
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · Sign-in accepted");
                    ui.post(() -> {
                        if (destroyed || !TapoSettings.isCurrent(epoch) || !dialog.isShowing()) return;
                        status.removeAllViews();
                        addProgress(status, t("sensor.search"));
                    });
                    sensors = hub.sensors();
                    TapoSettings.record(epoch, diagnostics, "Tapo H100 · T310 sensors found: " + sensors.size());
                    if (!routeCurrent(route, generation, address) || !config.saveHub(prefs, epoch)) throw new TapoHub.Failure("sensor.store_failed", 0);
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
                        String error = !routeCurrent(route, generation, address) ? noRouteMessage() : found != null ? t("sensor.none")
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
                    unit.sensorTemperature = unit.sensorHumidity = Double.NaN;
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
        LanScope route = localRoute;
        if (!communicationAllowed() || id == null || unit.readingSensor || route == null) return;
        // A demo-only installation can still link a real hub. The hub must prove its identity in the handshake.
        if (!LocalAircon.DEMO.equals(unit.address) && !route.network.equals(verifiedLan)) return;
        long routeEpoch = routeGeneration;
        unit.readingSensor = true;
        int generation = ++unit.sensorReadGeneration;
        long epoch = TapoSettings.generation();
        if (page.equals(unit.id)) update();
        io.execute(() -> {
            TapoHub.Reading reading = null;
            try {
                TapoSettings config = TapoSettings.load(prefs, unit.id);
                if (config != null && routeCurrent(route, routeEpoch, config.address)) {
                    reading = config.connect(epoch, event -> TapoSettings.record(epoch, unit.diagnostics, event),
                        () -> routeCurrent(route, routeEpoch, config.address), boundRoute(route, routeEpoch)).reading(id);
                }
            } catch (Exception error) {
                String reason = error instanceof TapoHub.Failure
                    ? ((TapoHub.Failure) error).key + " · code " + ((TapoHub.Failure) error).status
                    : error.getClass().getSimpleName();
                if (routeEpoch == routeGeneration)
                    TapoSettings.record(epoch, unit.diagnostics, "Tapo H100 · Temperature read failed · " + reason);
            }
            TapoHub.Reading result = reading;
            ui.post(() -> {
                if (destroyed || !TapoSettings.isCurrent(epoch) || units.get(unit.id) != unit || generation != unit.sensorReadGeneration) return;
                if (result != null && routeGeneration == routeEpoch) {
                    unit.sensorTemperature = result.temperature;
                    unit.sensorHumidity = result.humidity;
                    unit.sensorStale = false;
                } else unit.sensorStale = true;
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
                unit.sensorTemperature = unit.sensorHumidity = Double.NaN;
                unit.readingSensor = false;
                update();
            }).show();
    }

    private void exportLog(Unit unit, int unitNumber) { if (!exporting) chooseLogPrivacy(unit,unitNumber,draft -> exportLog(unit,unitNumber,draft)); }
    private void exportLog(Unit unit, int unitNumber, LogDraft draft) {
        if (exporting) return;
        exporting = true;
        update();
        String filename = getString(R.string.app_name) + "-log-" + (unitNumber>0?unitNumber+"-":"")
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
                if (removeUnitLocally(unit)) navigate(OVERVIEW);
            }).show();
    }

    private boolean removeUnitLocally(Unit unit) {
        if (units.get(unit.id)!=unit) return false;
        unit.client.cancel();
        clearPending(unit);
        unit.sensorReadGeneration++;
        units.remove(unit.id);
        store.remove(unit.id);
        if(!LocalAircon.DEMO.equals(unit.address) && units.values().stream().noneMatch(u->!LocalAircon.DEMO.equals(u.address))){
            prefs.edit().remove(DETECTED_BRAND).apply();
            stopDiscovery();discovered.clear();daikinHosts.clear();brandHosts.clear();brandHostsGeneration=-1;verifiedLan=null;
        }
        if (unit.id.equals(page)) { page=OVERVIEW; showDirections=false; }
        return true;
    }

    private String activeBrand() {
        for(Unit u:units.values())if(!LocalAircon.DEMO.equals(u.address))return u.client.isDaikin()?"DAIKIN":"MHI";
        String saved=prefs.getString(DETECTED_BRAND,"NONE");
        return "MHI".equals(saved)||"DAIKIN".equals(saved)?saved:"NONE";
    }

    private boolean acceptsBrand(String brand) {
        String active=activeBrand();
        return "NONE".equals(active)||active.equals(brand);
    }

    private Unit matchingUnit(Unit current, String address, AirconStore.Connection connection) {
        for (Unit other : units.values()) {
            if (other != current && (other.address.equals(address)
                    || (connection != null && connection.sameModule(store.connection(other.id))))) return other;
        }
        return null;
    }

    private void addDemoAircon() {
        String id=UUID.randomUUID().toString();
        String baseName=t("demo.name");
        List<String> usedNames=new ArrayList<>();
        for(Unit existing:units.values())usedNames.add(unitName(existing));
        long number=DemoNames.nextNumber(baseName,prefs.getLong("demo.next_number",1L),usedNames);
        store.save(id,baseName+" "+number,LocalAircon.DEMO,new AirconStore.Connection(null,null,null));
        prefs.edit().putLong("demo.next_number",number+1).apply();
        Unit added=loadUnit(id);units.put(id,added);refresh(added);update();
    }

    private final class BrandRadar extends View {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        BrandRadar(){super(MainActivity.this);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-dp(8);
            if(r<=0)return;
            pen.setColor(0xFF688CC8);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(1));
            for(int i=1;i<=3;i++)canvas.drawCircle(x,y,r*i/3f,pen);
            canvas.drawLine(x-r,y,x+r,y,pen);canvas.drawLine(x,y-r,x,y+r,pen);
            float angle=(android.os.SystemClock.elapsedRealtime()%1800L)*360f/1800f;
            pen.setStyle(Paint.Style.FILL);pen.setColor(0x33688CC8);
            canvas.drawArc(x-r,y-r,x+r,y+r,angle-65f,65f,true,pen);
            pen.setColor(0xFF688CC8);pen.setStrokeWidth(dp(2));
            double radians=Math.toRadians(angle);
            canvas.drawLine(x,y,x+(float)Math.cos(radians)*r,y+(float)Math.sin(radians)*r,pen);
            canvas.drawCircle(x,y,dp(3),pen);
            if(isShown()&&isAttachedToWindow()&&foreground)postInvalidateOnAnimation();
        }
    }

    /** IZ-053: an explicit Add searches once and auto-pairs eligible units; with paired units only new modules. */
    private void startAdd() {
        if(units.values().stream().anyMatch(u->!LocalAircon.DEMO.equals(u.address))){discoverNew();return;}
        if((brandDialog!=null&&brandDialog.isShowing())||activeBulk!=null)return;
        prefs.edit().remove(DETECTED_BRAND).apply();
        detectBrand();
    }

    /** IZ-053 (owner 2026-12-18): with physical units paired, one explicit search; only new modules are paired. */
    private void discoverNew() {
        LanScope route=localRoute;
        String brand=activeBrand();
        if(route==null||!route.wifi(this)||!communicationAllowed()||explicitSearch||"NONE".equals(brand)
                ||(brandDialog!=null&&brandDialog.isShowing())||activeBulk!=null){setup(null);return;}
        stopDiscovery();discovered.clear();daikinHosts.clear();brandHosts.clear();brandHostsGeneration=-1;
        explicitSearch=true;
        long epoch=discoveryEpoch,generation=routeGeneration;
        boolean daikin="DAIKIN".equals(brand);
        LinearLayout form=column();form.setGravity(Gravity.CENTER_HORIZONTAL);
        form.setPadding(dp(20),dp(10),dp(20),dp(10));
        add(form,new BrandRadar(),132,132);
        TextView message=label(t("unit.scan_candidates",0),15,true,NAVY);
        message.setGravity(Gravity.CENTER);message.setMinLines(2);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form,message,-1,-2);
        AlertDialog scan=dialogBuilder().setTitle(t("unit.add")).setView(form)
            .setNegativeButton(t("common.cancel"),null).create();
        brandDialog=scan;
        boolean[] finished={false};
        java.util.List<String> udpLive=new ArrayList<>();
        scan.setOnDismissListener(d->{
            if(brandDialog==scan)brandDialog=null;
            if(!finished[0]&&discoveryEpoch==epoch)stopDiscovery();
        });
        java.util.function.BooleanSupplier valid=()->!destroyed&&!finished[0]&&brandDialog==scan&&scan.isShowing()
            &&epoch==discoveryEpoch&&generation==routeGeneration&&communicationAllowed()&&sameLan(route)&&brand.equals(activeBrand());
        // Only addresses not already used by a paired unit; module identity is checked again by BulkAdd.
        java.util.function.Function<java.util.Collection<String>,ArrayList<String>> fresh=seen->{
            java.util.LinkedHashSet<String> hosts=new java.util.LinkedHashSet<>();
            for(String host:seen)if(route.contains(host)&&matchingUnit(null,host,null)==null)hosts.add(host);
            return new ArrayList<>(hosts);
        };
        Runnable abandon=()->{if(scan.isShowing())scan.dismiss();};
        java.util.function.Consumer<Boolean> done=complete->{
            if(!valid.getAsBoolean()){abandon.run();return;}
            ArrayList<String> hosts=new ArrayList<>();
            for(String host:fresh.apply(discovered.values()))if(routeCurrent(route,generation,host))hosts.add(host);
            finished[0]=true;
            if(discoveryEpoch==epoch)stopDiscovery();
            scan.dismiss();
            discoveryDiagnostics.record("Onboarding · search for new units "+(complete?"complete":"incomplete")+" · new "+hosts.size());
            if(hosts.isEmpty()){showNoNewAircons(complete);return;}
            if(!complete)Toast.makeText(this,t("unit.scan_partial"),Toast.LENGTH_LONG).show();
            ArrayList<String> brands=new ArrayList<>();
            for(int i=0;i<hosts.size();i++)brands.add(brand);
            activeBulk=new BulkAdd(hosts,brands,false,route,generation,true);
            activeBulk.start();
        };
        scan.show();
        ui.post(new Runnable(){
            @Override public void run(){
                if(finished[0]||!scan.isShowing())return;
                if(!valid.getAsBoolean()){abandon.run();return;}
                String next=t("unit.scan_candidates",fresh.apply(daikin?udpLive:discovered.values()).size());
                if(!next.contentEquals(message.getText()))message.setText(next);
                ui.postDelayed(this,250L);
            }
        });
        if(daikin){
            daikinScan=true;
            discoveryDiagnostics.record("Daikin · UDP discovery started");
            io.execute(()->{
                java.util.Map<String,String> results=java.util.Collections.emptyMap();Exception failure=null;
                try{results=DaikinDiscovery.search(route,()->!destroyed&&foreground&&epoch==discoveryEpoch&&generation==routeGeneration,
                    discoveryDiagnostics::record,hosts->ui.post(()->{
                        if(valid.getAsBoolean()){udpLive.clear();udpLive.addAll(hosts);}
                    }));}
                catch(Exception e){failure=e;}
                java.util.Map<String,String> found=results;Exception failed=failure;
                ui.post(()->{
                    if(!valid.getAsBoolean()){abandon.run();return;}
                    daikinScan=false;
                    if(failed!=null){discoveryDiagnostics.record("Daikin · Discovery failed · "+failed.getClass().getSimpleName());done.accept(false);return;}
                    int n=1;
                    for(String host:found.values())if(routeCurrent(route,generation,host)){discovered.put("Daikin "+n++,host);daikinHosts.add(host);}
                    discoveryDiagnostics.record("Daikin · Discovery complete · "+discovered.size());
                    done.accept(true);
                });
            });
            return;
        }
        startDiscovery();
        NsdManager.DiscoveryListener origin=discovery;
        MhiDiscoverySession<NsdServiceInfo> session=nsdSession;
        ui.postDelayed(()->{
            if(!valid.getAsBoolean()){abandon.run();return;}
            MhiDiscoverySession.Outcome outcome=origin!=null&&discovery==origin&&session!=null
                ?session.outcome():MhiDiscoverySession.Outcome.INCOMPLETE;
            stopNsd();
            discoveryDiagnostics.record("WF-RAC · Search "+outcome+" · "+discovered.size());
            done.accept(outcome!=MhiDiscoverySession.Outcome.INCOMPLETE);
        },MhiDiscoverySession.WINDOW_MS);
    }

    private void showNoNewAircons(boolean complete) {
        if(destroyed)return;
        String text=(complete?t("unit.onboard_no_new"):t("unit.scan_partial"))+"\n\n"+t("unit.onboard_manual_first");
        dialogBuilder().setTitle(t("unit.add")).setMessage(text)
            .setNegativeButton(t("common.no"),(d,w)->navigate(OVERVIEW))
            .setPositiveButton(t("common.yes"),(d,w)->setup(null)).show();
    }

    private void showNoAircons() {
        if(destroyed)return;
        discoveryDiagnostics.record("Onboarding · no air conditioners detected");
        // The log is only sent through the existing user-reviewed privacy and preview flow.
        dialogBuilder().setTitle(t("unit.add")).setMessage(t("unit.onboard_none"))
            .setNegativeButton(t("common.no"),(d,w)->navigate(OVERVIEW))
            .setNeutralButton(t("log.send"),(d,w)->sendLog())
            .setPositiveButton(t("common.yes"),(d,w)->{addDemoAircon();setup(null);}).show();
    }

    private void showOnboardingResult(int added,int failed,int skipped) {
        if(destroyed)return;
        StringBuilder text=new StringBuilder(added==0?t("unit.onboard_added_none")
            :added==1?t("unit.onboard_added_one"):t("unit.onboard_added_many",added));
        if(failed+skipped>0)text.append("\n\n").append(t("unit.add_summary",added,failed,skipped));
        text.append("\n\n").append(t(added==0?"unit.onboard_manual_first":"unit.onboard_manual"));
        dialogBuilder().setTitle(t("unit.add")).setMessage(text.toString())
            .setNegativeButton(t("common.no"),(d,w)->navigate(OVERVIEW))
            .setPositiveButton(t("common.yes"),(d,w)->setup(null)).show();
    }

    private void detectBrand(){
        if(brandDialog!=null&&brandDialog.isShowing())return;
        if(!"NONE".equals(activeBrand())){setup(null);return;}
        stopDiscovery();discovered.clear();daikinHosts.clear();brandHosts.clear();brandHostsGeneration=-1;
        LanScope route=localRoute;
        long generation=routeGeneration,epoch=discoveryEpoch;
        LinearLayout form=column();form.setGravity(Gravity.CENTER_HORIZONTAL);
        form.setPadding(dp(20),dp(10),dp(20),dp(10));
        BrandRadar radar=new BrandRadar();add(form,radar,132,132);
        TextView message=label(t("unit.brand_detecting"),15,true,NAVY);
        message.setGravity(Gravity.CENTER);message.setMinLines(4);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form,message,-1,-2);
        AlertDialog scan=dialogBuilder().setTitle(t("unit.add")).setView(form)
            .setNegativeButton(t("common.cancel"),null)
            .setNeutralButton(t("demo.add"),null)
            .setPositiveButton(t("unit.scan"),null).create();
        brandDialog=scan;
        ConnectionCheck[] probe={null};
        boolean[] finished={false};
        scan.setOnDismissListener(d->{
            if(brandDialog==scan)brandDialog=null;
            if(probe[0]!=null)probe[0].cancel();
            if(discoveryEpoch==epoch)stopDiscovery();
        });
        scan.show();
        scan.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{scan.dismiss();addDemoAircon();});
        scan.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{scan.dismiss();ui.post(this::detectBrand);});
        scan.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        java.util.function.BooleanSupplier valid=()->!finished[0]&&brandDialog==scan&&scan.isShowing()
            &&epoch==discoveryEpoch&&generation==routeGeneration&&communicationAllowed()
            &&route!=null&&route.wifi(this)&&sameLan(route);
        java.util.function.Consumer<Boolean> endBrand=incomplete->{
            if(finished[0]||!scan.isShowing())return;
            finished[0]=true;
            if(probe[0]!=null){probe[0].cancel();probe[0]=null;}
            if(discoveryEpoch==epoch)stopDiscovery();
            // A completed search with zero results differs from an incomplete or interrupted search.
            if(!incomplete){scan.dismiss();showNoAircons();return;}
            radar.setVisibility(View.INVISIBLE);
            message.setText(t("unit.brand_incomplete"));
            scan.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
        };
        Runnable noBrand=()->endBrand.accept(true);
        java.util.function.Consumer<String> found=brand->{
            if(!valid.getAsBoolean()||!"NONE".equals(activeBrand())){noBrand.run();return;}
            LinkedHashMap<String,String> eligible=new LinkedHashMap<>();
            discovered.forEach((service,host)->{if(routeCurrent(route,generation,host))eligible.put(service,host);});
            if(eligible.isEmpty()){noBrand.run();return;}
            finished[0]=true;
            brandHosts.putAll(eligible);brandHostsGeneration=generation;
            prefs.edit().putString(DETECTED_BRAND,brand).apply();
            stopDiscovery();scan.dismiss();
            if(activeBulk!=null)return;
            // Pair every eligible address with the existing sequential identity, duplicate and TLS-trust gates.
            ArrayList<String> hosts=new ArrayList<>(new java.util.LinkedHashSet<>(eligible.values())),brands=new ArrayList<>();
            for(int i=0;i<hosts.size();i++)brands.add(brand);
            activeBulk=new BulkAdd(hosts,brands,false,route,generation,true);
            activeBulk.start();
        };
        if(!valid.getAsBoolean()){noBrand.run();return;}
        explicitSearch=true;
        Runnable daikin=()->{
            if(!valid.getAsBoolean()){noBrand.run();return;}
            message.setText(t("unit.brand_search_daikin"));
            daikinScan=true;discoveryDiagnostics.record("Daikin · UDP discovery started");
            io.execute(()->{
                java.util.Map<String,String> results=java.util.Collections.emptyMap();Exception failure=null;
                try{results=DaikinDiscovery.search(route,()->foreground&&!destroyed&&epoch==discoveryEpoch&&generation==routeGeneration,
                    discoveryDiagnostics::record,hosts->ui.post(()->{
                        if(valid.getAsBoolean())message.setText(t("unit.brand_search_daikin")+"\n"+t("unit.scan_candidates",new java.util.LinkedHashSet<>(hosts).size()));
                    }));}
                catch(Exception e){failure=e;}
                java.util.Map<String,String> detected=results;Exception failed=failure;
                ui.post(()->{
                    if(!valid.getAsBoolean()){noBrand.run();return;}
                    daikinScan=false;
                    if(failed!=null){discoveryDiagnostics.record("Daikin · Discovery failed · "+failed.getClass().getSimpleName());noBrand.run();return;}
                    int n=1;
                    for(String host:detected.values())if(routeCurrent(route,generation,host)){
                        discovered.put("Daikin "+n++,host);daikinHosts.add(host);
                    }
                    discoveryDiagnostics.record("Daikin · Discovery complete · "+discovered.size());
                    if(discovered.isEmpty()){endBrand.accept(false);return;}
                    java.util.Iterator<String> candidates=new java.util.LinkedHashSet<>(discovered.values()).iterator();
                    long verificationDeadline=android.os.SystemClock.elapsedRealtime()+6500L;
                    Runnable verify=new Runnable(){
                        @Override public void run(){
                            if(!valid.getAsBoolean()||!candidates.hasNext()||
                                android.os.SystemClock.elapsedRealtime()>=verificationDeadline){noBrand.run();return;}
                            String host=candidates.next();
                            if(!routeCurrent(route,generation,host)){run();return;}
                            ConnectionCheck check=new ConnectionCheck(host,operator,new AirconStore.Connection(null,null,null,"http",false,"DAIKIN"),
                                discoveryDiagnostics,boundRoute(route,generation),false,()->epoch==discoveryEpoch&&generation==routeGeneration&&routeCurrent(route,generation,host));
                            probe[0]=check;
                            io.execute(()->{
                                ConnectionCheck.Verified result=null;
                                try{result=check.connectPairing("DAIKIN",false,false);}catch(Exception ignored){}
                                ConnectionCheck.Verified verified=result;
                                ui.post(()->{
                                    if(!valid.getAsBoolean()||probe[0]!=check){noBrand.run();return;}
                                    probe[0]=null;
                                    if(verified!=null&&verified.client.connection().identified()&&verified.frame.verifiedStatus
                                        &&routeCurrent(route,generation,host)){
                                        found.accept("DAIKIN");return;
                                    }
                                    discoveryDiagnostics.record("Daikin · Brand verification inconclusive");
                                    run();
                                });
                            });
                        }
                    };
                    ui.postDelayed(()->{if(!finished[0])noBrand.run();},6500L);
                    verify.run();
                });
            });
        };
        message.setText(t("unit.brand_search_mhi")+"\n"+t("unit.scan_candidates",0));
        startDiscovery();
        NsdManager.DiscoveryListener origin=discovery;
        MhiDiscoverySession<NsdServiceInfo> session=nsdSession;
        long deadline=android.os.SystemClock.elapsedRealtime()+MhiDiscoverySession.WINDOW_MS;
        long hardDeadline=deadline+MhiDiscoverySession.VERIFY_MS;
        java.util.Set<String> attempted=new java.util.HashSet<>();
        boolean[] mhiVerified={false}, windowClosed={false};
        MhiDiscoverySession.Outcome[] outcome={MhiDiscoverySession.Outcome.INCOMPLETE};
        Runnable mhi=new Runnable(){
            @Override public void run(){
                if(!valid.getAsBoolean()){noBrand.run();return;}
                long now=android.os.SystemClock.elapsedRealtime();
                if(!windowClosed[0]){
                    String live=t("unit.brand_search_mhi")+"\n"+
                        t("unit.scan_candidates",new java.util.LinkedHashSet<>(discovered.values()).size());
                    if(!live.contentEquals(message.getText()))message.setText(live);
                    if(now>=deadline||origin==null||discovery!=origin){
                        windowClosed[0]=true;
                        if(session!=null&&discovery==origin)outcome[0]=session.outcome();
                        stopNsd();
                        discoveryDiagnostics.record("WF-RAC · Brand discovery "+outcome[0]+" · "+discovered.size());
                    }
                }
                if(probe[0]!=null){
                    // Continue observing advertisements during a read-only verification.
                    if(!windowClosed[0])ui.postDelayed(this,150L);
                    return;
                }
                if(mhiVerified[0]){
                    if(windowClosed[0])found.accept("MHI");
                    else ui.postDelayed(this,150L);
                    return;
                }
                if(now>=hardDeadline){noBrand.run();return;}
                String candidate=null;
                for(String host:discovered.values())if(!attempted.contains(host)&&routeCurrent(route,generation,host)){candidate=host;break;}
                if(candidate!=null){
                    String host=candidate;attempted.add(host);
                    long probeDeadline=Math.min(hardDeadline,now+MhiDiscoverySession.VERIFY_MS);
                    ConnectionCheck check=new ConnectionCheck(host,operator,new AirconStore.Connection(null,null,null),
                        discoveryDiagnostics,boundRoute(route,generation),false,()->foreground&&!destroyed&&epoch==discoveryEpoch
                            &&generation==routeGeneration&&android.os.SystemClock.elapsedRealtime()<probeDeadline&&routeCurrent(route,generation,host));
                    probe[0]=check;
                    io.execute(()->{
                        ConnectionCheck.Verified result=null;
                        try{result=check.connectPairing("MHI",false,false);}catch(Exception ignored){}
                        ConnectionCheck.Verified verified=result;
                        ui.post(()->{
                            if(probe[0]!=check)return;
                            if(!valid.getAsBoolean()){noBrand.run();return;}
                            probe[0]=null;
                            if(verified!=null&&verified.client.connection().identified()&&verified.frame.verifiedStatus
                                &&routeCurrent(route,generation,host)&&android.os.SystemClock.elapsedRealtime()<probeDeadline){
                                mhiVerified[0]=true;
                            }else discoveryDiagnostics.record("WF-RAC · Brand verification inconclusive");
                            ui.removeCallbacks(this);
                            run();
                        });
                    });
                    ui.postDelayed(()->{
                        if(probe[0]==check){check.cancel();probe[0]=null;discoveryDiagnostics.record("WF-RAC · Brand verification deadline");noBrand.run();}
                    },Math.max(1L,probeDeadline-now));
                    if(!windowClosed[0])ui.postDelayed(this,150L);
                    return;
                }
                if(!windowClosed[0]){ui.postDelayed(this,150L);return;}
                if(MhiDiscoverySession.allowDaikin(valid.getAsBoolean(),windowClosed[0],mhiVerified[0],outcome[0])&&attempted.isEmpty())daikin.run();
                else noBrand.run();
            }
        };
        ui.post(mhi);
        ui.postDelayed(new Runnable(){
            @Override public void run(){
                if(finished[0]||!scan.isShowing())return;
                if(!valid.getAsBoolean()){noBrand.run();return;}
                ui.postDelayed(this,250L);
            }
        },250L);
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
        String pairingBrand=unit==null?activeBrand():store.connection(unit.id).brand;
        boolean daikinPairing="DAIKIN".equals(pairingBrand);
        AirconStore.Connection expected = unit == null
            ? new AirconStore.Connection(null,null,null,daikinPairing?"http":null,false,pairingBrand) : store.connection(unit.id);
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
        else if(brandHostsGeneration==routeGeneration&&localRoute!=null){
            java.util.Set<String> candidates=new java.util.LinkedHashSet<>();
            for(String host:brandHosts.values())if(localRoute.contains(host)&&matchingUnit(null,host,null)==null)candidates.add(host);
            if(candidates.size()==1){String host=candidates.iterator().next();address.setText(host);name.setText("Airco "+host);}
        }
        add(form, address, -1, 50);
        TextView discoverButton = button(t("unit.scan"), 16, BLUE_CARD, NAVY);
        discoverButton.setTextColor(Color.WHITE);
        primary(discoverButton,13);
        add(form, discoverButton, -1, 48);
        gap(form, 9);
        add(form, label(t("unit.ip_hint"), 14, false, MUTED), -1, -2);
        gap(form, 14);
        android.widget.CheckBox advanced = new android.widget.CheckBox(this);
        advanced.setText(t("transport.advanced"));
        advanced.setTextColor(NAVY);
        add(form,advanced,-1,-2);
        if(daikinPairing)advanced.setVisibility(View.GONE);
        LinearLayout advancedPanel=column();
        add(form,advancedPanel,-1,-2);
        advancedPanel.setVisibility(View.GONE);
        advanced.setOnCheckedChangeListener((v,checked)->advancedPanel.setVisibility(checked?View.VISIBLE:View.GONE));
        add(advancedPanel, label(t("transport.title"), 18, true, NAVY), -1, -2);
        if (unit != null) {
            add(advancedPanel, label(t("transport.active", protocol(expected.scheme)), 14, false, NAVY), -1, -2);
            Long mean = unit.diagnostics.meanStatusMillis(expected.scheme);
            add(advancedPanel, label(t("transport.average", mean == null ? "—" : t("transport.ms", mean)), 14, false, NAVY), -1, -2);
        }
        android.widget.CheckBox preferHttp = new android.widget.CheckBox(this);
        preferHttp.setText(t("transport.prefer_http"));
        preferHttp.setTextColor(NAVY);
        preferHttp.setChecked(expected.preferHttp);
        add(advancedPanel, preferHttp, -1, -2);
        add(advancedPanel, label(t("transport.warning"), 13, false, MUTED), -1, -2);
        gap(advancedPanel, 8);
        TextView test = button(t("transport.test"), 15, BLUE_CARD, NAVY);
        add(advancedPanel, test, -1, 44);
        gap(advancedPanel, 8);
        LinearLayout status = column();
        add(form, status, -1, -2);
        ScrollView formScroll = new ScrollView(this);
        formScroll.addView(form);
        ConnectionCheck[] activeCheck = new ConnectionCheck[1];
        Diagnostics probeLog = unit == null
            ? new Diagnostics(getString(R.string.app_version), "", log -> {}) : unit.diagnostics;
        if (unit == null) {
            probeLog.network(() -> LanScope.describe(this));
            probeLog.networkSnapshot(addressValue -> NetworkDiagnostics.capture(this, addressValue));
        }
        boolean[] savedNew = {false};
        AlertDialog dialog = dialogBuilder().setTitle(unit==null
            ? t(daikinPairing?"unit.brand_daikin":"unit.brand_mhi") : t("unit.edit"))
            .setView(formScroll).setNegativeButton(t("common.cancel"), null)
            .setPositiveButton(t("common.save"), null).create();
        pairing = true;
        if (unit != null) unit.testing = true;
        dialog.setOnDismissListener(d -> {
            pairing = false;
            if(explicitSearch)stopDiscovery();
            if (unit != null) unit.testing = false;
            stopRecoveryDiscovery();
            if (activeCheck[0] != null) activeCheck[0].cancel();
            if(unit==null){brandHosts.clear();brandHostsGeneration=-1;}
            if (unit == null && !savedNew[0]) discoveryDiagnostics.appendTrace(probeLog.snapshot());
            if (unit != null) updateUnit(unit);
        });
        dialog.show();
        if (unit == null) {
            TextView demo = button(t("demo.add"), 16, BLUE_CARD, NAVY);
            demo.setOnClickListener(v -> {
                if (!dialog.isShowing() || savedNew[0]) return;
                savedNew[0]=true;
                dialog.dismiss();addDemoAircon();
            });
            demo.setTextColor(Color.WHITE);
            primary(demo,13);
            LinearLayout.LayoutParams demoParams = new LinearLayout.LayoutParams(-1, dp(48));
            demoParams.setMargins(0,dp(8),0,dp(8));
            form.addView(demo, 3, demoParams);
        }
        View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        View[] inputs = {save, name, address, discoverButton, preferHttp, test, advanced};
        Runnable updateSearch = () -> {
            boolean available=activeCheck[0]==null && !explicitSearch && localRoute!=null && localRoute.wifi(this);
            discoverButton.setEnabled(available);
            discoverButton.setAlpha(available?1f:.45f);
        };
        boolean[] cachedShown={false};
        discoverButton.setOnClickListener(v->{
            if(unit==null&&!cachedShown[0]&&brandHostsGeneration==routeGeneration&&localRoute!=null&&!brandHosts.isEmpty()){
                cachedShown[0]=true;
                discovered.clear();discovered.putAll(brandHosts);daikinHosts.clear();
                if(daikinPairing)daikinHosts.addAll(brandHosts.values());
                showDiscovered(dialog,address,name,unit,preferHttp.isChecked(),localRoute);
            }else searchAircons(dialog,address,name,unit,preferHttp.isChecked());
        });
        updateSearch.run();
        Runnable watchSearch = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing() || destroyed) return;
                updateSearch.run(); ui.postDelayed(this,500L);
            }
        };
        ui.post(watchSearch);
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
            boolean benchmark = false;
            String enteredName = name.getText().toString().trim();
            String ip = address.getText().toString().trim();
            boolean prefer = preferHttp.isChecked();
            status.removeAllViews();
            if (saving && enteredName.isEmpty()) { name.setError(t("unit.name_required")); return; }
            if (!LocalAircon.isPrivateAddress(ip)) { address.setError(t("unit.invalid_ip")); return; }
            if (saving && unit != null && unit.address.equals(ip) && prefer == expected.preferHttp
                    && expected.identified() && (expected.pin != null || "http".equals(expected.scheme))) {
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
            LanScope route = localRoute;
            long generation = routeGeneration;
            if (!routeCurrent(route, generation, ip)) {
                add(status, label(noRouteMessage(), 14, false, BLUE_LINK), -1, -2);
                return;
            }
            for (View input : inputs) input.setEnabled(false);
            addProgress(status, t(benchmark ? "transport.benchmarking" : "unit.verifying"));
            ConnectionCheck check = new ConnectionCheck(ip, operator, expected, probeLog, boundRoute(route, generation), false,()->routeCurrent(route,generation,ip));
            activeCheck[0] = check;
            String brand=pairingBrand;
            io.execute(() -> {
                ConnectionCheck.Verified verified = null;
                ConnectionCheck.Benchmark timings = null;
                Exception failure = null;
                try {
                    if (benchmark) timings = check.benchmark(prefer);
                    else verified = check.connectPairing(brand,prefer,saving&&unit==null);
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
                    if (!routeCurrent(route, generation, ip)) {
                        add(status, label(noRouteMessage(), 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    if (failed != null) {
                        add(status, label(controlError(failed), 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    if (benchmark) {
                        showBenchmark(status, measured);
                        return;
                    }
                    AirconStore.Connection connection = result.client.connection();
                    if(!acceptsBrand(connection.brand)){add(status,label(t("unit.brand_conflict"),14,false,BLUE_LINK),-1,-2);return;}
                    Unit conflict = matchingUnit(unit, ip, connection);
                    if (conflict != null) {
                        probeLog.record("WF-RAC · Verification rejected · module already paired");
                        address.setError(t("unit.duplicate_module", unitName(conflict)));
                        return;
                    }
                    if (!saving) {
                        add(status, label(t("transport.ms", result.client.lastStatusMillis()), 14, false, BLUE_LINK), -1, -2);
                        return;
                    }
                    Runnable persistPairing = () -> {
                        if (destroyed || !dialog.isShowing() || !routeCurrent(route, generation, ip)
                                || !acceptsBrand(connection.brand) || matchingUnit(unit, ip, connection) != null) return;
                        String id = unit == null ? UUID.randomUUID().toString() : unit.id;
                        // A different physical module must not inherit the previous module's usage.
                        if (unit != null && !store.connection(id).sameModule(connection)) {
                            unit.usage.resetForReplacement();
                            prefs.edit().putString(AirconStore.key(id, "usage.today"), unit.usage.save()).apply();
                        }
                        store.save(id, enteredName, ip, connection);
                        if(connection.daikin()&&unit==null)prefs.edit().putString(AirconStore.key(id,"daikin.inventory"),result.client.inventory()).apply();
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
                        saved.routeConfirmed = true;
                        verifiedLan = route.network;
                        for (Unit linked : units.values()) readSensor(linked);
                        rememberAirflow(saved, result.frame);
                        units.put(id, saved);
                        dialog.dismiss();
                        update();
                    };
                    if (expected.pin == null && connection.pin != null) {
                        for (View input : inputs) input.setEnabled(false);
                        AlertDialog trust = dialogBuilder().setTitle(t("tls.first_title"))
                            .setMessage(t("tls.first_confirm", connection.pin))
                            .setNegativeButton(t("common.cancel"), null)
                            .setPositiveButton(t("tls.trust"), (d, w) -> persistPairing.run()).create();
                        trust.setOnDismissListener(d -> {
                            if (dialog.isShowing()) for (View input : inputs) input.setEnabled(true);
                        });
                        trust.show();
                    } else persistPairing.run();
                });
            });
        };
        save.setOnClickListener(action);
        test.setOnClickListener(action);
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

    private void searchAircons(AlertDialog parent,EditText address,EditText name,Unit current,boolean prefer) {
        LanScope route=localRoute;
        if(route==null||!route.wifi(this)||!communicationAllowed()||explicitSearch)return;
        stopDiscovery(); discovered.clear(); daikinHosts.clear();brandHosts.clear();brandHostsGeneration=-1;
        explicitSearch=true;
        long epoch=discoveryEpoch, generation=routeGeneration;
        String brand=current==null?activeBrand():store.connection(current.id).brand;
        if("NONE".equals(brand)){stopDiscovery();return;}
        LinearLayout form=column();
        form.setPadding(dp(20),dp(10),dp(20),dp(10));
        form.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar progress=new ProgressBar(this);
        add(form,progress,48,48);
        TextView count=label(t("unit.scan_candidates",0),15,true,NAVY);
        count.setGravity(Gravity.CENTER);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form,count,-1,-2);
        ScrollView listScroll=new ScrollView(this);
        TextView candidates=label("",14,false,NAVY);
        candidates.setPadding(dp(4),dp(4),dp(4),dp(4));
        listScroll.addView(candidates);
        add(form,listScroll,-1,120);
        AlertDialog scan=dialogBuilder().setTitle(t("unit.scan")).setView(form)
            .setNegativeButton(t("common.cancel"),null).create();
        boolean[] finishing={false};
        java.util.List<String> udpLive=new ArrayList<>();
        java.util.function.BooleanSupplier valid=()->!destroyed&&parent.isShowing()&&scan.isShowing()
            &&epoch==discoveryEpoch&&generation==routeGeneration&&communicationAllowed()&&sameLan(route);
        scan.setOnDismissListener(d->{if(!finishing[0]&&epoch==discoveryEpoch)stopDiscovery();});
        scan.show();
        Runnable render=()->{
            if(!valid.getAsBoolean())return;
            java.util.LinkedHashSet<String> hosts=new java.util.LinkedHashSet<>();
            java.util.Collection<String> visible="DAIKIN".equals(brand)?udpLive:discovered.values();
            for(String host:visible)if(route.contains(host)&&matchingUnit(current,host,null)==null)hosts.add(host);
            String next=t("unit.scan_candidates",hosts.size());
            if(!next.contentEquals(count.getText()))count.setText(next);
            String lines=String.join("\n",hosts);
            if(!lines.contentEquals(candidates.getText()))candidates.setText(lines);
        };
        Runnable dismiss=()->{
            if(epoch==discoveryEpoch)stopDiscovery();
            if(scan.isShowing())scan.dismiss();
        };
        Runnable finish=()->{
            if(!valid.getAsBoolean()){dismiss.run();return;}
            explicitSearch=false;finishing[0]=true;scan.dismiss();
            showDiscovered(parent,address,name,current,prefer,route);
        };
        ui.post(new Runnable(){
            @Override public void run(){
                if(finishing[0]||!scan.isShowing())return;
                if(!valid.getAsBoolean()){dismiss.run();return;}
                render.run();ui.postDelayed(this,250L);
            }
        });
        if("DAIKIN".equals(brand)){
            daikinScan=true;
            discoveryDiagnostics.record("Daikin · UDP discovery started");
            io.execute(()->{
                java.util.Map<String,String> results=java.util.Collections.emptyMap();Exception failure=null;
                try{results=DaikinDiscovery.search(route,()->!destroyed&&foreground&&epoch==discoveryEpoch&&generation==routeGeneration,
                    discoveryDiagnostics::record,hosts->ui.post(()->{
                        if(valid.getAsBoolean()){udpLive.clear();udpLive.addAll(hosts);render.run();}
                    }));}
                catch(Exception e){failure=e;}
                java.util.Map<String,String> found=results;Exception failed=failure;
                ui.post(()->{
                    if(!valid.getAsBoolean()){dismiss.run();return;}
                    daikinScan=false;
                    if(failed!=null){discoveryDiagnostics.record("Daikin · Discovery failed · "+failed.getClass().getSimpleName());dismiss.run();Toast.makeText(this,t("unit.scan_failed"),Toast.LENGTH_LONG).show();return;}
                    int n=1;
                    for(String host:found.values())if(routeCurrent(route,generation,host)){discovered.put("Daikin "+n++,host);daikinHosts.add(host);}
                    discoveryDiagnostics.record("Daikin · Discovery complete · "+discovered.size());
                    finish.run();
                });
            });
            return;
        }
        startDiscovery();
        NsdManager.DiscoveryListener origin=discovery;
        MhiDiscoverySession<NsdServiceInfo> session=nsdSession;
        ui.postDelayed(()->{
            if(!valid.getAsBoolean()){dismiss.run();return;}
            MhiDiscoverySession.Outcome outcome=origin!=null&&discovery==origin&&session!=null
                ?session.outcome():MhiDiscoverySession.Outcome.INCOMPLETE;
            boolean empty=discovered.values().stream().noneMatch(host->route.contains(host)&&matchingUnit(current,host,null)==null);
            stopNsd();
            discoveryDiagnostics.record("WF-RAC · Search "+outcome+" · "+discovered.size());
            if(outcome==MhiDiscoverySession.Outcome.INCOMPLETE){
                if(empty){dismiss.run();Toast.makeText(this,t("unit.scan_failed"),Toast.LENGTH_LONG).show();return;}
                Toast.makeText(this,t("unit.scan_partial"),Toast.LENGTH_LONG).show();
            }
            finish.run();
        },MhiDiscoverySession.WINDOW_MS);
    }

    private void showDiscovered(AlertDialog parent,EditText address,EditText name,Unit current,boolean prefer,LanScope route) {
        if(localRoute==null||!LanScope.same(route,localRoute))return;
        final long generation=routeGeneration;
        ArrayList<String> hosts=new ArrayList<>(),brands=new ArrayList<>(),choices=new ArrayList<>();
        for(java.util.Map.Entry<String,String> entry:discovered.entrySet()){
            String host=entry.getValue(),brand=daikinHosts.contains(host)?"DAIKIN":"MHI";
            if(!route.contains(host)||matchingUnit(current,host,null)!=null||hosts.contains(host)
                    ||(current==null&&!acceptsBrand(brand)))continue;
            hosts.add(host);brands.add(brand);choices.add(host+" · "+("DAIKIN".equals(brand)?"Daikin":"MHI"));
        }
        if(hosts.isEmpty()){Toast.makeText(this,t("demo.no_new"),Toast.LENGTH_SHORT).show();return;}
        AlertDialog.Builder chooser=dialogBuilder().setTitle(t("unit.found"))
            .setItems(choices.toArray(new String[0]),(d,selected)->{
                if(!parent.isShowing()||!routeCurrent(route,generation,hosts.get(selected)))return;
                address.setText(hosts.get(selected));if(name.getText().toString().trim().isEmpty())name.setText("Airco "+hosts.get(selected));
            }).setNegativeButton(t("common.close"),null)
            .setNeutralButton(t("unit.scan"),(d,w)->searchAircons(parent,address,name,current,prefer));
        if(current==null&&hosts.size()>1)chooser.setPositiveButton(t("unit.add_all"),(d,w)->{
            if(!parent.isShowing()||activeBulk!=null)return;
            if(!routeCurrent(route,generation,hosts.get(0))){
                Toast.makeText(this,noRouteMessage(),Toast.LENGTH_LONG).show();return;
            }
            parent.dismiss();
            activeBulk=new BulkAdd(hosts,brands,prefer,route,generation,false);
            activeBulk.start();
        });
        chooser.show();
    }

    /** All state mutations are on the UI thread; worker permission uses the volatile state token. */
    private final class BulkAdd {
        private final ArrayList<String> hosts,brands;
        private final boolean prefer,onboarding;
        private final LanScope route;
        private final long generation;
        private final BulkPairingState state;
        private final TextView message;
        private final ProgressBar bar;
        private final AlertDialog progress;
        private AlertDialog trust;
        private ConnectionCheck probe;

        BulkAdd(ArrayList<String> hosts,ArrayList<String> brands,boolean prefer,LanScope route,long generation,boolean onboarding) {
            this.hosts=new ArrayList<>(hosts);this.brands=new ArrayList<>(brands);
            this.prefer=prefer;this.route=route;this.generation=generation;this.onboarding=onboarding;
            state=new BulkPairingState(hosts.size());
            message=label(t("unit.verifying"),15,false,NAVY);
            message.setPadding(dp(20),dp(15),dp(20),dp(15));
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            View content=message;
            if(onboarding){
                // Keep the radar; the total is known now, so progress is determinate and counts completed candidates.
                LinearLayout body=column();body.setGravity(Gravity.CENTER_HORIZONTAL);
                body.setPadding(dp(20),dp(10),dp(20),dp(10));
                add(body,new BrandRadar(),132,132);
                message.setGravity(Gravity.CENTER);
                add(body,message,-1,-2);
                bar=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
                bar.setMax(Math.max(1,hosts.size()));bar.setProgress(0);
                add(body,bar,-1,-2);
                content=body;
            }else bar=null;
            progress=dialogBuilder().setTitle(t(onboarding?"unit.add":"unit.add_all")).setView(content)
                .setNegativeButton(t("common.cancel"),(d,w)->finish()).create();
            progress.setOnCancelListener(d->finish());
            progress.setOnDismissListener(d->finish());
        }

        void start() { progress.show();next(); }

        private boolean routeValid() {
            return !destroyed && communicationAllowed() && generation==routeGeneration
                && LanScope.same(route,LanScope.current(MainActivity.this));
        }

        private boolean current(int index,ConnectionCheck check) {
            return activeBulk==this && state.current(index) && probe==check && progress.isShowing();
        }

        void finish() {
            boolean completed=state.done();
            if(!state.stop())return;
            if(activeBulk==this)activeBulk=null;
            ConnectionCheck oldProbe=probe;probe=null;
            if(oldProbe!=null)oldProbe.cancel();
            AlertDialog oldTrust=trust;trust=null;
            if(oldTrust!=null&&oldTrust.isShowing())oldTrust.dismiss();
            if(progress.isShowing())progress.dismiss();
            if(destroyed)return;
            int added=state.added(),failed=state.failed(),skipped=state.skipped();
            if(onboarding){
                discoveryDiagnostics.record("Onboarding · "+(completed?"complete":"stopped")+" · added "+added+" · failed "+failed+" · skipped "+skipped);
                if(completed){
                    Runnable ask=()->showOnboardingResult(added,failed,skipped);
                    if(foreground)ask.run();else deferredOnboarding=ask;
                    return;
                }
            }
            String summary=t("unit.add_summary",added,failed,skipped);
            if(foreground)Toast.makeText(MainActivity.this,summary,Toast.LENGTH_LONG).show();
            else deferredBulkSummary=summary;
        }

        private void next() {
            if(activeBulk!=this||!progress.isShowing()||!routeValid()){finish();return;}
            // Skip an ineligible address without probing, and avoid recursive skips.
            while(!state.done()){
                int index=state.index();
                String host=hosts.get(index),brand=brands.get(index);
                if(!acceptsBrand(brand)||matchingUnit(null,host,null)!=null||!route.contains(host)){
                    state.complete(index,BulkPairingState.Outcome.SKIPPED);continue;
                }
                if(!routeCurrent(route,generation,host)){finish();return;}
                if(onboarding){
                    message.setText(t("unit.onboard_progress",index+1,hosts.size())+" · "+BulkPairingState.percent(index,hosts.size())+"%");
                    bar.setProgress(index);
                }else message.setText(t("unit.verifying")+" "+(index+1)+"/"+hosts.size());
                Diagnostics log=new Diagnostics(getString(R.string.app_version),"",value->{});
                log.network(()->LanScope.describe(MainActivity.this));
                log.networkSnapshot(ip->NetworkDiagnostics.capture(MainActivity.this,ip));
                ConnectionCheck check=new ConnectionCheck(host,operator,new AirconStore.Connection(null,null,null),
                    log,boundRoute(route,generation),false,()->state.current(index)&&routeCurrent(route,generation,host));
                probe=check;
                try{
                    io.execute(()->{
                        ConnectionCheck.Verified verified=null;
                        try{verified=check.connectPairing(brand,prefer,true);}
                        catch(Exception error){log.record("Pairing failed · "+error.getClass().getSimpleName());}
                        ConnectionCheck.Verified result=verified;
                        ui.post(()->verified(index,host,brand,check,log,result));
                    });
                }catch(java.util.concurrent.RejectedExecutionException e){finish();}
                return;
            }
            finish();
        }

        private void discard(int index,ConnectionCheck check,Diagnostics log,BulkPairingState.Outcome outcome) {
            if(!current(index,check))return;
            if(!routeValid()){finish();return;}
            probe=null;check.cancel();
            discoveryDiagnostics.appendTrace(log.snapshot());
            if(state.complete(index,outcome))next();
        }

        private void verified(int index,String host,String brand,ConnectionCheck check,Diagnostics log,ConnectionCheck.Verified result) {
            if(!current(index,check)){check.cancel();return;}
            if(!routeValid()||!routeCurrent(route,generation,host)){finish();return;}
            if(result==null){discard(index,check,log,BulkPairingState.Outcome.FAILED);return;}
            AirconStore.Connection connection=result.client.connection();
            if(!brand.equals(connection.brand)||!acceptsBrand(connection.brand)||matchingUnit(null,host,connection)!=null){
                discard(index,check,log,BulkPairingState.Outcome.SKIPPED);return;
            }
            if(connection.pin==null){persist(index,host,check,log,result);return;}
            // Keep each certificate decision separate. Dismissal is the single continuation.
            boolean[] accepted={false};
            AlertDialog prompt=dialogBuilder().setTitle(t("tls.first_title"))
                .setMessage(host+"\n\n"+t("tls.first_confirm",connection.pin))
                .setNegativeButton(t("common.cancel"),null)
                .setPositiveButton(t("tls.trust"),(d,w)->accepted[0]=true).create();
            trust=prompt;
            prompt.setOnDismissListener(d->{
                if(trust!=prompt||!current(index,check))return;
                trust=null;
                if(!routeValid()){finish();return;}
                if(accepted[0])persist(index,host,check,log,result);
                else discard(index,check,log,BulkPairingState.Outcome.SKIPPED);
            });
            prompt.show();
        }

        private void persist(int index,String host,ConnectionCheck check,Diagnostics log,ConnectionCheck.Verified result) {
            if(!current(index,check))return;
            if(!routeValid()||!routeCurrent(route,generation,host)){finish();return;}
            AirconStore.Connection connection=result.client.connection();
            if(!brands.get(index).equals(connection.brand)||!acceptsBrand(connection.brand)||matchingUnit(null,host,connection)!=null){
                discard(index,check,log,BulkPairingState.Outcome.SKIPPED);return;
            }
            // Never save an untrusted, duplicate or superseded result. Earlier successful units remain.
            String id=UUID.randomUUID().toString();
            String name;
            if(onboarding){
                List<String> used=new ArrayList<>();
                for(Unit existing:units.values())used.add(unitName(existing));
                name="Airco "+DemoNames.nextNumber("Airco",1L,used);
            }else name="Airco "+host;
            store.save(id,name,host,connection);
            if(connection.daikin())prefs.edit().putString(AirconStore.key(id,"daikin.inventory"),result.client.inventory()).apply();
            Unit u=loadUnit(id);u.client=result.client;u.frame=result.frame;u.routeConfirmed=true;u.lastStatusAt=android.os.SystemClock.elapsedRealtime();
            units.put(id,u);u.client.keepVerificationLog(u.diagnostics);u.diagnostics.statusTiming(connection.scheme,u.client.lastStatusMillis());
            // Detach the saved client from the per-candidate token before advancing it.
            u.client.lanNetwork(boundRoute(route,generation),()->routeCurrent(route,generation,host));
            verifiedLan=route.network;rememberAirflow(u,result.frame);
            probe=null;
            if(state.complete(index,BulkPairingState.Outcome.ADDED)){update();next();}
        }
    }

    private void startDiscovery() {
        if (!communicationAllowed() || nsd == null || discovery != null || localRoute == null || localRoute.vpnExcludedRoute()||"DAIKIN".equals(activeBrand())) return;
        if(!explicitSearch&&units.values().stream().noneMatch(u->u.recovering))return;
        LanScope route=localRoute;
        long generation=routeGeneration;
        MhiDiscoverySession<NsdServiceInfo> session=new MhiDiscoverySession<>(discovered);
        nsdSession=session;
        discovery = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) {
                ui.post(()->{if(discovery==this){session.started();discoveryDiagnostics.record("WF-RAC · NSD started");}});
            }
            @Override public void onDiscoveryStopped(String type) {
                ui.post(()->{
                    discoveryDiagnostics.record("WF-RAC · NSD stopped");
                    if(discovery==this){session.failed();stopNsd();}
                });
            }
            @Override public void onStartDiscoveryFailed(String type, int error) {
                ui.post(() -> {
                    if(discovery==this){session.failed();discoveryDiagnostics.record("WF-RAC · NSD start failed · "+error);stopNsd();}
                });
            }
            @Override public void onStopDiscoveryFailed(String type, int error) {
                ui.post(()->discoveryDiagnostics.record("WF-RAC · NSD stop failed · "+error));
            }
            @Override public void onServiceFound(NsdServiceInfo service) {
                ui.post(() -> {
                    if(!communicationAllowed()||discovery!=this||generation!=routeGeneration||!sameLan(route))return;
                    if(session.found(service.getServiceName(),service))resolveNext();
                });
            }
            @Override public void onServiceLost(NsdServiceInfo service) {
                ui.post(() -> {
                    if(discovery!=this||generation!=routeGeneration)return;
                    String name=service.getServiceName();
                    long token=session.lost(name);
                    if(token!=0)ui.postDelayed(()->{
                        if(discovery==this&&generation==routeGeneration)session.expire(name,token);
                    },MhiDiscoverySession.RETAIN_MS);
                    resolveNext();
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
            session.failed();discoveryDiagnostics.record("WF-RAC · NSD exception · "+error.getClass().getSimpleName());stopNsd();
        }
    }

    private void resolveNext() {
        MhiDiscoverySession<NsdServiceInfo> session=nsdSession;
        NsdManager.DiscoveryListener origin=discovery;
        if(!communicationAllowed()||origin==null||session==null||resolveGate.busy()||localRoute==null||!sameLan(localRoute))return;
        MhiDiscoverySession.Ticket<NsdServiceInfo> ticket=session.next();
        if(ticket==null||!resolveGate.acquire(ticket))return;
        LanScope route=localRoute;
        long generation=routeGeneration;
        // A stopped NSD listener may still have an Android resolve callback in flight.
        // Wait for that callback, but do not let an absent callback wedge future searches.
        ui.postDelayed(()->{
            if(!resolveGate.release(ticket))return;
            if(discovery==origin&&nsdSession==session){
                session.finish(ticket,null,false);
                discoveryDiagnostics.record("WF-RAC · NSD resolve deadline");
            }
            resolveNext();
        },MhiDiscoverySession.WINDOW_MS);
        try {
            nsd.resolveService(ticket.service,new NsdManager.ResolveListener(){
                @Override public void onResolveFailed(NsdServiceInfo info,int error){finish(null,error);}
                @Override public void onServiceResolved(NsdServiceInfo info){finish(info,-1);}
                private void finish(NsdServiceInfo info,int error){
                    ui.post(()->{
                        if(!resolveGate.release(ticket))return;
                        if(discovery!=origin||nsdSession!=session||generation!=routeGeneration||!communicationAllowed()||!sameLan(route)){
                            resolveNext();return;
                        }
                        String host=null;
                        if(info!=null&&info.getPort()==51443){
                            InetAddress address=info.getHost();
                            if(address!=null&&routeCurrent(route,generation,address.getHostAddress()))host=address.getHostAddress();
                        }
                        if(!session.finish(ticket,host,info==null))return;
                        if(info==null)discoveryDiagnostics.record("WF-RAC · NSD resolve failed · "+error);
                        else if(host==null)discoveryDiagnostics.record("WF-RAC · NSD candidate rejected");
                        // Retry bounded failures after a short pause; stale session callbacks cannot launch a new resolution.
                        if(info==null)ui.postDelayed(()->{if(discovery==origin&&nsdSession==session)resolveNext();},250L);
                        else resolveNext();
                    });
                }
            });
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            resolveGate.release(ticket);
            session.finish(ticket,null,false);
            discoveryDiagnostics.record("WF-RAC · NSD resolve exception · "+error.getClass().getSimpleName());
            ui.post(()->{if(discovery==origin&&nsdSession==session)resolveNext();});
        }
    }

    private void stopDiscovery() {
        discoveryEpoch++;explicitSearch=false;daikinScan=false;stopNsd();
    }
    private void stopNsd() {
        MhiDiscoverySession<NsdServiceInfo> session=nsdSession;
        nsdSession=null;
        if(session!=null){discoveryDiagnostics.record(session.summary());session.close();}
        if (multicast != null) {
            if (multicast.isHeld()) multicast.release();
            multicast = null;
        }
        if (discovery == null) return;
        NsdManager.DiscoveryListener previous = discovery;
        discovery = null;
        try { nsd.stopServiceDiscovery(previous); }
        catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            discoveryDiagnostics.record("WF-RAC · NSD stop exception · "+error.getClass().getSimpleName());
        }
    }

    private Switch accentSwitch(boolean checked) {
        Switch toggle = new Switch(this);
        GradientDrawable active = shape(0xFF0875D5, 11, 0);
        active.setSize(dp(40), dp(18));
        GradientDrawable inactive = shape(0xFFD6DFE9, 11, 0);
        inactive.setSize(dp(40), dp(18));
        android.graphics.drawable.StateListDrawable track = new android.graphics.drawable.StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, active);
        track.addState(new int[]{}, inactive);
        GradientDrawable thumb = shape(Color.WHITE, 11, 0xFFE5EDF4);
        thumb.setSize(dp(21), dp(21));
        toggle.setThumbDrawable(thumb);
        toggle.setTrackDrawable(track);
        toggle.setSplitTrack(false);
        toggle.setSwitchMinWidth(dp(43));
        toggle.setChecked(checked);
        return toggle;
    }

    private void modeAccent(View view, int mode) {
        if (mode == AirconFrame.COOL) { primary(view, 13); return; }
        int start, end, stroke;
        if (mode == AirconFrame.HEAT) { start = 0xFFB95815; end = 0xFF913C0B; stroke = 0xFFF9B578; }
        else if (mode == AirconFrame.DRY) { start = 0xFFF5F6F8; end = 0xFFD9E2EB; stroke = 0xFFFFFFFF; }
        else { start = 0xFF57758D; end = 0xFF3D536A; stroke = 0xFFB8CCDD; }
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x45FFFFFF),
            surface(13, start, start, end, stroke), null));
        view.setElevation(dp(3));
        view.setOutlineSpotShadowColor(stroke);
    }

    private View powerSwitch(Unit unit) {
        LinearLayout control = row();
        boolean isOn = power(unit);
        Switch toggle = accentSwitch(isOn);
        toggle.setContentDescription(t("unit.power", unitName(unit)));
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

    private boolean operatingControls(Unit unit) {
        return available(unit) && unit.frame.verifiedStatus && unit.frame.on && power(unit)
            && unit.commands.desired(AirconFrame.Field.POWER) == null;
    }
    private long externalRemaining(Unit unit) {
        return Math.max(unit.client.foreignLockRemaining(), Math.max(0, unit.externalUntil - android.os.SystemClock.elapsedRealtime()));
    }
    private long rateLimitRemaining(Unit unit) {
        return Math.max(unit.client.cooldownRemaining(),PollPolicy.remaining(android.os.SystemClock.elapsedRealtime(),unit.rateLimitRetryAt));
    }
    private boolean available(Unit unit) { return online(unit) && unit.frame.verifiedStatus && !unit.recovering && !unit.testing && rateLimitRemaining(unit)==0 && unit.rateLimitRetryAt==0 && externalRemaining(unit) == 0; }
    private ConnectionFeedback.State connectionState(Unit unit) {
        boolean current = unit.frame != null && unit.frame.verifiedStatus && unit.error == null
            && (LocalAircon.DEMO.equals(unit.address) || unit.routeConfirmed);
        return ConnectionFeedback.state(routeAllows(unit), rateLimitRemaining(unit)>0 || unit.rateLimitRetryAt!=0,
            unit.transientLoss || unit.recovering, current, unit.frame!=null, unit.busy, unit.error!=null);
    }
    private boolean online(Unit unit) { return ConnectionFeedback.current(connectionState(unit)); }
    private boolean power(Unit unit) { return desiredOr(unit, AirconFrame.Field.POWER, unit.frame != null && unit.frame.on ? 1 : 0) == 1; }
    private int mode(Unit unit) { return desiredOr(unit, AirconFrame.Field.MODE, unit.frame == null ? -1 : unit.frame.mode); }
    private int fan(Unit unit) { return desiredOr(unit, AirconFrame.Field.FAN, unit.frame == null ? -1 : unit.frame.fan); }
    private double temperature(Unit unit) {
        Integer desired = unit.commands.desired(AirconFrame.Field.TEMPERATURE);
        return desired != null ? desired : unit.frame == null ? 18 : unit.frame.setpoint;
    }
    private double indoor(Unit unit) {
        if (unit.frame == null) return Double.NaN;
        return unit.frame.daikin?unit.frame.indoorC:Temperatures.indoor(unit.frame.indoor);
    }
    private double outdoor(Unit unit) {
        if (LocalAircon.DEMO.equals(unit.address)) return 6.0;
        if (unit.frame == null) return Double.NaN;
        return unit.frame.daikin?unit.frame.outdoorC:Temperatures.outdoor(unit.frame.outdoor);
    }
    private String connectionLabel(Unit unit) {
        ConnectionFeedback.State state = connectionState(unit);
        String label;
        switch (state) {
            case CURRENT: return t("rc.online");
            case RATE_LIMITED: label = t("unit.rate_limited_short"); break;
            case RECONNECTING: label = t(unit.recovering ? "unit.recovering" : "info.reconnecting"); break;
            case CONNECTING: label = t("common.connecting"); break;
            case OFFLINE: label = t("common.offline"); break;
            default: return t("unit.stale_short");
        }
        // Prefix the stale marker so a narrow badge cannot hide it behind a long connection label.
        return ConnectionFeedback.lastKnown(state, unit.frame!=null) ? t("unit.stale_short") + " · " + label : label;
    }
    private String modeLabel(int mode) {
        switch (mode) {
            case AirconFrame.COOL: return t("mode.cool");
            case AirconFrame.HEAT: return t("mode.heat");
            case AirconFrame.DRY: return t("mode.dry");
            case 0: return t("mode.auto");
            case AirconFrame.FAN_ONLY: return t("mode.fan");
            default: return t("mode.unknown");
        }
    }
    private String format(double temperature) {
        if (!Double.isFinite(temperature)) return "—";
        NumberFormat format = NumberFormat.getNumberInstance(translations.locale());
        format.setMaximumFractionDigits(1);
        return t("temperature.celsius", format.format(temperature));
    }

    AlertDialog.Builder dialogBuilder() {
        return new AlertDialog.Builder(this) {
            @Override public AlertDialog create() {
                AlertDialog dialog = super.create();
                dialog.setOnShowListener(ignored -> {
                    if (dialog.getWindow() != null) {
                        dialog.getWindow().setBackgroundDrawable(surface(22,0xFFFAFDFF,0xFFF4F9FF,0xFFE9F4FF,0xFFF9FCFF));
                        dialog.getWindow().getDecorView().setOutlineSpotShadowColor(0xFF5496CF);
                        dialog.getWindow().getDecorView().setElevation(dp(8));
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
                        if (primary) primary(b,13);
                        else b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22688CC8),
                            shape(Color.WHITE,13,BLUE),null));
                        b.setSingleLine(false);
                        b.setMaxLines(Integer.MAX_VALUE);
                        b.setGravity(Gravity.CENTER);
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
    private void primary(View view, int radius) {
        GradientDrawable gradient=surface(radius,0xFF1999F1,0xFF0874D5,0xFF0350AE,0xFF8BD0FF);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x50FFFFFF),gradient,null));
        view.setElevation(dp(3));
        view.setOutlineSpotShadowColor(0xFF428ED8);
    }

    private TextView button(String text, int size, int fill, int color) {
        TextView button = label(text, size, true, fill == BLUE ? Color.WHITE : color);
        button.setGravity(Gravity.CENTER);
        if (fill == BLUE) primary(button, 14);
        else button.setBackground(touch(fill, 13));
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
