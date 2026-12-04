package nl.iziairco;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import java.util.function.Consumer;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class TapoSettings {
    private static final String KEY = "iziairco.tapo.hub";
    final String address, email, password;

    TapoSettings(String address, String email, String password) {
        this.address = address;
        this.email = email;
        this.password = password;
    }

    TapoHub connect(Consumer<String> record) throws Exception { return new TapoHub(address, email, password, record); }

    static TapoSettings load(SharedPreferences prefs, String unitId) throws Exception {
        String stored = prefs.getString(unitId == null ? KEY : AirconStore.key(unitId, "sensor.config"), "");
        if (stored.isEmpty()) return null;
        byte[] data = Base64.getDecoder().decode(stored);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, Arrays.copyOf(data, 12)));
        JSONObject config = new JSONObject(new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8));
        return new TapoSettings(config.getString("address"), config.getString("email"), config.getString("password"));
    }

    SharedPreferences.Editor save(SharedPreferences prefs, String unitId) throws Exception {
        JSONObject config = new JSONObject().put("address", address).put("email", email).put("password", password);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new IllegalStateException("Onverwachte opslagversleuteling.");
        byte[] sealed = cipher.doFinal(config.toString().getBytes(StandardCharsets.UTF_8));
        byte[] data = Arrays.copyOf(iv, iv.length + sealed.length);
        System.arraycopy(sealed, 0, data, iv.length, sealed.length);
        String encoded = Base64.getEncoder().encodeToString(data);
        SharedPreferences.Editor editor = prefs.edit().putString(KEY, encoded);
        return unitId == null ? editor : editor.putString(AirconStore.key(unitId, "sensor.config"), encoded);
    }

    static SharedPreferences.Editor remove(SharedPreferences prefs, String unitId) {
        return prefs.edit().remove(AirconStore.key(unitId, "sensor.config"));
    }

    private static synchronized SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(KEY, null);
        if (!create || existing != null) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}
