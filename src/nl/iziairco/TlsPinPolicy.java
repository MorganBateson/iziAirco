package nl.iziairco;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Base64;

/** Local self-signed module trust: explicit first pairing, then exact certificate pin. */
final class TlsPinPolicy {
    private TlsPinPolicy() {}
    static String verify(X509Certificate certificate, String known, boolean allowFirst) throws CertificateException {
        if (certificate == null) throw new CertificateException("Missing peer certificate");
        certificate.checkValidity();
        try {
            String actual = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
            requirePin(known, actual, allowFirst);
            return actual;
        } catch (GeneralSecurityException error) {
            if (error instanceof CertificateException) throw (CertificateException) error;
            throw new CertificateException(error);
        }
    }
    static void requirePin(String known, String actual, boolean allowFirst) throws CertificateException {
        if (!valid(actual)) throw new CertificateException("Invalid peer fingerprint");
        if (known == null) {
            if (!allowFirst) throw new CertificateException("Explicit pairing required");
            return;
        }
        if (!valid(known) || !MessageDigest.isEqual(known.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII))) throw new CertificateException("Peer certificate changed");
    }
    private static boolean valid(String pin) {
        if (pin == null) return false;
        try { byte[] decoded = Base64.getDecoder().decode(pin);
            return decoded.length == 32 && Base64.getEncoder().encodeToString(decoded).equals(pin); }
        catch (IllegalArgumentException invalid) { return false; }
    }
}
