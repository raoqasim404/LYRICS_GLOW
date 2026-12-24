package com.glowlyrics.app.ui;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.media.session.MediaController;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
    private ImageView bgArt;
    private View bgGradientView;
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

    private boolean scrubbing;
    private boolean engineTried;
    private String lastBgKey = "";
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());
    private long lastClockSecond = -1;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tickUi();
            handler.postDelayed(this, 100);
        }
    };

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
        WindowManager.LayoutParams lp = win.getAttributes();
        lp.screenBrightness = Math.max(0.03f, Math.min(1f, Settings.brightness()));
        win.setAttributes(lp);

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

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        bgArt = new ImageView(this);
        bgArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgArt.setVisibility(View.GONE);
        root.addView(bgArt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bgGradientView = new View(this);
        bgGradientView.setVisibility(View.GONE);
        root.addView(bgGradientView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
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
        top.addView(close);
        content.addView(top);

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
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        content.addView(lyricView, lyricLp);

        // bottom: title + seek + controls
        titleView = Ui.text(this, "", 16, Color.WHITE, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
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

    @Override public void onTrackChanged(Track track) {
        if (track == null || lyricView == null) return;
        if (lyricView.isDemo()) return;
        titleView.setText(track.title);
        artistView.setText(track.artist);
        if (durViewRef != null) durViewRef.setText(Ui.formatMs(track.durationMs));
        lyricView.setColors(Settings.resolveColors(track.artwork));
        updateBackground(track);
        lyricView.setLines(PlaybackState.lines);
        updatePlayIcon();
    }

    @Override public void onLyricsChanged(List<com.glowlyrics.app.model.LyricLine> lines) {
        if (lyricView == null || lyricView.isDemo()) return;
        lyricView.setLines(lines);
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
        if (mode == 0 && art != null) {
            bgArt.setImageBitmap(Artwork.blurred(art));
            bgArt.setVisibility(View.VISIBLE);
            bgGradientView.setVisibility(View.GONE);
        } else if (mode == 1) {
            int[] cols = Settings.resolveColors(art);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    Ui.darkened(cols, 0.5f));
            bgGradientView.setBackground(g);
            bgGradientView.setVisibility(View.VISIBLE);
            bgArt.setVisibility(View.GONE);
        } else {
            bgArt.setVisibility(View.GONE);
            bgGradientView.setVisibility(View.GONE);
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
            if (Settings.weatherEnabled() && weatherView != null) {
                String w = Settings.weatherText();
                weatherView.setText(w == null || w.isEmpty() ? "" : w);
                weatherView.setVisibility(w == null || w.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
        if (!engineTried && Settings.visualizer() > 0 && VisualizerEngine.wantsRealVisualizer(this)) {
            VisualizerEngine.get().start(this);
            engineTried = true;
        }
        if (!lyricView.isDemo()) {
            long pos = PlaybackState.positionMs();
            lyricView.setPositionMs(pos);
            lyricView.setPlaying(PlaybackState.isPlaying());
            Track t = PlaybackState.track;
            if (t != null && t.durationMs > 0) {
                if (!scrubbing) seekBar.setProgress((int) (pos * 1000 / t.durationMs));
                posView.setText(Ui.formatMs(pos));
            }
            VisualizerEngine.get().tickFake(pos, PlaybackState.isPlaying());
        } else {
            VisualizerEngine.get().tickFake(System.currentTimeMillis() % 60000, true);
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
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        handler.post(this::tickUi);
        if (!lyricView.isDemo()) onTrackChanged(PlaybackState.track);
        clockColVisibility();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(ticker);
        PlaybackState.removeListener(this);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (LyricsService.instance == null) VisualizerEngine.get().stop();
        super.onDestroy();
    }
}
