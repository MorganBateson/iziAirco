package nl.iziairco;

import java.text.BreakIterator;
import java.util.Locale;

/** Width-aware one-line status text. The caller retains the original for details. */
final class StatusLine {
    interface Measure { float width(String text); }
    static final class Result {
        final String text;
        final boolean overflow;
        Result(String text, boolean overflow) { this.text = text; this.overflow = overflow; }
    }

    private StatusLine() {}

    static Result fit(String original, String marker, float available, Locale locale, Measure measure) {
        if (original == null || original.isEmpty()) return new Result("", false);
        // Keep the dialog's original line breaks; the single-line preview cannot show them.
        String flat = original.replaceAll("[\\r\\n\\t\\u0085\\u2028\\u2029]+", " ");
        if (available <= 0) return new Result("", true);
        if (original.equals(flat) && measure.width(flat) <= available) return new Result(flat, false);
        if (measure.width(marker) > available) {
            // At extreme widths or font scales retain an accessible clickable row.
            marker = "…";
            if (measure.width(marker) > available) return new Result("", true);
        }
        String best = marker;
        BreakIterator chars = BreakIterator.getCharacterInstance(locale);
        chars.setText(flat);
        for (int end = chars.first(); (end = chars.next()) != BreakIterator.DONE;) {
            String candidate = flat.substring(0, end).trim() + " " + marker;
            if (measure.width(candidate) > available) break;
            best = candidate;
        }
        return new Result(best, true);
    }
}
