package nl.iziairco;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.time.OffsetDateTime;
import java.time.format.FormatStyle;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AppUpdates {
    private final MainActivity activity;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final PackageInfo current;
    private AlertDialog popup;
    private UpdateSource.Release deferred;
    private boolean closed, foreground, checking;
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
        try {
            current = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException failure) {
            throw new IllegalStateException(failure);
        }
        clearLegacyUpdateCache();
    }

    // Remove only files and preferences created by the retired updater. Never touch shared logs.
    private void clearLegacyUpdateCache() {
        prefs.edit().remove("update.file").remove("update.code").remove("update.digest").apply();
        File directory = new File(activity.getCacheDir(), "official-update");
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.getName().matches("iziairco-[0-9]+\\.apk")) file.delete();
        }
        directory.delete();
    }

    void resume() {
        foreground = true;
        if (!clockRegistered) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_TIME_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(clockChanged, filter, Context.RECEIVER_NOT_EXPORTED);
            else activity.registerReceiver(clockChanged, filter);
            clockRegistered = true;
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
            checking || popup!=null);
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
        worker.shutdownNow();
    }

    // Keep retry and periodic deadlines independent of local air-conditioner reachability.
    void check(boolean manual) {
        if (checking || popup != null) return;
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
            .setPositiveButton(text("common.close"), (dialog, button) -> later(release))
            .setOnCancelListener(dialog -> later(release)).create();
        popup.setOnDismissListener(dialog -> { popup = null; scheduleAuto(); });
        popup.show();
        popup.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xFF365B97);
    }

    private void later(UpdateSource.Release release) {
        prefs.edit().putString("update.later", release.version).apply();
    }

    private void message(String key) { Toast.makeText(activity, text(key), Toast.LENGTH_LONG).show(); }
    private String text(String key, Object... args) { return activity.updateText(key, args); }
}
