package com.glowlyrics.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.animation.ValueAnimator;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.session.MediaController;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.glowlyrics.app.R;
import com.glowlyrics.app.model.LyricLine;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.player.PlaybackState;
import com.glowlyrics.app.tile.BubbleTile;
import com.glowlyrics.app.ui.AodActivity;
import com.glowlyrics.app.ui.LyricView;
import com.glowlyrics.app.ui.VisualizerEngine;
import com.glowlyrics.app.widget.LyricsWidgetProvider;

import java.util.List;

/**
 * Foreground service that owns the three lyric surfaces:
 * lock-screen/AOD launch (full-screen intent on screen-off), the floating
 * overlay window, and the ongoing lyric notification (+ widget refresh).
 */
public class LyricsService extends Service {
    public static final String ACTION_START = "com.glowlyrics.app.START";
    public static final String ACTION_STOP = "com.glowlyrics.app.STOP";
    public static final String ACTION_PREV = "com.glowlyrics.app.PREV";
    public static final String ACTION_PLAYPAUSE = "com.glowlyrics.app.PLAYPAUSE";
    public static final String ACTION_NEXT = "com.glowlyrics.app.NEXT";
    public static final String ACTION_TOGGLE_OVERLAY = "com.glowlyrics.app.TOGGLE_OVERLAY";
    public static final String EXTRA_OVERLAY_ON = "overlay_on";

    public static final String CH_MAIN = "lyrics_main";
    public static final String CH_AOD = "lyrics_aod";
    private static final int NOTIF_ID = 1001;
    private static final int FSI_ID = 4242;

    public static volatile LyricsService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private NotificationManager nm;
    private WindowManager wm;
    private boolean engineStarted;

    private int lastLineIdx = -2;
    private boolean lastPlaying;
    private String lastTrackKey = "";

    private FrameLayout overlayCard;
    private FrameLayout overlayBubble;
    private ImageView bubbleArt;
    private TextView bubbleNote;
    private LyricView overlayLyric;
    private TextView overlayTitle;
    private WindowManager.LayoutParams cardParams;
    private WindowManager.LayoutParams bubbleParams;
    private boolean cardShown;
    private boolean bubbleShown;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            doTick();
            handler.postDelayed(this, PlaybackState.hasTrack() ? 120 : 900);
        }
    };

    private final BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            launchAodOnScreenOff();
        }
    };

    public static void ensureStarted(Context ctx) {
        try {
            Intent i = new Intent(ctx, LyricsService.class).setAction(ACTION_START);
            ctx.startForegroundService(i);
        } catch (Throwable ignored) {}
    }

    public static void toggleOverlay(Context ctx, boolean on) {
        try {
            Intent i = new Intent(ctx, LyricsService.class).setAction(ACTION_TOGGLE_OVERLAY);
            i.putExtra(EXTRA_OVERLAY_ON, on);
            ctx.startForegroundService(i);
        } catch (Throwable ignored) {}
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannels();
        goForeground(buildNotification());
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOffReceiver, filter);
            }
        } catch (Throwable ignored) {}
        handler.post(tick);
        try { com.glowlyrics.app.lyrics.LibraryDownloader.scheduleTriggered(this); } catch (Throwable ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            hideOverlay();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_PREV.equals(action)) transport(c -> c.getTransportControls().skipToPrevious());
        else if (ACTION_NEXT.equals(action)) transport(c -> c.getTransportControls().skipToNext());
        else if (ACTION_PLAYPAUSE.equals(action)) {
            transport(c -> {
                if (PlaybackState.isPlaying()) c.getTransportControls().pause();
                else c.getTransportControls().play();
            });
            handler.postDelayed(this::refreshNotification, 250);
        } else if (ACTION_TOGGLE_OVERLAY.equals(action)) {
            boolean on = intent != null && intent.getBooleanExtra(EXTRA_OVERLAY_ON, false);
            com.glowlyrics.app.Settings.setOverlayEnabled(on);
            if (on) showOverlayIfNeeded(); else hideOverlay();
            requestBubbleTileRefresh();
        } else {
            // ACTION_START
            if (com.glowlyrics.app.Settings.overlayEnabled()) showOverlayIfNeeded();
            refreshNotification();
        }
        return START_STICKY;
    }

    private interface CtrlOp { void run(MediaController c); }
    private void transport(CtrlOp op) {
        try {
            MediaController c = PlaybackState.controller;
            if (c != null) op.run(c);
        } catch (Throwable ignored) {}
    }

    private void goForeground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            try { startForeground(NOTIF_ID, n); } catch (Throwable ignored) {}
        }
    }

    private void createChannels() {
        if (nm == null || Build.VERSION.SDK_INT < 26) return;
        NotificationChannel main = new NotificationChannel(CH_MAIN, "Lyric notification", NotificationManager.IMPORTANCE_LOW);
        main.setDescription("Shows the current lyric line while music plays");
        main.setShowBadge(false);
        nm.createNotificationChannel(main);
        NotificationChannel aod = new NotificationChannel(CH_AOD, "Lock-screen lyrics alerts", NotificationManager.IMPORTANCE_HIGH);
        aod.setDescription("Opens the full-screen lyric view when the screen turns off");
        aod.setShowBadge(false);
        nm.createNotificationChannel(aod);
    }

    // ---------------- tick ----------------

    private void updateOverlayHint() {
        if (overlayLyric == null) return;
        String src = PlaybackState.lyricsSource == null ? "" : PlaybackState.lyricsSource;
        String h;
        if (!PlaybackState.hasTrack()) h = "Play music to see lyrics glow";
        else if ("loading".equals(src)) h = "Finding lyrics\u2026";
        else if ("not found".equals(src)) h = "No lyrics found for this song";
        else if ("skipped".equals(src)) h = "No lyrics shown for this track";
        else if (src.startsWith("no internet")) h = "No internet \u2014 will retry";
        else h = "Play music to see lyrics glow";
        overlayLyric.setEmptyHint(h);
    }

    private void doTick() {
        try {
            Track track = PlaybackState.track;
            boolean playing = PlaybackState.isPlaying();
            long pos = PlaybackState.positionMs();

            String trackKey = track == null ? "" : track.key();
            if (!trackKey.equals(lastTrackKey)) {
                lastTrackKey = trackKey;
                lastLineIdx = -2;
                if (track != null) {
                    com.glowlyrics.app.Settings.setLastTrack(track.title, track.artist);
                    if (overlayLyric != null) {
                        overlayLyric.setColors(com.glowlyrics.app.Settings.resolveColors(track.artwork));
                        overlayLyric.setLines(PlaybackState.lines);
                    }
                    if (overlayTitle != null) overlayTitle.setText(track.title);
                    refreshBubbleArt();
                }
                refreshNotification();
                LyricsWidgetProvider.updateAll(this);
            }

            if (PlaybackState.lyricsKey != null && !PlaybackState.lyricsKey.isEmpty()
                    && overlayLyric != null) {
                // lines may have just arrived without a track change
                if (overlayLyricTagMismatch()) overlayLyric.setLines(PlaybackState.lines);
            }

            if (overlayLyric != null
                    && (PlaybackState.lines == null || PlaybackState.lines.isEmpty())) {
                updateOverlayHint();
            }
            int idx = PlaybackState.currentLineIndex(pos);
            if (overlayLyric != null) {
                overlayLyric.setPositionMs(pos);
                overlayLyric.setPlaying(playing);
            }
            if (idx != lastLineIdx) {
                lastLineIdx = idx;
                LyricLine cur = PlaybackState.lineAt(idx);
                LyricLine nxt = PlaybackState.lineAt(idx + 1);
                com.glowlyrics.app.Settings.setLastLines(
                        cur == null ? "" : cur.text, nxt == null ? "" : nxt.text);
                refreshNotification();
                LyricsWidgetProvider.updateAll(this);
            }
            if (playing != lastPlaying) {
                lastPlaying = playing;
                refreshNotification();
            }
        } catch (Throwable ignored) {}
    }

    private String overlaySeenLyricsKey = "";
    private boolean overlayLyricTagMismatch() {
        String k = PlaybackState.lyricsKey == null ? "" : PlaybackState.lyricsKey;
        if (!k.equals(overlaySeenLyricsKey)) {
            overlaySeenLyricsKey = k;
            return true;
        }
        return false;
    }

    // ---------------- notification ----------------

    private PendingIntent aodPendingIntent() {
        Intent i = new Intent(this, AodActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 77, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent servicePendingIntent(String action) {
        Intent i = new Intent(this, LyricsService.class).setAction(action);
        return PendingIntent.getService(this, action.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildNotification() {
        Track track = PlaybackState.track;
        String title;
        String line;
        String next;
        if (track != null && track.title != null && !track.title.isEmpty()) {
            title = track.title;
        } else {
            title = com.glowlyrics.app.Settings.lastTitle();
            if (title == null || title.isEmpty()) title = "LyricsGlow";
        }
        int idx = PlaybackState.currentLineIndex(PlaybackState.positionMs());
        LyricLine cur = PlaybackState.lineAt(idx);
        LyricLine nxt = PlaybackState.lineAt(idx + 1);
        line = cur != null && cur.text != null && !cur.text.trim().isEmpty() ? cur.text
                : com.glowlyrics.app.Settings.lastLine();
        next = nxt != null ? nxt.text : com.glowlyrics.app.Settings.lastNextLine();
        if (line == null || line.isEmpty()) line = "Waiting for music…";
        String big = line + (next != null && !next.isEmpty() ? "\n" + next : "");

        Notification.Builder b = new Notification.Builder(this, CH_MAIN);
        b.setSmallIcon(R.drawable.ic_stat_note);
        b.setContentTitle(title);
        b.setContentText(line);
        b.setContentIntent(aodPendingIntent());
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        b.setShowWhen(false);
        b.setVisibility(Notification.VISIBILITY_PUBLIC);
        b.setStyle(new Notification.BigTextStyle().bigText(big));
        b.addAction(new Notification.Action(R.drawable.ic_prev, "Previous", servicePendingIntent(ACTION_PREV)));
        b.addAction(new Notification.Action(
                PlaybackState.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play,
                PlaybackState.isPlaying() ? "Pause" : "Play", servicePendingIntent(ACTION_PLAYPAUSE)));
        b.addAction(new Notification.Action(R.drawable.ic_next, "Next", servicePendingIntent(ACTION_NEXT)));
        return b.build();
    }

    private void refreshNotification() {
        try {
            if (nm != null && com.glowlyrics.app.Settings.notifEnabled()) {
                nm.notify(NOTIF_ID, buildNotification());
            } else if (nm != null) {
                // FGS notification cannot be fully hidden, keep it minimal
                nm.notify(NOTIF_ID, buildNotification());
            }
        } catch (Throwable ignored) {}
    }

    // ---------------- screen-off -> AOD ----------------

    private void launchAodOnScreenOff() {
        try {
            if (!com.glowlyrics.app.Settings.aodEnabled()) return;
            if (!PlaybackState.hasTrack()) return;
            List<LyricLine> lines = PlaybackState.lines;
            if (lines == null || lines.isEmpty()) return;
            if (!PlaybackState.isPlaying()) return;

            boolean canFsi = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent();
            if (canFsi) {
                Track track = PlaybackState.track;
                int idx = PlaybackState.currentLineIndex(PlaybackState.positionMs());
                LyricLine cur = PlaybackState.lineAt(idx);
                Notification.Builder b = new Notification.Builder(this, CH_AOD);
                b.setSmallIcon(R.drawable.ic_stat_note);
                b.setContentTitle(track != null ? track.title : "LyricsGlow");
                b.setContentText(cur != null && cur.text != null ? cur.text : "♪");
                b.setFullScreenIntent(aodPendingIntent(), true);
                b.setAutoCancel(true);
                b.setVisibility(Notification.VISIBILITY_PUBLIC);
                nm.notify(FSI_ID, b.build());
            } else {
                Intent i = new Intent(this, AodActivity.class);
                i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(i);
            }
        } catch (Throwable ignored) {}
    }

    // ---------------- floating overlay ----------------

    private void showOverlayIfNeeded() {
        if (!com.glowlyrics.app.Settings.overlayEnabled()) return;
        if (!Settings.canDrawOverlays(this)) return;
        try {
            if (overlayCard == null) buildOverlayViews();
            if (!cardShown && !bubbleShown) {
                wm.addView(overlayCard, cardParams);
                cardShown = true;
            }
        } catch (Throwable ignored) {}
    }

    public void hideOverlay() {
        try {
            if (cardShown && overlayCard != null) { wm.removeView(overlayCard); cardShown = false; }
            if (bubbleShown && overlayBubble != null) { wm.removeView(overlayBubble); bubbleShown = false; }
        } catch (Throwable ignored) {}
    }

    private void buildOverlayViews() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int savedW = com.glowlyrics.app.Settings.get().getInt("overlayW", 0);
        int cardW = savedW > 0 ? savedW : Math.round(screenW * 0.88f);

        overlayCard = new FrameLayout(this);
        int[] colors = com.glowlyrics.app.Settings.resolveColors(
                PlaybackState.track == null ? null : PlaybackState.track.artwork);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setCornerRadius(dp(20));
        cardBg.setColor(Color.argb(208, 14, 14, 22));
        cardBg.setStroke(Math.max(1, Math.round(dp(1.2f))), Color.argb(70, 255, 255, 255));
        overlayCard.setBackground(cardBg);
        overlayCard.setPadding(Math.round(dp(14)), Math.round(dp(10)), Math.round(dp(14)), Math.round(dp(12)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        overlayTitle = new TextView(this);
        Track t = PlaybackState.track;
        overlayTitle.setText(t != null && t.title != null ? t.title : "LyricsGlow");
        overlayTitle.setTextColor(Color.WHITE);
        overlayTitle.setTextSize(12);
        overlayTitle.setTypeface(overlayTitle.getTypeface(), android.graphics.Typeface.BOLD);
        overlayTitle.setSingleLine(true);
        overlayTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(overlayTitle, titleLp);
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.argb(200, 255, 255, 255));
        close.setTextSize(13);
        close.setPadding(Math.round(dp(8)), Math.round(dp(2)), Math.round(dp(2)), Math.round(dp(2)));
        close.setOnClickListener(v -> {
            com.glowlyrics.app.Settings.setOverlayEnabled(false);
            hideOverlay();
            requestBubbleTileRefresh();
        });
        header.addView(close);
        col.addView(header);

        overlayLyric = new LyricView(this);
        overlayLyric.setMode(LyricView.MODE_COMPACT);
        overlayLyric.setColors(colors);
        overlayLyric.setLines(PlaybackState.lines);
        overlayLyric.setBoundToPlayback(true);
        overlayLyric.setEmptyHint("Play music to see lyrics glow");
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lyricLp.topMargin = Math.round(dp(2));
        col.addView(overlayLyric, lyricLp);
        overlayCard.addView(col);
        TextView grip = new TextView(this);
        grip.setText("⤢");
        grip.setTextColor(Color.argb(170, 255, 255, 255));
        grip.setTextSize(13);
        grip.setGravity(Gravity.CENTER);
        grip.setPadding(Math.round(dp(6)), Math.round(dp(4)), Math.round(dp(6)), Math.round(dp(4)));
        FrameLayout.LayoutParams gripLp = new FrameLayout.LayoutParams(
                Math.round(dp(30)), Math.round(dp(30)));
        gripLp.gravity = Gravity.BOTTOM | Gravity.END;
        gripLp.setMargins(0, 0, Math.round(dp(2)), Math.round(dp(2)));
        grip.setOnTouchListener(new ResizeTouch(overlayCard, cardParams));
        overlayCard.addView(grip, gripLp);

        int x = com.glowlyrics.app.Settings.get().getInt("overlayX", Math.round(dp(18)));
        int y = com.glowlyrics.app.Settings.get().getInt("overlayY", Math.round(dp(150)));
        int savedH = com.glowlyrics.app.Settings.get().getInt("overlayH", 0);
        cardParams = baseParams(cardW, savedH > 0 ? savedH : ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.x = x;
        cardParams.y = y;
        overlayCard.setOnTouchListener(new DragTouch(overlayCard, cardParams, true));

        // bubble (minimized): round album art, snaps to the screen edge
        overlayBubble = new FrameLayout(this);
        GradientDrawable bubBg = new GradientDrawable();
        bubBg.setShape(GradientDrawable.OVAL);
        bubBg.setColors(new int[]{0xFF2A2A32, 0xFF17171C});
        overlayBubble.setBackground(bubBg);
        bubbleArt = new ImageView(this);
        bubbleArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bubbleArt.setClipToOutline(true);
        bubbleArt.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        overlayBubble.addView(bubbleArt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bubbleNote = new TextView(this);
        bubbleNote.setText("♪");
        bubbleNote.setTextColor(Color.WHITE);
        bubbleNote.setTextSize(22);
        bubbleNote.setTypeface(bubbleNote.getTypeface(), android.graphics.Typeface.BOLD);
        bubbleNote.setGravity(Gravity.CENTER);
        overlayBubble.addView(bubbleNote, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshBubbleArt();
        int bx = com.glowlyrics.app.Settings.get().getInt("bubbleX", Math.round(dp(16)));
        int by = com.glowlyrics.app.Settings.get().getInt("bubbleY", Math.round(dp(220)));
        bubbleParams = baseParams(Math.round(dp(54)), Math.round(dp(54)));
        bubbleParams.x = bx;
        bubbleParams.y = by;
        overlayBubble.setOnTouchListener(new DragTouch(overlayBubble, bubbleParams, false));
    }

    private void refreshBubbleArt() {
        try {
            if (bubbleArt == null) return;
            Track t = PlaybackState.track;
            android.graphics.Bitmap art = t == null ? null : t.artwork;
            if (art != null) {
                bubbleArt.setImageBitmap(com.glowlyrics.app.util.Artwork.scaled(art, 180));
                bubbleArt.setVisibility(View.VISIBLE);
                if (bubbleNote != null) bubbleNote.setVisibility(View.GONE);
            } else {
                bubbleArt.setVisibility(View.GONE);
                if (bubbleNote != null) bubbleNote.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {}
    }

    /** Animate the bubble to the nearest screen edge, then persist. */
    private void snapBubbleToEdge() {
        try {
            if (bubbleParams == null || overlayBubble == null) return;
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int bw = bubbleParams.width;
            int center = bubbleParams.x + bw / 2;
            final int target = center < screenW / 2 ? 0 : Math.max(0, screenW - bw);
            final int startX = bubbleParams.x;
            if (startX == target) return;
            ValueAnimator anim = ValueAnimator.ofInt(startX, target);
            anim.setDuration(180);
            anim.setInterpolator(new android.view.animation.DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                bubbleParams.x = (Integer) a.getAnimatedValue();
                try { wm.updateViewLayout(overlayBubble, bubbleParams); } catch (Throwable ignored) {}
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    com.glowlyrics.app.Settings.get().edit()
                            .putInt("bubbleX", target).putInt("bubbleY", bubbleParams.y).apply();
                }
            });
            anim.start();
        } catch (Throwable ignored) {}
    }

    private WindowManager.LayoutParams baseParams(int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    private void minimizeToBubble() {
        try {
            if (cardShown) { wm.removeView(overlayCard); cardShown = false; }
            if (overlayBubble == null) buildOverlayViews();
            if (!bubbleShown) { wm.addView(overlayBubble, bubbleParams); bubbleShown = true; }
        } catch (Throwable ignored) {}
    }

    private void expandFromBubble() {
        try {
            if (bubbleShown) { wm.removeView(overlayBubble); bubbleShown = false; }
            if (overlayCard == null) buildOverlayViews();
            if (!cardShown) { wm.addView(overlayCard, cardParams); cardShown = true; }
        } catch (Throwable ignored) {}
    }

    private void openAodFromOverlay() {
        try {
            Intent i = new Intent(this, AodActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void requestBubbleTileRefresh() {
        try {
            android.service.quicksettings.TileService.requestListeningState(
                    this, new ComponentName(this, BubbleTile.class));
        } catch (Throwable ignored) {}
    }

    private class ResizeTouch implements View.OnTouchListener {
        private final View view;
        private final WindowManager.LayoutParams lp;
        private float downX, downY;
        private int startW, startH;

        ResizeTouch(View view, WindowManager.LayoutParams lp) {
            this.view = view;
            this.lp = lp;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startW = lp.width;
                    startH = lp.height;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int screenW = getResources().getDisplayMetrics().widthPixels;
                    int sw = startW == ViewGroup.LayoutParams.WRAP_CONTENT
                            ? Math.round(screenW * 0.88f) : startW;
                    int sh = startH == ViewGroup.LayoutParams.WRAP_CONTENT
                            ? Math.round(dp(190)) : startH;
                    int nw = Math.max(Math.round(dp(230)),
                            Math.min(Math.round(screenW * 0.98f), sw + Math.round(e.getRawX() - downX)));
                    int nh = Math.max(Math.round(dp(130)),
                            Math.min(Math.round(dp(360)), sh + Math.round(e.getRawY() - downY)));
                    if (nw != lp.width || nh != lp.height) {
                        lp.width = nw;
                        lp.height = nh;
                        try { wm.updateViewLayout(view, lp); } catch (Throwable ignored) {}
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    com.glowlyrics.app.Settings.get().edit()
                            .putInt("overlayW", lp.width).putInt("overlayH", lp.height)
                            .putInt("overlayX", lp.x).putInt("overlayY", lp.y).apply();
                    return true;
                default:
                    return true;
            }
        }
    }

    private class DragTouch implements View.OnTouchListener {
        private final View view;
        private final WindowManager.LayoutParams lp;
        private final boolean isCard;
        private float downX, downY;
        private int startX, startY;
        private boolean moved;
        private boolean longFired;
        private final Runnable longPress;

        DragTouch(View view, WindowManager.LayoutParams lp, boolean isCard) {
            this.view = view;
            this.lp = lp;
            this.isCard = isCard;
            this.longPress = () -> {
                if (isCard && !moved) {
                    longFired = true;
                    openAodFromOverlay();
                }
            };
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    moved = false;
                    longFired = false;
                    handler.removeCallbacks(longPress);
                    if (isCard) handler.postDelayed(longPress, 600);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                        moved = true;
                        handler.removeCallbacks(longPress);
                    }
                    if (moved) {
                        lp.x = startX + Math.round(dx);
                        lp.y = startY + Math.round(dy);
                        try { wm.updateViewLayout(view, lp); } catch (Throwable ignored) {}
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPress);
                    if (!moved && !longFired) {
                        if (isCard) minimizeToBubble(); else expandFromBubble();
                    }
                    if (isCard) {
                        com.glowlyrics.app.Settings.get().edit()
                                .putInt("overlayX", lp.x).putInt("overlayY", lp.y).apply();
                    } else if (moved) {
                        snapBubbleToEdge();
                    } else {
                        com.glowlyrics.app.Settings.get().edit()
                                .putInt("bubbleX", lp.x).putInt("bubbleY", lp.y).apply();
                    }
                    return true;
                default:
                    return true;
            }
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        try { unregisterReceiver(screenOffReceiver); } catch (Throwable ignored) {}
        hideOverlay();
        VisualizerEngine.get().stop();
        engineStarted = false;
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
