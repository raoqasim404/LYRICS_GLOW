package com.glowlyrics.app.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.media.session.MediaController;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.glowlyrics.app.R;
import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.player.PlaybackState;
import com.glowlyrics.app.service.LyricsService;
import com.glowlyrics.app.util.Artwork;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen lock-screen / always-on lyric view.
 * Tap a different line to jump there; tap the current line (or the ✕) to close.
 */
public class AodActivity extends Activity implements PlaybackState.Listener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View shiftRoot;
    private ArtBackgroundView artBg;
    private LinearLayout miniRow;
    private ImageView miniArt;
    private TextView miniTitle, miniArtist;
    private boolean lastMiniShow;
    private boolean controlsOverride;
    private static final int[] NEUTRAL_BG = {0xFF262019, 0xFF17171A, 0xFF1C2026};
    private long aodShownAt;
    private long pausedSinceMs;
    private boolean dimmedNow;
    private ImageView photoView;
    private TextView clockView;
    private TextView dateView;
    private TextView weatherView;
    private TextView titleView;
    private TextView artistView;
    private TextView posView;
    private SeekBar seekBar;
    private ImageButton playButton;
    private LyricView lyricView;
    private View seekBlock;
    private View controlsBlock;
    private ImageView albumThumb;
    private FrameLayout albumWrap;
    private AnalogClockView analogView;

    private boolean scrubbing;
    private boolean engineTried;
    private String lastBgKey = "";
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());
    private long lastClockSecond = -1;

    // Frame-synced UI tick: runs at the display refresh rate while resumed,
    // and not at all while paused - no 100ms polling, no wasted redraws.
    private final Choreographer choreographer = Choreographer.getInstance();
    private boolean uiFramePosted;
    private int uiFrameCount;
    private final Choreographer.FrameCallback uiFrame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            uiFramePosted = false;
            tickUi();
            if (isResumedFlag) postUiFrame();
        }
    };
    private boolean isResumedFlag;
    private void postUiFrame() {
        if (!uiFramePosted) {
            uiFramePosted = true;
            choreographer.postFrameCallback(uiFrame);
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);

        Window win = getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            win.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        applyBrightness(-1f);

        buildUi();
        boolean wantDemo = getIntent() != null && getIntent().getBooleanExtra("demo", false);
        boolean realUsable = PlaybackState.hasTrack()
                && PlaybackState.lines != null && !PlaybackState.lines.isEmpty();
        if (wantDemo && !realUsable) {
            lyricView.setDemo(true);
            titleView.setText("Demo song");
            artistView.setText("Preview — press play in any music app");
        } else {
            lyricView.setDemo(false);
            onTrackChanged(PlaybackState.track);
            lyricView.setLines(PlaybackState.lines);
        }
        maybeFetchWeather();
    }

    private void applyBrightness(float override) {
        float bright = override >= 0 ? override : Settings.brightness();
        if (override < 0 && Settings.batterySaver()) bright = Math.min(bright, 0.35f);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = Settings.brightnessAuto() && override < 0
                ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                : Math.max(0.03f, Math.min(1f, bright));
        getWindow().setAttributes(lp);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            aodShownAt = SystemClock.elapsedRealtime();
            if (dimmedNow) {
                applyBrightness(-1f);
                dimmedNow = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private final Runnable hideControlsRun = () -> {
        controlsOverride = false;
        if (!Settings.controlsVisible()) {
            if (seekBlock != null) seekBlock.setVisibility(View.GONE);
            if (controlsBlock != null) controlsBlock.setVisibility(View.GONE);
        }
    };

    private void toggleControlsFromTap() {
        boolean shown = seekBlock != null && seekBlock.getVisibility() == View.VISIBLE;
        if (shown && controlsOverride) {
            handler.removeCallbacks(hideControlsRun);
            hideControlsRun.run();
        } else if (seekBlock != null && controlsBlock != null) {
            seekBlock.setVisibility(View.VISIBLE);
            controlsBlock.setVisibility(View.VISIBLE);
            controlsOverride = true;
            handler.removeCallbacks(hideControlsRun);
            handler.postDelayed(hideControlsRun, 3000);
        }
    }

    private void applyMiniState() {
        if (miniRow == null || lyricView == null) return;
        boolean show = !lyricView.isDemo() && PlaybackState.hasTrack()
                && PlaybackState.lines != null && !PlaybackState.lines.isEmpty();
        if (show == lastMiniShow) return;
        lastMiniShow = show;
        miniRow.setVisibility(show ? View.VISIBLE : View.GONE);
        int bottomVis = show ? View.GONE : View.VISIBLE;
        if (titleView != null) titleView.setVisibility(bottomVis);
        if (artistView != null) artistView.setVisibility(bottomVis);
        if (show) {
            if (albumWrap != null) albumWrap.setVisibility(View.GONE);
            // opening beat: the cover glides in large and settles into the corner
            if (miniArt != null) {
                miniArt.setPivotX(miniArt.getWidth() / 2f);
                miniArt.setPivotY(miniArt.getHeight() / 2f);
                miniArt.animate().cancel();
                miniArt.setScaleX(2.4f);
                miniArt.setScaleY(2.4f);
                miniArt.setAlpha(0f);
                miniArt.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(550).start();
            }
            if (miniRow != null) {
                miniRow.animate().cancel();
                miniRow.setAlpha(0f);
                miniRow.animate().alpha(1f).setDuration(450).start();
            }
        } else {
            updateBackground(PlaybackState.track);
        }
    }

    /** Long-press a line: render it as a clean share card. */
    private void shareLine(String text) {
        if (lyricView != null && lyricView.isDemo()) {
            Toast.makeText(this, "Play a real song to share its lines", Toast.LENGTH_SHORT).show();
            return;
        }
        Bitmap bmp = buildShareCard(PlaybackState.track, text);
        if (bmp == null) {
            shareText(text);
            return;
        }
        shareBitmap(bmp, text);
    }

    private void shareText(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, "“" + text + "”");
        try { startActivity(Intent.createChooser(i, "Share lyric")); } catch (Throwable ignored) {}
    }

    private Bitmap buildShareCard(Track track, String lineText) {
        try {
            int W = 1200, H = 1500;
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(0xFF000000);
            Bitmap art = track == null ? null : track.artwork;
            if (art != null) {
                Bitmap blurred = Artwork.blurred(art);
                if (blurred != null) {
                    float scale = Math.max((float) W / blurred.getWidth(), (float) H / blurred.getHeight());
                    int sw = Math.round(blurred.getWidth() * scale);
                    int sh = Math.round(blurred.getHeight() * scale);
                    Rect dst = new Rect((W - sw) / 2, (H - sh) / 2, (W + sw) / 2, (H + sh) / 2);
                    c.drawBitmap(blurred, null, dst, null);
                }
                c.drawColor(0xA6000000);
            }
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Settings.calmTypeface(LyricView.isArabicScript(lineText)));
            tp.setColor(0xFFF5F3EE);
            tp.setTextSize(58);
            int margin = 140;
            StaticLayout layout = new StaticLayout(lineText, tp, W - margin * 2,
                    Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false);
            float y = (H - layout.getHeight()) / 2f - 40;
            c.save();
            c.translate(margin, y);
            layout.draw(c);
            c.restore();
            if (Settings.translateEnabled()) {
                String tr = com.glowlyrics.app.util.Translator.get(lineText);
                if (tr != null) {
                    tp.setTextSize(36);
                    tp.setColor(0x99FFFFFF);
                    tp.setTypeface(Settings.calmTypeface(LyricView.isArabicScript(tr)));
                    StaticLayout tl = new StaticLayout(tr, tp, W - margin * 2,
                            Layout.Alignment.ALIGN_CENTER, 1.2f, 0f, false);
                    c.save();
                    c.translate(margin, y + layout.getHeight() + 36);
                    tl.draw(c);
                    c.restore();
                }
            }
            tp.setTextSize(30);
            tp.setColor(0x80FFFFFF);
            tp.setTypeface(Settings.calmTypeface(false));
            String footer = "LyricsGlow";
            float tw = tp.measureText(footer);
            c.drawText(footer, (W - tw) / 2f, H - 90, tp);
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void shareBitmap(Bitmap bmp, String text) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, "lyricsglow_share.png");
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LyricsGlow");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                    if (os != null) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                        os.close();
                    }
                    values.clear();
                    values.put(MediaStore.Images.Media.IS_PENDING, 0);
                    getContentResolver().update(uri, values, null, null);
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("image/png");
                    i.putExtra(Intent.EXTRA_STREAM, uri);
                    i.putExtra(Intent.EXTRA_TEXT, "“" + text + "”");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(i, "Share lyric"));
                    return;
                }
            }
        } catch (Throwable ignored) {}
        shareText(text);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        artBg = new ArtBackgroundView(this);
        root.addView(artBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        shiftRoot = content;
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 26), Ui.dp(this, 20), Ui.dp(this, 18));

        // top bar: clock / photo / weather / close
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        photoView = new ImageView(this);
        photoView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoView.setVisibility(View.GONE);
        LinearLayout.LayoutParams photoLp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
        photoLp.rightMargin = Ui.dp(this, 10);
        top.addView(photoView, photoLp);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockView = Ui.text(this, "", 28, Color.WHITE, true);
        dateView = Ui.text(this, "", 12, 0xFFB8B8C8);
        clockCol.addView(clockView);
        clockCol.addView(dateView);
        top.addView(clockCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        weatherView = Ui.text(this, "", 13, 0xFFB8B8C8);
        weatherView.setVisibility(View.GONE);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.rightMargin = Ui.dp(this, 12);
        top.addView(weatherView, wlp);

        TextView close = Ui.text(this, "✕", 18, 0xFFB8B8C8, true);
        close.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        close.setClickable(true);
        close.setOnClickListener(v -> finish());
        analogView = new AnalogClockView(this);
        analogView.setVisibility(View.GONE);
        LinearLayout.LayoutParams analogLp = new LinearLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 54));
        analogLp.rightMargin = Ui.dp(this, 10);
        top.addView(analogView, analogLp);
        top.addView(close);
        content.addView(top);

        // compact now-playing header (appears once lyrics start)
        miniRow = new LinearLayout(this);
        miniRow.setOrientation(LinearLayout.HORIZONTAL);
        miniRow.setGravity(Gravity.CENTER_VERTICAL);
        miniRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        miniLp.topMargin = Ui.dp(this, 12);
        miniArt = new ImageView(this);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArt.setClipToOutline(true);
        miniArt.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(AodActivity.this, 9));
            }
        });
        miniRow.addView(miniArt, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        LinearLayout miniCol = new LinearLayout(this);
        miniCol.setOrientation(LinearLayout.VERTICAL);
        miniTitle = Ui.text(this, "", 13, 0xFFF5F3EE, true);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniArtist = Ui.text(this, "", 11, 0x99F5F3EE);
        miniArtist.setSingleLine(true);
        miniArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniCol.addView(miniTitle);
        miniCol.addView(miniArtist);
        LinearLayout.LayoutParams miniColLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        miniColLp.leftMargin = Ui.dp(this, 10);
        miniRow.addView(miniCol, miniColLp);
        miniRow.setLayoutParams(miniLp);
        content.addView(miniRow);

        // lyrics (middle, weighted)
        lyricView = new LyricView(this);
        lyricView.setMode(LyricView.MODE_FULL);
        lyricView.setShowVisualizer(true);
        lyricView.setTapEnabled(Settings.tapSeek());
        lyricView.setOnLineTapListener((index, startMs) -> {
            if (lyricView.isDemo()) return;
            int cur = PlaybackState.currentLineIndex(PlaybackState.positionMs());
            if (index == cur) {
                finish();
            } else if (Settings.tapSeek()) {
                PlaybackState.seekTo(startMs);
            }
        });
        lyricView.setOnSwipeListener(dir -> {
            if (!lyricView.isDemo()) transport(dir > 0 ? "next" : "prev");
        });
        lyricView.setOnLineLongPressListener((index, startMs, text) -> shareLine(text));
        lyricView.setBoundToPlayback(true);
        lyricView.setOnEmptyTapListener(() -> {
            if ("not found".equals(PlaybackState.lyricsSource)) openLyricsPicker();
            else toggleControlsFromTap();
        });
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        content.addView(lyricView, lyricLp);

        // bottom: title + seek + controls
        titleView = Ui.text(this, "", 16, 0xFFF5F3EE, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        albumThumb = new ImageView(this);
        albumThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        albumThumb.setVisibility(View.GONE);
        albumWrap = new FrameLayout(this);
        albumWrap.setVisibility(View.GONE);
        LinearLayout.LayoutParams awLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        awLp.setMargins(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        albumWrap.setLayoutParams(awLp);
        FrameLayout.LayoutParams atLp = new FrameLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84));
        atLp.gravity = Gravity.CENTER;
        albumWrap.addView(albumThumb, atLp);
        content.addView(albumWrap);
        content.addView(titleView);

        artistView = Ui.text(this, "", 12, 0xFF9A9AB0);
        artistView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        artLp.topMargin = Ui.dp(this, 2);
        content.addView(artistView, artLp);

        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = Ui.dp(this, 10);
        posView = Ui.text(this, "0:00", 11, 0xFF9A9AB0);
        seekRow.addView(posView);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar sb) { scrubbing = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                scrubbing = false;
                if (!lyricView.isDemo() && PlaybackState.track != null && PlaybackState.track.durationMs > 0) {
                    long target = (long) sb.getProgress() * PlaybackState.track.durationMs / 1000;
                    PlaybackState.seekTo(target);
                }
            }
        });
        seekRow.addView(seekBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView durView = Ui.text(this, "", 11, 0xFF9A9AB0);
        durView.setTag("dur");
        seekRow.addView(durView);
        seekBlock = seekRow;
        content.addView(seekRow, srLp);
        this.durViewRef = durView;

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        int btnPad = Ui.dp(this, 14);
        ImageButton prev = controlButton(R.drawable.ic_prev, btnPad);
        prev.setOnClickListener(v -> transport("prev"));
        playButton = controlButton(R.drawable.ic_play, btnPad + Ui.dp(this, 6));
        playButton.setOnClickListener(v -> transport("playpause"));
        ImageButton next = controlButton(R.drawable.ic_next, btnPad);
        next.setOnClickListener(v -> transport("next"));
        controls.addView(prev);
        controls.addView(playButton);
        controls.addView(next);
        LinearLayout.LayoutParams ctrlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlLp.topMargin = Ui.dp(this, 4);
        controls.setLayoutParams(ctrlLp);
        controlsBlock = controls;
        content.addView(controls);

        root.addView(content);
        setContentView(root);
    }

    private TextView durViewRef;

    private ImageButton controlButton(int resId, int pad) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setBackgroundColor(Color.TRANSPARENT);
        int sz = Ui.dp(this, 30) + pad;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.leftMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, 10);
        b.setLayoutParams(lp);
        Ui.pressEffect(b);
        return b;
    }

    private void transport(String what) {
        try {
            if (lyricView.isDemo()) {
                lyricView.setPlaying(!lyricView.isPlayingNow());
                updatePlayIcon();
                return;
            }
            MediaController c = PlaybackState.controller;
            if (c == null) return;
            if ("prev".equals(what)) c.getTransportControls().skipToPrevious();
            else if ("next".equals(what)) c.getTransportControls().skipToNext();
            else if (PlaybackState.isPlaying()) c.getTransportControls().pause();
            else c.getTransportControls().play();
            handler.postDelayed(this::updatePlayIcon, 200);
        } catch (Throwable ignored) {}
    }

    private void updateEmptyHint() {
        if (lyricView == null || lyricView.isDemo()) return;
        String src = PlaybackState.lyricsSource == null ? "" : PlaybackState.lyricsSource;
        String h;
        if (!PlaybackState.hasTrack()) h = "Play music to see lyrics glow";
        else if ("loading".equals(src)) h = "Finding lyrics\u2026";
        else if ("not found".equals(src)) h = "No lyrics found for this song \u2014 tap to pick a match";
        else if ("skipped".equals(src)) h = "No lyrics shown for this track";
        else if (src.startsWith("no internet")) h = "No internet \u2014 will retry when you're back online";
        else h = "Play music to see lyrics glow";
        lyricView.setEmptyHint(h);
    }

    private void openLyricsPicker() {
        try {
            android.content.Intent i = new android.content.Intent(this, MainActivity.class);
            i.putExtra("open_picker", true);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    @Override public void onTrackChanged(Track track) {
        if (track == null || lyricView == null) return;
        if (lyricView.isDemo()) return;
        titleView.setText(track.title);
        artistView.setText(track.artist);
        if (miniTitle != null) miniTitle.setText(track.title == null ? "" : track.title);
        if (miniArtist != null) miniArtist.setText(track.artist == null ? "" : track.artist);
        if (miniArt != null) {
            try {
                miniArt.setImageBitmap(track.artwork != null ? Artwork.scaled(track.artwork, 120) : null);
            } catch (Throwable ignored) {}
        }
        if (durViewRef != null) durViewRef.setText(Ui.formatMs(track.durationMs));
        lyricView.setColors(Settings.resolveColors(track.artwork));
        updateBackground(track);
        lyricView.setLines(PlaybackState.lines);
        updateEmptyHint();
        updatePlayIcon();
    }

    @Override public void onLyricsChanged(List<com.glowlyrics.app.model.LyricLine> lines) {
        if (lyricView == null || lyricView.isDemo()) return;
        lyricView.setLines(lines);
        updateEmptyHint();
    }

    @Override public void onPlaybackChanged() {
        updatePlayIcon();
    }

    private void updatePlayIcon() {
        if (playButton == null) return;
        boolean playing = lyricView != null && lyricView.isDemo()
                ? lyricView.isPlayingNow() : PlaybackState.isPlaying();
        playButton.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void updateBackground(Track track) {
        String key = (track == null ? "" : track.key()) + "|" + Settings.bgMode() + "|" + Settings.albumColors();
        if (key.equals(lastBgKey)) return;
        lastBgKey = key;
        int mode = Settings.bgMode();
        Bitmap art = track == null ? null : track.artwork;
        if (artBg != null) {
            if (mode == 2) {
                artBg.setVisibility(View.GONE);
            } else {
                artBg.setVisibility(View.VISIBLE);
                int[] cols;
                if (art != null) {
                    cols = Artwork.dominantColors(art, NEUTRAL_BG);
                } else {
                    cols = NEUTRAL_BG;
                }
                artBg.setColors(cols);
            }
        }
        // photo widget
        if (Settings.photoEnabled() && Settings.clockEnabled() != false) {
            // photo shows independently of the clock toggle
        }
        String path = Settings.photoEnabled() ? Settings.photoPath() : "";
        if (path != null && !path.isEmpty() && new File(path).exists()) {
            try {
                Bitmap bmp = BitmapFactory.decodeFile(path);
                if (bmp != null) {
                    photoView.setImageBitmap(Artwork.scaled(bmp, 220));
                    photoView.setVisibility(View.VISIBLE);
                }
            } catch (Throwable ignored) {}
        } else {
            photoView.setVisibility(View.GONE);
        }
        if (analogView != null) {
            analogView.setVisibility(Settings.analogClock() ? View.VISIBLE : View.GONE);
        }
        boolean showAlbum = Settings.albumCard() && art != null;
        if (albumThumb != null) {
            if (showAlbum) {
                albumThumb.setImageBitmap(Artwork.scaled(art, 300));
                albumThumb.setVisibility(View.VISIBLE);
                if (albumWrap != null) albumWrap.setVisibility(View.VISIBLE);
            } else {
                albumThumb.setVisibility(View.GONE);
                if (albumWrap != null) albumWrap.setVisibility(View.GONE);
            }
        }
        clockColVisibility();
    }

    private void clockColVisibility() {
        if (clockView != null) {
            int vis = Settings.clockEnabled() ? View.VISIBLE : View.GONE;
            clockView.setVisibility(vis);
            if (dateView != null) dateView.setVisibility(vis);
        }
    }

    private void tickUi() {
        if (lyricView == null) return;
        // clock (once per second)
        long sec = System.currentTimeMillis() / 1000;
        if (sec != lastClockSecond) {
            lastClockSecond = sec;
            Date now = new Date();
            if (clockView != null) clockView.setText(clockFmt.format(now));
            if (dateView != null) dateView.setText(dateFmt.format(now));
            if (analogView != null) analogView.invalidate();
            if (Settings.weatherEnabled() && weatherView != null) {
                String w = Settings.weatherText();
                weatherView.setText(w == null || w.isEmpty() ? "" : w);
                weatherView.setVisibility(w == null || w.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
        applyMiniState();
        // OLED pixel shift drifts the ENTIRE screen (clock, controls, lyrics)
        // a couple of dp over ~40s so no element burns in.
        if (shiftRoot != null && Settings.pixelShift()) {
            long nowMs = SystemClock.elapsedRealtime();
            float d = getResources().getDisplayMetrics().density;
            shiftRoot.setTranslationX((float) Math.sin(nowMs / 47000.0) * 2.5f * d);
            shiftRoot.setTranslationY((float) Math.cos(nowMs / 39000.0) * 2.5f * d);
        }
        if (!lyricView.isDemo()) {
            long pos = PlaybackState.positionMs();
            lyricView.setPositionMs(pos);
            lyricView.setPlaying(PlaybackState.isPlaying());
            Track t = PlaybackState.track;
            if (t != null && t.durationMs > 0 && ((uiFrameCount++ & 1) == 0)) {
                if (!scrubbing) seekBar.setProgress((int) (pos * 1000 / t.durationMs));
                posView.setText(Ui.formatMs(pos));
            }
        }

        if (artBg != null) artBg.setFrozen(!lyricView.isDemo() && !PlaybackState.isPlaying());

        // lock-screen care: dim after 30s idle; close if music stays paused 90s
        if (!lyricView.isDemo()) {
            long nowMs = SystemClock.elapsedRealtime();
            if (PlaybackState.isPlaying()) {
                pausedSinceMs = 0;
            } else {
                if (pausedSinceMs == 0) pausedSinceMs = nowMs;
                else if (nowMs - pausedSinceMs > 90_000) { finish(); return; }
            }
            if (!dimmedNow && !Settings.brightnessAuto() && aodShownAt > 0 && nowMs - aodShownAt > 30_000) {
                applyBrightness(0.22f);
                dimmedNow = true;
            }
        }
    }

    private void maybeFetchWeather() {
        if (!Settings.weatherEnabled()) return;
        long age = System.currentTimeMillis() - Settings.weatherTime();
        if (age < 20 * 60 * 1000 && !Settings.weatherText().isEmpty()) return;
        new Thread(this::fetchWeatherBlocking).start();
    }

    private void fetchWeatherBlocking() {
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location loc = null;
            if (lm != null) {
                try { loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER); } catch (Throwable ignored) {}
                if (loc == null) { try { loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER); } catch (Throwable ignored) {} }
                if (loc == null) { try { loc = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER); } catch (Throwable ignored) {} }
            }
            if (loc == null) return;
            String url = "https://api.open-meteo.com/v1/forecast?latitude=" + loc.getLatitude()
                    + "&longitude=" + loc.getLongitude() + "&current_weather=true&timezone=auto";
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "LyricsGlow/1.0 (Android)");
            if (conn.getResponseCode() != 200) return;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            JSONObject o = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
            JSONObject cur = o.getJSONObject("current_weather");
            double temp = cur.getDouble("temperature");
            int code = cur.getInt("weathercode");
            String label = weatherLabel(code);
            Settings.setWeather(Math.round(temp) + "° " + label);
        } catch (Throwable ignored) {}
    }

    private static String weatherLabel(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Overcast";
        if (code == 45 || code == 48) return "Foggy";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code >= 95) return "Thunderstorm";
        return "";
    }

    @Override protected void onResume() {
        super.onResume();
        PlaybackState.addListener(this);
        lyricView.setTapEnabled(Settings.tapSeek());
        aodShownAt = SystemClock.elapsedRealtime();
        pausedSinceMs = 0;
        if (dimmedNow) { applyBrightness(-1f); dimmedNow = false; }
        isResumedFlag = true;
        postUiFrame();
        handler.post(this::tickUi);
        if (!lyricView.isDemo()) onTrackChanged(PlaybackState.track);
        clockColVisibility();
        int cvis = Settings.controlsVisible() ? View.VISIBLE : View.GONE;
        if (seekBlock != null) seekBlock.setVisibility(cvis);
        if (controlsBlock != null) controlsBlock.setVisibility(cvis);
    }

    @Override protected void onPause() {
        isResumedFlag = false;
        choreographer.removeFrameCallback(uiFrame);
        uiFramePosted = false;
        PlaybackState.removeListener(this);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (LyricsService.instance == null) VisualizerEngine.get().stop();
        super.onDestroy();
    }

    /** Small analog clock face with sweeping second hand, for the AOD top bar. */
    private static class AnalogClockView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        AnalogClockView(android.content.Context c) { super(c); }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - 2;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(0xCCFFFFFF);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStrokeWidth(2f);
            for (int i = 0; i < 12; i++) {
                double a = Math.PI / 2 - i * (Math.PI / 6);
                float x1 = cx + (float) Math.cos(a) * (r - 4);
                float y1 = cy - (float) Math.sin(a) * (r - 4);
                float x2 = cx + (float) Math.cos(a) * (r - 9);
                float y2 = cy - (float) Math.sin(a) * (r - 9);
                canvas.drawLine(x1, y1, x2, y2, paint);
            }
            java.util.Calendar cal = java.util.Calendar.getInstance();
            float sec = cal.get(java.util.Calendar.SECOND) + cal.get(java.util.Calendar.MILLISECOND) / 1000f;
            float min = cal.get(java.util.Calendar.MINUTE) + sec / 60f;
            float hr = (cal.get(java.util.Calendar.HOUR) % 12) + min / 60f;
            drawHand(canvas, cx, cy, hr * 30f, r * 0.5f, 5f, 0xFFFFFFFF);
            drawHand(canvas, cx, cy, min * 6f, r * 0.72f, 3.5f, 0xFFFFFFFF);
            drawHand(canvas, cx, cy, sec * 6f, r * 0.82f, 1.8f, 0xFFFF5CA8);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, 3.5f, paint);
        }

        private void drawHand(android.graphics.Canvas canvas, float cx, float cy, float deg, float len, float width, int color) {
            double a = Math.toRadians(deg - 90);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeWidth(width);
            paint.setColor(color);
            canvas.drawLine(cx, cy, cx + (float) Math.cos(a) * len, cy + (float) Math.sin(a) * len, paint);
        }
    }
}
