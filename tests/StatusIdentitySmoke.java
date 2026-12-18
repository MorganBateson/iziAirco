package nl.iziairco;

final class StatusIdentitySmoke {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        String id = "a1b2c3d4e5f6", mac = "A1:B2:C3:D4:E5:F6";
        check(StatusIdentity.classify("a1b2c3d4e5f6", id, mac) == StatusIdentity.Result.MATCH, "same id");
        check(StatusIdentity.classify("A1:B2:C3:D4:E5:F6", id, null) == StatusIdentity.Result.MATCH, "case/colon normalized");
        check(StatusIdentity.classify("a1b2c3d4e5f6", null, mac) == StatusIdentity.Result.MATCH, "mac reference");
        check(StatusIdentity.classify("0011223344ff", id, mac) == StatusIdentity.Result.MISMATCH, "different module");
        check(StatusIdentity.classify("0011223344ff", null, null) == StatusIdentity.Result.MISMATCH, "no reference is never a match");
        check(StatusIdentity.classify(null, id, mac) == StatusIdentity.Result.ABSENT, "missing field");
        check(StatusIdentity.classify("", id, mac) == StatusIdentity.Result.ABSENT, "empty field");
        check(StatusIdentity.classify("a1b2c3", id, mac) == StatusIdentity.Result.INVALID, "short id");
        check(StatusIdentity.classify("zzzzzzzzzzzz", id, mac) == StatusIdentity.Result.INVALID, "non-hex id");
        check(StatusIdentity.classify("a1b2c3d4e5f6 ", id, mac) == StatusIdentity.Result.INVALID, "trailing data");
        System.out.println("StatusIdentitySmoke PASS: match, mismatch, absent and invalid status identity, no identifiers in result");
    }
}
