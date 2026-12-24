package com.glowlyrics.app.ui;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.glowlyrics.app.Settings;

/**
 * Appearance — the calm design's only theme screen.
 * Text size, alignment, background (album colours or pure black), lock-screen
 * brightness, and translation. The words themselves are always warm white.
 */
public class ThemingActivity extends Activity {
    private LyricView previewLyric;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 18);
        root.setPadding(side, Ui.dp(this, 16), side, Ui.dp(this, 28));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.text(this, "←", 20, Ui.TEXT, true);
        back.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4));
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(Ui.text(this, "Appearance", 22, Ui.TEXT, true));
        titleCol.addView(Ui.text(this, "Calm black, warm white words — colour comes from your artwork", 12, Ui.TEXT_DIM));
        top.addView(titleCol);
        root.addView(top);

        // live preview on black
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300));
        pfLp.topMargin = Ui.dp(this, 16);
        pfLp.bottomMargin = Ui.dp(this, 4);
        previewFrame.setLayoutParams(pfLp);
        previewLyric = new LyricView(this);
        previewLyric.setMode(LyricView.MODE_FULL);
        previewLyric.setDemo(true);
        previewFrame.addView(previewLyric);
        root.addView(previewFrame);

        // ---- text ----
        LinearLayout textCard = Ui.card(this);
        textCard.addView(Ui.sectionTitle(this, "Text"));
        textCard.addView(Ui.seekRow(this, "Lyrics text size", 80, 140,
                Math.round(Settings.textScale() * 100f),
                v -> v + "%",
                v -> {
                    Settings.setTextScale(v / 100f);
                    if (previewLyric != null) previewLyric.invalidate();
                }));
        TextView alignLabel = Ui.text(this, "Alignment", 14, Ui.TEXT, true);
        LinearLayout.LayoutParams alLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alLp.topMargin = Ui.dp(this, 14);
        alLp.bottomMargin = Ui.dp(this, 8);
        alignLabel.setLayoutParams(alLp);
        textCard.addView(alignLabel);
        HorizontalScrollView alignScroll = new HorizontalScrollView(this);
        alignScroll.setHorizontalScrollBarEnabled(false);
        int alignInit = Settings.lyricAlign() == 1 ? 0 : Settings.lyricAlign() == 2 ? 2 : 1;
        final int[] alignMap = {1, 0, 2}; // Left, Center, Right
        Ui.ChipGroup alignChips = new Ui.ChipGroup(this,
                new String[]{"Left", "Center", "Right"}, alignInit,
                idx -> {
                    Settings.setLyricAlign(alignMap[idx]);
                    if (previewLyric != null) previewLyric.invalidate();
                });
        alignScroll.addView(alignChips.asView());
        textCard.addView(alignScroll);
        root.addView(textCard);

        // ---- background ----
        LinearLayout bgCard = Ui.card(this);
        bgCard.addView(Ui.sectionTitle(this, "Lock-screen background"));
        HorizontalScrollView bgScroll = new HorizontalScrollView(this);
        bgScroll.setHorizontalScrollBarEnabled(false);
        int bgInit = Settings.bgMode() == 2 ? 1 : 0;
        Ui.ChipGroup bgChips = new Ui.ChipGroup(this,
                new String[]{"Album colours", "Pure black"}, bgInit,
                idx -> Settings.setBgMode(idx == 1 ? 2 : 0));
        bgScroll.addView(bgChips.asView());
        bgCard.addView(bgScroll);
        TextView bgNote = Ui.text(this,
                "Album colours drifts slowly behind the words, sampled from the current artwork. Pure black is maximum calm (and best for OLED).",
                11, Ui.TEXT_FAINT);
        LinearLayout.LayoutParams bnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bnLp.topMargin = Ui.dp(this, 10);
        bgNote.setLayoutParams(bnLp);
        bgCard.addView(bgNote, bnLp);
        root.addView(bgCard);

        // ---- lock screen ----
        LinearLayout lockCard = Ui.card(this);
        lockCard.addView(Ui.sectionTitle(this, "Lock screen"));
        lockCard.addView(Ui.seekRow(this, "Brightness", 5, 100,
                Math.round(Settings.brightness() * 100f),
                v -> v + "%",
                v -> Settings.setBrightness(v / 100f)));
        lockCard.addView(Ui.toggleRow(this, "Auto-match brightness",
                "Follow your system brightness instead of a fixed level",
                Settings.brightnessAuto(), on -> Settings.setBrightnessAuto(on)));
        lockCard.addView(Ui.toggleRow(this, "Battery saver",
                "Dims the lock screen sooner and caps brightness",
                Settings.batterySaver(), on -> Settings.setBatterySaver(on)));
        root.addView(lockCard);

        // ---- translation ----
        LinearLayout trCard = Ui.card(this);
        trCard.addView(Ui.sectionTitle(this, "Translation"));
        trCard.addView(Ui.toggleRow(this, "Translate lyrics",
                "Shows a translation under the current line",
                Settings.translateEnabled(), on -> Settings.setTranslateEnabled(on)));
        TextView langLabel = Ui.text(this, "Translate into", 14, Ui.TEXT, true);
        LinearLayout.LayoutParams llLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llLp.topMargin = Ui.dp(this, 12);
        llLp.bottomMargin = Ui.dp(this, 8);
        langLabel.setLayoutParams(llLp);
        trCard.addView(langLabel);
        HorizontalScrollView langScroll = new HorizontalScrollView(this);
        langScroll.setHorizontalScrollBarEnabled(false);
        final String[] LANG_NAMES = {"Urdu", "Hindi", "English", "Spanish", "French", "German", "Portuguese", "Turkish", "Indonesian", "Russian"};
        final String[] LANG_CODES = {"ur", "hi", "en", "es", "fr", "de", "pt", "tr", "id", "ru"};
        int langInit = 0;
        for (int li = 0; li < LANG_CODES.length; li++) {
            if (LANG_CODES[li].equals(Settings.translateLang())) { langInit = li; break; }
        }
        Ui.ChipGroup langChips = new Ui.ChipGroup(this, LANG_NAMES, langInit,
                idx -> Settings.setTranslateLang(LANG_CODES[idx]));
        langScroll.addView(langChips.asView());
        trCard.addView(langScroll);
        root.addView(trCard);

        setContentView(scroll);
    }

    @Override protected void onPause() {
        if (previewLyric != null) previewLyric.setDemo(false);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (previewLyric != null) previewLyric.setDemo(true);
    }
}
