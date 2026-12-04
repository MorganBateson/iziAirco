package nl.mijnairco;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Translations {
    private static final String DEFAULT = "en";
    private static final Pattern PLACEHOLDER = Pattern.compile("%([1-9][0-9]*)\\$([sd])");

    interface Open { InputStream open(String name) throws Exception; }

    static final class Language {
        final String code, name, flag, region;
        final Locale locale;
        final int order;
        final JSONObject strings;

        Language(String code, String name, String region, Locale locale, JSONObject strings, int order) {
            this.code = code;
            this.name = name;
            this.region = region;
            this.locale = locale;
            this.strings = strings;
            this.order = order;
            this.flag = new String(new int[]{
                0x1F1E6 + region.charAt(0) - 'A', 0x1F1E6 + region.charAt(1) - 'A'
            }, 0, 2);
        }
    }

    private final Map<String, Language> languages;
    private Language selected;

    Translations(String[] names, Open source, String preferred) {
        Map<String, Language> found = new LinkedHashMap<>();
        List<String> duplicates = new ArrayList<>();
        for (String file : names) {
            if (!file.endsWith(".json")) continue;
            try (InputStream input = source.open(file)) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = input.read(buffer)) != -1;) {
                    if (bytes.size() + n > 512 * 1024) throw new IllegalArgumentException();
                    bytes.write(buffer, 0, n);
                }
                JSONObject json = new JSONObject(bytes.toString("UTF-8"));
                String code = json.getString("code");
                Locale locale = new Locale.Builder().setLanguageTag(code).build();
                code = locale.toLanguageTag();
                String region = json.getString("region");
                String name = json.getString("name").trim();
                JSONObject messages = json.getJSONObject("strings");
                if (locale.getLanguage().isEmpty() || !region.matches("[A-Z]{2}") || name.isEmpty()
                    || messages.length() == 0) continue;
                if (DEFAULT.equals(code) && !"en.json".equals(file)) continue;
                if (found.containsKey(code)) duplicates.add(code);
                else found.put(code, new Language(code, name, region, locale, messages, json.optInt("order", 100)));
            } catch (Exception ignored) {
                // A damaged supplementary file cannot stop the app.
            }
        }
        duplicates.forEach(found::remove);
        Map<String, Language> ordered = new LinkedHashMap<>();
        Language english = found.remove(DEFAULT);
        if (english == null) english = new Language(DEFAULT, "English", "GB", Locale.ENGLISH, new JSONObject(), 1);
        ordered.put(DEFAULT, english);
        found.values().stream().sorted(java.util.Comparator.comparingInt((Language l) -> l.order)
            .thenComparing(l -> l.name, String.CASE_INSENSITIVE_ORDER))
            .forEach(language -> ordered.put(language.code, language));
        languages = Collections.unmodifiableMap(ordered);
        select(preferred);
    }

    void select(String code) { selected = languages.getOrDefault(code, languages.get(DEFAULT)); }
    Language selected() { return selected; }
    Collection<Language> languages() { return languages.values(); }
    Locale locale() {
        return selected.locale.getCountry().isEmpty()
            ? Locale.forLanguageTag(selected.code + "-" + selected.region) : selected.locale;
    }

    String text(String key, Object... args) {
        String fallback = value(languages.get(DEFAULT).strings, key);
        String translated = value(selected.strings, key);
        if (compatible(fallback, translated)) {
            String result = format(translated, args);
            if (result != null) return result;
        }
        String result = format(fallback, args);
        return result == null ? "Unavailable" : result;
    }

    private String format(String pattern, Object[] args) {
        if (pattern == null) return null;
        if (args.length == 0) return pattern;
        try { return String.format(locale(), pattern, args); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static String value(JSONObject json, String key) {
        Object value = json.opt(key);
        return value instanceof String && !((String) value).trim().isEmpty() ? (String) value : null;
    }

    private static boolean compatible(String fallback, String translated) {
        return translated != null && (fallback == null || slots(fallback).equals(slots(translated)));
    }

    private static Map<String, Integer> slots(String text) {
        Map<String, Integer> slots = new LinkedHashMap<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) slots.merge(matcher.group(), 1, Integer::sum);
        return slots;
    }

}
