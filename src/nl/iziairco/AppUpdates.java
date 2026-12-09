package nl.iziairco;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.FormatStyle;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class AppUpdates {
    static final String DIRECTORY = "official-update";
    static final String MIME = "application/vnd.android.package-archive";
    static final int SOURCE_SETTINGS = 91, INSTALLER = 92;
    private static final String FILE = "update.file", CODE = "update.code", DIGEST = "update.digest";
    private static final long DAY = 86400000L;

    private final MainActivity activity;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File directory;
    private final PackageInfo current;
    private AlertDialog popup;
    private UpdateSource.Release deferred;
    private AtomicBoolean cancellation;
    private boolean closed, foreground, checking, deferredInstall;
    private boolean clockRegistered;
    private final BroadcastReceiver clockChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_TIME_CHANGED.equals(intent.getAction())) scheduleAuto();
        }
    };
    private final Runnable autoCheck = () -> { if (!closed && foreground) { check(false); scheduleAuto(); } };

    AppUpdates(MainActivity activity, SharedPreferences prefs) {
        this.activity = activity;
        this.prefs = prefs;
        directory = new File(activity.getCacheDir(), DIRECTORY);
        try {
            current = activity.getPackageManager().getPackageInfo(activity.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (PackageManager.NameNotFoundException failure) {
            throw new IllegalStateException(failure);
        }
        prune();
    }

    private void prune() {
        File pending = pendingFile();
        boolean cleanPending = pending != null && (!pending.isFile()
            || !UpdateIntegrity.validDigest(prefs.getString(DIGEST, ""))
            || current.getLongVersionCode() >= prefs.getLong(CODE, -1) || olderThanDay(pending));
        if (cleanPending) discardPending();
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.getName().matches("iziairco-[0-9]+\\.apk") && !file.equals(pending) && olderThanDay(file)) file.delete();
        }
    }

    private static boolean olderThanDay(File file) { return System.currentTimeMillis() - file.lastModified() > DAY; }

    void resume() {
        foreground = true;
        if (!clockRegistered) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_TIME_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(clockChanged, filter, Context.RECEIVER_NOT_EXPORTED);
            else activity.registerReceiver(clockChanged, filter);
            clockRegistered = true;
        }
        if (deferredInstall) {
            deferredInstall = false;
            requestInstallation();
        }
        if (deferred != null) {
            UpdateSource.Release release = deferred;
            deferred = null;
            offer(release);
        }
        scheduleAuto();
    }

    private void scheduleAuto() {
        ui.removeCallbacks(autoCheck);
        if (closed || !foreground) return;
        long now = System.currentTimeMillis();
        long delay = UpdateSchedule.delay(now,prefs.getLong("update.check_at",0),prefs.getLong("update.retry_at",0),
            checking || cancellation!=null || popup!=null);
        // Schedule the actual wall-clock deadline; a system clock-change broadcast reschedules it.
        ui.postDelayed(autoCheck, delay);
    }

    void pause() {
        foreground = false;
        ui.removeCallbacks(autoCheck);
        if (clockRegistered) {
            activity.unregisterReceiver(clockChanged);
            clockRegistered = false;
        }
    }

    void close() {
        closed = true;
        pause();
        if (cancellation != null) cancellation.set(true);
        worker.shutdownNow();
    }

    // Keep retry and periodic deadlines independent of local air-conditioner reachability.
    void check(boolean manual) {
        if (checking || cancellation != null || popup != null) return;
        long now = System.currentTimeMillis();
        if (now < prefs.getLong("update.retry_at", 0)) {
            if (manual) message("update.retry");
            return;
        }
        if (!manual && now < prefs.getLong("update.check_at", 0)) return;
        String internet = NetworkDiagnostics.internetStatus(activity);
        if (!"VALIDATED".equals(internet)) {
            if (manual) message("update.offline");
            else {
                prefs.edit().putLong("update.check_at", UpdateSchedule.next(now)).apply();
                activity.recordUpdateDiagnostic("UPDATE · automatic check deferred · internet " + internet);
            }
            return;
        }
        checking = true;
        prefs.edit().putLong("update.check_at", UpdateSchedule.next(now)).apply();
        if (manual) message("update.checking");
        worker.execute(() -> {
            UpdateSource.Release release = null;
            String result = "update.none";
            try {
                release = UpdateSource.latest(current.versionName);
            } catch (UpdateSource.RetryLater limit) {
                prefs.edit().putLong("update.retry_at", limit.until).apply();
                result = "update.retry";
            } catch (Exception failure) {
                boolean online="VALIDATED".equals(NetworkDiagnostics.internetStatus(activity));
                long failedAt=System.currentTimeMillis();
                prefs.edit().putLong("update.check_at",online?failedAt+1800000L:UpdateSchedule.next(failedAt)).apply();
                result = online?"update.check_failed":"update.offline";
            }
            UpdateSource.Release found = release;
            String status = result;
            ui.post(() -> {
                if (closed) return;
                checking = false;
                activity.recordUpdateDiagnostic("UPDATE · server result · " + (found != null ? "RELEASE_AVAILABLE" : status));
                if (found != null && (manual || !found.version.equals(prefs.getString("update.later", null)))) {
                    if (foreground) offer(found);
                    else deferred = found;
                } else if (manual && foreground) message(status);
                scheduleAuto();
            });
        });
    }

    private void offer(UpdateSource.Release release) {
        // Dialog text is displayed as plain text, including release notes.
        String date;
        try {
            date = OffsetDateTime.parse(release.published).toLocalDate()
                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(activity.updateLocale()));
        } catch (RuntimeException invalid) { date = "—"; }
        String notes = release.notes.isEmpty() ? "" : "\n\n" + text("update.notes") + "\n" + release.notes;
        popup = activity.dialogBuilder().setTitle(text("update.title"))
            .setMessage(text("update.versions", current.versionName, release.version, date) + notes)
            .setNegativeButton(text("update.later"), (dialog, button) -> later(release))
            .setPositiveButton(text("update.install"), (dialog, button) -> download(release))
            .setOnCancelListener(dialog -> later(release)).create();
        popup.setOnDismissListener(dialog -> { popup = null; scheduleAuto(); });
        popup.show();
        popup.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xFF365B97);
    }

    private void later(UpdateSource.Release release) {
        prefs.edit().putString("update.later", release.version).apply();
    }

    private void download(UpdateSource.Release release) {
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (activity.getResources().getDisplayMetrics().density * 24);
        body.setPadding(padding, padding, padding, 0);
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF688CC8));
        bar.setMax(100);
        body.addView(bar);
        TextView status = new TextView(activity);
        status.setText(text("update.progress", 0));
        body.addView(status);
        AtomicBoolean cancelled = new AtomicBoolean();
        cancellation = cancelled;
        AlertDialog progress = activity.dialogBuilder().setTitle(text("update.download"))
            .setView(body).setNegativeButton(text("common.cancel"), (dialog, button) -> cancelled.set(true))
            .setOnCancelListener(dialog -> cancelled.set(true)).show();
        worker.execute(() -> {
            File apk = null;
            long code = -1;
            String error = "update.download_failed";
            try {
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Update cache unavailable");
                apk = File.createTempFile("iziairco-", ".apk", directory);
                UpdateSource.download(release, apk, cancelled::get, percent -> ui.post(() -> {
                    if (!closed && !cancelled.get()) {
                        bar.setProgress(percent);
                        status.setText(text("update.progress", percent));
                    }
                }));
                code = verifyArchive(apk, release.version);
            } catch (UpdateSource.RetryLater limit) {
                prefs.edit().putLong("update.retry_at", limit.until).apply();
                error = "update.retry";
            } catch (InvalidArchive invalid) {
                error = invalid.key;
            } catch (Exception failure) {
                // Transport and invalid-size failures never reach the installer.
            }
            File downloaded = apk;
            long versionCode = code;
            String failure = error;
            if (cancelled.get() || code < 0) {
                if (apk != null) apk.delete();
            }
            ui.post(() -> {
                cancellation = null;
                scheduleAuto();
                if (closed || cancelled.get()) {
                    if (downloaded != null) downloaded.delete();
                    return;
                }
                progress.dismiss();
                if (versionCode < 0) {
                    message(failure);
                    return;
                }
                discardPending();
                prefs.edit().putString(FILE, downloaded.getName()).putLong(CODE, versionCode)
                    .putString(DIGEST, release.digest).apply();
                if (foreground) requestInstallation();
                else deferredInstall = true;
            });
        });
    }

    long verifyArchive(File apk, String expectedVersion) throws InvalidArchive {
        PackageInfo archive = activity.getPackageManager().getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (archive == null || !current.packageName.equals(archive.packageName)
                || expectedVersion != null && !expectedVersion.equals(archive.versionName)
                || archive.getLongVersionCode() <= current.getLongVersionCode()) throw new InvalidArchive("update.invalid_apk");
        Signature[] wanted = current.signingInfo == null ? null : current.signingInfo.getApkContentsSigners();
        Signature[] actual = archive.signingInfo == null ? null : archive.signingInfo.getApkContentsSigners();
        if (wanted == null || actual == null || wanted.length != 1 || !Arrays.equals(wanted, actual)) {
            throw new InvalidArchive("update.bad_signature");
        }
        return archive.getLongVersionCode();
    }

    private static final class InvalidArchive extends Exception {
        private static final long serialVersionUID = 1L;
        final String key;
        InvalidArchive(String key) { this.key = key; }
    }

    private File pendingFile() {
        String name = prefs.getString(FILE, "");
        return name.matches("iziairco-[0-9]+\\.apk") ? new File(directory, name) : null;
    }

    private void discardPending() {
        File previous = pendingFile();
        prefs.edit().remove(FILE).remove(CODE).remove(DIGEST).apply();
        if (previous != null) previous.delete();
    }

    void finishInstall(int request, int result) {
        if (request == SOURCE_SETTINGS) {
            if (activity.getPackageManager().canRequestPackageInstalls()) requestInstallation();
            else discardPending();
        } else if (request == INSTALLER) {
            discardPending();
            if (result != Activity.RESULT_OK && result != Activity.RESULT_CANCELED) message("update.install_failed");
        }
    }

    private void requestInstallation() {
        File apk = pendingFile();
        if (apk == null || !apk.isFile()) return;
        worker.execute(() -> {
            String error = null;
            try {
                UpdateIntegrity.verifyFile(apk, prefs.getString(DIGEST, ""));
                verifyArchive(apk, null);
            }
            catch (IOException failure) { error = "update.invalid_apk"; }
            catch (InvalidArchive invalid) { error = invalid.key; }
            catch (RuntimeException failure) { error = "update.invalid_apk"; }
            String failure = error;
            ui.post(() -> {
                if (closed || !apk.equals(pendingFile())) return;
                if (failure != null) {
                    discardPending();
                    message(failure);
                } else if (foreground) {
                    launchInstaller(apk);
                } else {
                    deferredInstall = true;
                }
            });
        });
    }

    private void launchInstaller(File apk) {
        try {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                activity.dialogBuilder().setTitle(text("update.permission"))
                    .setMessage(text("update.permission_help"))
                    .setNegativeButton(text("common.cancel"), (dialog, button) -> discardPending())
                    .setOnCancelListener(dialog -> discardPending())
                    .setPositiveButton(text("update.settings"), (dialog, button) -> openSourceSettings()).show();
                return;
            }
            Uri uri = new Uri.Builder().scheme("content").authority(activity.getPackageName() + ".logs")
                .appendPath(apk.getName()).build();
            Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra(Intent.EXTRA_RETURN_RESULT, true);
            activity.startActivityForResult(install, INSTALLER);
        } catch (RuntimeException failure) {
            discardPending();
            message("update.install_failed");
        }
    }

    private void openSourceSettings() {
        try {
            activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", activity.getPackageName(), null)), SOURCE_SETTINGS);
        } catch (RuntimeException unavailable) {
            discardPending();
            message("update.install_failed");
        }
    }

    private void message(String key) { Toast.makeText(activity, text(key), Toast.LENGTH_LONG).show(); }
    private String text(String key, Object... args) { return activity.updateText(key, args); }
}
