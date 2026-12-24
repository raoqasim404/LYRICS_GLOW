package com.glowlyrics.app.player;

import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.LyricLine;
import com.glowlyrics.app.model.Track;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * App-wide "what is playing right now" store. The media listener service feeds it;
 * the AOD screen, overlay, widget and notification all read from it.
 */
public final class PlaybackState {
    public interface Listener {
        void onTrackChanged(Track track);
        void onPlaybackChanged();
        void onLyricsChanged(List<LyricLine> lines);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Listener> listeners = Collections.synchronizedList(new ArrayList<Listener>());

    public static volatile Track track;
    public static volatile MediaController controller;
    public static volatile List<LyricLine> lines = new ArrayList<>();
    public static volatile String lyricsKey = "";
    public static volatile String lyricsSource = "";

    private static volatile long basePosMs;
    private static volatile long baseTimeMs;
    private static volatile float speed;
    private static volatile int state = android.media.session.PlaybackState.STATE_NONE;
    private static volatile boolean hasRealTiming;

    private PlaybackState() {}

    public static void addListener(Listener l) { if (l != null && !listeners.contains(l)) listeners.add(l); }
    public static void removeListener(Listener l) { listeners.remove(l); }

    public static void setTrack(MediaController c, Track t) {
        controller = c;
        boolean changed = track == null || !track.sameSong(t);
        track = t;
        if (changed) {
            lines = new ArrayList<>();
            lyricsKey = "";
            if (t != null) {
                Settings.setLastTrack(t.title, t.artist);
                // restore this song's remembered sync offset, if any
                try {
                    Integer remembered = Settings.songOffset(t.title, t.artist);
                    if (remembered != null) Settings.setSyncOffsetMs(remembered);
                } catch (Throwable ignored) {}
            }
            notifyTrack(t);
        }
    }

    public static void clearTrack() {
        track = null;
        controller = null;
        lines = new ArrayList<>();
        lyricsKey = "";
        lyricsSource = "";
        hasRealTiming = false;
        notifyTrack(null);
        notifyPlayback();
    }

    public static void updateFromSession(android.media.session.PlaybackState ps) {
        if (ps == null) return;
        state = ps.getState();
        basePosMs = ps.getPosition();
        baseTimeMs = ps.getLastPositionUpdateTime();
        if (baseTimeMs <= 0) baseTimeMs = SystemClock.elapsedRealtime();
        speed = ps.getPlaybackSpeed();
        hasRealTiming = true;
        notifyPlayback();
    }

    public static void setLyrics(String key, List<LyricLine> newLines) {
        setLyrics(key, newLines, "");
    }

    public static void setLyrics(String key, List<LyricLine> newLines, String source) {
        lyricsKey = key == null ? "" : key;
        lyricsSource = source == null ? "" : source;
        lines = newLines == null ? new ArrayList<LyricLine>() : newLines;
        final List<LyricLine> snapshot = lines;
        MAIN.post(() -> {
            synchronized (listeners) {
                for (Listener l : new ArrayList<>(listeners)) {
                    try { l.onLyricsChanged(snapshot); } catch (Throwable ignored) {}
                }
            }
        });
    }

    /** Interpolated playback position WITHOUT the user sync offset. */
    public static long positionMsRaw() {
        if (track == null || !hasRealTiming) return 0;
        long p = basePosMs;
        if (state == android.media.session.PlaybackState.STATE_PLAYING && speed > 0) {
            long delta = SystemClock.elapsedRealtime() - baseTimeMs;
            if (delta > 0) p += (long) (delta * speed);
        }
        if (track.durationMs > 0 && p > track.durationMs) p = track.durationMs;
        return Math.max(0, p);
    }

    /** Interpolated playback position including user sync offset. */
    public static long positionMs() {
        if (track == null || !hasRealTiming) return 0;
        long p = positionMsRaw() + Settings.syncOffsetMs();
        return p < 0 ? 0 : p;
    }

    public static boolean isPlaying() {
        return state == android.media.session.PlaybackState.STATE_PLAYING
                || state == android.media.session.PlaybackState.STATE_BUFFERING;
    }

    public static boolean hasTrack() { return track != null && track.title != null && !track.title.isEmpty(); }

    public static int currentLineIndex(long posMs) {
        List<LyricLine> ls = lines;
        if (ls == null || ls.isEmpty()) return -1;
        int idx = -1;
        for (int i = 0; i < ls.size(); i++) {
            if (posMs >= ls.get(i).startMs) idx = i; else break;
        }
        return idx;
    }

    public static LyricLine lineAt(int i) {
        List<LyricLine> ls = lines;
        if (ls == null || i < 0 || i >= ls.size()) return null;
        return ls.get(i);
    }

    /** Persist the current global offset against the current song. */
    public static void rememberOffset() {
        try {
            if (track != null) Settings.rememberSongOffset(track.title, track.artist, Settings.syncOffsetMs());
        } catch (Throwable ignored) {}
    }

    public static void seekTo(long ms) {
        try {
            if (controller != null) controller.getTransportControls().seekTo(Math.max(0, ms));
        } catch (Throwable ignored) {}
    }

    private static void notifyTrack(final Track t) {
        MAIN.post(() -> {
            synchronized (listeners) {
                for (Listener l : new ArrayList<>(listeners)) {
                    try { l.onTrackChanged(t); } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static void notifyPlayback() {
        MAIN.post(() -> {
            synchronized (listeners) {
                for (Listener l : new ArrayList<>(listeners)) {
                    try { l.onPlaybackChanged(); } catch (Throwable ignored) {}
                }
            }
        });
    }
}
