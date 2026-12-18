package nl.iziairco;

final class ResponseShapeSmoke {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        check(ResponseShape.classify(null).equals("empty") && ResponseShape.classify("").equals("empty"), "empty");
        check(ResponseShape.classify(" \r\n").equals("whitespace"), "whitespace");
        check(ResponseShape.classify("null").equals("JSON literal"), "null literal");
        check(ResponseShape.classify("{\"re").equals("truncated or invalid object"), "truncated object");
        check(ResponseShape.classify("[1]").equals("array"), "array");
        check(ResponseShape.classify("1234").equals("number or text"), "number");
        check(ResponseShape.classify("OK\r\n").equals("text"), "text");
        check(ResponseShape.classify("\u0000\u0001ab").equals("binary"), "control bytes");
        check(ResponseShape.classify("ab\uFFFD").equals("binary"), "invalid UTF-8");
        check(!ResponseShape.classify("{\"airconId\":\"a1b2c3d4e5f6\"").contains("a1b2"), "never echoes content");
        System.out.println("ResponseShapeSmoke PASS: malformed body shapes classified without content");
    }
}
