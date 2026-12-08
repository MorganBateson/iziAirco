package nl.iziairco;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UpdateSource {
    private static final String REPO = "/MorganBateson/iziAirco";
    private static final String API = "https://api.github.com/repos" + REPO + "/releases/latest";
    private static final long MAX_BYTES = 64 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?((?:0|[1-9][0-9]{0,8})\\.(?:0|[1-9][0-9]{0,8})\\.(?:0|[1-9][0-9]{0,8}))");

    static final class Release {
        final String version, published, notes, digest;
        final URL asset;
        final long size;

        Release(String version, String published, String notes, URL asset, long size, String digest) {
            this.version = version;
            this.published = published;
            this.notes = notes;
            this.asset = asset;
            this.size = size;
            this.digest = digest;
        }
    }

    static final class RetryLater extends IOException {
        private static final long serialVersionUID = 1L;
        final long until;
        RetryLater(long until) { this.until = until; }
    }

    static Release latest(String installed) throws Exception {
        HttpURLConnection conn = connect(new URL(API));
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            int status = conn.getResponseCode();
            if (status == 404) return null;
            if (status == 429 || status == 403) throw limits(conn);
            if (status != 200) throw new IOException("Unexpected release API status");
            try (InputStream input = conn.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (body.size() + count > 512 * 1024) throw new IOException("Release metadata too large");
                    body.write(buffer, 0, count);
                }
                return fromJson(new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8)), installed);
            }
        } finally {
            conn.disconnect();
        }
    }

    static Release fromJson(JSONObject json, String installed) throws Exception {
        String tag = json.optString("tag_name");
        Matcher version = VERSION.matcher(tag);
        if (!version.matches() || json.optBoolean("draft", true) || json.optBoolean("prerelease", true)
                || compare(version.group(1), installed) <= 0) return null;
        String versionName = version.group(1);
        JSONArray assets = json.getJSONArray("assets");
        Release selected = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name");
            if (!name.equals("iziAirco.apk") && !name.equals("iziAirco-" + versionName + ".apk")) continue;
            URL location = new URL(asset.getString("browser_download_url"));
            if (!safeUrl(location) || !location.getHost().equalsIgnoreCase("github.com")
                    || !location.getPath().equals(REPO + "/releases/download/" + tag + "/" + name)
                    || location.getQuery() != null || !asset.optString("state").equals("uploaded")) {
                throw new IOException("Invalid APK metadata");
            }
            long size = asset.optLong("size", -1);
            String digest = asset.isNull("digest") ? "" : asset.optString("digest");
            if (size <= 0 || size > MAX_BYTES || !UpdateIntegrity.validDigest(digest)) {
                throw new IOException("Invalid APK size or digest");
            }
            if (selected != null) throw new IOException("Ambiguous release APK");
            String notes = json.isNull("body") ? "" : json.optString("body").trim();
            selected = new Release(versionName, json.optString("published_at"),
                notes.substring(0, Math.min(1400, notes.length())), location, size, digest);
        }
        return selected;
    }

    private static final Pattern CANDIDATE = Pattern.compile("(.+) RC([1-9][0-9]{0,8})");

    static int compare(String first, String second) {
        Matcher firstCandidate = CANDIDATE.matcher(first), secondCandidate = CANDIDATE.matcher(second);
        int aRank = firstCandidate.matches() ? Integer.parseInt(firstCandidate.group(2)) : Integer.MAX_VALUE;
        int bRank = secondCandidate.matches() ? Integer.parseInt(secondCandidate.group(2)) : Integer.MAX_VALUE;
        Matcher a = VERSION.matcher(aRank == Integer.MAX_VALUE ? first : firstCandidate.group(1));
        Matcher b = VERSION.matcher(bRank == Integer.MAX_VALUE ? second : secondCandidate.group(1));
        if (!a.matches() || !b.matches()) throw new IllegalArgumentException("Invalid stable version");
        String[] x = a.group(1).split("\\."), y = b.group(1).split("\\.");
        for (int i = 0; i < 3; i++) {
            int order = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (order != 0) return order;
        }
        return Integer.compare(aRank, bRank);
    }

    static boolean safeUrl(URL url) {
        return "https".equals(url.getProtocol()) && url.getUserInfo() == null && url.getRef() == null
            && (url.getPort() == -1 || url.getPort() == 443);
    }

    static boolean allowedRedirect(URL url) {
        return safeUrl(url) && ("release-assets.githubusercontent.com".equalsIgnoreCase(url.getHost())
            || "objects.githubusercontent.com".equalsIgnoreCase(url.getHost()));
    }

    static void download(Release release, File destination, BooleanSupplier cancel, IntConsumer progress) throws Exception {
        if (!UpdateIntegrity.validDigest(release.digest)) throw new IOException("Missing or invalid trusted APK digest");
        URL url = release.asset;
        if (!safeUrl(url) || !"github.com".equalsIgnoreCase(url.getHost())) throw new IOException("Invalid download origin");
        for (int redirects = 0; redirects < 5; redirects++) {
            if (cancel.getAsBoolean()) throw new IOException("Cancelled");
            HttpURLConnection conn = connect(url);
            try {
                int status = conn.getResponseCode();
                if (status == 429 || status == 403) throw limits(conn);
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String target = conn.getHeaderField("Location");
                    if (target == null) throw new IOException("Missing download redirect");
                    url = new URL(url, target);
                    if (!allowedRedirect(url)) throw new IOException("Unexpected download redirect");
                    continue;
                }
                if (status != 200) throw new IOException("Unexpected download status");
                long size = conn.getContentLengthLong();
                if (size >= 0 && size != release.size) throw new IOException("Unexpected content length");
                transfer(release, conn, destination, cancel, progress);
                return;
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("Too many download redirects");
    }

    private static void transfer(Release release, HttpURLConnection conn, File destination,
                                 BooleanSupplier cancel, IntConsumer progress) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        long count = 0, start = System.nanoTime();
        int last = -1;
        try (InputStream input = conn.getInputStream(); FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[16384];
            int length;
            while ((length = input.read(buffer)) != -1) {
                if (cancel.getAsBoolean() || System.nanoTime() - start > 180_000_000_000L) throw new IOException("Download stopped");
                count += length;
                if (count > release.size) throw new IOException("APK larger than release");
                output.write(buffer, 0, length);
                hash.update(buffer, 0, length);
                int percent = (int) (count * 100 / release.size);
                if (percent != last) progress.accept(last = percent);
            }
        }
        StringBuilder digest = new StringBuilder("sha256:");
        for (byte value : hash.digest()) digest.append(String.format(Locale.ROOT, "%02x", value & 255));
        if (count != release.size || !UpdateIntegrity.matches(release.digest, digest.toString())
                || cancel.getAsBoolean()) throw new IOException("APK incomplete or invalid");
    }

    private static HttpURLConnection connect(URL url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("Accept-Encoding", "identity");
        return conn;
    }

    private static RetryLater limits(HttpURLConnection conn) {
        long now = System.currentTimeMillis();
        long candidate = Math.max(now + 60000,
            now + Math.min(604800000, LocalAircon.retryAfterMillis(conn.getHeaderField("Retry-After"), now)));
        try {
            long seconds = Long.parseLong(conn.getHeaderField("X-RateLimit-Reset"));
            if (seconds <= (now + 604800000) / 1000) candidate = Math.max(candidate, seconds * 1000);
        } catch (NumberFormatException ignored) {}
        return new RetryLater(candidate);
    }
}
