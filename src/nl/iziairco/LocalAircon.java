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
import java.util.TimeZone;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class LocalAircon {
    private final String address;
    private final String operator;
    private final AirconStore.Connection expected;
    private final Diagnostics diagnostics;
    private String deviceId;
    private String mac;
    private String scheme;
    private String proposedPin;
    private boolean registered;
    private boolean v2;
    private String firmwareSummary = "";
    private Boolean negotiatedFormat;
    private int accountCount = -1;
    private long nextRequest;
    private volatile boolean cancelled;
    private volatile boolean horizontalReadbackSeen;
    private int requestedHorizontal = -1;

    LocalAircon(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics) {
        this.address = address;
        this.operator = operator;
        this.expected = expected;
        this.diagnostics = diagnostics;
        if (!isPrivateAddress(address)) throw new IllegalArgumentException("Gebruik een lokaal IPv4-adres.");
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
            return readStatus();
        } catch (Exception error) {
            diagnostics.record("Status niet beschikbaar · " + errorName(error));
            throw error;
        }
    }

    private AirconFrame readStatus() throws Exception {
        if (deviceId == null) identify();
        JSONObject contents = request("getAirconStat", new JSONObject().put("airconId", deviceId), false);
        AirconFrame frame = decode(contents);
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
        return frame;
    }

    AirconFrame apply(AirconFrame.Field field, int value) throws Exception {
        String setting = setting(field, value);
        diagnostics.record("Opdracht: " + setting);
        try {
            AirconFrame result = sendCommand(field, value);
            if (result.horizontal > 0) horizontalReadbackSeen = true;
            if (field == AirconFrame.Field.HORIZONTAL) requestedHorizontal = value;
            diagnostics.record(matches(result, field, value)
                ? "Bevestigd in de status van de airco: " + setting
                : "Opdracht geaccepteerd. De teruggestuurde status bevestigt de nieuwe instelling nog niet.");
            return result;
        } catch (Exception error) {
            diagnostics.record("Opdracht mislukt · " + errorName(error));
            throw error;
        }
    }

    private AirconFrame sendCommand(AirconFrame.Field field, int value) throws Exception {
        if (deviceId == null) read();
        boolean justRegistered = !v2 && !registered;
        if (justRegistered) registerWithFallback();

        try {
            return write(field, value);
        } catch (DeviceError error) {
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
            return write(field, value);
        } catch (DeviceError error) {
            if (error.code == 2) registered = false;
            throw error;
        }
    }

    private static String setting(AirconFrame.Field field, int value) {
        switch (field) {
            case POWER: return value == 0 ? "Uitschakelen" : "Inschakelen";
            case MODE: return value == AirconFrame.COOL ? "Koelen" : value == AirconFrame.HEAT ? "Verwarmen" : "Ontvochtigen";
            case TEMPERATURE: return "Temperatuur " + value + " °C";
            case FAN: return "Ventilator " + (value == 0 ? "Auto" : value);
            case VERTICAL: return "Verticaal " + (value == 0 ? "zwenken" : value);
            case HORIZONTAL: return "Horizontaal " + (value == 0 ? "zwenken" : value);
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
            default: throw new IllegalArgumentException();
        }
    }

    private static String errorName(Exception error) {
        if (error instanceof DeviceError) return "antwoordcode " + ((DeviceError) error).code;
        // Transport exception messages can contain addresses or server data.
        return error.getClass().getSimpleName();
    }

    private AirconFrame write(AirconFrame.Field field, int value) throws Exception {
        AirconFrame current = v2 ? read() : null;
        byte[] command;
        if (current == null) {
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
        return decode(request("setAirconStat", body, v2));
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
        scheme = "https";
        try {
            info = request("getDeviceInfo", new JSONObject(), false);
        } catch (IOException firstFailure) {
            if (expected.pin != null || proposedPin != null) throw firstFailure;
            scheme = "http";
            info = request("getDeviceInfo", new JSONObject(), false);
        }
        String id = info.optString("airconId", info.optString("macAddress"));
        String observedMac = info.optString("macAddress", id);
        if (!id.replace(":", "").matches("(?i)[0-9a-f]{12}")
                || !observedMac.replace(":", "").matches("(?i)[0-9a-f]{12}")) {
            throw new LinkFailure("unit.unknown_device");
        }
        AirconStore.Connection observed = new AirconStore.Connection(id, observedMac, proposedPin);
        if (expected.identified() && !expected.sameModule(observed)) {
            throw new LinkFailure("unit.changed_device");
        }
        mac = observedMac;
        deviceId = id;
    }

    void cancel() { cancelled = true; }

    AirconStore.Connection connection() {
        if (deviceId == null) return expected;
        return new AirconStore.Connection(deviceId, mac, expected.pin == null ? proposedPin : expected.pin);
    }

    private JSONObject request(String command, JSONObject content, boolean useV2) throws Exception {
        long wait = nextRequest - SystemClock.elapsedRealtime();
        if (wait > 0) Thread.sleep(wait);
        if (cancelled) throw new java.io.InterruptedIOException();
        JSONObject payload = new JSONObject().put("apiVer", useV2 ? "2.0" : "1.0")
            .put("command", command).put("deviceId", operator)
            .put("operatorId", useV2 ? mac : operator)
            .put("timestamp", System.currentTimeMillis() / 1000).put("contents", content);
        if (useV2 && command.equals("setAirconStat")) payload.put("opemode", 0);
        URL url = new URL(scheme + "://" + address + ":51443/beaver/command/" + command);
        String context = command + " · " + scheme.toUpperCase(java.util.Locale.ROOT)
            + " · protocol " + (useV2 ? "2" : "1");
        long started = SystemClock.elapsedRealtime();
        HttpURLConnection connection = null;
        int status = -1;
        try {
            connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            if (connection instanceof HttpsURLConnection) configureTls((HttpsURLConnection) connection);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4500);
            connection.setReadTimeout(4500);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            // Android's JSONObject escapes forward slashes. WF-RAC expects literal slashes in Base64.
            byte[] data = payload.toString().replace("\\/", "/").getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(data); }

            status = connection.getResponseCode();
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
            if (result != 0) {
                throw new DeviceError(result, command, useV2, firmwareSummary, accountCount);
            }
            String trace = context + " · HTTP " + status + " · antwoordcode 0 · "
                + (SystemClock.elapsedRealtime() - started) + " ms";
            if (command.equals("getAirconStat")) diagnostics.recordRoutineStatus(trace);
            else diagnostics.record(trace);
            JSONObject contents = reply.optJSONObject("contents");
            return contents == null ? new JSONObject() : contents;
        } catch (Exception error) {
            diagnostics.record(context + (status < 0 ? "" : " · HTTP " + status) + " · " + errorName(error)
                + " · " + (SystemClock.elapsedRealtime() - started) + " ms");
            throw error;
        } finally {
            if (connection != null) connection.disconnect();
            nextRequest = SystemClock.elapsedRealtime() + 1000;
        }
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
