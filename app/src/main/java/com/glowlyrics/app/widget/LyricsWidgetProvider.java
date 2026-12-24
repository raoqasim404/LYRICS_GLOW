package com.glowlyrics.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.widget.RemoteViews;

import com.glowlyrics.app.R;
import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.LyricLine;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.player.PlaybackState;
import com.glowlyrics.app.ui.AodActivity;
import com.glowlyrics.app.ui.VisualizerEngine;
import com.glowlyrics.app.util.Artwork;

/** Home-screen lyrics widget: artwork + now line + next line. Refreshed by LyricsService on line changes. */
public class LyricsWidgetProvider extends AppWidgetProvider {

    @Override public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {
        updateAll(context, mgr, appWidgetIds);
    }

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, LyricsWidgetProvider.class));
            if (ids != null && ids.length > 0) updateAll(ctx, mgr, ids);
        } catch (Throwable ignored) {}
    }

    private static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {
        Track track = PlaybackState.track;
        String title;
        String artist;
        String cur;
        String next;
        Bitmap art = null;
        if (track != null && track.title != null && !track.title.isEmpty()) {
            title = track.title;
            artist = track.artist;
            art = track.artwork;
            int idx = PlaybackState.currentLineIndex(PlaybackState.positionMs());
            LyricLine c = PlaybackState.lineAt(idx);
            LyricLine n = PlaybackState.lineAt(idx + 1);
            cur = c != null && c.text != null ? c.text : "";
            next = n != null && n.text != null ? n.text : "";
            if (cur.isEmpty()) cur = Settings.lastLine();
        } else {
            title = Settings.lastTitle();
            artist = Settings.lastArtist();
            cur = Settings.lastLine();
            next = Settings.lastNextLine();
        }
        if ((cur == null || cur.isEmpty()) && (title == null || title.isEmpty())) {
            cur = idleQuote();
        }
        if (title == null || title.isEmpty()) title = "LyricsGlow";
        if (artist == null) artist = "";
        if (cur == null) cur = "";
        if (next == null) next = "";

        Bitmap bgThemeBmp = Settings.widgetBg() == 3 ? gradientBitmap(Settings.resolveColors(art)) : null;
        Bitmap vizBmp = Settings.visualizer() > 0 ? visualizerBitmap(track, cur, Settings.resolveColors(art)) : null;

        for (int id : ids) {
            RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_lyrics);
            int bgMode = Settings.widgetBg();
            if (bgMode == 3 && bgThemeBmp != null) {
                views.setInt(R.id.widgetRoot, "setBackgroundResource", android.R.color.transparent);
                views.setImageViewBitmap(R.id.widgetBgImg, bgThemeBmp);
                views.setViewVisibility(R.id.widgetBgImg, View.VISIBLE);
            } else {
                int bgRes = bgMode == 0 ? android.R.color.transparent
                        : bgMode == 2 ? R.drawable.widget_bg_gradient : R.drawable.widget_bg_dark;
                views.setInt(R.id.widgetRoot, "setBackgroundResource", bgRes);
                views.setViewVisibility(R.id.widgetBgImg, View.GONE);
            }
            if (vizBmp != null) {
                views.setImageViewBitmap(R.id.widgetViz, vizBmp);
                views.setViewVisibility(R.id.widgetViz, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.widgetViz, View.GONE);
            }
            views.setTextViewText(R.id.widgetTitle, title);
            views.setTextViewText(R.id.widgetArtist, artist);
            views.setTextViewText(R.id.widgetLine, cur.isEmpty() ? "♪" : cur);
            views.setTextViewText(R.id.widgetNext, next);
            views.setViewVisibility(R.id.widgetNext, next.isEmpty() ? View.GONE : View.VISIBLE);
            if (art != null) {
                views.setImageViewBitmap(R.id.widgetArt, Artwork.scaled(art, 160));
                views.setViewVisibility(R.id.widgetArt, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.widgetArt, View.GONE);
            }
            Intent open = new Intent(ctx, AodActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 9100 + id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widgetRoot, pi);
            try { mgr.updateAppWidget(id, views); } catch (Throwable ignored) {}
        }
    }

    private static String idleQuote() {
        String[] quotes = {
                "\u266A Press play and watch me glow",
                "\u266A Your lyrics will appear here",
                "\u266A Music starts, words follow",
                "\u266A Queue a song and sing along",
                "\u266A Waiting for the first line\u2026",
        };
        int day = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR);
        return quotes[Math.abs(day) % quotes.length];
    }

    private static Bitmap gradientBitmap(int[] cols) {
        Bitmap bmp = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 320, 160, cols, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 320, 160, p);
        return bmp;
    }

    private static Bitmap visualizerBitmap(Track track, String cur, int[] cols) {
        int w = 260, h = 40;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float[] bands = VisualizerEngine.get().bands();
        float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
        for (float b : bands) { mn = Math.min(mn, b); mx = Math.max(mx, b); }
        boolean lively = mx - mn > 0.05f;
        long seed = (track != null && track.title != null ? track.title.hashCode() : 0)
                + (cur != null ? cur.hashCode() : 0);
        int n = 28;
        float gap = 3f;
        float bw = (w - gap * (n + 1)) / (float) n;
        for (int i = 0; i < n; i++) {
            float v;
            if (lively) {
                v = bands[Math.min(bands.length - 1, i * bands.length / n)];
            } else {
                v = 0.25f + 0.65f * (float) Math.abs(Math.sin(seed * 0.001 + i * 1.7));
            }
            float bh = 3f + v * (h - 8f);
            p.setColor(cols[i % cols.length]);
            p.setAlpha(210);
            float x = gap + i * (bw + gap);
            c.drawRoundRect(new RectF(x, h - bh, x + bw, h), bw / 2f, bw / 2f, p);
        }
        return bmp;
    }
}
