package nl.iziairco;

/**
 * IZ-046 passive diagnostic only: classifies the airconId inside an already received,
 * CRC-verified getAirconStat response against the identity verified by getDeviceInfo.
 * Never sends requests, never changes identity checks, never exposes identifiers.
 */
final class StatusIdentity {
    enum Result { MATCH, MISMATCH, ABSENT, INVALID }

    private StatusIdentity() {}

    static Result classify(String statusId, String verifiedId, String verifiedMac) {
        if (statusId == null || statusId.isEmpty()) return Result.ABSENT;
        String observed = normalize(statusId);
        if (observed == null) return Result.INVALID;
        String id = normalize(verifiedId), mac = normalize(verifiedMac);
        return observed.equals(id) || observed.equals(mac) ? Result.MATCH : Result.MISMATCH;
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String compact = value.replace(":", "");
        return compact.matches("(?i)[0-9a-f]{12}") ? compact.toLowerCase(java.util.Locale.ROOT) : null;
    }
}
