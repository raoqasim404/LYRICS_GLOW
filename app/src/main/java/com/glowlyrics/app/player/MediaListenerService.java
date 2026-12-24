package com.glowlyrics.app.player;

import android.content.ComponentName;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.lyrics.LyricsRepository;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.service.LyricsService;
import com.glowlyrics.app.util.Artwork;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reads whatever is playing (Spotify, YouTube Music, local players...) through
 * Android media sessions. Requires the Notification Access grant, like every
 * lock-screen lyrics app - it never reads notification contents.
 */
public class MediaListenerService extends NotificationListenerService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService fetchPool = Executors.newSingleThreadExecutor();
    private MediaSessionManager sessionManager;
    private MediaController current;
    private Track currentTrack;
    private CtrlCallback currentCallback;
    private String lastFetchKey = "";
    private Track lastFetchTrack;
    private final Runnable rescanRunnable = new Runnable() {
        @Override public void run() { scan(null); }
    };
    private ConnectivityManager.NetworkCallback netCallback;
    private boolean netCallbackRegistered;

    @Override public void onCreate() {
        super.onCreate();
        sessionManager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        if (sessionManager != null) {
            // Signature varies across API levels (a ComponentName-first overload was
            // added in API 31); register reflectively, trying each known shape.
            MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
                    controllers -> scan(controllers);
            ComponentName comp = new ComponentName(this, getClass());
            Object[][] attempts = {
                    {comp, sessionsListener, handler},
                    {sessionsListener, comp, handler},
                    {sessionsListener, handler},
            };
            Class<?>[][] signatures = {
                    {ComponentName.class, MediaSessionManager.OnActiveSessionsChangedListener.class, Handler.class},
                    {MediaSessionManager.OnActiveSessionsChangedListener.class, ComponentName.class, Handler.class},
                    {MediaSessionManager.OnActiveSessionsChangedListener.class, Handler.class},
            };
            for (int i = 0; i < attempts.length; i++) {
                try {
                    MediaSessionManager.class
                            .getMethod("addOnActiveSessionsChangedListener", signatures[i])
                            .invoke(sessionManager, attempts[i]);
                    break;
                } catch (Throwable ignored) {}
            }
        }
        registerNetworkRetry();
        refreshDeviceName();
    }

    private void registerNetworkRetry() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    handler.post(MediaListenerService.this::onNetworkBack);
                }
            };
            cm.registerDefaultNetworkCallback(netCallback);
            netCallbackRegistered = true;
        } catch (Throwable ignored) {}
    }

    private void onNetworkBack() {
        refreshDeviceName();
        Track t = currentTrack;
        if (t == null) return;
        boolean missing = PlaybackState.lines == null || PlaybackState.lines.isEmpty();
        String src = PlaybackState.lyricsSource;
        if ((missing || "not found".equals(src)) && !"skipped".equals(src)) {
            lastFetchKey = "";
            lastFetchTrack = null;
            fetchLyricsAsync(t);
        }
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Remember the connected Bluetooth output (for its own sync offset). */
    private void refreshDeviceName() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            String found = "";
            if (am != null) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int type = d.getType();
                    if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                            || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                        CharSequence pn = d.getProductName();
                        if (pn != null && pn.length() > 0) { found = pn.toString(); break; }
                    }
                }
            }
            PlaybackState.deviceName = found;
        } catch (Throwable ignored) {}
    }

    /** Ads, jingles and podcast episodes should never trigger a lyrics search. */
    private static boolean isAdOrPodcast(Track t) {
        if (t == null) return false;
        if (t.durationMs > 0 && t.durationMs < 20_000) return true;
        String text = ((t.title == null ? "" : t.title) + " " + (t.artist == null ? "" : t.artist))
                .toLowerCase(java.util.Locale.US);
        if (text.contains("advertisement") || text.contains("sponsored") || text.contains("ad break")) return true;
        if (t.durationMs > 30 * 60 * 1000
                && (text.contains("podcast") || text.contains("episode") || text.contains("ep. "))) return true;
        return false;
    }

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        scheduleRescan();
    }

    @Override public void onListenerDisconnected() {
        detachCurrent();
        super.onListenerDisconnected();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        scheduleRescan();
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        scheduleRescan();
    }

    private void scheduleRescan() {
        handler.removeCallbacks(rescanRunnable);
        handler.postDelayed(rescanRunnable, 350);
    }

    private void scan(List<MediaController> controllers) {
        List<MediaController> list = controllers;
        if (list == null) {
            try {
                list = sessionManager != null
                        ? sessionManager.getActiveSessions(new ComponentName(this, getClass()))
                        : null;
            } catch (Throwable ignored) {
                list = null;
            }
        }
        if (list == null) return;

        MediaController best = null;
        int bestScore = -1;
        for (MediaController c : list) {
            try {
                String pkg = c.getPackageName();
                if (pkg == null || pkg.equals(getPackageName())) continue;
                if (!Settings.appAllowed(pkg)) continue;
                MediaMetadata md = c.getMetadata();
                if (md == null) continue;
                String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (title == null || title.trim().isEmpty()) {
                    title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                }
                if (title == null || title.trim().isEmpty()) continue;
                int score = 1;
                android.media.session.PlaybackState ps = c.getPlaybackState();
                if (ps != null) {
                    if (ps.getState() == android.media.session.PlaybackState.STATE_PLAYING) score += 100;
                    else if (ps.getState() == android.media.session.PlaybackState.STATE_BUFFERING) score += 60;
                    else if (ps.getState() == android.media.session.PlaybackState.STATE_PAUSED) score += 10;
                }
                if (md.getBitmap(MediaMetadata.METADATA_KEY_ART) != null
                        || md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) != null) score += 5;
                if (score > bestScore) { bestScore = score; best = c; }
            } catch (Throwable ignored) {}
        }

        if (best == null) {
            detachCurrent();
            PlaybackState.clearTrack();
            return;
        }
        if (best != current) {
            detachCurrent();
            current = best;
            currentCallback = new CtrlCallback(best);
            try { best.registerCallback(currentCallback, handler); } catch (Throwable ignored) {}
        }
        handleController(best);
    }

    private void detachCurrent() {
        if (current != null && currentCallback != null) {
            try { current.unregisterCallback(currentCallback); } catch (Throwable ignored) {}
        }
        current = null;
        currentCallback = null;
        currentTrack = null;
    }

    private void handleController(MediaController c) {
        try {
            MediaMetadata md = c.getMetadata();
            if (md == null) return;
            Track t = new Track();
            t.title = firstNonEmpty(
                    md.getString(MediaMetadata.METADATA_KEY_TITLE),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE), "");
            t.artist = firstNonEmpty(
                    md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), "");
            t.album = nullTo(md.getString(MediaMetadata.METADATA_KEY_ALBUM), "");
            t.durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            t.packageName = c.getPackageName() == null ? "" : c.getPackageName();
            android.graphics.Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            t.artwork = Artwork.scaled(art, 640);
            if (t.title.trim().isEmpty()) return;

            boolean songChanged = currentTrack == null || !currentTrack.sameSong(t);
            if (!songChanged && t.artwork == null && currentTrack != null) t.artwork = currentTrack.artwork;
            currentTrack = t;

            PlaybackState.setTrack(c, t);
            PlaybackState.updateFromSession(c.getPlaybackState());
            refreshDeviceName();

            if (isAdOrPodcast(t)) {
                lastFetchKey = t.key();
                PlaybackState.setLyrics(t.key(), new java.util.ArrayList<>(), "skipped");
            } else if (songChanged || lastFetchTrack == null || !lastFetchTrack.sameSong(t)) {
                lastFetchKey = t.key();
                lastFetchTrack = t;
                fetchLyricsAsync(t);
            }
            if (Settings.anySurface()) LyricsService.ensureStarted(this);
        } catch (Throwable ignored) {}
    }

    private void fetchLyricsAsync(final Track t) {
        fetchPool.execute(() -> {
            try {
                try { PlaybackState.setLyrics(t.key(), new java.util.ArrayList<>(), "loading"); } catch (Throwable ignored) {}
                LyricsRepository repo = new LyricsRepository(MediaListenerService.this);
                java.util.List<com.glowlyrics.app.model.LyricLine> lines = repo.load(t);
                Track now = PlaybackState.track;
                if (now != null && now.sameSong(t)) {
                    String src = repo.lastSource();
                    if ((lines == null || lines.isEmpty()) && "not found".equals(src) && !isOnline()) {
                        src = "no internet — will retry";
                    }
                    PlaybackState.setLyrics(t.key(), lines, src, repo.lastWasPlain());
                }
            } catch (Throwable ignored) {}
        });
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String nullTo(String v, String dflt) { return v == null ? dflt : v; }

    private class CtrlCallback extends MediaController.Callback {
        private final MediaController ctrl;
        CtrlCallback(MediaController ctrl) { this.ctrl = ctrl; }

        @Override public void onMetadataChanged(MediaMetadata metadata) {
            if (ctrl == current) handleController(ctrl); else scheduleRescan();
        }

        @Override public void onPlaybackStateChanged(android.media.session.PlaybackState state) {
            if (ctrl == current) {
                PlaybackState.updateFromSession(state);
                if (Settings.anySurface()) LyricsService.ensureStarted(MediaListenerService.this);
            }
        }

        @Override public void onSessionDestroyed() {
            if (ctrl == current) detachCurrent();
            scheduleRescan();
        }
    }

    @Override public void onDestroy() {
        detachCurrent();
        handler.removeCallbacks(rescanRunnable);
        if (netCallbackRegistered && netCallback != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) {}
        }
        fetchPool.shutdownNow();
        super.onDestroy();
    }
}
