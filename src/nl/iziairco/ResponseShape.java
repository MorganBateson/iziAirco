package nl.iziairco;

/**
 * IZ-024 diagnostic: describes the shape of an unparsable HTTP 200 body without exposing its
 * content, so malformed module replies can be told apart from timeouts and rate limiting.
 */
final class ResponseShape {
    private ResponseShape() {}

    static String classify(String body) {
        if (body == null || body.isEmpty()) return "empty";
        String trimmed = body.trim();
        if (trimmed.isEmpty()) return "whitespace";
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\uFFFD' || (Character.isISOControl(c) && !Character.isWhitespace(c))) return "binary";
        }
        char first = trimmed.charAt(0);
        if (first == '{') return "truncated or invalid object";
        if (first == '[') return "array";
        if (trimmed.equals("null") || trimmed.equals("true") || trimmed.equals("false")) return "JSON literal";
        if (first == '-' || Character.isDigit(first)) return "number or text";
        return "text";
    }
}
