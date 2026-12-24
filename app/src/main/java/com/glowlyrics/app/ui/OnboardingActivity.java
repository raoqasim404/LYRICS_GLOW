package com.glowlyrics.app.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.player.MediaListenerService;
import com.glowlyrics.app.service.LyricsService;

/** Three-step first-run wizard: wow preview → permissions → surfaces. */
public class OnboardingActivity extends Activity {
    private static final int REQ_NOTIF = 71;

    private final LinearLayout[] pages = new LinearLayout[3];
    private final TextView[] dots = new TextView[3];
    private TextView backBtn, nextBtn, skipBtn;
    private LinearLayout permBox;
    private int permStep = 0;
    private LinearLayout surfacesBox;
    private int page;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        buildUi();
        showPage(0);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        FrameLayout pagesHolder = new FrameLayout(this);
        root.addView(pagesHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        for (int i = 0; i < 3; i++) {
            LinearLayout p = new LinearLayout(this);
            p.setOrientation(LinearLayout.VERTICAL);
            p.setPadding(Ui.dp(this, 24), Ui.dp(this, 28), Ui.dp(this, 24), Ui.dp(this, 12));
            pages[i] = p;
            pagesHolder.addView(p);
        }
        buildPage1();
        buildPage2();
        buildPage3();

        // dots
        LinearLayout dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        for (int i = 0; i < 3; i++) {
            TextView d = Ui.text(this, "●", 11, Ui.TEXT_FAINT);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = Ui.dp(this, 5);
            dlp.rightMargin = Ui.dp(this, 5);
            dotsRow.addView(d, dlp);
            dots[i] = d;
        }
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.bottomMargin = Ui.dp(this, 10);
        dotsRow.setLayoutParams(dotsLp);
        root.addView(dotsRow);

        // bottom bar
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 20));
        skipBtn = Ui.ghostButton(this, "Skip", v -> finishFlow());
        bottom.addView(skipBtn);
        backBtn = Ui.ghostButton(this, "Back", v -> showPage(page - 1));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backLp.leftMargin = Ui.dp(this, 8);
        backBtn.setLayoutParams(backLp);
        bottom.addView(backBtn);
        nextBtn = Ui.primaryButton(this, "Next", v -> {
            if (page < 2) showPage(page + 1); else finishFlow();
        });
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nextLp.leftMargin = Ui.dp(this, 8);
        nextBtn.setLayoutParams(nextLp);
        bottom.addView(nextBtn);
        root.addView(bottom);

        setContentView(root);
    }

    private TextView eyebrow(String s) {
        TextView t = Ui.text(this, s.toUpperCase(), 12, Settings.resolveColors(null)[1], true);
        t.setLetterSpacing(0.18f);
        return t;
    }

    private TextView bigTitle(String s) {
        TextView t = Ui.text(this, s, 27, Ui.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView body(String s) {
        TextView t = Ui.text(this, s, 14, Ui.TEXT_DIM);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private void buildPage1() {
        LinearLayout p = pages[0];
        p.addView(eyebrow("LyricsGlow"));
        p.addView(bigTitle("Your lyrics,\nglowing in real time"));
        LyricView demo = new LyricView(this);
        demo.setMode(LyricView.MODE_FULL);
        demo.setShowVisualizer(true);
        demo.setDemo(true);
        LinearLayout.LayoutParams demoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 210));
        demoLp.topMargin = Ui.dp(this, 16);
        demoLp.bottomMargin = Ui.dp(this, 6);
        demo.setLayoutParams(demoLp);
        demo.setBackground(Ui.roundRectStroke(0xFF12121C, Ui.CARD_STROKE, 20, this));
        p.addView(demo, demoLp);
        p.addView(body("Word-by-word synced lyrics for whatever is playing — Spotify, YouTube Music, local files, anything with media controls."));
        String[] bullets = {
                "On your lock screen the moment the screen turns off",
                "Floating bubble over any app + a tidy lyric notification",
                "14 gradient themes, fonts, word animations & visualizers",
        };
        for (String b : bullets) {
            TextView t = Ui.text(this, "•  " + b, 13, Ui.TEXT_DIM);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 8);
            lp.leftMargin = Ui.dp(this, 4);
            t.setLayoutParams(lp);
            p.addView(t, lp);
        }
    }

    private void buildPage2() {
        LinearLayout p = pages[1];
        p.addView(eyebrow("Setup"));
        p.addView(bigTitle("Quick permissions\nthat matter"));
        p.addView(body("LyricsGlow never reads your messages or other notifications. It only looks at the song title and artist in Android’s media controls, so it can find the matching lyrics."));
        ScrollView sv = new ScrollView(this);
        permBox = new LinearLayout(this);
        permBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(permBox);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = Ui.dp(this, 14);
        p.addView(sv, svLp);
        buildPermRows();
    }

    private void buildPermRows() {
        if (permBox == null) return;
        permBox.removeAllViews();

        final boolean[] granted = new boolean[4];
        granted[0] = isListenerEnabled();
        granted[1] = android.provider.Settings.canDrawOverlays(this);
        granted[2] = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        granted[3] = Build.VERSION.SDK_INT < 34 || fsiAllowed();

        final String[] titles = {
                "Notification access",
                "Display over other apps",
                "Notifications",
                "Full-screen alerts",
        };
        final String[] whys = {
                "Lets LyricsGlow see which song is playing. It never reads message contents — only song title and artist.",
                "Powers the floating lyric bubble that can hover over other apps.",
                "Shows the current lyric line in your notification shade while music plays.",
                "On Android 14+, lyrics can only open on your lock screen by themselves with this allowed. Without it, that one trick won't work — everything else still does.",
        };
        final String[] buttons = {"Open settings", "Grant", "Allow", "Open setting"};
        final Runnable[] actions = new Runnable[]{
                () -> openIntent(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)),
                () -> openIntent(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))),
                () -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                    }
                },
                this::openFsiSettings,
        };

        // advance past anything already granted (e.g. returning from Settings)
        while (permStep < 4 && granted[permStep]) permStep++;

        // completed / skipped steps as compact tick rows
        for (int i = 0; i < permStep && i < 4; i++) {
            permBox.addView(permDoneRow(granted[i], titles[i]));
        }

        if (permStep < 4) {
            final int step = permStep;
            permBox.addView(permCard(granted[step], (step + 1) + " of 4 · " + titles[step],
                    whys[step], buttons[step], actions[step]));
            TextView skip = Ui.ghostButton(this, "Skip for now", v -> {
                permStep++;
                buildPermRows();
            });
            LinearLayout.LayoutParams skipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            skipLp.topMargin = Ui.dp(this, 10);
            skip.setLayoutParams(skipLp);
            permBox.addView(skip);
        } else {
            permBox.addView(Ui.text(this, "All set. You can change any of these later in Settings.", 13, Ui.TEXT_DIM));
        }
    }

    private View permDoneRow(boolean granted, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView tick = Ui.text(this, granted ? "✓" : "–", 15, granted ? Ui.GREEN : Ui.TEXT_FAINT, true);
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tickLp.rightMargin = Ui.dp(this, 10);
        row.addView(tick, tickLp);
        TextView t = Ui.text(this, title, 14, granted ? Ui.TEXT : Ui.TEXT_DIM, true);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.text(this, granted ? "On" : "Skipped", 12, granted ? Ui.GREEN : Ui.TEXT_FAINT, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        lp.bottomMargin = Ui.dp(this, 8);
        row.setLayoutParams(lp);
        return row;
    }

    private boolean fsiAllowed() {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return nm != null && nm.canUseFullScreenIntent();
        } catch (Throwable t) {
            return false;
        }
    }

    private void openFsiSettings() {
        Intent i = new Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT",
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
        } catch (Throwable t) {
            openIntent(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    private View permCard(boolean granted, String title, String subtitle, String buttonLabel, Runnable action) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = Ui.text(this, "●", 13, granted ? Ui.GREEN : Ui.RED);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotLp.rightMargin = Ui.dp(this, 10);
        row.addView(dot, dotLp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 15, Ui.TEXT, true));
        TextView s = Ui.text(this, subtitle, 12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 2);
        col.addView(s, slp);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (granted) {
            row.addView(Ui.text(this, "On", 12, Ui.GREEN, true));
        } else {
            row.addView(Ui.smallButton(this, buttonLabel, v -> action.run()));
        }
        card.addView(row);
        return card;
    }

    private void buildPage3() {
        LinearLayout p = pages[2];
        p.addView(eyebrow("Surfaces"));
        p.addView(bigTitle("Show lyrics\neverywhere"));
        p.addView(body("Turn any of these off later in Settings. Everything is free — there is no premium tier in LyricsGlow."));
        surfacesBox = new LinearLayout(this);
        surfacesBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = Ui.dp(this, 12);
        surfacesBox.setLayoutParams(sbLp);
        p.addView(surfacesBox, sbLp);
        buildSurfaces();
        p.addView(body("Tip: if lyrics pause while the screen is off, exempt LyricsGlow from battery optimization in Settings → Setup."));
    }

    private void buildSurfaces() {
        if (surfacesBox == null) return;
        surfacesBox.removeAllViews();
        LinearLayout card = Ui.card(this);
        card.addView(Ui.toggleRow(this, "Lock-screen lyrics (AOD)",
                "Full-screen when the screen turns off during music",
                Settings.aodEnabled(), on -> {
                    Settings.setAodEnabled(on);
                    if (on) LyricsService.ensureStarted(this);
                }));
        card.addView(Ui.toggleRow(this, "Floating bubble",
                "Draggable lyric card over any app",
                Settings.overlayEnabled(), on -> {
                    if (on && !android.provider.Settings.canDrawOverlays(this)) {
                        Settings.setOverlayEnabled(false);
                        Toast.makeText(this, "Allow “Display over other apps” first (step 2)", Toast.LENGTH_SHORT).show();
                        openIntent(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                        handlerPostRebuildSurfaces();
                        return;
                    }
                    Settings.setOverlayEnabled(on);
                    LyricsService.toggleOverlay(this, on);
                }));
        card.addView(Ui.toggleRow(this, "Lyric notification",
                "Current line in the notification shade",
                Settings.notifEnabled(), on -> {
                    Settings.setNotifEnabled(on);
                    if (on) LyricsService.ensureStarted(this);
                }));
        surfacesBox.addView(card);
    }

    private void handlerPostRebuildSurfaces() {
        surfacesBox.post(this::buildSurfaces);
    }

    private void showPage(int i) {
        if (i < 0 || i > 2) return;
        page = i;
        for (int k = 0; k < 3; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            dots[k].setTextColor(k == i ? Settings.resolveColors(null)[1] : Ui.TEXT_FAINT);
        }
        backBtn.setVisibility(i == 0 ? View.GONE : View.VISIBLE);
        skipBtn.setVisibility(i == 2 ? View.GONE : View.VISIBLE);
        nextBtn.setText(i == 2 ? "Start glowing" : "Next");
        if (i == 1) buildPermRows();
        if (i == 2) buildSurfaces();
    }

    private void finishFlow() {
        Settings.setOnboardingDone(true);
        if (Settings.anySurface()) {
            try { LyricsService.ensureStarted(this); } catch (Throwable ignored) {}
        }
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private boolean isListenerEnabled() {
        try {
            String enabled = android.provider.Settings.Secure.getString(getContentResolver(),
                    "enabled_notification_listeners");
            String ours = new ComponentName(this, MediaListenerService.class).flattenToString();
            return enabled != null && enabled.contains(ours);
        } catch (Throwable t) {
            return false;
        }
    }

    private void openIntent(Intent i) {
        try {
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "Couldn’t open that screen", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        buildPermRows();
    }

    @Override protected void onResume() {
        super.onResume();
        if (permBox != null) buildPermRows();
        if (permBox != null) buildPermRows();
    }

    @Override public void onBackPressed() {
        if (page > 0) showPage(page - 1);
        else super.onBackPressed();
    }
}
