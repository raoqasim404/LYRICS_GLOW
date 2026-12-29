package com.glowlyrics.app.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.glowlyrics.app.R;
import com.glowlyrics.app.Settings;
import com.glowlyrics.app.lyrics.LyricsRepository;
import com.glowlyrics.app.model.Track;
import com.glowlyrics.app.player.MediaListenerService;
import com.glowlyrics.app.player.PlaybackState;
import com.glowlyrics.app.service.LyricsService;
import com.glowlyrics.app.util.Artwork;
import com.glowlyrics.app.widget.LyricsWidgetProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Home / setup / settings screen. Programmatic dark UI (platform views only).
 */
public class MainActivity extends Activity implements PlaybackState.Listener {
    private static final int REQ_PERM_NOTIF = 61;
    private static final int REQ_PERM_MIC = 62;
    private static final int REQ_PERM_LOC = 63;
    private static final int REQ_PHOTO = 41;
    private static final int REQ_TREE = 42;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LyricView previewLyric;
    private FrameLayout previewFrame;
    private TextView nowTitle, nowArtist, nowStatus;
    private TextView tapSyncBtn;
    private long lastKillDialogAt;
    private boolean tapSyncActive;
    private final java.util.List<Long> tapErrors = new ArrayList<>();
    private ImageView nowArt;
    private LinearLayout setupRows;
    private LinearLayout surfacesBox;
    private LinearLayout extrasBox;
    private TextView folderLabel;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refreshNowStatus();
            handler.postDelayed(this, 800);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        try { com.glowlyrics.app.lyrics.LibraryDownloader.scheduleTriggered(this); } catch (Throwable ignored) {}
        if (!Settings.onboardingDone()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }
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
        root.setPadding(side, Ui.dp(this, 22), side, Ui.dp(this, 30));
        scroll.addView(root);

        // header
        TextView appTitle = Ui.text(this, "LyricsGlow", 30, Ui.TEXT, true);
        root.addView(appTitle);
        appTitle.post(() -> {
            int[] cols = Settings.resolveColors(null);
            android.graphics.LinearGradient g = new android.graphics.LinearGradient(
                    0, 0, Math.max(1, appTitle.getWidth()), 0, cols, null, android.graphics.Shader.TileMode.CLAMP);
            appTitle.getPaint().setShader(g);
            appTitle.invalidate();
        });
        TextView tagline = Ui.text(this,
                "Animated lyrics on your lock screen, floating over any app — for Spotify, YouTube Music and everything else. Every feature free. No account, no ads.",
                13, Ui.TEXT_DIM);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = Ui.dp(this, 6);
        tagLp.bottomMargin = Ui.dp(this, 16);
        tagline.setLayoutParams(tagLp);
        root.addView(tagline, tagLp);

        // live preview
        previewFrame = new FrameLayout(this);
        refreshPreviewTheme();
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 228));
        previewFrame.setLayoutParams(prevLp);
        previewLyric = new LyricView(this);
        previewLyric.setMode(LyricView.MODE_FULL);
        previewLyric.setShowVisualizer(true);
        previewLyric.setDemo(true);
        previewFrame.addView(previewLyric);
        TextView liveChip = Ui.text(this, "●  LIVE PREVIEW · DEMO SONG", 10, Ui.TEXT, true);
        liveChip.setBackground(Ui.roundRect(0x66000000, 10, this));
        liveChip.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.gravity = Gravity.TOP | Gravity.START;
        chipLp.topMargin = Ui.dp(this, 10);
        chipLp.leftMargin = Ui.dp(this, 12);
        previewFrame.addView(liveChip, chipLp);
        root.addView(previewFrame);

        TextView cta = Ui.primaryButton(this, "Open lock-screen lyrics", v -> openAod());
        LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctaLp.topMargin = Ui.dp(this, 14);
        cta.setLayoutParams(ctaLp);
        root.addView(cta);

        // now playing
        LinearLayout nowCard = Ui.card(this);
        nowCard.addView(Ui.sectionTitle(this, "Now playing"));
        LinearLayout nowRow = new LinearLayout(this);
        nowRow.setOrientation(LinearLayout.HORIZONTAL);
        nowRow.setGravity(Gravity.CENTER_VERTICAL);
        nowArt = new ImageView(this);
        nowArt.setBackgroundColor(0xFF23232F);
        nowArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        nowRow.addView(nowArt, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        LinearLayout nowCol = new LinearLayout(this);
        nowCol.setOrientation(LinearLayout.VERTICAL);
        nowTitle = Ui.text(this, "Nothing playing yet", 15, Ui.TEXT, true);
        nowTitle.setSingleLine(true);
        nowTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nowArtist = Ui.text(this, "Open any music app and press play", 12, Ui.TEXT_DIM);
        nowArtist.setSingleLine(true);
        nowArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nowStatus = Ui.text(this, "", 11, Ui.TEXT_FAINT);
        LinearLayout.LayoutParams nsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nsLp.topMargin = Ui.dp(this, 3);
        nowCol.addView(nowTitle);
        nowCol.addView(nowArtist);
        nowCol.addView(nowStatus, nsLp);
        LinearLayout.LayoutParams nowColLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nowColLp.leftMargin = Ui.dp(this, 12);
        nowRow.addView(nowCol, nowColLp);
        nowCard.addView(nowRow);
        TextView pickerBtn = Ui.ghostButton(this, "No lyrics, or the wrong song? Search manually…", v -> openCandidatePicker());
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickLp.topMargin = Ui.dp(this, 10);
        pickerBtn.setLayoutParams(pickLp);
        nowCard.addView(pickerBtn);
        nowCard.setClickable(true);
        nowCard.setOnClickListener(v -> openAod());
        root.addView(nowCard);

        // setup / permissions
        LinearLayout setupCard = Ui.card(this);
        setupCard.addView(Ui.sectionTitle(this, "Setup — permissions"));
        TextView setupNote = Ui.text(this,
                "LyricsGlow reads the song title/artist from Android media controls. These three grants make it work:",
                12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        snLp.bottomMargin = Ui.dp(this, 8);
        setupCard.addView(setupNote, snLp);
        setupRows = new LinearLayout(this);
        setupRows.setOrientation(LinearLayout.VERTICAL);
        setupCard.addView(setupRows);
        root.addView(setupCard);
        buildSetupRows();

        // surfaces
        LinearLayout surfacesCard = Ui.card(this);
        surfacesCard.addView(Ui.sectionTitle(this, "Where lyrics appear"));
        surfacesBox = new LinearLayout(this);
        surfacesBox.setOrientation(LinearLayout.VERTICAL);
        surfacesCard.addView(surfacesBox);
        buildSurfaces();
        root.addView(surfacesCard);

        // theme engine entry
        LinearLayout themeCard = Ui.card(this);
        themeCard.addView(Ui.sectionTitle(this, "Make it yours"));
        TextView themeText = Ui.text(this,
                "Calm black stage, warm-white words, colour from your artwork. Text size, alignment, background, brightness and translation.",
                12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttLp.bottomMargin = Ui.dp(this, 12);
        themeCard.addView(themeText, ttLp);
        TextView themeBtn = Ui.primaryButton(this, "Appearance & background", v ->
                startActivity(new Intent(this, ThemingActivity.class)));
        themeCard.addView(themeBtn);
        LinearLayout.LayoutParams syncLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        syncLp.topMargin = Ui.dp(this, 14);
        LinearLayout syncRow = Ui.seekRow(this, "Sync offset", -5000, 5000, PlaybackState.effectiveOffsetMs(),
                v -> (v >= 0 ? "+" : "") + String.format(java.util.Locale.US, "%.1fs", v / 1000f),
                v -> { Settings.setSyncOffsetMs(v); PlaybackState.rememberOffset(v); });
        syncRow.setLayoutParams(syncLp);
        themeCard.addView(syncRow);
        tapSyncBtn = Ui.ghostButton(this, "Fine-tune sync by tapping the beat", v -> onTapSyncTap());
        LinearLayout.LayoutParams tapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tapLp.topMargin = Ui.dp(this, 10);
        tapSyncBtn.setLayoutParams(tapLp);
        themeCard.addView(tapSyncBtn);
        TextView tapNote = Ui.text(this,
                "Play a song, tap the button exactly when a new line should light up (4 taps). LyricsGlow averages your taps and nudges the offset for you.",
                11, Ui.TEXT_FAINT);
        LinearLayout.LayoutParams tapNoteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tapNoteLp.topMargin = Ui.dp(this, 6);
        tapNote.setLayoutParams(tapNoteLp);
        themeCard.addView(tapNote, tapNoteLp);
        themeCard.addView(Ui.divider(this));
        TextView scriptLabel = Ui.text(this, "Lyrics script", 14, Ui.TEXT, true);
        LinearLayout.LayoutParams scriptLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scriptLp.topMargin = Ui.dp(this, 6);
        scriptLp.bottomMargin = Ui.dp(this, 8);
        scriptLabel.setLayoutParams(scriptLp);
        themeCard.addView(scriptLabel);
        HorizontalScrollView scriptScroll = new HorizontalScrollView(this);
        scriptScroll.setHorizontalScrollBarEnabled(false);
        Ui.ChipGroup scriptChips = new Ui.ChipGroup(this,
                new String[]{"Auto", "Romanised", "Hindi", "Japanese", "Korean", "Chinese", "Russian", "Arabic"},
                Settings.scriptPref(), idx -> Settings.setScriptPref(idx));
        scriptScroll.addView(scriptChips.asView());
        themeCard.addView(scriptScroll);
        TextView scriptNote = Ui.text(this,
                "Steers online matching toward that script's lyrics when available (your choice stays on your phone).",
                11, Ui.TEXT_FAINT);
        LinearLayout.LayoutParams snLp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        snLp2.topMargin = Ui.dp(this, 8);
        scriptNote.setLayoutParams(snLp2);
        themeCard.addView(scriptNote, snLp2);
        TextView layoutBtn = Ui.ghostButton(this, "Edit lock-screen layout", v ->
                startActivity(new Intent(this, LayoutActivity.class)));
        LinearLayout.LayoutParams layoutBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        layoutBtnLp.topMargin = Ui.dp(this, 12);
        layoutBtn.setLayoutParams(layoutBtnLp);
        themeCard.addView(layoutBtn);
        root.addView(themeCard);

        // lock-screen extras
        LinearLayout extrasCard = Ui.card(this);
        extrasCard.addView(Ui.sectionTitle(this, "Lock-screen extras"));
        extrasBox = new LinearLayout(this);
        extrasBox.setOrientation(LinearLayout.VERTICAL);
        extrasCard.addView(extrasBox);
        buildExtras();
        root.addView(extrasCard);

        // your lyric files
        LinearLayout filesCard = Ui.card(this);
        filesCard.addView(Ui.sectionTitle(this, "Your lyric files"));
        folderLabel = Ui.text(this, "", 12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams flLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flLp.bottomMargin = Ui.dp(this, 12);
        filesCard.addView(folderLabel, flLp);
        LinearLayout fileButtons = new LinearLayout(this);
        fileButtons.setOrientation(LinearLayout.HORIZONTAL);
        TextView pickBtn = Ui.ghostButton(this, "Pick lyrics folder", v -> pickTree());
        pickBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fileButtons.addView(pickBtn);
        TextView clearBtn = Ui.ghostButton(this, "Clear", v -> {
            Settings.setLyricsTreeUri("");
            refreshFolderLabel();
            toast("Lyrics folder cleared");
        });
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.leftMargin = Ui.dp(this, 8);
        clearBtn.setLayoutParams(cbLp);
        fileButtons.addView(clearBtn);
        filesCard.addView(fileButtons);
        TextView autoBtn = Ui.ghostButton(this, "Download lyrics for all your songs", v -> {
                if (Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO}, REQ_PERM_LOC);
                }
                startActivity(new Intent(this, AutoLyricsActivity.class));
            });
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        autoLp.topMargin = Ui.dp(this, 10);
        autoBtn.setLayoutParams(autoLp);
        filesCard.addView(autoBtn);
        TextView filesNote = Ui.text(this,
                "Optional folder of .lrc / .elrc / .srt / .txt files (named like the song). Your files always win over online lyrics.",
                11, Ui.TEXT_FAINT);
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fnLp.topMargin = Ui.dp(this, 10);
        filesCard.addView(filesNote, fnLp);
        filesCard.addView(Ui.divider(this));
        TextView restrictBtn = Ui.ghostButton(this, "Restrict to apps…", v -> showRestrictDialog());
        filesCard.addView(restrictBtn);
        TextView cacheBtn = Ui.ghostButton(this, "Clear cached lyrics", v -> {
            new LyricsRepository(this).clearCache();
            toast("Lyrics cache cleared");
        });
        LinearLayout.LayoutParams cacheLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cacheLp.topMargin = Ui.dp(this, 8);
        cacheBtn.setLayoutParams(cacheLp);
        filesCard.addView(cacheBtn);
        root.addView(filesCard);

        // widget
        LinearLayout widgetCard = Ui.card(this);
        widgetCard.addView(Ui.sectionTitle(this, "Home-screen widget"));
        TextView widgetText = Ui.text(this,
                "Live lyrics with artwork on your home screen. Pin it, then tap it any time to open the full-screen view.",
                12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams wtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wtLp.bottomMargin = Ui.dp(this, 12);
        widgetCard.addView(widgetText, wtLp);
        TextView pinBtn = Ui.ghostButton(this, "Pin lyrics widget", v -> pinWidget());
        widgetCard.addView(pinBtn);
        root.addView(widgetCard);

        // about
        LinearLayout aboutCard = Ui.card(this);
        aboutCard.addView(Ui.sectionTitle(this, "About"));
        TextView aboutText = Ui.text(this,
                "LyricsGlow " + appVersion() + " · made with the Android media-session API\n"
                        + "Online lyrics from LRCLIB (lrclib.net), a free community database.\n"
                        + "No account · No ads · No tracking · Every feature unlocked",
                12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.bottomMargin = Ui.dp(this, 12);
        aboutCard.addView(aboutText, abLp);
        LinearLayout aboutButtons = new LinearLayout(this);
        aboutButtons.setOrientation(LinearLayout.HORIZONTAL);
        TextView tutorialBtn = Ui.ghostButton(this, "Replay tutorial", v ->
                startActivity(new Intent(this, OnboardingActivity.class)));
        tutorialBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aboutButtons.addView(tutorialBtn);
        TextView resetBtn = Ui.ghostButton(this, "Reset theme", v -> {
            Settings.resetTheme();
            refreshPreviewTheme();
            toast("Theme reset");
        });
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.leftMargin = Ui.dp(this, 8);
        resetBtn.setLayoutParams(rbLp);
        aboutButtons.addView(resetBtn);
        aboutCard.addView(aboutButtons);
        root.addView(aboutCard);

        TextView footer = Ui.text(this, "Tip: press the power button while music plays to see lyrics on the lock screen.",
                11, Ui.TEXT_FAINT);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footLp.topMargin = Ui.dp(this, 18);
        footer.setLayoutParams(footLp);
        root.addView(footer, footLp);

        setContentView(scroll);
        refreshFolderLabel();
        refreshNowPlaying();
    }

    // ---------------- sections ----------------

    private void buildSurfaces() {
        surfacesBox.removeAllViews();
        surfacesBox.addView(Ui.toggleRow(this, "Lock-screen lyrics (AOD)",
                "Full-screen lyrics when the screen turns off while music plays",
                Settings.aodEnabled(), on -> {
                    Settings.setAodEnabled(on);
                    if (on) LyricsService.ensureStarted(this);
                }));
        surfacesBox.addView(Ui.toggleRow(this, "Floating bubble",
                "A draggable lyric card over any app (tap to shrink, long-press for full screen)",
                Settings.overlayEnabled(), on -> {
                    if (on && !android.provider.Settings.canDrawOverlays(this)) {
                        Settings.setOverlayEnabled(false);
                        toast("Allow “Display over other apps” in Setup first");
                        openOverlaySettings();
                        handler.post(this::buildSurfaces);
                        return;
                    }
                    Settings.setOverlayEnabled(on);
                    LyricsService.toggleOverlay(this, on);
                }));
        surfacesBox.addView(Ui.toggleRow(this, "Lyric notification",
                "Show the current line in the notification shade",
                Settings.notifEnabled(), on -> {
                    Settings.setNotifEnabled(on);
                    if (on) LyricsService.ensureStarted(this);
                }));
        surfacesBox.addView(Ui.toggleRow(this, "Tap a line to seek",
                "On the lock-screen view, tap a lyric line to jump there",
                Settings.tapSeek(), Settings::setTapSeek));
    }

    private void buildExtras() {
        extrasBox.removeAllViews();
        extrasBox.addView(Ui.toggleRow(this, "Clock on lock screen",
                "Digital clock above the lyrics", Settings.clockEnabled(), Settings::setClockEnabled));
        extrasBox.addView(Ui.toggleRow(this, "Weather glance",
                "Live temperature above the lyrics (uses coarse location, Open-Meteo)",
                Settings.weatherEnabled(), on -> {
                    Settings.setWeatherEnabled(on);
                    if (on && !hasLocation()) {
                        requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERM_LOC);
                    }
                }));
        extrasBox.addView(Ui.toggleRow(this, "Analog clock",
                "Show an analog clock next to the digital one", Settings.analogClock(), Settings::setAnalogClock));
        extrasBox.addView(Ui.toggleRow(this, "Album art card",
                "Show the artwork card above the song title on the lock screen", Settings.albumCard(), Settings::setAlbumCard));
        extrasBox.addView(Ui.toggleRow(this, "Battery saver",
                "Caps lock-screen brightness and pauses the visualizer to save power", Settings.batterySaver(), Settings::setBatterySaver));
        extrasBox.addView(Ui.toggleRow(this, "OLED pixel shift",
                "Gently drifts the lock-screen view to protect your panel",
                Settings.pixelShift(), Settings::setPixelShift));
        extrasBox.addView(Ui.toggleRow(this, "Photo on lock screen",
                "Show your photo above the lyrics", Settings.photoEnabled(), on -> {
                    Settings.setPhotoEnabled(on);
                    if (on && Settings.photoPath().isEmpty()) pickPhoto();
                }));
        TextView photoBtn = Ui.ghostButton(this, "Choose photo…", v -> pickPhoto());
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = Ui.dp(this, 6);
        photoBtn.setLayoutParams(pbLp);
        extrasBox.addView(photoBtn);
    }

    private void buildSetupRows() {
        setupRows.removeAllViews();

        boolean listener = isListenerEnabled();
        setupRows.addView(permRow("Notification access",
                listener ? "On — sees what’s playing" : "Lets LyricsGlow see the current song",
                listener, () -> openIntent(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));

        boolean overlay = android.provider.Settings.canDrawOverlays(this);
        setupRows.addView(permRow("Display over other apps",
                overlay ? "On — floating bubble allowed" : "Powers the floating lyric bubble",
                overlay, this::openOverlaySettings));

        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        setupRows.addView(permRow("Notifications",
                notif ? "On" : "Shows the lyric notification",
                notif, () -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM_NOTIF);
                    }
                }));

        boolean fsi = Build.VERSION.SDK_INT < 34 || fsiAllowed();
        setupRows.addView(permRow("Full-screen alerts",
                fsi ? "On — lock-screen lyrics can appear automatically" : "OFF — lyrics won't open by themselves when your screen turns off. Tap Open to allow it.",
                fsi, this::openFsiSettings));

        boolean battery = isBatteryIgnored();
        setupRows.addView(permRow("Battery optimization",
                battery ? "Off — LyricsGlow stays awake" : "Exempt LyricsGlow so lyrics don’t pause in the background",
                battery, () -> openIntent(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())))));

        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        setupRows.addView(permRow("Microphone (optional)",
                mic ? "On — visualizer follows the real audio" : "Makes the visualizer react to actual sound",
                mic, () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM_MIC)));

        boolean loc = hasLocation();
        setupRows.addView(permRow("Location (optional)",
                loc ? "On — weather widget ready" : "Only for the weather glance on the lock screen",
                loc, () -> requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERM_LOC)));
    }

    private View permRow(String title, String subtitle, boolean granted, Runnable action) {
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
        TextView t = Ui.text(this, title, 14, Ui.TEXT, true);
        col.addView(t);
        TextView s = Ui.text(this, subtitle, 11, Ui.TEXT_DIM);
        col.addView(s);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (granted) {
            TextView on = Ui.text(this, "On", 12, Ui.GREEN, true);
            row.addView(on);
        } else {
            boolean openSettings = title.startsWith("Notification access") || title.startsWith("Full-screen");
            row.addView(Ui.smallButton(this, openSettings ? "Open" : "Grant",
                    v -> { if (action != null) action.run(); }));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 7);
        lp.bottomMargin = Ui.dp(this, 7);
        row.setLayoutParams(lp);
        return row;
    }

    // ---------------- permission/intent helpers ----------------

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

    private boolean fsiAllowed() {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return nm != null && nm.canUseFullScreenIntent();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isBatteryIgnored() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void openIntent(Intent i) {
        try {
            startActivity(i);
        } catch (Throwable t) {
            toast("Couldn’t open that screen on this phone");
        }
    }

    private void openOverlaySettings() {
        openIntent(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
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

    // ---------------- now playing ----------------

    @Override public void onTrackChanged(Track track) {
        handler.post(this::refreshNowPlaying);
    }

    @Override public void onLyricsChanged(List<com.glowlyrics.app.model.LyricLine> lines) {
        handler.post(this::refreshNowStatus);
    }

    @Override public void onPlaybackChanged() {
        handler.post(this::refreshNowStatus);
    }

    /** If the background service died (phone battery rules), say so plainly and deep-link the fix. */
    private void checkServiceAlive() {
        try {
            if (!Settings.onboardingDone() || !Settings.anySurface()) return;
            if (LyricsService.instance != null) return;
            if (!PlaybackState.hasTrack()) return;
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastKillDialogAt < 60_000) return;
            lastKillDialogAt = now;
            new AlertDialog.Builder(this)
                    .setTitle("LyricsGlow isn’t running")
                    .setMessage("Your phone seems to have stopped LyricsGlow in the background (battery saver rules do this a lot). "
                            + "Lyrics need the background service alive. Allow unrestricted battery use so it can stay running.")
                    .setPositiveButton("Allow background running", (d, w) -> {
                        try {
                            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            openIntent(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .setNegativeButton("Later", null)
                    .show();
        } catch (Throwable ignored) {}
    }

    private void refreshNowPlaying() {
        if (nowTitle == null) return;
        Track t = PlaybackState.track;
        if (t != null && t.title != null && !t.title.isEmpty()) {
            nowTitle.setText(t.title);
            nowArtist.setText(t.artist == null ? "" : t.artist);
            if (t.artwork != null) {
                nowArt.getLayoutParams().width = Ui.dp(this, 56);
                nowArt.getLayoutParams().height = Ui.dp(this, 56);
                nowArt.setImageBitmap(Artwork.scaled(t.artwork, 160));
            } else {
                nowArt.setImageResource(R.drawable.ic_stat_note);
            }
        } else {
            nowTitle.setText("Nothing playing yet");
            nowArtist.setText("Open any music app and press play");
            nowArt.setImageResource(R.drawable.ic_stat_note);
        }
        refreshNowStatus();
    }

    private void refreshNowStatus() {
        if (nowStatus == null) return;
        Track t = PlaybackState.track;
        if (t == null) {
            nowStatus.setText("");
            return;
        }
        String state = PlaybackState.isPlaying() ? "Playing" : "Paused";
        String src = appLabel(t.packageName);
        String pos = Ui.formatMs(PlaybackState.positionMs()) + " / " + Ui.formatMs(t.durationMs);
        String lyricsSrc = PlaybackState.lyricsSource;
        boolean hasLines = PlaybackState.lines != null && !PlaybackState.lines.isEmpty();
        String lyrics = hasLines
                ? (lyricsSrc == null || lyricsSrc.isEmpty() ? "" : " · lyrics: " + lyricsSrc)
                : ("not found".equals(lyricsSrc) ? " · no lyrics found — try “Pick another match”"
                        : " · finding lyrics…");
        nowStatus.setText(state + " · " + src + " · " + pos + lyrics);
    }

    // ---------------- wrong-song picker + tap sync ----------------

    private void openCandidatePicker() {
        final Track t = PlaybackState.track;
        if (t == null || t.title == null || t.title.isEmpty()) {
            toast("Play a song first, then pick its lyrics");
            return;
        }
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Finding matches…")
                .setMessage("Searching LRCLIB for “" + t.title + "”")
                .setCancelable(true)
                .create();
        progress.show();
        new Thread(() -> {
            final java.util.List<LyricsRepository.Candidate> cands;
            try {
                cands = new LyricsRepository(this).fetchCandidates(t);
            } catch (Throwable e) {
                handler.post(() -> {
                    progress.dismiss();
                    toast("Couldn’t reach the lyrics database");
                });
                return;
            }
            handler.post(() -> {
                progress.dismiss();
                if (cands.isEmpty()) {
                    toast("No other matches found for this song");
                    return;
                }
                String[] labels = new String[cands.size()];
                for (int i = 0; i < cands.size(); i++) {
                    LyricsRepository.Candidate c = cands.get(i);
                    labels[i] = c.title + " — " + c.artist
                            + "  ·  " + (c.durationSec > 0 ? Ui.formatMs(c.durationSec * 1000) : "?")
                            + (c.synced ? "  ·  synced" : "  ·  plain")
                            + "  ·  " + Math.round(c.score) + "% match";
                }
                new AlertDialog.Builder(this)
                        .setTitle("Pick the right lyrics")
                        .setItems(labels, (dialog, which) -> applyPickedCandidate(t, cands.get(which)))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }).start();
    }

    private void applyPickedCandidate(final Track t, final LyricsRepository.Candidate c) {
        toast("Using: " + c.title + " — " + c.artist);
        new Thread(() -> {
            final java.util.List<com.glowlyrics.app.model.LyricLine> parsed =
                    new LyricsRepository(this).applyCandidate(t, c);
            handler.post(() -> {
                if (PlaybackState.track != null && PlaybackState.track.sameSong(t)) {
                    PlaybackState.setLyrics(t.key(), parsed, "picked by you");
                    refreshNowStatus();
                }
            });
        }).start();
    }

    private void onTapSyncTap() {
        if (tapSyncBtn == null) return;
        if (!tapSyncActive) {
            if (!PlaybackState.hasTrack() || PlaybackState.lines == null || PlaybackState.lines.isEmpty()) {
                toast("Play a song with lyrics first");
                return;
            }
            tapSyncActive = true;
            tapErrors.clear();
            tapSyncBtn.setText("Tap exactly on the beat… 0/4");
            return;
        }
        long raw = PlaybackState.positionMsRaw() + PlaybackState.effectiveOffsetMs();
        int idx = PlaybackState.currentLineIndex(raw);
        com.glowlyrics.app.model.LyricLine cur = PlaybackState.lineAt(idx);
        if (cur != null) {
            tapErrors.add(raw - cur.startMs);
        }
        if (tapErrors.size() >= 4) {
            long sum = 0;
            for (long e : tapErrors) sum += e;
            long avg = Math.round(sum / (double) tapErrors.size());
            int next = Math.max(-5000, Math.min(5000, PlaybackState.effectiveOffsetMs() - (int) avg));
            Settings.setSyncOffsetMs(next);
            PlaybackState.rememberOffset(next);
            tapSyncActive = false;
            tapSyncBtn.setText("Fine-tune sync by tapping the beat");
            toast("Sync adjusted — offset now " + (next >= 0 ? "+" : "") + next + " ms");
        } else {
            tapSyncBtn.setText("Tap exactly on the beat… " + tapErrors.size() + "/4");
        }
    }

    private String appLabel(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable t) {
            return pkg;
        }
    }

    private void openAod() {
        Intent i = new Intent(this, AodActivity.class);
        boolean usable = PlaybackState.hasTrack() && PlaybackState.lines != null && !PlaybackState.lines.isEmpty();
        i.putExtra("demo", !usable);
        try { startActivity(i); } catch (Throwable t) { toast("Couldn’t open lock-screen view"); }
    }

    private void refreshPreviewTheme() {
        if (previewFrame == null) return;
        previewFrame.setBackgroundColor(0xFF000000);
    }

    // ---------------- pickers & dialogs ----------------

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, REQ_PHOTO);
        } catch (Throwable t) {
            toast("No image picker on this phone");
        }
    }

    private void pickTree() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TREE);
        } catch (Throwable t) {
            toast("Folder picker unavailable");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_PHOTO) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) return;
                    File out = new File(getFilesDir(), "photo.jpg");
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                    fos.close();
                    in.close();
                    Settings.setPhotoPath(out.getAbsolutePath());
                    Settings.setPhotoEnabled(true);
                    handler.post(() -> {
                        toast("Photo saved for the lock screen");
                        buildExtras();
                        buildSetupRows();
                    });
                } catch (Throwable t) {
                    handler.post(() -> toast("Couldn’t save that photo"));
                }
            }).start();
        } else if (requestCode == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}
            Settings.setLyricsTreeUri(uri.toString());
            refreshFolderLabel();
            toast("Lyrics folder saved — your files win over online lyrics");
        }
    }

    private void refreshFolderLabel() {
        if (folderLabel == null) return;
        String uri = Settings.lyricsTreeUri();
        if (uri == null || uri.isEmpty()) {
            folderLabel.setText("No folder picked — lyrics are fetched from LRCLIB automatically.");
        } else {
            try {
                String last = Uri.parse(uri).getLastPathSegment();
                folderLabel.setText("Folder saved: " + (last == null ? "chosen folder" : Uri.decode(last))
                        + "\nMatching .lrc/.elrc/.srt/.txt files are used first.");
            } catch (Throwable t) {
                folderLabel.setText("Lyrics folder saved.");
            }
        }
    }

    private void showRestrictDialog() {
        PackageManager pm = getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos;
        try {
            infos = pm.queryIntentActivities(intent, 0);
        } catch (Throwable t) {
            infos = new ArrayList<>();
        }
        List<String> pkgs = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : infos) {
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || !seen.add(pkg)) continue;
            pkgs.add(pkg);
            String label;
            try { label = String.valueOf(ri.loadLabel(pm)); } catch (Throwable t) { label = pkg; }
            labels.add(label);
        }
        // sort by label
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) order.add(i);
        Collections.sort(order, (a, b) -> labels.get(a).compareToIgnoreCase(labels.get(b)));
        List<String> sPkgs = new ArrayList<>();
        List<String> sLabels = new ArrayList<>();
        for (int i : order) { sPkgs.add(pkgs.get(i)); sLabels.add(labels.get(i)); }

        Set<String> current = Settings.restrictApps();
        boolean[] checks = new boolean[sPkgs.size()];
        for (int i = 0; i < sPkgs.size(); i++) checks[i] = current.contains(sPkgs.get(i));
        Set<String> temp = new HashSet<>(current);

        new android.app.AlertDialog.Builder(this)
                .setTitle("Only follow these apps")
                .setMessage("Leave everything off to follow every music app.")
                .setMultiChoiceItems(sLabels.toArray(new String[0]), checks,
                        (dialog, which, isChecked) -> {
                            if (isChecked) temp.add(sPkgs.get(which)); else temp.remove(sPkgs.get(which));
                        })
                .setPositiveButton("Save", (dialog, which) -> {
                    Settings.setRestrictApps(temp);
                    toast(temp.isEmpty() ? "Following all music apps" : "Following " + temp.size() + " app(s)");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void pinWidget() {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(this);
            ComponentName provider = new ComponentName(this, LyricsWidgetProvider.class);
            if (mgr.isRequestPinAppWidgetSupported()) {
                boolean ok = mgr.requestPinAppWidget(provider, null, null);
                if (!ok) toast("Long-press your home screen → Widgets → LyricsGlow to add it");
            } else {
                toast("Long-press your home screen → Widgets → LyricsGlow to add it");
            }
        } catch (Throwable t) {
            toast("Long-press your home screen → Widgets → LyricsGlow to add it");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_PERM_MIC && granted) {
            VisualizerEngine.get().start(this);
            toast("Real-audio visualizer on");
        } else if (requestCode == REQ_PERM_LOC && !granted) {
            Settings.setWeatherEnabled(false);
            buildExtras();
            toast("Weather needs location — turned off");
        } else if (requestCode == REQ_PERM_NOTIF) {
            toast(granted ? "Notifications on" : "Notifications off — lyric notification stays quiet");
        }
        handler.post(this::buildSetupRows);
    }

    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "1.0";
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
                if (getIntent() != null && getIntent().getBooleanExtra("open_picker", false)) {
            getIntent().removeExtra("open_picker");
            openCandidatePicker();
        }
    }

    @Override protected void onResume() {
        super.onResume();
                if (getIntent() != null && getIntent().getBooleanExtra("open_picker", false)) {
            getIntent().removeExtra("open_picker");
            openCandidatePicker();
        }
        if (previewLyric != null) previewLyric.setDemo(true);
        PlaybackState.addListener(this);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        if (previewFrame != null) refreshPreviewTheme();
        buildSetupRows();
        refreshNowPlaying();
        refreshFolderLabel();
        checkServiceAlive();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(ticker);
        PlaybackState.removeListener(this);
        if (previewLyric != null) previewLyric.setDemo(false);
        super.onPause();
    }
}

