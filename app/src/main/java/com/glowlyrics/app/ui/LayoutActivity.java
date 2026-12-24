package com.glowlyrics.app.ui;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.glowlyrics.app.Settings;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lock-screen layout editor: drag the lyrics block in a live preview to set its
 * vertical position, and toggle which elements appear on the real lock screen
 * (clock, weather, photo, album card, media controls, visualizer).
 */
public class LayoutActivity extends Activity {
    private FrameLayout preview;
    private FrameLayout lyricHolder;
    private LyricView lyricView;
    private LinearLayout clockCol;
    private TextView weatherTv;
    private View photoBox;
    private LinearLayout controlsRow;
    private float downRawY;
    private float startTransY;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 10));
        TextView back = Ui.text(this, "←", 20, Ui.TEXT, true);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(Ui.text(this, "Layout editor", 20, Ui.TEXT, true));
        TextView sub = Ui.text(this, "Drag the lyrics · toggle elements · changes are instant", 11, Ui.TEXT_DIM);
        titleCol.addView(sub);
        top.addView(titleCol);
        root.addView(top);

        // ---- phone preview ----
        preview = new FrameLayout(this);
        int[] cols = Settings.resolveColors(null);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, Ui.darkened(cols, 0.5f));
        preview.setBackground(g);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 360));
        prevLp.setMargins(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), Ui.dp(this, 12));
        preview.setLayoutParams(prevLp);
        int pad = Ui.dp(this, 16);
        preview.setPadding(pad, pad, pad, pad);

        // top row: clock + weather + photo placeholder
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        String timeNow = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        String dateNow = new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new Date());
        clockCol.addView(Ui.text(this, timeNow, 24, Ui.TEXT, true));
        clockCol.addView(Ui.text(this, dateNow, 11, 0xFFB8B8C8));
        topRow.addView(clockCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        weatherTv = Ui.text(this, "24° ☀", 13, 0xFFB8B8C8);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wLp.rightMargin = Ui.dp(this, 10);
        topRow.addView(weatherTv, wLp);
        photoBox = new View(this);
        photoBox.setBackground(Ui.roundRect(0xFF4F7CFF, 10, this));
        topRow.addView(photoBox, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        topLp.setMargins(pad, pad, pad, 0);
        preview.addView(topRow, topLp);

        // lyrics block (draggable)
        lyricHolder = new FrameLayout(this);
        lyricView = new LyricView(this);
        lyricView.setMode(LyricView.MODE_FULL);
        lyricView.setShowVisualizer(Settings.visualizer() > 0);
        lyricView.setDemo(true);
        lyricHolder.addView(lyricView);
        FrameLayout.LayoutParams lyricLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 190));
        lyricLp.gravity = Gravity.CENTER;
        lyricHolder.setLayoutParams(lyricLp);
        lyricHolder.setOnTouchListener((v, e) -> {
            int h = preview.getHeight() > 0 ? preview.getHeight() : Ui.dp(this, 360);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawY = e.getRawY();
                    startTransY = v.getTranslationY();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = e.getRawY() - downRawY;
                    float t = startTransY + dy;
                    float maxT = h * 0.30f;
                    if (t > maxT) t = maxT;
                    if (t < -maxT) t = -maxT;
                    v.setTranslationY(t);
                    int pct = Math.round(t / h * 200f);
                    if (pct < -100) pct = -100;
                    if (pct > 100) pct = 100;
                    Settings.setLyricYOffset(pct);
                    return true;
                }
                default:
                    return true;
            }
        });
        preview.addView(lyricHolder);
        applyStoredOffset();

        // bottom controls preview
        controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        TextView fakeControls = Ui.text(this, "⏮   ▶   ⏭", 20, Ui.TEXT, true);
        fakeControls.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));
        fakeControls.setBackground(Ui.roundRect(0x55000000, 24, this));
        controlsRow.addView(fakeControls);
        FrameLayout.LayoutParams ctrlLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlLp.gravity = Gravity.BOTTOM;
        ctrlLp.setMargins(pad, 0, pad, pad);
        controlsRow.setLayoutParams(ctrlLp);
        preview.addView(controlsRow);
        root.addView(preview);

        // ---- controls ----
        ScrollView scroll = new ScrollView(this);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 18);
        controls.setPadding(side, Ui.dp(this, 4), side, Ui.dp(this, 28));
        scroll.addView(controls);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout elementsCard = Ui.card(this);
        elementsCard.addView(Ui.sectionTitle(this, "Lock-screen elements"));
        elementsCard.addView(Ui.toggleRow(this, "Clock", "Digital clock in the top bar",
                Settings.clockEnabled(), on -> { Settings.setClockEnabled(on); refreshPreviewVisibility(); }));
        elementsCard.addView(Ui.toggleRow(this, "Analog clock", "Analog face next to the digital clock",
                Settings.analogClock(), on -> Settings.setAnalogClock(on)));
        elementsCard.addView(Ui.toggleRow(this, "Weather glance", "Live temperature in the top bar",
                Settings.weatherEnabled(), on -> { Settings.setWeatherEnabled(on); refreshPreviewVisibility(); }));
        elementsCard.addView(Ui.toggleRow(this, "Photo", "Your photo in the top bar",
                Settings.photoEnabled(), on -> { Settings.setPhotoEnabled(on); refreshPreviewVisibility(); }));
        elementsCard.addView(Ui.toggleRow(this, "Album art card", "Artwork card above the song title",
                Settings.albumCard(), on -> Settings.setAlbumCard(on)));
        elementsCard.addView(Ui.toggleRow(this, "Media controls", "Seek bar + prev/play/next at the bottom",
                Settings.controlsVisible(), on -> { Settings.setControlsVisible(on); refreshPreviewVisibility(); }));
        elementsCard.addView(Ui.toggleRow(this, "Visualizer", "Audio visualizer behind the lyrics",
                Settings.visualizer() > 0, on -> {
                    Settings.setVisualizer(on ? 1 : 0);
                    if (lyricView != null) lyricView.setShowVisualizer(on);
                }));
        controls.addView(elementsCard);

        LinearLayout positionCard = Ui.card(this);
        positionCard.addView(Ui.sectionTitle(this, "Lyrics position & alignment"));
        positionCard.addView(Ui.seekRow(this, "Vertical position", -100, 100, Settings.lyricYOffset(),
                v -> v == 0 ? "Middle" : v < 0 ? "Higher " + (-v) + "%" : "Lower " + v + "%",
                v -> { Settings.setLyricYOffset(v); applyStoredOffset(); }));
        TextView alignLabel = Ui.text(this, "Alignment", 14, Ui.TEXT, true);
        LinearLayout.LayoutParams alLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alLp.topMargin = Ui.dp(this, 12);
        alLp.bottomMargin = Ui.dp(this, 8);
        alignLabel.setLayoutParams(alLp);
        positionCard.addView(alignLabel);
        HorizontalScrollView alignScroll = new HorizontalScrollView(this);
        alignScroll.setHorizontalScrollBarEnabled(false);
        Ui.ChipGroup alignChips = new Ui.ChipGroup(this,
                new String[]{"Center", "Left"}, Settings.lyricAlign(),
                idx -> { Settings.setLyricAlign(idx); if (lyricView != null) lyricView.invalidate(); });
        alignScroll.addView(alignChips.asView());
        positionCard.addView(alignScroll);
        LinearLayout.LayoutParams sizeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sizeLp.topMargin = Ui.dp(this, 14);
        LinearLayout sizeRow = Ui.seekRow(this, "Lyrics text size", 80, 140,
                Math.round(Settings.textScale() * 100f),
                v -> v + "%",
                v -> { Settings.setTextScale(v / 100f); if (lyricView != null) lyricView.invalidate(); });
        sizeRow.setLayoutParams(sizeLp);
        positionCard.addView(sizeRow);
        controls.addView(positionCard);

        TextView reset = Ui.ghostButton(this, "Reset layout to defaults", v -> {
            Settings.setLyricYOffset(0);
            Settings.setLyricAlign(0);
            Settings.setControlsVisible(true);
            Settings.setClockEnabled(true);
            recreate();
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.topMargin = Ui.dp(this, 14);
        reset.setLayoutParams(resetLp);
        controls.addView(reset);

        setContentView(root);
        refreshPreviewVisibility();
    }

    private void applyStoredOffset() {
        if (lyricHolder == null || preview == null) return;
        int h = preview.getHeight() > 0 ? preview.getHeight() : Ui.dp(this, 360);
        float t = Settings.lyricYOffset() / 200f * h;
        lyricHolder.setTranslationY(t);
    }

    private void refreshPreviewVisibility() {
        if (clockCol != null) clockCol.setVisibility(Settings.clockEnabled() ? View.VISIBLE : View.GONE);
        if (weatherTv != null) weatherTv.setVisibility(Settings.weatherEnabled() ? View.VISIBLE : View.GONE);
        if (photoBox != null) photoBox.setVisibility(Settings.photoEnabled() ? View.VISIBLE : View.GONE);
        if (controlsRow != null) controlsRow.setVisibility(Settings.controlsVisible() ? View.VISIBLE : View.GONE);
    }

    @Override protected void onPause() {
        if (lyricView != null) lyricView.setDemo(false);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (lyricView != null) lyricView.setDemo(true);
        applyStoredOffset();
        refreshPreviewVisibility();
    }
}
