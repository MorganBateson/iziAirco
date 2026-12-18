package nl.iziairco;

import android.os.SystemClock;
import android.util.Base64;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class LocalAircon {
    interface ConnectionFactory { HttpURLConnection open(URL url) throws IOException; }
    private static final ConcurrentHashMap<String, Channel> CHANNELS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Channel> MODULES = new ConcurrentHashMap<>();
    // Discovery may reach a known module via an address whose identity has not been checked yet.
    private static final ReentrantReadWriteLock OPERATIONS = new ReentrantReadWriteLock(true);

    private static final class Channel {
        final Lock lock = new ReentrantLock(true);
        long nextRequest;
        volatile long blockedUntil;
        int refusals;
    }

    static final String DEMO = "demo-local";
    private final String address;
    private final boolean demo;
    private final DaikinClient daikin;
    boolean isDaikin(){return daikin!=null;}
    boolean supportsFanOnly(AirconFrame frame) {
        return isDaikin() || (!demo && frame != null && frame.canWriteFanOnly(fanOnlyReadbackSeen));
    }
    String inventory(){return daikin==null?"":daikin.inventory();}
    AirconFrame pairDaikin(boolean collect)throws Exception {if(daikin==null)throw new IOException("Not Daikin");return daikin.pair(collect);}
    private AirconFrame demoFrame;
    private final String operator;
    private final AirconStore.Connection expected;
    private Diagnostics diagnostics;
    private final Channel channel;
    private volatile Channel moduleChannel;
    private boolean detecting;
    private String deviceId;
    private String mac;
    private String scheme;
    private String proposedPin;
    private boolean registered;
    private volatile boolean v2;
    private String firmwareSummary = "";
    private Boolean negotiatedFormat;
    private int accountCount = -1;
    private volatile boolean cancelled;
    private volatile boolean horizontalReadbackSeen;
    private volatile boolean fanOnlyReadbackSeen;
    private int requestedHorizontal = -1;
    private long requestTimestamp;
    private String commandId;
    // Guard is active only after recovering a command's read-only status preflight.
    private CommandPreflight commandPreflight;
    private long identityCheckedAt;
    private javax.net.ssl.SSLSocketFactory pinnedTlsFactory;
    private long lastStatusMillis;
    private volatile long writeLockedUntil;
    private boolean reducedSeen;
    long foreignLockRemaining() { return Math.max(0, writeLockedUntil - SystemClock.elapsedRealtime()); }
    private int uncheckedRefusal = -1;
    private ConnectionFactory recoveryNetwork;
    private volatile ConnectionFactory lanNetwork;
    private volatile java.util.function.BooleanSupplier routeAllowed = () -> true;
    private volatile String profile = "";
    private volatile String requestOrigin="UNKNOWN";
    void requestOrigin(String value) { requestOrigin=value; }
    private volatile String capabilityProfile = "";

    LocalAircon(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics) {
        this.address = address;
        this.demo = DEMO.equals(address);
        if (demo) { demoFrame = AirconFrame.demo(null, java.util.Collections.emptyMap()); profile = "DEMO · simulated"; capabilityProfile = "demo"; v2 = true; }
        this.operator = operator;
        this.expected = expected;
        this.diagnostics = diagnostics;
        this.daikin=!demo&&expected.daikin()?new DaikinClient(address,expected,diagnostics):null;
        if (!demo && !isPrivateAddress(address)) throw new IllegalArgumentException("Gebruik een lokaal IPv4-adres.");
        channel = CHANNELS.computeIfAbsent(address, key -> new Channel());
        moduleChannel = moduleChannel(expected.device == null ? expected.mac : expected.device);
    }

    void recoveryNetwork(ConnectionFactory source) { recoveryNetwork = source; }
    void lanNetwork(ConnectionFactory source, java.util.function.BooleanSupplier allowed) {
        lanNetwork = source;
        routeAllowed = allowed;
        if(daikin!=null)daikin.route(source,allowed);
    }
    String profile() { return daikin==null?profile:daikin.profile(); }
    long lastStatusMillis() { return daikin==null?lastStatusMillis:daikin.latency(); }
    boolean sawSecureEndpoint() { return deviceId != null || expected.pin != null || proposedPin != null; }
    String capabilityProfile() { return daikin==null?capabilityProfile:daikin.profile(); }

    static boolean lostEndpoint(Throwable error) {
        return error instanceof java.net.ConnectException || error instanceof java.net.NoRouteToHostException
            || error instanceof EndpointTimeout
            || error instanceof LinkFailure && "unit.changed_device".equals(((LinkFailure) error).key);
    }

    private static Channel moduleChannel(String identity) {
        return identity == null ? null : MODULES.computeIfAbsent(
            identity.replace(":", "").toLowerCase(Locale.ROOT), key -> new Channel());
    }

    static boolean isPrivateAddress(String address) {
        if (!address.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}")) return false;
        String[] parts = address.split("\\.");
        int a = Integer.parseInt(parts[0]), b = Integer.parseInt(parts[1]);
        for (String part : parts) if (Integer.parseInt(part) > 255) return false;
        return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168);
    }

    AirconFrame read() throws Exception {
        if(daikin!=null) {
            AirconFrame frame = daikin.read();
            observed(frame, "STATUS_READ");
            return frame;
        }
        if (demo) return demoFrame;
        try {
            return run(() -> {
                if (deviceId != null && SystemClock.elapsedRealtime() - identityCheckedAt >= 120000) checkIdentity();
                return readStatus();
            });
        } catch (Exception error) {
            if (!(error instanceof RateLimited)) diagnostics.record("Status niet beschikbaar · " + errorName(error));
            throw error;
        }
    }

    AirconFrame verify() throws Exception {
        if(daikin!=null)return daikin.pair(false);
        if (demo) return demoFrame;
        diagnostics.record("WF-RAC · Verification started");
        try {
            AirconFrame frame = run(this::readStatus);
            diagnostics.record("WF-RAC · Connection verified · " + scheme.toUpperCase(Locale.ROOT));
            return frame;
        } catch (Exception error) {
            diagnostics.record("WF-RAC · Verification failed · " + errorName(error));
            throw error;
        }
    }

    void keepVerificationLog(Diagnostics destination) {
        if(daikin!=null){daikin.keepLog(destination);diagnostics=destination;return;}
        destination.appendTrace(diagnostics.snapshot());
        diagnostics = destination;
    }

    boolean canCombine() { return v2; }

    // IZ-045: set by the UI scheduler; only lengthens this client's own local 429 backoff.
    private volatile boolean idleObserver;
    void idleObserver(boolean value) { idleObserver = value; }

    long cooldownRemaining() { if(daikin!=null)return daikin.cooldown();return Math.max(0, blockedUntil() - SystemClock.elapsedRealtime()); }

    boolean throttled() {
        return daikin!=null?daikin.cooldown()>0:SystemClock.elapsedRealtime() < blockedUntil();
    }

    private interface Operation { AirconFrame execute() throws Exception; }

    private AirconFrame run(Operation operation) throws Exception {
        Channel known = moduleChannel;
        Lock gate = known == null ? OPERATIONS.writeLock() : OPERATIONS.readLock();
        long queuedAt = SystemClock.elapsedRealtime();
        gate.lockInterruptibly();
        try {
            channel.lock.lockInterruptibly();
            try {
                if (known != null) known.lock.lockInterruptibly();
                try {
                    long queuedFor = SystemClock.elapsedRealtime() - queuedAt;
                    if (queuedFor >= 500) diagnostics.record("WF-RAC · Queue wait · " + queuedFor + " ms");
                    checkRequestAllowed();
                    AirconFrame frame = operation.execute();
                    checkRequestAllowed();
                    channel.refusals = 0;
                    channel.blockedUntil = 0;
                    if (moduleChannel != null) {
                        moduleChannel.refusals = 0;
                        moduleChannel.blockedUntil = 0;
                    }
                    return frame;
                } finally {
                    if (known != null) known.lock.unlock();
                }
            } finally {
                channel.lock.unlock();
            }
        } finally {
            gate.unlock();
        }
    }

    // Respect both endpoint and identified-module cooldowns; either can block a request.
    private long blockedUntil() {
        Channel module = moduleChannel;
        return module == null ? channel.blockedUntil : Math.max(channel.blockedUntil, module.blockedUntil);
    }

    private void checkRequestAllowed() throws IOException {
        if (cancelled) throw new java.io.InterruptedIOException();
        if (!routeAllowed.getAsBoolean()) throw new java.net.NoRouteToHostException();
        long remaining = blockedUntil() - SystemClock.elapsedRealtime();
        if (remaining > 0) throw new RateLimited(remaining);
        if (commandPreflight != null) commandPreflight.checkCurrent();
    }

    private void observed(AirconFrame frame, String phase) {
        diagnostics.state(Diagnostics.StateStage.RECEIVED, frame, requestOrigin, phase, commandId, true, false);
    }

    private AirconFrame readStatus() throws Exception {
        return readStatus(commandId == null ? "STATUS_READ" : "VERIFY_READ");
    }

    private AirconFrame readStatus(String phase) throws Exception {
        if (deviceId == null) identify();
        JSONObject contents = request("getAirconStat", new JSONObject().put("airconId", deviceId), false);
        AirconFrame frame = decode(contents);
        if (!frame.verifiedStatus) {
            if ("PREFLIGHT".equals(phase))
                diagnostics.rejectedGuard(requestOrigin, commandId, "unit.invalid_state", "INVALID_STATUS", frame);
            throw new LinkFailure("unit.invalid_state");
        }
        observed(frame, phase);
        recordStatusIdentity(contents);
        if (frame.reducedStatus) reducedSeen = true;
        diagnostics.statusTiming(scheme, lastStatusMillis);
        observeWriteLock(contents);
        if (uncheckedRefusal >= 0) {
            long remaining = Math.max(0, writeLockedUntil - SystemClock.elapsedRealtime());
            diagnostics.record("WF-RAC · Module reply · result " + uncheckedRefusal + " · "
                + (remaining > 0 ? "other writer, " + (remaining + 999) / 1000 + " s remaining" : "lock owner unconfirmed"));
            uncheckedRefusal = -1;
        }
        int wireless = firmware(contents.optJSONObject("wireless"));
        int mcu = firmware(contents.optJSONObject("mcu"));
        String model = contents.optString("firmType").replaceAll("[^A-Za-z0-9_-]", "");
        String summary = (model.isEmpty() ? "Smart M-Air" : model)
            + " · wifi " + revision(wireless) + " · MCU " + revision(mcu);
        if (!summary.equals(firmwareSummary)) {
            registered = false;
            negotiatedFormat = null;
            firmwareSummary = summary;
            diagnostics.record("Module: " + firmwareSummary);
        }
        if (frame.horizontal > 0) horizontalReadbackSeen = true;
        fanOnlyReadbackSeen = frame.fanOnlySeenAfter(fanOnlyReadbackSeen);
        accountCount = contents.optInt("numOfAccount", -1);
        boolean detectedV2 = ("WCBN4612L".equals(model) && wireless >= 54)
            || (frame.model == 3 ? wireless >= 40 : (mcu >= 140 && mcu <= 199) || (mcu >= 220 && mcu <= 299));
        v2 = negotiatedFormat == null ? detectedV2 : negotiatedFormat;
        profile = firmwareSummary + " · " + scheme.toUpperCase(Locale.ROOT) + " · API "
            + (v2 ? "2" : "1") + " · model group " + (frame.model > 0 ? frame.model : "—");
        capabilityProfile = firmwareSummary + "/" + frame.model;
        return frame;
    }

    // IZ-046 passive diagnostic: only an already received, verified status response; no request,
    // no identity decision, no identifiers. Logged once per client and again only when it changes.
    private StatusIdentity.Result statusIdentity;
    private void recordStatusIdentity(JSONObject contents) {
        StatusIdentity.Result result = StatusIdentity.classify(
            contents.has("airconId") && !contents.isNull("airconId") ? contents.optString("airconId") : null, deviceId, mac);
        if (result == statusIdentity) return;
        statusIdentity = result;
        diagnostics.record("WF-RAC · Status identity (diagnostic only) · " + result + " · "
            + scheme.toUpperCase(Locale.ROOT));
    }

    private void observeWriteLock(JSONObject contents) {
        long remaining = lockRemainingSeconds(contents.optLong("expires", 0), requestTimestamp);
        String writer = contents.optString("updatedBy");
        boolean anotherClient = writer.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            && !writer.equalsIgnoreCase(operator)
            && (mac == null || !writer.replace(":", "").equalsIgnoreCase(mac.replace(":", "")));
        if (remaining > 0) diagnostics.record("WF-RAC · reported lease " + remaining + " s · writer class " + (writer.isEmpty() ? "absent" : writer.equalsIgnoreCase("local") ? "local" : writer.equalsIgnoreCase("aws") ? "cloud" : writer.equalsIgnoreCase(operator) ? "own" : anotherClient ? "other UUID" : "unconfirmed"));
        long previous = writeLockedUntil;
        long now = SystemClock.elapsedRealtime();
        writeLockedUntil = anotherClient && remaining > 0 ? now + remaining * 1000 : 0;
        if (writeLockedUntil > previous + 1500) {
            diagnostics.record("WF-RAC · Other writer · reported lock remaining " + remaining + " s");
        }
    }

    static long lockRemainingSeconds(long expires, long timestamp) {
        return expires > timestamp && expires - timestamp <= 60 ? expires - timestamp : 0;
    }

    private void checkWriteLock() throws WriteLocked {
        long remaining = writeLockedUntil - SystemClock.elapsedRealtime();
        if (remaining > 0) {
            long seconds = (remaining + 999) / 1000;
            diagnostics.record("WF-RAC · Write deferred · other writer · " + seconds + " s remaining");
            throw new WriteLocked(seconds);
        }
    }

    AirconFrame apply(AirconFrame.Field field, int value, Runnable verifying) throws Exception {
        return apply(java.util.Collections.singletonMap(field, value), verifying);
    }

    AirconFrame apply(java.util.Map<AirconFrame.Field, Integer> settings, Runnable verifying) throws Exception {
        return apply(settings, verifying, () -> false);
    }

    AirconFrame apply(java.util.Map<AirconFrame.Field, Integer> settings, Runnable verifying,
                      java.util.function.BooleanSupplier intentCurrent) throws Exception {
        return apply(settings, verifying, intentCurrent, new ConnectionFeedback.Command());
    }

    private ConnectionFeedback.Command commandFeedback;

    AirconFrame apply(java.util.Map<AirconFrame.Field, Integer> settings, Runnable verifying,
                      java.util.function.BooleanSupplier intentCurrent, ConnectionFeedback.Command feedback) throws Exception {
        return apply(settings, verifying, intentCurrent, feedback, null);
    }

    AirconFrame apply(java.util.Map<AirconFrame.Field, Integer> settings, Runnable verifying,
                      java.util.function.BooleanSupplier intentCurrent, ConnectionFeedback.Command feedback,
                      ExternalPriority.Context external) throws Exception {
        if(daikin!=null) {
            try {
                AirconFrame frame = daikin.apply(settings,verifying,feedback,external);
                observed(frame, "VERIFY_READ");
                return frame;
            } catch (ExternalPriority.Preempted preempted) {
                observed(preempted.observation, "PREFLIGHT");
                diagnostics.rejectedGuard(requestOrigin, null, "info.external_notice",
                    "EXTERNAL_CHANGE", preempted.observation);
                throw preempted;
            } catch (Unconfirmed failure) {
                observed(failure.lastStatus, "VERIFY_READ");
                throw failure;
            } catch (LinkFailure failure) {
                AirconFrame fresh = feedback == null ? null : feedback.rejectedObservation();
                if (fresh != null) {
                    observed(fresh, "PREFLIGHT");
                    diagnostics.rejectedGuard(requestOrigin, null, failure.key,
                        "CONTROL_VALIDATION_REJECTED", fresh);
                }
                throw failure;
            }
        }
        Integer setpoint=settings.get(AirconFrame.Field.TEMPERATURE);
        if (settings.containsKey(AirconFrame.Field.TEMPERATURE) && (setpoint==null || !TemperatureLimits.valid(setpoint))) {
            diagnostics.rejectedGuard(requestOrigin, commandId, "unit.invalid_state", "INVALID_SETPOINT", null);
            throw new LinkFailure("unit.invalid_state");
        }
        if (demo) { demoFrame = AirconFrame.demo(demoFrame, settings); diagnostics.record("DEMO · simulated command " + settings); return demoFrame; }
        diagnostics.record("WF-RAC · Command requested · " + settings);
        try {
            AirconFrame result = run(() -> {
                commandId = java.util.UUID.randomUUID().toString();
                commandFeedback = feedback;
                try {
                    AirconFrame frame = sendCommand(settings, () -> {
                        commandEvent("VERIFYING", "INFO");
                        verifying.run();
                    }, intentCurrent, external);
                    commandEvent("CONFIRMED", "INFO");
                    return frame;
                } catch (Exception failure) {
                    commandEvent(failure instanceof ExternalPriority.Preempted ? "EXTERNAL_PREEMPTED"
                        : failure instanceof Unconfirmed ? "UNCERTAIN"
                        : failure instanceof DeviceError ? "REFUSED" : lostEndpoint(failure) ? "CONNECTION_LOST" : "FAILED", "WARN", failure);
                    throw failure;
                } finally {
                    commandPreflight = null;
                    commandFeedback = null;
                    commandId = null;
                }
            });
            diagnostics.record("WF-RAC · Desired state confirmed · " + settings);
            return result;
        } catch (Exception error) {
            diagnostics.record("WF-RAC · " + (error instanceof Unconfirmed ? "Desired state not confirmed"
                : error instanceof DeviceError ? "Command refused by module"
                : lostEndpoint(error) ? "Command interrupted · connection lost" : "Command stopped")
                + " · " + errorName(error));
            throw error;
        }
    }

    private void commandEvent(String outcome, String severity) {
        commandEvent(outcome, severity, null);
    }

    private void commandEvent(String outcome, String severity, Exception failure) {
        JSONObject event = Diagnostics.event("COMMAND_VERIFICATION", severity);
        Diagnostics.put(event, "commandId", commandId);
        Diagnostics.put(event, "outcome", outcome);
        Diagnostics.put(event, "requestOrigin", requestOrigin);
        if (failure instanceof LinkFailure) Diagnostics.put(event, "rejectionKey", ((LinkFailure) failure).key);
        if (failure instanceof DeviceError) Diagnostics.put(event, "protocolResponseCode", ((DeviceError) failure).code);
        Diagnostics.put(event, "writeAttempted", commandFeedback != null && commandFeedback.attempted());
        diagnostics.structured(event, false);
    }

    private void retainRejectedObservation(String key, String reason, AirconFrame frame) {
        diagnostics.rejectedGuard(requestOrigin, commandId, key, reason, frame);
        if (commandFeedback != null) commandFeedback.rejectedWithObservation(frame);
    }

    private LinkFailure rejectedPreflight(String key, String reason, AirconFrame frame) {
        retainRejectedObservation(key, reason, frame);
        return new LinkFailure(key);
    }

    private void checkPreflightWriteLock(AirconFrame fresh) throws WriteLocked {
        try { checkWriteLock(); }
        catch (WriteLocked failure) {
            retainRejectedObservation("unit.write_locked", "REPORTED_WRITE_LEASE", fresh);
            throw failure;
        }
    }

    private AirconFrame sendCommand(java.util.Map<AirconFrame.Field, Integer> settings, Runnable verifying,
                                    java.util.function.BooleanSupplier intentCurrent, ExternalPriority.Context external) throws Exception {
        AirconFrame current = null;
        if (deviceId == null) current = readStatus("PREFLIGHT");
        else if (!("https".equals(scheme) && connection().pin != null
                && SystemClock.elapsedRealtime() - identityCheckedAt < 120000)) checkIdentity();
        if (current == null) {
            // Retry only before any ordinary command write, with a previously saved TLS pin
            // and a still-fresh verified identity. The SILENT service exchange stays unchanged.
            commandPreflight = new CommandPreflight(() -> intentCurrent.getAsBoolean()
                && !cancelled && !Thread.currentThread().isInterrupted() && routeAllowed.getAsBoolean()
                && "https".equals(scheme) && expected.pin != null && expected.identified()
                && deviceId != null && SystemClock.elapsedRealtime() - identityCheckedAt < 120000
                && !settings.containsKey(AirconFrame.Field.SILENT));
            current = commandPreflight.read(() -> readStatus("PREFLIGHT"), error -> error instanceof EndpointTimeout,
                () -> diagnostics.record("WF-RAC · Command preflight connection timeout · retrying status once"));
            if (commandPreflight.recovered()) diagnostics.record("WF-RAC · Command preflight recovered");
        }
        // Use the already-existing verified preflight observation, before any registration,
        // lock-taking service operation or ordinary write. No extra read or replay.
        if (external != null) {
            try { external.check(current); }
            catch (ExternalPriority.Preempted preempted) {
                diagnostics.rejectedGuard(requestOrigin, commandId, "info.external_notice",
                    "EXTERNAL_CHANGE", current);
                throw preempted;
            }
        }
        if (!current.verifiedStatus || (!settings.containsKey(AirconFrame.Field.POWER) && !current.on))
            throw rejectedPreflight("unit.invalid_state", current.verifiedStatus ? "POWER_OFF" : "INVALID_STATUS", current);
        if (Integer.valueOf(AirconFrame.FAN_ONLY).equals(settings.get(AirconFrame.Field.MODE)) && !supportsFanOnly(current))
            throw rejectedPreflight("unit.invalid_state", "FAN_ONLY_SUPPORT_UNVERIFIED", current);
        if (settings.containsKey(AirconFrame.Field.FAN) && current.mode == AirconFrame.DRY)
            throw rejectedPreflight("unit.invalid_state", "FAN_IN_DRY_MODE", current);
        if (settings.containsKey(AirconFrame.Field.SILENT)) {
            if (settings.size() != 1 || reducedSeen || current.reducedStatus || !entrustCanStart(current))
                throw rejectedPreflight("unit.invalid_state", "SILENT_CONTEXT_UNSUPPORTED", current);
            return setQuiet(current, settings.get(AirconFrame.Field.SILENT), verifying);
        }
        if (current.alreadyMatchesOrdinary(settings)) {
            diagnostics.record("WF-RAC · Fresh ordinary status already matches requested settings · no write sent");
            return current;
        }
        Integer entrust = settings.get(AirconFrame.Field.ENTRUST);
        if (entrust != null) {
            try { checkEntrust(current, entrust); }
            catch (LinkFailure failure) {
                retainRejectedObservation(failure.key, "ENTRUST_CONTEXT_UNSUPPORTED", current);
                throw failure;
            }
            // Fresh ordinary read already confirms the requested state. Do not register,
            // acquire a write lease or issue a redundant ENTRUST command.
            if (settings.size() == 1 && current.matchesEntrust(entrust)) {
                diagnostics.record("WF-RAC · 3D Auto already in requested state · no write sent");
                return current;
            }
        }
        checkPreflightWriteLock(current);
        if (settings.size() > 1 && !v2) throw new SeparateCommands();
        if ((!v2 || negotiatedFormat != null) && !registered) registerWithFallback();
        if (settings.size() > 1 && !v2) throw new SeparateCommands();

        try {
            return write(settings, current, verifying);
        } catch (DeviceError error) {
            if (error.isPossibleWriteLock()) uncheckedRefusal = error.code;
            if (error.isFormatRefusal() || error.code == 2) {
                registered = false;
                if (error.isFormatRefusal()) v2 = !v2;
                negotiatedFormat = v2;
            }
            throw error;
        }
    }

    private AirconFrame setQuiet(AirconFrame current, int value, Runnable verifying) throws Exception {
        checkPreflightWriteLock(current);
        if (!registered) registerWithFallback();
        checkWriteLock();
        try {
            quietExchange(current, false, value);
        } catch (DeviceError error) {
            if (error.code != 11 && error.code != 12) throw error;
            uncheckedRefusal = error.code;
            diagnostics.record("WF-RAC · SILENT result " + error.code + " · outcome uncertain");
        } catch (UncertainWrite error) {
            diagnostics.record("WF-RAC · SILENT write outcome uncertain; verify without replay");
        }
        diagnostics.record("WF-RAC · SILENT verification started");
        verifying.run();
        Thread.sleep(5000);

        AirconFrame fresh;
        try {
            fresh = readStatus();
        } catch (IOException | org.json.JSONException failure) {
            if (failure instanceof RateLimited || failure instanceof LinkFailure || failure instanceof DeviceError
                    || cancelled || Thread.currentThread().isInterrupted()) throw failure;
            diagnostics.record("WF-RAC · SILENT ordinary read unavailable · "
                + errorName(failure) + " · retry read only");
            Thread.sleep(1200);
            try {
                fresh = readStatus();
            } catch (IOException | org.json.JSONException retryFailure) {
                if (lostEndpoint(retryFailure) || retryFailure instanceof RateLimited
                        || retryFailure instanceof LinkFailure || cancelled || Thread.currentThread().isInterrupted()) {
                    throw retryFailure;
                }
                throw new Unconfirmed(null);
            }
        }
        if (!sameQuietContext(current, fresh) || reducedSeen) throw new Unconfirmed(fresh);
        if (Boolean.valueOf(value == 1).equals(fresh.outdoorQuiet)) return fresh;

        // A service query can acquire a lease. Only one, after an unchanged verified ordinary status.
        checkWriteLock();
        try {
            AirconFrame answer = quietExchange(fresh, true, value);
            if (sameQuietContext(fresh, answer) && Boolean.valueOf(value == 1).equals(answer.outdoorQuiet)) {
                return answer;
            }
        } catch (DeviceError | UncertainWrite error) {
            diagnostics.record("WF-RAC · SILENT verification not confirmed · " + errorName(error));
        }
        throw new Unconfirmed(fresh);
    }

    private boolean sameQuietContext(AirconFrame baseline, AirconFrame actual) {
        return actual.verifiedStatus && !actual.reducedStatus && actual.on
            && actual.mode == baseline.mode && actual.setpoint == baseline.setpoint && actual.fan == baseline.fan;
    }

    private AirconFrame quietExchange(AirconFrame frame, boolean query, int value) throws Exception {
        checkWriteLock();
        byte[] encoded = frame.encodeQuietSegment(query, value);
        diagnostics.record("WF-RAC · SILENT " + (query ? "query" : "write") + " · API " + (v2 ? "2" : "1") + " · segment " + String.format(Locale.ROOT,"%02X %02X %02X %02X",encoded[19]&255,encoded[20]&255,encoded[21]&255,encoded[22]&255) + " · frame bytes " + encoded.length + " · client identity consistent with ordinary requests");
        JSONObject body = new JSONObject().put("airconId", deviceId)
            .put("airconStat", Base64.encodeToString(encoded, Base64.NO_WRAP));
        // Service segments use the module’s negotiated write envelope, including V2 account identity.
        JSONObject response = request("setAirconStat", body, v2);
        observeWriteLock(response);
        try {
            AirconFrame answer = decode(response);
            observed(answer, query ? "SERVICE_VERIFY_REPLY" : "SERVICE_WRITE_REPLY");
            diagnostics.record("WF-RAC · SILENT " + (query ? "query" : "write") + " response · " + answer.serviceDiagnostic + " · quiet=" + answer.outdoorQuiet + " · tail outside CRC=" + answer.quietTailOutsideCrc);
            return answer;
        } catch (Exception error) {
            diagnostics.record("WF-RAC · SILENT response decode failed · " + error.getClass().getSimpleName());
            throw new UncertainWrite(error);
        }
    }

    private void checkIdentity() throws Exception {
        confirmedIdentity(request("getDeviceInfo", new JSONObject(), false), connection());
        identityCheckedAt = SystemClock.elapsedRealtime();
    }

    boolean knowsHorizontalPosition(AirconFrame frame) {
        return frame.horizontal > 0 || (frame.horizontal == 0 && horizontalReadbackSeen);
    }

    boolean matches(AirconFrame frame, AirconFrame.Field field, int value) {
        switch (field) {
            case POWER: return frame.on == (value != 0);
            case MODE: return frame.mode == value;
            case TEMPERATURE: return frame.setpoint == value;
            case FAN: return frame.fan == value;
            case VERTICAL: return frame.vertical == value;
            case HORIZONTAL: return knowsHorizontalPosition(frame) && frame.horizontal == value;
            case ENTRUST: return frame.matchesEntrust(value);
            case SILENT: return Boolean.valueOf(value == 1).equals(frame.outdoorQuiet);
            default: throw new IllegalArgumentException();
        }
    }

    private static String errorName(Exception error) {
        if (error instanceof DeviceError) return "antwoordcode " + ((DeviceError) error).code;
        // Transport exception messages can contain addresses or server data.
        return error.getClass().getSimpleName();
    }

    private AirconFrame write(java.util.Map<AirconFrame.Field, Integer> settings,
                              AirconFrame current, Runnable verifying) throws Exception {
        checkWriteLock();
        byte[] command;
        if (v2) {
            if (current == null) current = readStatus();
            checkWriteLock();
            int horizontal = knowsHorizontalPosition(current) || requestedHorizontal < 0
                ? current.horizontal : requestedHorizontal;
            command = current.encodeFull(settings, horizontal);
        } else {
            java.util.Map.Entry<AirconFrame.Field, Integer> setting = settings.entrySet().iterator().next();
            command = AirconFrame.encode(setting.getKey(), setting.getValue());
        }
        diagnostics.record(v2 ? "WF-RAC · Full command frame · model " + current.model
            : "WF-RAC · Single-setting command frame");
        JSONObject body = new JSONObject().put("airconId", deviceId)
            .put("airconStat", Base64.encodeToString(command, Base64.NO_WRAP));
        JSONObject contents;
        try {
            contents = request("setAirconStat", body, v2);
        } catch (UncertainWrite error) {
            return verifySettings(settings, verifying, null);
        } catch (DeviceError error) {
            if (!error.isPossibleWriteLock()) throw error;
            diagnostics.record("WF-RAC · Ordinary write result " + error.code + " · verifying without replay");
            uncheckedRefusal = error.code;
            // A refusal is not proof of failure or foreign ownership; read back only.
            return verifySettings(settings, verifying, null);
        }
        observeWriteLock(contents);
        Integer horizontal = settings.get(AirconFrame.Field.HORIZONTAL);
        if (horizontal != null) requestedHorizontal = horizontal;
        AirconFrame observed = null;
        try { observed = decode(contents); observed(observed, "COMMAND_REPLY"); }
        catch (Exception invalidFrame) {
            diagnostics.record("WF-RAC · Command reply had no usable status frame");
        }
        if (!settings.containsKey(AirconFrame.Field.ENTRUST) && matchesAll(observed, settings)) return observed;
        return verifySettings(settings, verifying, observed);
    }

    private boolean matchesAll(AirconFrame frame, java.util.Map<AirconFrame.Field, Integer> settings) {
        if (frame == null || !frame.verifiedStatus) return false;
        if (frame.horizontal > 0) horizontalReadbackSeen = true;
        return settings.entrySet().stream().allMatch(entry -> matches(frame, entry.getKey(), entry.getValue()));
    }

    private AirconFrame verifySettings(java.util.Map<AirconFrame.Field, Integer> settings,
                                       Runnable verifying, AirconFrame observed) throws Exception {
        diagnostics.record("WF-RAC · Status verification started · " + settings);
        verifying.run();
        AirconFrame last = observed != null && observed.verifiedStatus ? observed : null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                AirconFrame fresh = readStatus();
                if (fresh.verifiedStatus) last = fresh;
                if (matchesAll(fresh, settings)) {
                    if (settings.containsKey(AirconFrame.Field.ENTRUST))
                        diagnostics.record("WF-RAC · 3D Auto target state observed · readback does not establish who changed it");
                    return fresh;
                }
            } catch (Exception error) {
                diagnostics.record("WF-RAC · Status verification read stopped · " + errorName(error));
                if (lostEndpoint(error) || cancelled || error instanceof InterruptedException) throw error;
                if (error instanceof RateLimited) throw new Unconfirmed(last, error);
                if (error instanceof LinkFailure) break;
            }
        }
        throw new Unconfirmed(last);
    }

    private void checkEntrust(AirconFrame current, int value) throws LinkFailure {
        if (((v2 || value == 1) && !current.verifiedStatus) || (value == 1 && !entrustCanStart(current))) {
            throw new LinkFailure("direction.entrust_unavailable");
        }
    }

    static boolean entrustCanStart(AirconFrame frame) {
        return frame.on && (frame.mode == 0 || frame.mode == AirconFrame.COOL || frame.mode == AirconFrame.HEAT);
    }

    private void registerWithFallback() throws Exception {
        try {
            register(v2);
        } catch (DeviceError error) {
            if (!error.isFormatRefusal()) throw error;
            register(!v2);
        }
    }

    private void register(boolean useV2) throws Exception {
        registered = false;
        request("updateAccountInfo", new JSONObject().put("airconId", deviceId)
            .put("accountId", useV2 ? mac : operator).put("remote", 0)
            .put("timezone", TimeZone.getDefault().getID()), useV2);
        v2 = useV2;
        negotiatedFormat = useV2;
        registered = true;
    }

    private static String revision(int value) {
        return value > 0 ? Integer.toString(value) : "onbekend";
    }

    private static int firmware(JSONObject json) {
        if (json == null) return 0;
        return json.optInt("firmVer", 0);
    }

    private static AirconFrame decode(JSONObject contents) throws Exception {
        return new AirconFrame(Base64.decode(contents.getString("airconStat"), Base64.DEFAULT));
    }

    private void identify() throws Exception {
        JSONObject info;
        scheme = expected.scheme == null ? "https" : expected.scheme;
        detecting = expected.scheme == null;
        diagnostics.record("WF-RAC · Transport preference · " + (expected.preferHttp ? "HTTP" : "HTTPS")
            + (detecting ? " · detecting from " : " · using ") + scheme.toUpperCase(Locale.ROOT));
        try {
            info = request("getDeviceInfo", new JSONObject(), false);
        } catch (IOException firstFailure) {
            if (!detecting || proposedPin != null || !plaintextResponse(firstFailure)) throw firstFailure;
            diagnostics.record("WF-RAC · Plaintext response to TLS · Verifying HTTP");
            scheme = "http";
            info = request("getDeviceInfo", new JSONObject(), false);
        } finally {
            detecting = false;
        }
        AirconStore.Connection observed = confirmedIdentity(info, expected);
        mac = observed.mac;
        deviceId = observed.device;
        identityCheckedAt = SystemClock.elapsedRealtime();
        if (moduleChannel == null) {
            moduleChannel = moduleChannel(deviceId);
            moduleChannel.nextRequest = Math.max(channel.nextRequest, moduleChannel.nextRequest);
        }
        diagnostics.record("WF-RAC · Module identified · " + scheme.toUpperCase(Locale.ROOT));
    }

    private AirconStore.Connection confirmedIdentity(JSONObject info, AirconStore.Connection reference) throws LinkFailure {
        String id = info.optString("airconId", info.optString("macAddress"));
        String observedMac = info.optString("macAddress", id);
        if (!id.replace(":", "").matches("(?i)[0-9a-f]{12}")
                || !observedMac.replace(":", "").matches("(?i)[0-9a-f]{12}")) {
            throw new LinkFailure("unit.unknown_device");
        }
        AirconStore.Connection observed = new AirconStore.Connection(id, observedMac, proposedPin);
        if (reference.identified() && !reference.sameModule(observed)) {
            throw new LinkFailure("unit.changed_device");
        }
        return observed;
    }

    void cancel() { cancelled = true; if(daikin!=null)daikin.cancel(); }

    AirconStore.Connection connection() {
        if(daikin!=null)return daikin.connection();
        if (deviceId == null) return expected;
        return new AirconStore.Connection(deviceId, mac, expected.pin == null ? proposedPin : expected.pin,
            scheme, expected.preferHttp);
    }

    private JSONObject request(String command, JSONObject content, boolean useV2) throws Exception {
        if (demo) throw new IllegalStateException("Demo cannot use network");
        checkRequestAllowed();
        Channel module = moduleChannel;
        long next = module == null ? channel.nextRequest : Math.max(channel.nextRequest, module.nextRequest);
        long wait = next - SystemClock.elapsedRealtime();
        if (wait > 0) Thread.sleep(wait);
        checkRequestAllowed();
        requestTimestamp = System.currentTimeMillis() / 1000;
        JSONObject payload = new JSONObject().put("apiVer", useV2 ? "2.0" : "1.0")
            .put("command", command).put("deviceId", operator)
            .put("operatorId", useV2 ? mac : operator)
            .put("timestamp", requestTimestamp).put("contents", content);
        if (useV2 && command.equals("setAirconStat")) payload.put("opemode", 0);
        URL url = new URL(scheme + "://" + address + ":51443/beaver/command/" + command);
        String context = command + " · " + scheme.toUpperCase(java.util.Locale.ROOT)
            + " · protocol " + (useV2 ? "2" : "1");
        String network = diagnostics.networkAtStart();
        JSONObject networkStart = diagnostics.networkContext(address);
        String requestId = java.util.UUID.randomUUID().toString();
        int responseCode = -1;
        long started = SystemClock.elapsedRealtime();
        HttpURLConnection connection = null;
        int status = -1;
        long headersMillis = -1;
        int receivedBytes = 0;
        boolean sent = false;
        boolean write = "setAirconStat".equals(command);
        try {
            ConnectionFactory factory = lanNetwork == null ? recoveryNetwork : lanNetwork;
            if (factory == null || !LocalEndpointPolicy.allowed(url))
                throw new java.net.NoRouteToHostException("Authorized local route required");
            connection = factory.open(url);
            if (connection instanceof HttpsURLConnection) configureTls((HttpsURLConnection) connection);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(lanNetwork != null || recoveryNetwork == null ? 4500 : 1000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            // Android's JSONObject escapes forward slashes. WF-RAC expects literal slashes in Base64.
            byte[] data = payload.toString().replace("\\/", "/").getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(data.length);
            checkRequestAllowed();
            try (OutputStream out = connection.getOutputStream()) {
                checkRequestAllowed();
                // Mark before bytes are written: a failed/partial write is uncertain.
                if (write && commandFeedback != null) commandFeedback.writeAttempted();
                out.write(data);
            }
            sent = true;
            // Once a write has been sent, finish its existing response/readback path even
            // if a newer user input arrives; never replay an uncertain write.
            if (write && commandPreflight != null) commandPreflight.writeSent();
            if (write) diagnostics.record("WF-RAC · Command sent · " + context);
            status = connection.getResponseCode();
            headersMillis = SystemClock.elapsedRealtime() - started;
            if (write) {
                long length = connection.getContentLengthLong();
                String encoding = connection.getHeaderField("Transfer-Encoding");
                String framing = "chunked".equalsIgnoreCase(encoding) ? "chunked"
                    : length >= 0 ? "content-length " + length : "length not declared";
                diagnostics.record("WF-RAC · HTTP response received · " + context + " · HTTP " + status
                    + " · headers " + headersMillis + " ms · " + framing);
            }
            if (status == 429) {
                long minimum = retryAfterMillis(connection.getHeaderField("Retry-After"), System.currentTimeMillis());
                Channel shared = module == null ? channel : module;
                String identity = deviceId != null ? deviceId : expected.device != null ? expected.device
                    : expected.mac != null ? expected.mac : address;
                long delay = PollPolicy.rateLimitDelay(minimum, shared.refusals, operator,
                    identity.replace(":", "").toLowerCase(Locale.ROOT), idleObserver,
                    java.util.concurrent.ThreadLocalRandom.current().nextDouble(0d, 0.25d));
                shared.refusals = Math.min(shared.refusals + 1, 5);
                long now = SystemClock.elapsedRealtime();
                shared.blockedUntil = PollPolicy.deadline(now, delay);
                throw new RateLimited(delay);
            }
            if (status == 401 || status == 403) throw new LinkFailure("transport.auth");
            if (status == 426 && "http".equals(scheme)) throw new LinkFailure("transport.unsupported");
            if (status >= 300 && status < 400) throw new IOException("Onverwachte omleiding.");
            boolean fastBody = write && useV2 && status == 200 && "https".equals(scheme)
                && "WF-RAC-HTTPS · wifi 33 · MCU 222".equals(firmwareSummary)
                && connection.getHeaderField("Transfer-Encoding") == null
                && connection.getHeaderField("Content-Encoding") == null
                && connection.getContentLengthLong() < 0;
            if (fastBody) {
                connection.setReadTimeout(750);
                diagnostics.record("WF-RAC · Candidate empty-body wait · 750 ms");
            }
            InputStream response = status < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (response == null) throw new IOException("Geen antwoord van de airco.");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream in = response) {
                byte[] chunk = new byte[2048];
                long expectedLength = "https".equals(scheme) && status == 200
                    && connection.getHeaderField("Transfer-Encoding") == null
                    && connection.getHeaderField("Content-Encoding") == null
                    ? connection.getContentLengthLong() : -1;
                if (expectedLength > 32768) throw new IOException("Oversized response");
                while (expectedLength < 0 || receivedBytes < expectedLength) {
                    int limit = expectedLength < 0 ? chunk.length
                        : (int) Math.min(chunk.length, expectedLength - receivedBytes);
                    int n = in.read(chunk, 0, limit);
                    if (n < 0) break;
                    if (fastBody && receivedBytes == 0 && n > 0) connection.setReadTimeout(10000);
                    receivedBytes += n;
                    if (receivedBytes > 32768) throw new IOException("Oversized response");
                    buffer.write(chunk, 0, n);
                }
                if (expectedLength >= 0 && receivedBytes != expectedLength)
                    throw new java.io.EOFException("Truncated response");
            }
            String text = buffer.toString("UTF-8");
            JSONObject reply;
            try {
                reply = new JSONObject(text);
            } catch (org.json.JSONException invalid) {
                // IZ-024: record only size and shape, never the body content.
                diagnostics.record("WF-RAC · Invalid response body · " + context + " · HTTP " + status + " · "
                    + receivedBytes + " bytes · " + ResponseShape.classify(text));
                throw invalid;
            }
            int result = reply.optInt("result", -1);
            responseCode = result;
            if (result < 0) throw new IOException("Missing response result");
            if (result != 0) {
                throw new DeviceError(result, command, useV2, firmwareSummary, accountCount);
            }
            if (status != 200) throw new IOException("Unexpected HTTP status");
            long elapsed = SystemClock.elapsedRealtime() - started;
            diagnostics.request(true, false, false, elapsed);
            if ("getAirconStat".equals(command)) lastStatusMillis = elapsed;
            String trace = context + " · HTTP " + status + " · antwoordcode 0 · "
                + (SystemClock.elapsedRealtime() - started) + " ms · " + network + " · endpoint responded";
            if (command.equals("getAirconStat")) diagnostics.recordRoutineStatus(trace);
            else diagnostics.record(trace);
            requestEvent("REQUEST_OK", requestId, command, useV2, status, responseCode, elapsed,
                receivedBytes, networkStart, "SUCCESS");
            JSONObject contents = reply.optJSONObject("contents");
            return contents == null ? new JSONObject() : contents;
        } catch (Exception error) {
            boolean uncertain = write && sent && !(error instanceof DeviceError) && !(error instanceof LinkFailure)
                && (status == 200 || status >= 500 || (status < 0 && error instanceof IOException));
            requestEvent(failureType(error, status, headersMillis, sent), requestId, command, useV2,
                status, responseCode, SystemClock.elapsedRealtime() - started, receivedBytes, networkStart,
                uncertain ? "UNCERTAIN" : error instanceof DeviceError ? "REFUSED" : "FAILED");
            diagnostics.request(false, status == 429, error instanceof java.net.SocketTimeoutException, 0);
            if (error instanceof RateLimited) {
                diagnostics.record("WF-RAC · Temporary rate limit · " + context + " · HTTP 429 · wait ≥ "
                    + (1 + (((RateLimited) error).waitMillis - 1) / 1000) + " s · " + network + " · endpoint responded");
            } else if (detecting && "https".equals(scheme) && proposedPin == null && plaintextResponse(error)) {
                diagnostics.record("WF-RAC · Transport discovery · " + context + " · plaintext response");
            } else {
                String category = error instanceof SSLException ? "HTTPS failure"
                    : error instanceof java.net.SocketTimeoutException || error instanceof java.net.ConnectException
                    || error instanceof java.net.SocketException ? "Temporary transport failure" : "Request failure";
                diagnostics.record("WF-RAC · " + category + " · " + context + (status < 0 ? "" : " · HTTP " + status)
                    + " · " + errorName(error) + " · " + (SystemClock.elapsedRealtime() - started) + " ms · "
                    + network + (status < 0 ? " · endpoint unconfirmed" : " · endpoint responded"));
            }
            if ("https".equals(scheme) && status == 200 && error instanceof java.net.SocketTimeoutException) {
                diagnostics.record("WF-RAC · HTTPS body timeout · headers " + headersMillis + " ms · received "
                    + receivedBytes + " bytes · body " + (SystemClock.elapsedRealtime() - started - headersMillis) + " ms");
            }
            if (error instanceof SSLException && !(detecting && proposedPin == null && plaintextResponse(error))) {
                throw new LinkFailure("unit.tls_error", error);
            }
            if (uncertain) {
                diagnostics.record("WF-RAC · " + (error instanceof java.net.SocketTimeoutException
                    ? "Timeout while processing command response" : "Invalid command response") + " · outcome uncertain");
                throw new UncertainWrite(error);
            }
            if (!sent && error instanceof java.net.SocketTimeoutException) throw new EndpointTimeout(error);
            // IZ-024: a read answered with HTTP 200 but an unusable body is not a lost connection.
            if (("getAirconStat".equals(command) || "getDeviceInfo".equals(command))
                    && status == 200 && (error instanceof org.json.JSONException
                    || "Missing response result".equals(error.getMessage()))) throw new InvalidResponse(error);
            throw error;
        } finally {
            if (connection != null) connection.disconnect();
            channel.nextRequest = SystemClock.elapsedRealtime() + 1000;
            if (module != null) module.nextRequest = channel.nextRequest;
        }
    }

    private static String failureType(Exception error, int status, long headersMillis, boolean sent) {
        if (status == 429) return "RATE_LIMITED";
        if (error instanceof SSLException) return "TLS_ERROR";
        if (error instanceof java.net.SocketTimeoutException) {
            if (headersMillis >= 0) return "REQUEST_BODY_TIMEOUT";
            return sent ? "RESPONSE_HEADER_TIMEOUT" : "CONNECTION_TIMEOUT";
        }
        if (error instanceof org.json.JSONException) return "INVALID_JSON";
        if (error instanceof DeviceError) return "PROTOCOL_REFUSED";
        if (lostEndpoint(error)) return "CONNECTION_LOST";
        if (error instanceof java.net.SocketException) return "SOCKET_ERROR";
        return "REQUEST_FAILED";
    }

    private void requestEvent(String type, String requestId, String method, boolean useV2, int status,
                              int responseCode, long duration, int bytes, JSONObject start, String outcome) {
        boolean success = "REQUEST_OK".equals(type);
        boolean routine = success && "getAirconStat".equals(method) && commandId == null;
        JSONObject end = diagnostics.networkContext(address);
        JSONObject event = Diagnostics.event(type, success ? "INFO" : "WARN");
        Diagnostics.put(event, "requestId", requestId);
        Diagnostics.put(event, "commandId", commandId);
        Diagnostics.put(event, "method", method);
        Diagnostics.put(event, "requestOrigin", requestOrigin);
        Diagnostics.put(event, "protocol", useV2 ? 2 : 1);
        Diagnostics.put(event, "transport", scheme.toUpperCase(Locale.ROOT));
        if (status >= 0) Diagnostics.put(event, "httpStatus", status);
        if (responseCode >= 0) Diagnostics.put(event, "protocolResponseCode", responseCode);
        Diagnostics.put(event, "durationMs", duration);
        Diagnostics.put(event, "bodyReceivedBytes", bytes);
        Diagnostics.put(event, "networkStart", start);
        Diagnostics.put(event, "networkEnd", end);
        Diagnostics.put(event, "networkContextChanged", !start.toString().equals(end.toString()));
        Diagnostics.put(event, "outcome", outcome);
        diagnostics.structured(event, routine);
    }

    static long retryAfterMillis(String value, long nowMillis) {
        if (value == null) return 0;
        value = value.trim();
        if (value.matches("[0-9]+")) {
            try {
                return Math.multiplyExact(Long.parseLong(value), 1000L);
            } catch (ArithmeticException | NumberFormatException tooLarge) {
                return Long.MAX_VALUE;
            }
        }
        for (String pattern : new String[]{"EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEEE, dd-MMM-yy HH:mm:ss zzz", "EEE MMM d HH:mm:ss yyyy"}) {
            SimpleDateFormat date = new SimpleDateFormat(pattern, Locale.US);
            date.setTimeZone(TimeZone.getTimeZone("GMT"));
            date.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date parsed = date.parse(value, position);
            if (parsed != null && position.getIndex() == value.length()) {
                return Math.max(0, parsed.getTime() - nowMillis);
            }
        }
        return 0;
    }

    static boolean plaintextResponse(Throwable error) {
        boolean plaintext = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return false;
            if (!(cause instanceof SSLException)) continue;
            String message = String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains("alert")) continue;
            plaintext |= message.contains("unrecognized ssl message, plaintext connection")
                || message.contains("not an ssl/tls record")
                || message.contains("unable to parse tls packet header")
                || message.contains("wrong_version_number")
                || message.contains("wrong version number");
        }
        return plaintext;
    }

    static final class SeparateCommands extends IOException {
        private static final long serialVersionUID = 1L;
    }

    static final class Unconfirmed extends IOException {
        private static final long serialVersionUID = 1L;
        final AirconFrame lastStatus;
        Unconfirmed(AirconFrame lastStatus) { this.lastStatus = lastStatus; }
        Unconfirmed(AirconFrame lastStatus, Throwable cause) { super(cause); this.lastStatus = lastStatus; }
    }

    private static final class UncertainWrite extends IOException {
        private static final long serialVersionUID = 1L;
        UncertainWrite(Throwable cause) { super(cause); }
    }

    static final class RateLimited extends IOException {
        private static final long serialVersionUID = 1L;
        final long waitMillis;

        RateLimited(long waitMillis) {
            super("HTTP 429");
            this.waitMillis = waitMillis;
        }
    }

    /** Read-only request: endpoint answered HTTP 200 with an unusable body. Never used for writes. */
    static final class InvalidResponse extends IOException {
        private static final long serialVersionUID = 1L;
        InvalidResponse(Throwable cause) { super(cause); }
    }

    private static final class EndpointTimeout extends IOException {
        private static final long serialVersionUID = 1L;
        EndpointTimeout(Throwable cause) { super(cause); }
    }

    static final class WriteLocked extends IOException {
        private static final long serialVersionUID = 1L;
        final long seconds;
        WriteLocked(long seconds) { this.seconds = seconds; }
    }

    private boolean verifiedPeer(String host, javax.net.ssl.SSLSession session) {
        if (!address.equals(host)) return false;
        try {
            java.security.cert.Certificate[] chain = session.getPeerCertificates();
            String known = expected.pin == null ? proposedPin : expected.pin;
            if (chain.length == 0 || !(chain[0] instanceof X509Certificate)) return false;
            TlsPinPolicy.verify((X509Certificate) chain[0], known, false);
            return true;
        } catch (java.security.GeneralSecurityException | SSLException failure) { return false; }
    }

    private void configureTls(HttpsURLConnection connection) throws Exception {
        if (pinnedTlsFactory != null) {
            connection.setSSLSocketFactory(pinnedTlsFactory);
            connection.setHostnameVerifier(this::verifiedPeer);
            return;
        }
        X509TrustManager trust = new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }

            @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
                throw new CertificateException("Clientcertificaat onverwacht");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("Certificaat ontbreekt");
                String known = expected.pin == null ? proposedPin : expected.pin;
                proposedPin = TlsPinPolicy.verify(chain[0], known, "PAIRING".equals(requestOrigin));
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[] {trust}, null);
        pinnedTlsFactory = context.getSocketFactory();
        connection.setSSLSocketFactory(pinnedTlsFactory);
        // The module uses a self-signed certificate without an IP SAN. Use its saved fingerprint.
        connection.setHostnameVerifier(this::verifiedPeer);
    }

    static final class LinkFailure extends IOException {
        private static final long serialVersionUID = 1L;
        final String key;
        LinkFailure(String key) { super(key); this.key = key; }
        LinkFailure(String key, Throwable cause) { super(key, cause); this.key = key; }
    }

    static final class DeviceError extends IOException {
        private static final long serialVersionUID = 1L;
        final int code, accountCount;
        final String command, firmware;
        final boolean useV2;
        DeviceError(int code, String command, boolean useV2, String firmware, int accountCount) {
            super(describe(code, command, useV2, firmware, accountCount));
            this.code = code;
            this.command = command;
            this.firmware = firmware;
            this.useV2 = useV2;
            this.accountCount = accountCount;
        }

        boolean isFormatRefusal() { return code == 10 || code == 20; }
        boolean isPossibleWriteLock() { return command.equals("setAirconStat") && (code == 1 || code == 11 || code == 12); }

        private static String describe(int code, String command, boolean useV2, String firmware, int accountCount) {
            boolean registration = command.equals("updateAccountInfo");
            String phase;
            switch (command) {
                case "updateAccountInfo": phase = "Aanmelden"; break;
                case "setAirconStat": phase = "Bedienen"; break;
                default: phase = "Uitlezen"; break;
            }
            String text = phase + " geweigerd · code " + code + " · protocol " + (useV2 ? "2" : "1");
            if (!firmware.isEmpty()) text += "\n" + firmware;
            if (registration && code == 2 && !useV2 && accountCount >= 4) {
                text += "\nDe module meldt dat alle vier bedieningsplekken bezet zijn.";
            }
            if (command.equals("setAirconStat") && (code == 1 || code == 11 || code == 12)) {
                text += "\nWacht even voordat je het opnieuw probeert.";
            }
            return text;
        }
    }
}
