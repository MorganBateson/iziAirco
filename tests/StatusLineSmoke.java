package nl.iziairco;

import java.util.Locale;

/** Host regression for status fitting; real Android fonts/layout require device acceptance. */
public final class StatusLineSmoke {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    private static float width(String text) {
        return text.codePointCount(0, text.length());
    }

    private static void verify(Locale locale, String marker, String message) {
        for (int available : new int[]{0, 1, 4, 8, 12, 16, 24, 40, 100, 500}) {
            StatusLine.Result result = StatusLine.fit(message, marker, available, locale, StatusLineSmoke::width);
            check(width(result.text) <= available, "fits " + locale + " " + available);
            check(!result.text.contains("\n") && !result.text.contains("\r") && !result.text.contains("\t"), "single line");
            if (result.overflow && width(marker) <= available)
                check(result.text.endsWith(marker), "localized suffix " + locale);
            if (!result.overflow) check(result.text.equals(message), "short unchanged");
        }
    }

    public static void main(String[] args) {
        Locale[] locales = {Locale.ENGLISH, new Locale("nl"), Locale.GERMAN, Locale.JAPANESE};
        String[] markers = {"[… click…]", "[… klik…]", "[… klicken…]", "[… タップ…]"};
        for (int i = 0; i < locales.length; i++) {
            Locale locale = locales[i];
            String marker = markers[i];
            for (String message : new String[]{"", "OK", "Sending…", "A long command response that requires more space",
                    "First line\r\nSecond line", "Waiting\tfor status", "運転状態を確認しています。変更を送信中です。",
                    "A😀e\u0301B long message", "Verbindung wird erneut hergestellt"}) {
                verify(locale, marker, message);
            }
            StatusLine.Result empty = StatusLine.fit("", marker, 10, locale, StatusLineSmoke::width);
            check(empty.text.isEmpty() && !empty.overflow, "empty");
            StatusLine.Result shortText = StatusLine.fit("OK", marker, 2, locale, StatusLineSmoke::width);
            check(shortText.text.equals("OK") && !shortText.overflow, "exact width");
            StatusLine.Result multiline = StatusLine.fit("A\nB", marker, 80, locale, StatusLineSmoke::width);
            check(multiline.overflow && multiline.text.endsWith(marker), "original multiline available");
            StatusLine.Result emoji = StatusLine.fit("😀abcdef", "…", 3, locale, StatusLineSmoke::width);
            check(emoji.text.equals("😀 …"), "surrogate pair intact");
            StatusLine.Result accent = StatusLine.fit("e\u0301abcdef", "…", 3, locale, StatusLineSmoke::width);
            check(accent.text.equals("…"), "combining cluster intact");
            // Consecutive changes do not retain an earlier message or overflow decision.
            for (int j = 0; j < 200; j++) {
                String message = j % 3 == 0 ? "" : j % 3 == 1 ? "OK" : "Long status message awaiting confirmation";
                StatusLine.Result result = StatusLine.fit(message, marker, 16, locale, StatusLineSmoke::width);
                check(result.overflow == (j % 3 == 2), "rapid status changes");
            }
        }
        check(StatusLine.fit(null, "[…]", 10, Locale.ENGLISH, StatusLineSmoke::width).text.isEmpty(), "null");
        System.out.println("StatusLineSmoke PASS: four locales, widths, empty/short/long/multiline/rapid changes and grapheme boundaries");
    }
}
