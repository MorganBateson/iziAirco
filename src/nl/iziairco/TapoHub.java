package nl.iziairco;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Base64;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class TapoHub {
    static final class Sensor {
        final String id, name;
        Sensor(String id, String name) { this.id = id; this.name = name; }
    }

    static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        final String key;
        final int status;
        Failure(String key, int status) {
            super(key);
            this.key = key;
            this.status = status;
        }
    }

    private final String baseUrl;
    private final Consumer<String> record;
    private final BooleanSupplier sessionActive;
    private final LocalAircon.ConnectionFactory network;
    private String phase = "Sign-in";
    private String cookie;
    private byte[] key, iv, signature;
    private int sequence;

    TapoHub(String address, String email, String password) throws Exception {
        this(address, email, password, event -> {});
    }

    TapoHub(String address, String email, String password, Consumer<String> record) throws Exception {
        this(address, email, password, record, () -> true);
    }

    TapoHub(String address, String email, String password, Consumer<String> record, BooleanSupplier sessionActive) throws Exception {
        this(address, email, password, record, sessionActive, null);
    }

    TapoHub(String address, String email, String password, Consumer<String> record, BooleanSupplier sessionActive,
            LocalAircon.ConnectionFactory network) throws Exception {
        this.record = record;
        this.sessionActive = sessionActive;
        this.network = network;
        if (!LocalAircon.isPrivateAddress(address)) throw new Failure("unit.invalid_ip", 0);
        baseUrl = "http://" + address + "/app/";
        byte[] local = new byte[16];
        new SecureRandom().nextBytes(local);
        byte[] handshake = post("handshake1", local);
        if (handshake.length != 48 || cookie == null) throw new Failure("sensor.invalid_reply", 0);
        byte[] remote = Arrays.copyOf(handshake, 16);
        byte[] challenge = Arrays.copyOfRange(handshake, 16, 48);
        byte[] user = email.getBytes(StandardCharsets.UTF_8);
        byte[] pass = password.getBytes(StandardCharsets.UTF_8);
        byte[] auth = sha(digest("SHA-1", user), digest("SHA-1", pass));
        boolean v2 = MessageDigest.isEqual(challenge, sha(local, remote, auth));
        if (!v2) {
            auth = digest("MD5", digest("MD5", user), digest("MD5", pass));
            if (!MessageDigest.isEqual(challenge, sha(local, auth))) {
                throw new Failure("sensor.auth_failure", 0);
            }
        }
        post("handshake2", v2 ? sha(remote, local, auth) : sha(remote, auth));
        key = Arrays.copyOf(derive("lsk", local, remote, auth), 16);
        byte[] fullIv = derive("iv", local, remote, auth);
        iv = Arrays.copyOf(fullIv, 12);
        sequence = ByteBuffer.wrap(fullIv, 28, 4).getInt();
        signature = Arrays.copyOf(derive("ldk", local, remote, auth), 28);
    }

    List<Sensor> sensors() throws Exception {
        phase = "Sensor discovery";
        List<Sensor> result = new ArrayList<>();
        int start = 0;
        for (int page = 0; page < 32; page++) {
            JSONObject data = request("get_child_device_list", new JSONObject().put("start_index", start));
            JSONArray children = data.getJSONArray("child_device_list");
            for (int i = 0; i < children.length(); i++) {
                JSONObject child = children.getJSONObject(i);
                if (!child.optString("model").toUpperCase(Locale.ROOT).startsWith("T310")) continue;
                String id = child.getString("device_id");
                String name = child.optString("nickname");
                try { name = new String(Base64.getDecoder().decode(name), StandardCharsets.UTF_8).trim(); }
                catch (IllegalArgumentException ignored) { name = name.trim(); }
                result.add(new Sensor(id, name.isEmpty() ? "T310 " + (result.size() + 1) : name));
            }
            start += children.length();
            if (children.length() == 0 || start >= data.optInt("sum", start)) return result;
        }
        throw new IOException("De H100 gaf een onvolledige sensorlijst.");
    }

    static final class Reading {
        final double temperature;
        final double humidity;
        Reading(double temperature, double humidity) { this.temperature = temperature; this.humidity = humidity; }
    }

    Reading reading(String sensor) throws Exception {
        phase = "Temperature read";
        JSONObject data = request("control_child", new JSONObject()
            .put("device_id", sensor)
            .put("requestData", new JSONObject().put("method", "get_device_info").put("params", JSONObject.NULL)));
        JSONObject info = result(data.getJSONObject("responseData"));
        if (info.optInt("current_temp_exception", 0) != 0) throw new IOException();
        double value = info.getDouble("current_temp");
        String unit = info.optString("temp_unit");
        if ("fahrenheit".equalsIgnoreCase(unit) || "f".equalsIgnoreCase(unit)) value = (value - 32) * 5 / 9;
        else if (!"celsius".equalsIgnoreCase(unit) && !"c".equalsIgnoreCase(unit)) throw new IOException();
        if (!Double.isFinite(value) || value < -50 || value > 80) throw new IOException();
        double humidity = info.optDouble("current_humidity", Double.NaN);
        if (!Double.isFinite(humidity) || humidity < 0 || humidity > 100
                || info.optInt("current_humidity_exception", 0) != 0) humidity = Double.NaN;
        return new Reading(value,humidity);
    }

    private JSONObject request(String method, JSONObject params) throws Exception {
        byte[] plain = new JSONObject().put("method", method).put("params", params)
            .toString().getBytes(StandardCharsets.UTF_8);
        byte[] count = ByteBuffer.allocate(4).putInt(++sequence).array();
        byte[] encrypted = crypt(Cipher.ENCRYPT_MODE, count, plain);
        byte[] packet = ByteBuffer.allocate(32 + encrypted.length)
            .put(sha(signature, count, encrypted)).put(encrypted).array();
        byte[] reply = post("request?seq=" + sequence, packet);
        if (reply.length < 48 || reply.length % 16 != 0) throw new IOException("Ongeldig antwoord van de H100.");
        byte[] decoded = crypt(Cipher.DECRYPT_MODE, count, Arrays.copyOfRange(reply, 32, reply.length));
        return result(new JSONObject(new String(decoded, StandardCharsets.UTF_8)));
    }

    private static JSONObject result(JSONObject response) throws Exception {
        int error = response.getInt("error_code");
        if (error != 0) throw new Failure("sensor.lookup_failed", error);
        return response.getJSONObject("result");
    }

    private byte[] crypt(int mode, byte[] count, byte[] input) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(
            ByteBuffer.allocate(16).put(iv).put(count).array()));
        return cipher.doFinal(input);
    }

    private void checkSession() throws IOException {
        if (!sessionActive.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new java.io.InterruptedIOException();
        }
    }

    private byte[] post(String endpoint, byte[] body) throws IOException {
        checkSession();
        java.net.URL url = URI.create(baseUrl + endpoint).toURL();
        if (network == null || !LocalEndpointPolicy.allowed(url))
            throw new java.net.NoRouteToHostException("Authorized local route required");
        HttpURLConnection connection = network.open(url);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(7000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/octet-stream");
            if (cookie != null) connection.setRequestProperty("Cookie", cookie);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = connection.getOutputStream()) { checkSession(); out.write(body); }
            int status = connection.getResponseCode();
            checkSession();
            if (status != 200) {
                record.accept("Tapo H100 · " + phase + " · " + endpoint.split("\\?", 2)[0] + " · HTTP " + status);
                throw new Failure(status == 403 && phase.equals("Sign-in") ? "sensor.forbidden" : "sensor.refused", status);
            }
            for (Map.Entry<String, List<String>> header : connection.getHeaderFields().entrySet()) {
                if (!"Set-Cookie".equalsIgnoreCase(header.getKey())) continue;
                for (String value : header.getValue()) {
                    String session = value.split(";", 2)[0];
                    if (session.startsWith("TP_SESSIONID=")) cookie = session;
                }
            }
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) != -1;) {
                    checkSession();
                    if (out.size() + n > 1024 * 1024) throw new IOException("Het antwoord van de H100 is te groot.");
                    out.write(buffer, 0, n);
                }
                checkSession();
                return out.toByteArray();
            }
        } finally { connection.disconnect(); }
    }

    private static byte[] derive(String tag, byte[] local, byte[] remote, byte[] auth) throws Exception {
        return sha(tag.getBytes(StandardCharsets.US_ASCII), local, remote, auth);
    }

    private static byte[] sha(byte[]... parts) throws Exception { return digest("SHA-256", parts); }
    private static byte[] digest(String algorithm, byte[]... parts) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        for (byte[] part : parts) digest.update(part);
        return digest.digest();
    }
}
