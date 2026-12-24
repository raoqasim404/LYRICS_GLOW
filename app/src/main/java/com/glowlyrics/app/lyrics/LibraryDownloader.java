package com.glowlyrics.app.lyrics;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import android.util.Log;
import android.provider.MediaStore;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.service.LyricsDownloadJob;

import java.util.ArrayList;
import java.util.List;

/**
 * The automatic-lyrics engine, shared by the download screen and the
 * persistent JobScheduler job. Runs the same one-song-at-a-time pipeline
 * (local files -> saved cache -> LRCLIB) and mirrors progress into
 * SharedPreferences so any UI (or notification) can observe it.
 */
public final class LibraryDownloader {
    // Two jobs on purpose: the content-trigger watcher must NOT be persisted
    // (Android rejects persisted+trigger), and a manual run must never
    // replace the watcher registration.
    public static final int JOB_ID_WATCH = 20250;
    public static final int JOB_ID = JOB_ID_WATCH;
    public static final int JOB_ID_NOW = 20251;

    /**
     * Scheduling contract shared by the builder code and JobSchedulingTest.
     * Android throws IllegalArgumentException for a PERSISTED job that also
     * carries a content trigger (schedule() fails and the job never runs),
     * so the watcher MUST stay un-persisted; the manual job has no trigger
     * and may be persisted. The two id's must never collide, or a manual
     * run would replace the watcher registration.
     */
    static final class JobSpec {
        final int id;
        final boolean persisted;
        final boolean hasTrigger;
        JobSpec(int id, boolean persisted, boolean hasTrigger) {
            this.id = id;
            this.persisted = persisted;
            this.hasTrigger = hasTrigger;
        }
    }

    static JobSpec watcherSpec() { return new JobSpec(JOB_ID_WATCH, false, true); }
    static JobSpec manualSpec() { return new JobSpec(JOB_ID_NOW, true, false); }

    public interface Listener {
        void onProgress(int processed, int total, String status);
        void onFinished(int downloaded, int already, int failed, boolean cancelled, boolean waitingForWifi);
    }

    private LibraryDownloader() {}

    // ---------------- scheduling ----------------

    /**
     * Watcher job that fires when new audio appears in the media library.
     * NOT persisted: Android forbids setPersisted(true) together with a
     * content trigger (IllegalArgumentException). Instead this is re-armed
     * from BootReceiver, app start, service start, and after every run.
     */
    public static void scheduleTriggered(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) {
                Log.e("LyricsGlow", "scheduleTriggered: no JobScheduler");
                return;
            }
            JobSpec spec = watcherSpec();
            JobInfo.Builder b = new JobInfo.Builder(spec.id, new ComponentName(ctx, LyricsDownloadJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(30 * 60 * 1000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .setMinimumLatency(2000);
            if (spec.persisted) b.setPersisted(true);
            if (spec.hasTrigger) {
                b.addTriggerContentUri(new JobInfo.TriggerContentUri(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS));
            }
            JobInfo info = b.build();
            int rc = js.schedule(info);
            if (rc != JobScheduler.RESULT_SUCCESS) {
                Log.e("LyricsGlow", "scheduleTriggered: schedule() returned " + rc);
            }
        } catch (Throwable t) {
            Log.e("LyricsGlow", "scheduleTriggered failed", t);
        }
    }

    /** Run ASAP (user pressed the button), keeping the content trigger armed afterwards. */
    public static void scheduleNow(Context ctx, boolean retryOnly) {
        try {
            setCancel(ctx, false);
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean("retryOnly", retryOnly);
            JobSpec spec = manualSpec();
            JobInfo.Builder b = new JobInfo.Builder(spec.id, new ComponentName(ctx, LyricsDownloadJob.class));
            if (spec.persisted) b.setPersisted(true);
            JobInfo info = b
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(30 * 60 * 1000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .setMinimumLatency(0)
                    .setOverrideDeadline(1500)
                    .setExtras(extras)
                    .build();
            int rc = js.schedule(info);
            if (rc != JobScheduler.RESULT_SUCCESS) {
                Log.e("LyricsGlow", "scheduleNow: schedule() returned " + rc);
            }
        } catch (Throwable t) {
            Log.e("LyricsGlow", "scheduleNow failed", t);
        }
    }

    public static void cancel(Context ctx) {
        setCancel(ctx, true);
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID_NOW); // watcher stays armed
        } catch (Throwable ignored) {}
    }

    private static void setCancel(Context ctx, boolean v) {
        try { Settings.get().edit().putBoolean("dl_cancel", v).apply(); } catch (Throwable ignored) {}
        if (v) {
            try {
                Settings.get().edit().putBoolean("dl_running", false)
                        .putString("dl_status", "Stopped").apply();
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isCancelled() {
        try { return Settings.get().getBoolean("dl_cancel", false); }
        catch (Throwable ignored) { return false; }
    }

    // ---------------- observable progress state (for Activity polling) ----------------

    public static boolean isRunning() {
        try { return Settings.get().getBoolean("dl_running", false); }
        catch (Throwable ignored) { return false; }
    }

    public static int progressPercent() {
        try { return Settings.get().getInt("dl_progress", 0); }
        catch (Throwable ignored) { return 0; }
    }

    public static String statusText() {
        try { return Settings.get().getString("dl_status", ""); }
        catch (Throwable ignored) { return ""; }
    }

    private static void writeProgress(int processed, int total, String status) {
        try {
            SharedPreferences.Editor e = Settings.get().edit();
            e.putBoolean("dl_running", true);
            e.putInt("dl_progress", total == 0 ? 100 : Math.round(processed * 100f / Math.max(1, total)));
            e.putString("dl_status", status);
            e.putLong("dl_updated", SystemClock.elapsedRealtime());
            e.apply();
        } catch (Throwable ignored) {}
    }

    // ---------------- library scan ----------------

    public static List<Track> scanLibrary(Context ctx) {
        List<Track> out = new ArrayList<>();
        Cursor c = null;
        try {
            String[] proj = {
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DURATION,
            };
            c = ctx.getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.IS_MUSIC + "=1 AND " + MediaStore.Audio.Media.DURATION + ">=30000",
                    null, MediaStore.Audio.Media.TITLE + " ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    Track t = new Track();
                    t.title = c.getString(0) == null ? "" : c.getString(0);
                    t.artist = c.getString(1) == null ? "" : c.getString(1);
                    t.durationMs = c.getLong(2);
                    if (!t.title.trim().isEmpty()) out.add(t);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static List<Track> retryTracks() {
        List<Track> out = new ArrayList<>();
        for (String k : Settings.autoRetryKeys()) {
            String[] p = k.split("\\|", -1);
            if (p.length < 3) continue;
            Track t = new Track();
            t.title = p[0];
            t.artist = p[1];
            try { t.durationMs = Long.parseLong(p[2]) * 1000L; } catch (Throwable ignored) {}
            out.add(t);
        }
        return out;
    }

    public static String retryKey(Track t) {
        return (t.title == null ? "" : t.title.trim()) + "|" + (t.artist == null ? "" : t.artist.trim())
                + "|" + Math.max(0, t.durationMs / 1000);
    }

    public static boolean isOnWifi(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------- the run itself (blocking; call off-main-thread) ----------------

    public static void run(Context ctx, boolean retryOnly, Listener listener) {
        int downloaded = 0, already = 0, failed = 0;
        boolean cancelled = false, waiting = false;
        try {
            Settings.get().edit().putBoolean("dl_cancel", false).apply();
            if (Settings.wifiOnlyDownloads() && !isOnWifi(ctx)) {
                waiting = true;
                try {
                    Settings.get().edit().putBoolean("dl_running", false)
                            .putString("dl_status", "Waiting for Wi-Fi…")
                            .putInt("dl_progress", 0).apply();
                } catch (Throwable ignored) {}
                if (listener != null) listener.onFinished(0, 0, 0, false, true);
                return;
            }

            List<Track> tracks = retryOnly ? retryTracks() : scanLibrary(ctx);
            int total = tracks.size();
            LyricsRepository repo = new LyricsRepository(ctx);
            java.util.Set<String> retry = Settings.autoRetryKeys();

            for (int i = 0; i < total; i++) {
                if (isCancelled()) { cancelled = true; break; }
                Track t = tracks.get(i);
                String status = t.title + " — " + t.artist;
                writeProgress(i, total, status);
                if (listener != null) listener.onProgress(i, total, status);
                try {
                    if (repo.isCached(t)) {
                        already++;
                        retry.remove(retryKey(t));
                    } else {
                        java.util.List<com.glowlyrics.app.model.LyricLine> lines = repo.load(t);
                        if (lines != null && !lines.isEmpty()) {
                            downloaded++;
                            retry.remove(retryKey(t));
                        } else {
                            failed++;
                            retry.add(retryKey(t));
                        }
                    }
                } catch (Throwable e) {
                    failed++;
                    retry.add(retryKey(t));
                }
                Settings.setAutoRetryKeys(retry);
            }

            String summary = cancelled
                    ? "Stopped. Downloaded " + downloaded + " so far."
                    : total == 0
                    ? "No music found on this phone yet"
                    : "Done — downloaded " + downloaded + ", already saved " + already
                    + ", needs your pick " + failed;
            try {
                Settings.get().edit()
                        .putBoolean("dl_running", false)
                        .putInt("dl_progress", cancelled ? progressPercent() : 100)
                        .putString("dl_status", summary)
                        .putLong("dl_updated", SystemClock.elapsedRealtime())
                        .apply();
            } catch (Throwable ignored) {}
            if (listener != null) listener.onProgress(total, total, summary);
        } catch (Throwable ignored) {
            try { Settings.get().edit().putBoolean("dl_running", false).apply(); } catch (Throwable ignored2) {}
        } finally {
            if (listener != null && !waiting) {
                listener.onFinished(downloaded, already, failed, cancelled, false);
            }
        }
    }
}
