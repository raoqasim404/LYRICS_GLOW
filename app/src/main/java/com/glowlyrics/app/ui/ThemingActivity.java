package com.glowlyrics.app.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.util.FontDownloader;

/**
 * Theme engine: gradients (14 presets + custom RGB + album-art colors), fonts,
 * text size, word/line animations, visualizer styles, lock-screen background
 * and AOD brightness. Everything here is free.
 */
public class ThemingActivity extends Activity {
    private FrameLayout previewFrame;
    private LyricView previewLyric;
    private Bitmap demoArt;
    private LinearLayout presetRow;
    private final View[] presetSwatches = new View[Settings.GRADIENT_NAMES.length];
    private Switch customSwitch;
    private LinearLayout customSlidersBox;
    private final TextView[] hexLabels = new TextView[3];

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        demoArt = makeDemoArt();
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 10));
        TextView back = Ui.text(this, "←", 20, Ui.TEXT, true);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(Ui.text(this, "Theme engine", 20, Ui.TEXT, true));
        root.addView(top);

        // preview
        previewFrame = new FrameLayout(this);
        previewFrame.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 248)));
        previewLyric = new LyricView(this);
        previewLyric.setMode(LyricView.MODE_FULL);
        previewLyric.setShowVisualizer(true);
        previewLyric.setDemo(true);
        previewFrame.addView(previewLyric);
        root.addView(previewFrame);

        ScrollView scroll = new ScrollView(this);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 18);
        controls.setPadding(side, Ui.dp(this, 16), side, Ui.dp(this, 28));
        scroll.addView(controls);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // presets
        controls.addView(Ui.sectionTitle(this, "Gradient preset"));
        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < Settings.GRADIENT_NAMES.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            View sw = new View(this);
            sw.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 58), Ui.dp(this, 58)));
            sw.setOnClickListener(v -> {
                Settings.setGradientPreset(idx);
                Settings.setCustomColors(false);
                if (customSwitch != null) customSwitch.setChecked(false);
                refreshPreview();
                previewLyric.invalidate();
            });
            TextView name = Ui.text(this, Settings.GRADIENT_NAMES[i], 10, Ui.TEXT_DIM);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(Ui.dp(this, 62), ViewGroup.LayoutParams.WRAP_CONTENT);
            nameLp.topMargin = Ui.dp(this, 4);
            name.setLayoutParams(nameLp);
            cell.addView(sw);
            cell.addView(name);
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) cellLp.rightMargin = Ui.dp(this, 10);
            cell.setLayoutParams(cellLp);
            presetRow.addView(cell);
            presetSwatches[i] = sw;
        }
        presetScroll.addView(presetRow);
        controls.addView(presetScroll);

        // custom colors
        LinearLayout customCard = Ui.card(this);
        customCard.addView(Ui.sectionTitle(this, "Your own colors"));
        customSwitch = new Switch(this);
        customSwitch.setChecked(Settings.customColors());
        tintSwitch(customSwitch);
        LinearLayout customHead = toggleHead("Custom gradient", "Dial in exact start / middle / end colors", customSwitch);
        customSwitch.setOnCheckedChangeListener((b, on) -> {
            Settings.setCustomColors(on);
            if (customSlidersBox != null) customSlidersBox.setVisibility(on ? View.VISIBLE : View.GONE);
            refreshPreview();
        });
        customCard.addView(customHead);

        customSlidersBox = new LinearLayout(this);
        customSlidersBox.setOrientation(LinearLayout.VERTICAL);
        customSlidersBox.setVisibility(Settings.customColors() ? View.VISIBLE : View.GONE);
        String[] colorLabels = {"Start color", "Middle color", "End color"};
        int[] current = {Settings.customA(), Settings.customB(), Settings.customC()};
        for (int ci = 0; ci < 3; ci++) {
            final int colorIdx = ci;
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = Ui.text(this, colorLabels[ci], 14, Ui.TEXT, true);
            head.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView hex = Ui.text(this, Settings.colorName(current[ci]), 12, Ui.TEXT_DIM);
            head.addView(hex);
            hexLabels[ci] = hex;
            LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            headLp.topMargin = Ui.dp(this, 14);
            headLp.bottomMargin = Ui.dp(this, 2);
            block.addView(head, headLp);
            for (int ch = 0; ch < 3; ch++) {
                final int channel = ch;
                int value = channel == 0 ? Color.red(current[ci])
                        : channel == 1 ? Color.green(current[ci]) : Color.blue(current[ci]);
                String[] chNames = {"Red", "Green", "Blue"};
                block.addView(Ui.seekRow(this, chNames[ch], 0, 255, value,
                        v -> String.valueOf(v),
                        v -> {
                            int cur = Settings.customColor(colorIdx);
                            int nc = channel == 0 ? Color.rgb(v, Color.green(cur), Color.blue(cur))
                                    : channel == 1 ? Color.rgb(Color.red(cur), v, Color.blue(cur))
                                    : Color.rgb(Color.red(cur), Color.green(cur), v);
                            Settings.setCustomColor(colorIdx, nc);
                            if (hexLabels[colorIdx] != null) hexLabels[colorIdx].setText(Settings.colorName(nc));
                            refreshPreview();
                            previewLyric.invalidate();
                        }));
            }
            customSlidersBox.addView(block);
        }
        customCard.addView(customSlidersBox);

        Switch albumSwitch = new Switch(this);
        albumSwitch.setChecked(Settings.albumColors());
        tintSwitch(albumSwitch);
        albumSwitch.setOnCheckedChangeListener((b, on) -> {
            Settings.setAlbumColors(on);
            refreshPreview();
            previewLyric.invalidate();
        });
        customCard.addView(Ui.divider(this));
        customCard.addView(toggleHead("Album-art colors",
                "Glow in the colors of whatever is playing (preview uses demo art)", albumSwitch));
        controls.addView(customCard);

        // typography + animation card
        LinearLayout animCard = Ui.card(this);
        animCard.addView(Ui.sectionTitle(this, "Type & motion"));
        animCard.addView(chipSection("Font", fontNames(), Settings.fontIndex(), idx -> {
            Settings.setFontIndex(idx);
            previewLyric.invalidate();
            if (Settings.isGoogleFont(idx)) {
                java.io.File f = Settings.googleFontFile(idx);
                if (f != null && !f.exists()) {
                    Toast.makeText(this, "Downloading " + Settings.FONTS[idx][0] + "…", Toast.LENGTH_SHORT).show();
                    FontDownloader.download(this, Settings.googleFamily(idx), f, ok -> {
                        previewLyric.invalidate();
                        Toast.makeText(this, ok ? ("Font ready: " + Settings.FONTS[idx][0])
                                : "Font download failed - check internet", Toast.LENGTH_SHORT).show();
                    });
                }
            }
        }));
        int sizePct = Math.round(Settings.textScale() * 100);
        animCard.addView(Ui.seekRow(this, "Text size", 70, 160, sizePct,
                v -> v + "%", v -> {
                    Settings.setTextScale(v / 100f);
                    previewLyric.invalidate();
                }));
        animCard.addView(Ui.divider(this));
        animCard.addView(chipSection("Word animation", names(Settings.WORD_EFFECTS), Settings.wordEffect(), idx -> {
            Settings.setWordEffect(idx);
            previewLyric.invalidate();
        }));
        animCard.addView(Ui.divider(this));
        animCard.addView(chipSection("Line animation", names(Settings.LINE_EFFECTS), Settings.lineEffect(), idx -> {
            Settings.setLineEffect(idx);
            previewLyric.invalidate();
        }));
        animCard.addView(Ui.divider(this));
        animCard.addView(chipSection("Visualizer", names(Settings.VISUALIZERS), Settings.visualizer(), idx -> {
            Settings.setVisualizer(idx);
            previewLyric.invalidate();
        }));
        controls.addView(animCard);

        // lock-screen card
        LinearLayout aodCard = Ui.card(this);
        aodCard.addView(Ui.sectionTitle(this, "Lock screen"));
        aodCard.addView(chipSection("Background", names(Settings.BG_MODES), Settings.bgMode(), idx -> {
            Settings.setBgMode(idx);
            previewLyric.invalidate();
        }));
        aodCard.addView(chipSection("Lyric alignment", new String[]{"Center", "Left"}, Settings.lyricAlign(), idx -> {
            Settings.setLyricAlign(idx);
            previewLyric.invalidate();
        }));
        aodCard.addView(Ui.seekRow(this, "Lyrics vertical position", -100, 100, Settings.lyricYOffset(),
                v -> v == 0 ? "Middle" : v < 0 ? "Higher " + (-v) + "%" : "Lower " + v + "%",
                v -> { Settings.setLyricYOffset(v); previewLyric.invalidate(); }));
        Switch autoBright = new Switch(this);
        autoBright.setChecked(Settings.brightnessAuto());
        tintSwitch(autoBright);
        autoBright.setOnCheckedChangeListener((b, on) -> Settings.setBrightnessAuto(on));
        aodCard.addView(Ui.divider(this));
        aodCard.addView(toggleHead("Auto-match brightness",
                "Follow system brightness instead of the slider below", autoBright));
        int brightPct = Math.round(Settings.brightness() * 100);
        aodCard.addView(Ui.seekRow(this, "AOD brightness", 5, 100, brightPct,
                v -> v + "%", v -> Settings.setBrightness(v / 100f)));
        controls.addView(aodCard);

        TextView reset = Ui.ghostButton(this, "Reset theme to defaults", v -> {
            Settings.resetTheme();
            recreate();
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.topMargin = Ui.dp(this, 16);
        reset.setLayoutParams(resetLp);
        controls.addView(reset);

        setContentView(root);
        refreshPreview();
    }

    private String[] names(String[] arr) { return arr; }

    private String[] fontNames() {
        String[] out = new String[Settings.FONTS.length];
        for (int i = 0; i < out.length; i++) out[i] = Settings.FONTS[i][0];
        return out;
    }

    private void tintSwitch(Switch sw) {
        int accent = Settings.resolveColors(null)[0];
        sw.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked}},
                new int[]{accent, 0xFF33333F}));
        sw.setThumbTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked}},
                new int[]{0xFFFFFFFF, 0xFFB8B8C8}));
    }

    private LinearLayout toggleHead(String title, String subtitle, Switch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 15, Ui.TEXT, true));
        if (subtitle != null) {
            TextView s = Ui.text(this, subtitle, 12, Ui.TEXT_DIM);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 2);
            s.setLayoutParams(slp);
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        return row;
    }

    private LinearLayout chipSection(String label, String[] labels, int initial, Ui.ChipGroup.OnSelect listener) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, label, 14, Ui.TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 10);
        tlp.bottomMargin = Ui.dp(this, 8);
        t.setLayoutParams(tlp);
        col.addView(t, tlp);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        Ui.ChipGroup group = new Ui.ChipGroup(this, labels, initial, listener);
        hsv.addView(group.asView());
        col.addView(hsv);
        return col;
    }

    private void refreshPreview() {
        int[] cols = Settings.resolveColors(demoArt);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, Ui.darkened(cols, 0.5f));
        if (previewFrame != null) previewFrame.setBackground(g);
        if (previewLyric != null) previewLyric.setColors(cols);
        paintPresets();
        if (previewLyric != null) previewLyric.invalidate();
    }

    private void paintPresets() {
        int sel = Settings.gradientPreset();
        boolean custom = Settings.customColors();
        for (int i = 0; i < presetSwatches.length; i++) {
            View sw = presetSwatches[i];
            if (sw == null) continue;
            GradientDrawable d = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, Settings.GRADIENTS[i]);
            d.setShape(GradientDrawable.RECTANGLE);
            d.setCornerRadius(Ui.dp(this, 14));
            if (i == sel && !custom) {
                d.setStroke(Ui.dp(this, 3), Color.WHITE);
            } else {
                d.setStroke(Ui.dp(this, 1), 0x33FFFFFF);
            }
            sw.setBackground(d);
        }
    }

    private Bitmap makeDemoArt() {
        Bitmap bmp = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        LinearGradient g = new LinearGradient(0, 0, 360, 360,
                new int[]{0xFF00C2FF, 0xFF9D5CFF, 0xFFFF5CA8}, null, Shader.TileMode.CLAMP);
        p.setShader(g);
        c.drawRect(0, 0, 360, 360, p);
        p.setShader(null);
        p.setColor(0x55FFFFFF);
        c.drawCircle(120, 130, 62, p);
        p.setColor(0x33FFD700);
        c.drawCircle(250, 230, 84, p);
        p.setColor(0x44FFFFFF);
        c.drawCircle(270, 90, 34, p);
        return bmp;
    }

    @Override protected void onPause() {
        if (previewLyric != null) previewLyric.setDemo(false);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (previewLyric != null) previewLyric.setDemo(true);
    }

    @Override protected void onDestroy() {
        if (previewLyric != null) previewLyric.setDemo(false);
        super.onDestroy();
    }
}
