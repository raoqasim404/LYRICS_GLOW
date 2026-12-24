package com.glowlyrics.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.os.Build;

import com.glowlyrics.app.R;
import com.glowlyrics.app.Settings;
import com.glowlyrics.app.lyrics.LibraryDownloader;
import com.glowlyrics.app.ui.AutoLyricsActivity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persisted background job that keeps the lyric library topped up:
 * runs when new audio is added to the device (content trigger), after
 * reboot, or on demand — and keeps running after the app screen closes.
 * Progress shows in an ongoing notification; failures land in the
 * "Needs your pick" list inside the app.
 */
public class LyricsDownloadJob extends JobService {
    private static final String CHANNEL = "lyrics_downloads";
    private static final int NOTIF_ID = 77001;

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private volatile boolean cancelledBySystem;

    @Override public boolean onStartJob(JobParameters params) {
        Settings.init(this);
        boolean retryOnly = false;
        try {
            if (params.getExtras() != null) retryOnly = params.getExtras().getBoolean("retryOnly", false);
        } catch (Throwable ignored) {}
        final boolean only = retryOnly;
        exec.execute(() -> {
            final boolean[] waitingRef = {false};
            try {
                createChannel();
                LibraryDownloader.run(this, only, new LibraryDownloader.Listener() {
                    @Override public void onProgress(int processed, int total, String status) {
                        if (cancelledBySystem) return;
                        notifyProgress(processed, total, status);
                    }
                    @Override public void onFinished(int downloaded, int already, int failed,
                                                     boolean wasCancelled, boolean waitingForWifi) {
                        waitingRef[0] = waitingForWifi;
                        finishNotification(downloaded, already, failed, wasCancelled, waitingForWifi);
                    }
                });
            } catch (Throwable ignored) {
            } finally {
                // Waiting for Wi-Fi -> let JobScheduler retry with backoff.
                // Otherwise re-arm the persisted content-trigger job so the
                // NEXT batch of new songs is picked up automatically.
                jobFinished(params, waitingRef[0]);
                if (!cancelledBySystem) {
                    LibraryDownloader.scheduleTriggered(this);
                }
            }
        });
        return true; // work continues on the executor
    }

    @Override public boolean onStopJob(JobParameters params) {
        cancelledBySystem = true;
        try { Settings.get().edit().putBoolean("dl_cancel", true).apply(); } catch (Throwable ignored) {}
        exec.shutdownNow();
        return true; // reschedule when constraints return
    }

    private void createChannel() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null || Build.VERSION.SDK_INT < 26) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Lyrics downloads", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Progress for automatic lyric downloads");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {}
    }

    private Notification.Builder builder(String title, String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_note);
        b.setContentTitle(title);
        b.setContentText(text);
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        try {
            Intent i = new Intent(this, AutoLyricsActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_IMMUTABLE;
            b.setContentIntent(PendingIntent.getActivity(this, 771, i, flags));
        } catch (Throwable ignored) {}
        return b;
    }

    private void notifyProgress(int processed, int total, String status) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            int pct = total == 0 ? 0 : Math.round(processed * 100f / Math.max(1, total));
            Notification n = builder("Downloading lyrics · " + pct + "%",
                    status + (total > 0 ? "  (" + processed + "/" + total + ")" : ""))
                    .setProgress(100, pct, total == 0)
                    .build();
            nm.notify(NOTIF_ID, n);
        } catch (Throwable ignored) {}
    }

    private void finishNotification(int downloaded, int already, int failed, boolean cancelled, boolean waiting) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (waiting) {
                nm.notify(NOTIF_ID, builder("Automatic lyrics", "Waiting for Wi-Fi to download lyrics…")
                        .setOngoing(false).build());
                return;
            }
            if (failed > 0 && !cancelled) {
                // keep a tappable summary pointing at the pick list
                nm.notify(NOTIF_ID, builder("Lyrics up to date, mostly",
                        downloaded + " downloaded · " + failed + " need your pick — tap to choose")
                        .setOngoing(false).build());
            } else {
                nm.cancel(NOTIF_ID);
            }
        } catch (Throwable ignored) {}
    }
}
