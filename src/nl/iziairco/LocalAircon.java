package nl.iziairco;

import android.os.SystemClock;
import android.util.Base64;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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

    private final String address;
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
    private boolean v2;
    private String firmwareSummary = "";
    private Boolean negotiatedFormat;
    private int accountCount = -1;
    private volatile boolean cancelled;
    private volatile boolean horizontalReadbackSeen;
    private int requestedHorizontal = -1;
    private long requestTimestamp;
    private long identityCheckedAt;
    private long lastStatusMillis;
    private Runnable verifyingWrite;
    private long writeLockedUntil;
    private int uncheckedRefusal = -1;
    private ConnectionFactory recoveryNetwork;
    private volatile String profile = "";
    private volatile String capabilityProfile = "";

    LocalAircon(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics) {
        this.address = address;
        this.operator = operator;
        this.expected = expected;
        this.diagnostics = diagnostics;
        if (!isPrivateAddress(address)) throw new IllegalArgumentException("Gebruik een lokaal IPv4-adres.");
        channel = CHANNELS.computeIfAbsent(address, key -> new Channel());
        moduleChannel = moduleChannel(expected.device == null ? expected.mac : expected.device);
    }

    void recoveryNetwork(ConnectionFactory source) { recoveryNetwork = source; }
    String profile() { return profile; }
    long lastStatusMillis() { return lastStatusMillis; }
    boolean sawSecureEndpoint() { return deviceId != null || expected.pin != null || proposedPin != null; }
    String capabilityProfile() { return capabilityProfile; }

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
        destination.appendTrace(diagnostics.snapshot());
        diagnostics = destination;
    }

    boolean throttled() {
        return SystemClock.elapsedRealtime() < blockedUntil();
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

    private long blockedUntil() {
        Channel module = moduleChannel;
        return module == null ? channel.blockedUntil : Math.max(channel.blockedUntil, module.blockedUntil);
    }

    private void checkRequestAllowed() throws IOException {
        if (cancelled) throw new java.io.InterruptedIOException();
        long remaining = blockedUntil() - SystemClock.elapsedRealtime();
        if (remaining > 0) throw new RateLimited(remaining);
    }

    private AirconFrame readStatus() throws Exception {
        if (deviceId == null) identify();
        JSONObject contents = request("getAirconStat", new JSONObject().put("airconId", deviceId), false);
        AirconFrame frame = decode(contents);
        diagnostics.statusTiming(scheme, lastStatusMillis);
        observeWriteLock(contents);
        if (uncheckedRefusal >= 0) {
            long remaining = Math.max(0, writeLockedUntil - SystemClock.elapsedRealtime());
            diagnostics.record("WF-RAC · Write refused · result " + uncheckedRefusal + " · "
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
        accountCount = contents.optInt("numOfAccount", -1);
        boolean detectedV2 = ("WCBN4612L".equals(model) && wireless >= 54)
            || (frame.model == 3 ? wireless >= 40 : (mcu >= 140 && mcu <= 199) || (mcu >= 220 && mcu <= 299));
        v2 = negotiatedFormat == null ? detectedV2 : negotiatedFormat;
        profile = firmwareSummary + " · " + scheme.toUpperCase(Locale.ROOT) + " · API "
            + (v2 ? "2" : "1") + " · model group " + (frame.model > 0 ? frame.model : "—");
        capabilityProfile = firmwareSummary + "/" + frame.model;
        return frame;
    }

    private void observeWriteLock(JSONObject contents) {
        long remaining = lockRemainingSeconds(contents.optLong("expires", 0), requestTimestamp);
        String writer = contents.optString("updatedBy");
        boolean anotherClient = writer.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            && !writer.equalsIgnoreCase(operator);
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
        String setting = setting(field, value);
        diagnostics.record("WF-RAC · Command requested · " + setting);
        try {
            AirconFrame result = run(() -> {
                verifyingWrite = verifying;
                try { return sendCommand(field, value); }
                finally { verifyingWrite = null; }
            });
            if (result.horizontal > 0) horizontalReadbackSeen = true;
            if (field == AirconFrame.Field.HORIZONTAL) requestedHorizontal = value;
            diagnostics.record(matches(result, field, value)
                ? "WF-RAC · Requested state confirmed · " + setting
                : "WF-RAC · Requested state not confirmed · " + setting);
            return result;
        } catch (Exception error) {
            diagnostics.record("WF-RAC · " + (error instanceof Unconfirmed ? "Requested state not confirmed"
                : error instanceof DeviceError ? "Command refused by module" : "Command stopped")
                + " · " + errorName(error));
            throw error;
        }
    }

    private AirconFrame sendCommand(AirconFrame.Field field, int value) throws Exception {
        AirconFrame fresh = null;
        if (deviceId == null) fresh = readStatus();
        else if (!("https".equals(scheme) && connection().pin != null
                && SystemClock.elapsedRealtime() - identityCheckedAt < 30000)) checkIdentity();
        AirconFrame entrustStatus = field == AirconFrame.Field.ENTRUST
            ? (fresh == null ? readStatus() : fresh) : null;
        if (entrustStatus != null) checkEntrust(entrustStatus, value);
        checkWriteLock();
        boolean justRegistered = !v2 && !registered;
        if (justRegistered || (!registered && negotiatedFormat != null)) registerWithFallback();

        try {
            return write(field, value, entrustStatus);
        } catch (DeviceError error) {
            if (error.isPossibleWriteLock()) uncheckedRefusal = error.code;
            if (field == AirconFrame.Field.ENTRUST) {
                if (error.isFormatRefusal() || error.code == 2) {
                    registered = false;
                    negotiatedFormat = error.isFormatRefusal() ? !v2 : null;
                    if (negotiatedFormat != null) v2 = negotiatedFormat;
                }
                throw error;
            }
            if (error.isFormatRefusal()) {
                // A definite protocol refusal means the command was not applied.
                register(!v2);
            } else if (error.code == 2 && !justRegistered) {
                registerWithFallback();
            } else {
                if (error.code == 2) registered = false;
                throw error;
            }
        }
        try {
            return write(field, value, null);
        } catch (DeviceError error) {
            if (error.isPossibleWriteLock()) uncheckedRefusal = error.code;
            if (error.code == 2) registered = false;
            throw error;
        }
    }

    private void checkIdentity() throws Exception {
        confirmedIdentity(request("getDeviceInfo", new JSONObject(), false), connection());
        identityCheckedAt = SystemClock.elapsedRealtime();
    }

    private static String setting(AirconFrame.Field field, int value) {
        switch (field) {
            case POWER: return value == 0 ? "Uitschakelen" : "Inschakelen";
            case MODE: return value == AirconFrame.COOL ? "Koelen" : value == AirconFrame.HEAT ? "Verwarmen" : "Ontvochtigen";
            case TEMPERATURE: return "Temperatuur " + value + " °C";
            case FAN: return "Ventilator " + (value == 0 ? "Auto" : value);
            case VERTICAL: return "Verticaal " + (value == 0 ? "zwenken" : value);
            case HORIZONTAL: return "Horizontaal " + (value == 0 ? "zwenken" : value);
            case ENTRUST: return "3D Auto " + (value == 1 ? "on" : "off");
            default: throw new IllegalArgumentException();
        }
    }

    boolean knowsHorizontalPosition(AirconFrame frame) {
        return frame.horizontal > 0 || (frame.horizontal == 0 && horizontalReadbackSeen);
    }

    private boolean matches(AirconFrame frame, AirconFrame.Field field, int value) {
        switch (field) {
            case POWER: return frame.on == (value != 0);
            case MODE: return frame.mode == value;
            case TEMPERATURE: return frame.setpoint == value;
            case FAN: return frame.fan == value;
            case VERTICAL: return frame.vertical == value;
            case HORIZONTAL: return knowsHorizontalPosition(frame) && frame.horizontal == value;
            case ENTRUST: return Boolean.valueOf(value == 1).equals(frame.entrust);
            default: throw new IllegalArgumentException();
        }
    }

    private static String errorName(Exception error) {
        if (error instanceof DeviceError) return "antwoordcode " + ((DeviceError) error).code;
        // Transport exception messages can contain addresses or server data.
        return error.getClass().getSimpleName();
    }

    private AirconFrame write(AirconFrame.Field field, int value, AirconFrame current) throws Exception {
        if (current == null && (v2 || field == AirconFrame.Field.ENTRUST)) current = readStatus();
        checkWriteLock();
        if (field == AirconFrame.Field.ENTRUST) checkEntrust(current, value);
        byte[] command;
        if (!v2) {
            command = AirconFrame.encode(field, value);
        } else {
            // Some modules always report horizontal auto. Reuse an accepted request
            // when sending a full command, so adjusting temperature does not reset it.
            int horizontal = knowsHorizontalPosition(current) || requestedHorizontal < 0
                ? current.horizontal : requestedHorizontal;
            command = current.encodeFull(field, value, horizontal);
        }
        diagnostics.record(v2 ? "Opdrachtframe: volledige status · model " + current.model
            : "Opdrachtframe: alleen gewijzigde instelling");
        JSONObject body = new JSONObject().put("airconId", deviceId)
            .put("airconStat", Base64.encodeToString(command, Base64.NO_WRAP));
        JSONObject contents;
        try {
            contents = request("setAirconStat", body, v2);
        } catch (UncertainWrite error) {
            if (field == AirconFrame.Field.ENTRUST) return verifyEntrust(value);
            throw error;
        }
        observeWriteLock(contents);
        if (field == AirconFrame.Field.ENTRUST) return verifyEntrust(value);
        return decode(contents);
    }

    private AirconFrame verifyEntrust(int value) throws Unconfirmed {
        diagnostics.record("WF-RAC · Status verification started · " + setting(AirconFrame.Field.ENTRUST, value));
        if (verifyingWrite != null) verifyingWrite.run();
        AirconFrame last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                last = readStatus();
                if (matches(last, AirconFrame.Field.ENTRUST, value)) return last;
            } catch (Exception error) {
                diagnostics.record("WF-RAC · Status verification read stopped · " + errorName(error));
                if (error instanceof RateLimited || error instanceof LinkFailure || lostEndpoint(error)
                        || error instanceof InterruptedException || cancelled) break;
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

    void cancel() { cancelled = true; }

    AirconStore.Connection connection() {
        if (deviceId == null) return expected;
        return new AirconStore.Connection(deviceId, mac, expected.pin == null ? proposedPin : expected.pin,
            scheme, expected.preferHttp);
    }

    private JSONObject request(String command, JSONObject content, boolean useV2) throws Exception {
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
        long started = SystemClock.elapsedRealtime();
        HttpURLConnection connection = null;
        int status = -1;
        boolean sent = false;
        boolean write = "setAirconStat".equals(command);
        try {
            connection = recoveryNetwork == null ? (HttpURLConnection) url.openConnection(Proxy.NO_PROXY)
                : recoveryNetwork.open(url);
            if (connection instanceof HttpsURLConnection) configureTls((HttpsURLConnection) connection);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(recoveryNetwork == null ? 4500 : 1000);
            connection.setReadTimeout(4500);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            // Android's JSONObject escapes forward slashes. WF-RAC expects literal slashes in Base64.
            byte[] data = payload.toString().replace("\\/", "/").getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(data); }
            sent = true;
            if (write) diagnostics.record("WF-RAC · Command sent · " + context);
            status = connection.getResponseCode();
            if (write) {
                long headersMillis = SystemClock.elapsedRealtime() - started;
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
                long delay = Math.max(minimum, Math.min(300000L, 15000L << Math.min(shared.refusals, 5)));
                shared.refusals = Math.min(shared.refusals + 1, 5);
                long now = SystemClock.elapsedRealtime();
                shared.blockedUntil = now + Math.min(delay, Long.MAX_VALUE - now);
                throw new RateLimited(delay);
            }
            if (status == 401 || status == 403) throw new LinkFailure("transport.auth");
            if (status == 426 && "http".equals(scheme)) throw new LinkFailure("transport.unsupported");
            if (status >= 300 && status < 400) throw new IOException("Onverwachte omleiding.");
            InputStream response = status < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (response == null) throw new IOException("Geen antwoord van de airco.");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream in = response) {
                byte[] chunk = new byte[2048];
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (buffer.size() + n > 32768) throw new IOException("Ongeldig antwoord van de airco.");
                    buffer.write(chunk, 0, n);
                }
            }
            JSONObject reply = new JSONObject(buffer.toString("UTF-8"));
            int result = reply.optInt("result", -1);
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
            JSONObject contents = reply.optJSONObject("contents");
            return contents == null ? new JSONObject() : contents;
        } catch (Exception error) {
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
            if (error instanceof SSLException && !(detecting && proposedPin == null && plaintextResponse(error))) {
                throw new LinkFailure("unit.tls_error", error);
            }
            if (write && sent && !(error instanceof DeviceError) && !(error instanceof LinkFailure)
                    && (status == 200 || (status < 0 && error instanceof java.net.SocketTimeoutException))) {
                diagnostics.record("WF-RAC · " + (error instanceof java.net.SocketTimeoutException
                    ? "Timeout while processing command response" : "Invalid command response") + " · outcome uncertain");
                throw new UncertainWrite(error);
            }
            if (!sent && error instanceof java.net.SocketTimeoutException) throw new EndpointTimeout(error);
            throw error;
        } finally {
            if (connection != null) connection.disconnect();
            channel.nextRequest = SystemClock.elapsedRealtime() + 1000;
            if (module != null) module.nextRequest = channel.nextRequest;
        }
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

    static final class Unconfirmed extends IOException {
        private static final long serialVersionUID = 1L;
        final AirconFrame lastStatus;
        Unconfirmed(AirconFrame lastStatus) { this.lastStatus = lastStatus; }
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

    private static final class EndpointTimeout extends IOException {
        private static final long serialVersionUID = 1L;
        EndpointTimeout(Throwable cause) { super(cause); }
    }

    static final class WriteLocked extends IOException {
        private static final long serialVersionUID = 1L;
        final long seconds;
        WriteLocked(long seconds) { this.seconds = seconds; }
    }

    private void configureTls(HttpsURLConnection connection) throws Exception {
        String known = expected.pin == null ? proposedPin : expected.pin;
        X509TrustManager trust = new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }

            @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
                throw new CertificateException("Clientcertificaat onverwacht");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("Certificaat ontbreekt");
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    String fingerprint = Base64.encodeToString(digest, Base64.NO_WRAP);
                    if (known != null && !known.equals(fingerprint)) throw new CertificateException("Certificaat gewijzigd");
                    proposedPin = fingerprint;
                } catch (java.security.GeneralSecurityException error) {
                    throw new CertificateException(error);
                }
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[] {trust}, null);
        connection.setSSLSocketFactory(context.getSocketFactory());
        // The module uses a self-signed certificate without an IP SAN. Use its saved fingerprint.
        connection.setHostnameVerifier((host, session) -> address.equals(host) && proposedPin != null);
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
