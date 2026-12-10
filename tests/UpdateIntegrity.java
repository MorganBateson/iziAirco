package nl.iziairco;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

final class UpdateIntegrity {
    private UpdateIntegrity() {}
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    static boolean validDigest(String value) {
        return value != null && value.matches("sha256:[a-f0-9]{64}");
    }

    static boolean matches(String expected, String actual) {
        return validDigest(expected) && validDigest(actual)
            && MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII));
    }

    static void verifyFile(File file, String expected) throws IOException {
        if (!validDigest(expected) || !file.isFile() || file.length() <= 0 || file.length() > MAX_BYTES)
            throw new IOException("Invalid trusted APK digest or file");
        final MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new IOException(unavailable); }
        long count = 0;
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[16384];
            int length;
            while ((length = input.read(buffer)) != -1) {
                count += length;
                if (count > MAX_BYTES) throw new IOException("APK too large");
                hash.update(buffer, 0, length);
            }
        }
        StringBuilder actual = new StringBuilder("sha256:");
        for (byte value : hash.digest()) actual.append(String.format(Locale.ROOT, "%02x", value & 255));
        if (count <= 0 || !matches(expected, actual.toString())) throw new IOException("APK digest mismatch");
    }
}
