package com.glowlyrics.app.model;

import android.graphics.Bitmap;

/** Snapshot of whatever the phone is currently playing. */
public class Track {
    public String title = "";
    public String artist = "";
    public String album = "";
    public long durationMs;
    public String packageName = "";
    public Bitmap artwork; // may be null

    public String key() {
        return (title == null ? "" : title.trim().toLowerCase()) + "|"
                + (artist == null ? "" : artist.trim().toLowerCase()) + "|"
                + (durationMs / 1000);
    }

    public boolean sameSong(Track o) {
        if (o == null) return false;
        return eq(title, o.title) && eq(artist, o.artist) && Math.abs(durationMs - o.durationMs) < 3000;
    }

    private static boolean eq(String a, String b) {
        String x = a == null ? "" : a.trim().toLowerCase();
        String y = b == null ? "" : b.trim().toLowerCase();
        return x.equals(y);
    }
}
