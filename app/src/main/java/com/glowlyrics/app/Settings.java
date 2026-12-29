package com.glowlyrics.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;

import com.glowlyrics.app.util.Artwork;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Central SharedPreferences wrapper. Every "premium" idea from the genre is just a setting here - all free. */
public final class Settings {
    private static SharedPreferences p;
    private static Context appCtx;

    public static synchronized void init(Context c) {
        appCtx = c.getApplicationContext();
        if (p == null) p = c.getApplicationContext().getSharedPreferences("lyrics_glow", Context.MODE_PRIVATE);
    }
    public static SharedPreferences get() { return p; }

    // ---------- gradients (14 presets, all free) ----------
    public static final String[] GRADIENT_NAMES = {
            "Aurora", "Sunset", "Ocean", "Neon", "Royal", "Forest", "Ember",
            "Candy", "Ice", "Peach", "Midnight", "Gold", "Mint", "Mono"
    };
    public static final int[][] GRADIENTS = {
            {0xFF4F7CFF, 0xFF9D5CFF, 0xFFFF5CA8},
            {0xFFFF9A3D, 0xFFFF5C6C, 0xFFD6336C},
            {0xFF00C2FF, 0xFF0077FF, 0xFF0033CC},
            {0xFF39FF88, 0xFF00E5FF, 0xFFFFEA00},
            {0xFF7B2FFF, 0xFFB14BFF, 0xFFFF4BD8},
            {0xFF00B36B, 0xFF7CFF4F, 0xFF00A3A3},
            {0xFFFF3D00, 0xFFFF9100, 0xFFFFD600},
            {0xFFFF7AD9, 0xFFB388FF, 0xFF82B1FF},
            {0xFFB3E5FC, 0xFF4FC3F7, 0xFF0288D1},
            {0xFFFFCCBC, 0xFFFF8A65, 0xFFEC407A},
            {0xFF23234A, 0xFF3D348B, 0xFF7678ED},
            {0xFFFFD700, 0xFFFFA000, 0xFFFF6F00},
            {0xFFA7FFEB, 0xFF64FFDA, 0xFF00BFA5},
            {0xFFFFFFFF, 0xFFBDBDBD, 0xFF757575},
    };

    public static final String[][] FONTS = {
            {"Sans", "sans-serif", "1"},
            {"Sans light", "sans-serif-light", "0"},
            {"Sans medium", "sans-serif-medium", "1"},
            {"Sans black", "sans-serif-black", "1"},
            {"Thin", "sans-serif-thin", "0"},
            {"Condensed", "sans-serif-condensed", "1"},
            {"Serif", "serif", "1"},
            {"Serif italic", "serif", "2"},
            {"Mono", "monospace", "1"},
            {"Script", "cursive", "1"},
            {"Poppins", "sans-serif", "1", "Poppins"},
            {"Montserrat", "sans-serif", "1", "Montserrat"},
            {"Oswald", "sans-serif-condensed", "1", "Oswald"},
            {"Bebas Neue", "sans-serif-condensed", "1", "Bebas Neue"},
            {"Anton", "sans-serif-condensed", "1", "Anton"},
            {"Playfair Display", "serif", "1", "Playfair Display"},
            {"Lato", "sans-serif", "0", "Lato"},
            {"Raleway", "sans-serif", "0", "Raleway"},
            {"Nunito", "sans-serif", "1", "Nunito"},
            {"Dancing Script", "cursive", "1", "Dancing Script"},
            {"Pacifico", "cursive", "1", "Pacifico"},
            {"Caveat", "cursive", "1", "Caveat"},
    };

    public static final String[] WORD_EFFECTS = {"Bounce", "Sweep", "Wave", "Pulse", "Glow", "Colour Fade", "Basic"};
    public static final String[] LINE_EFFECTS = {"Fade rise", "Slide up", "Pop in", "Smooth scroll", "None"};
    public static final String[] VISUALIZERS = {"None", "Bars", "Mirror", "Wave", "Dots", "Radial", "Spectrum"};
    public static final String[] BG_MODES = {"Album colours", "Album colours", "Pure black"};

    // ---------- typed accessors ----------
    private static boolean b(String k, boolean d) { return p.getBoolean(k, d); }
    private static int i(String k, int d) { return p.getInt(k, d); }
    private static long l(String k, long d) { return p.getLong(k, d); }
    private static float f(String k, float d) { return p.getFloat(k, d); }
    private static String s(String k, String d) { String v = p.getString(k, d); return v == null ? d : v; }
    private static void putBool(String k, boolean v) { p.edit().putBoolean(k, v).apply(); }
    private static void putInt(String k, int v) { p.edit().putInt(k, v).apply(); }
    private static void putFloat(String k, float v) { p.edit().putFloat(k, v).apply(); }
    private static void putStr(String k, String v) { p.edit().putString(k, v == null ? "" : v).apply(); }

    // theme
    public static int gradientPreset() { return i("gradPreset", 0); }
    public static void setGradientPreset(int v) { putInt("gradPreset", v); }
    public static boolean customColors() { return b("customColors", false); }
    public static void setCustomColors(boolean v) { putBool("customColors", v); }
    public static int customA() { return i("gradA", 0xFF4F7CFF); }
    public static int customB() { return i("gradB", 0xFFFF5CA8); }
    public static int customC() { return i("gradC", 0xFF9D5CFF); }
    public static void setCustomColor(int which, int color) {
        putInt(which == 0 ? "gradA" : which == 1 ? "gradB" : "gradC", color);
    }
    public static int customColor(int which) {
        return which == 0 ? customA() : which == 1 ? customB() : customC();
    }
    public static boolean albumColors() { return b("albumColors", true); }
    public static void setAlbumColors(boolean v) { putBool("albumColors", v); }
    public static int fontIndex() { return i("font", 2); }
    public static void setFontIndex(int v) { putInt("font", v); }
    public static float textScale() { return f("textScale", 1.0f); }
    public static void setTextScale(float v) { putFloat("textScale", v); }
    public static int wordEffect() { return i("wordEffect", 1); }
    public static void setWordEffect(int v) { putInt("wordEffect", v); }
    public static int lineEffect() { return i("lineEffect", 0); }
    public static void setLineEffect(int v) { putInt("lineEffect", v); }
    public static int visualizer() { return i("visualizer", 0); }
    public static void setVisualizer(int v) { putInt("visualizer", v); }
    public static int bgMode() { return i("bgMode", 0); }
    public static void setBgMode(int v) { putInt("bgMode", v); }
    public static float brightness() { return f("brightness", 0.65f); }
    public static void setBrightness(float v) { putFloat("brightness", v); }
    public static boolean pixelShift() { return b("pixelShift", true); }
    public static void setPixelShift(boolean v) { putBool("pixelShift", v); }

    public static boolean analogClock() { return b("analogClock", false); }
    public static void setAnalogClock(boolean v) { putBool("analogClock", v); }
    public static boolean albumCard() { return b("albumCard", false); }
    public static void setAlbumCard(boolean v) { putBool("albumCard", v); }
    public static int lyricAlign() { return i("lyricAlign", 1); } // 0 center, 1 left, 2 right
    public static void setLyricAlign(int v) { putInt("lyricAlign", v); }
    public static int lyricYOffset() { int v = i("lyricYOffset", 0); return Math.max(-100, Math.min(100, v)); }
    public static void setLyricYOffset(int v) { putInt("lyricYOffset", v); }

    public static int scriptPref() { return i("scriptPref", 0); }
    public static void setScriptPref(int v) { putInt("scriptPref", v); }
    public static boolean brightnessAuto() { return b("brightnessAuto", false); }
    public static void setBrightnessAuto(boolean v) { putBool("brightnessAuto", v); }
    public static boolean batterySaver() { return b("batterySaver", false); }
    public static void setBatterySaver(boolean v) { putBool("batterySaver", v); }
    public static boolean controlsVisible() { return b("controlsVisible", true); }
    public static void setControlsVisible(boolean v) { putBool("controlsVisible", v); }

    // translation (current line shown under the lyrics, translated on-device via a free API)
    public static boolean translateEnabled() { return b("translateEnabled", false); }
    public static void setTranslateEnabled(boolean v) { putBool("translateEnabled", v); }
    public static String translateLang() { return s("translateLang", "ur"); }
    public static void setTranslateLang(String v) { putStr("translateLang", v); }

    // surfaces
    public static boolean aodEnabled() { return b("aodEnabled", true); }
    public static void setAodEnabled(boolean v) { putBool("aodEnabled", v); }
    public static boolean overlayEnabled() { return b("overlayEnabled", true); }
    public static void setOverlayEnabled(boolean v) { putBool("overlayEnabled", v); }
    public static boolean notifEnabled() { return b("notifEnabled", true); }
    public static void setNotifEnabled(boolean v) { putBool("notifEnabled", v); }
    public static boolean anySurface() { return aodEnabled() || overlayEnabled() || notifEnabled(); }

    // playback
    public static boolean tapSeek() { return b("tapSeek", true); }
    public static void setTapSeek(boolean v) { putBool("tapSeek", v); }
    public static int syncOffsetMs() { return i("syncOffsetMs", 0); }
    public static void setSyncOffsetMs(int v) { putInt("syncOffsetMs", v); }
    public static boolean clockEnabled() { return b("clockEnabled", true); }
    public static void setClockEnabled(boolean v) { putBool("clockEnabled", v); }
    public static boolean weatherEnabled() { return b("weatherEnabled", false); }
    public static void setWeatherEnabled(boolean v) { putBool("weatherEnabled", v); }
    public static String weatherText() { return s("weatherText", ""); }
    public static void setWeather(String txt) {
        p.edit().putString("weatherText", txt == null ? "" : txt).putLong("weatherTime", System.currentTimeMillis()).apply();
    }
    public static long weatherTime() { return l("weatherTime", 0); }

    // files
    public static String photoPath() { return s("photoPath", ""); }
    public static void setPhotoPath(String v) { putStr("photoPath", v); }
    public static boolean photoEnabled() { return b("photoEnabled", false); }
    public static void setPhotoEnabled(boolean v) { putBool("photoEnabled", v); }
    public static String lyricsTreeUri() { return s("lyricsTreeUri", ""); }
    public static void setLyricsTreeUri(String v) { putStr("lyricsTreeUri", v); }

    // widget / onboarding / last track (widget fallback when service is asleep)
    public static int widgetBg() { return i("widgetBg", 1); }
    public static void setWidgetBg(int v) { putInt("widgetBg", v); }
    public static boolean onboardingDone() { return b("onboardingDone", false); }
    public static void setOnboardingDone(boolean v) { putBool("onboardingDone", v); }
    public static String lastTitle() { return s("lastTitle", ""); }
    public static String lastArtist() { return s("lastArtist", ""); }
    public static String lastLine() { return s("lastLine", ""); }
    public static String lastNextLine() { return s("lastNextLine", ""); }
    public static void setLastTrack(String title, String artist) {
        p.edit().putString("lastTitle", title == null ? "" : title)
                .putString("lastArtist", artist == null ? "" : artist).apply();
    }
    public static void setLastLines(String cur, String next) {
        p.edit().putString("lastLine", cur == null ? "" : cur)
                .putString("lastNextLine", next == null ? "" : next).apply();
    }

    public static Set<String> restrictApps() {
        Set<String> v = p.getStringSet("restrictApps", new HashSet<>());
        return v == null ? new HashSet<>() : new HashSet<>(v);
    }
    public static void setRestrictApps(Set<String> v) {
        p.edit().putStringSet("restrictApps", v == null ? new HashSet<>() : v).apply();
    }
    public static boolean appAllowed(String pkg) {
        if (pkg == null) return false;
        Set<String> r = restrictApps();
        return r.isEmpty() || r.contains(pkg);
    }

    // ---------- per-device (Bluetooth) sync offset ----------
    public static Integer deviceOffset(String name) {
        if (name == null || name.isEmpty()) return null;
        String k = "dev_" + name;
        return p.contains(k) ? p.getInt(k, 0) : null;
    }
    public static void rememberDeviceOffset(String name, int v) {
        if (name == null || name.isEmpty()) return;
        putInt("dev_" + name, v);
    }

    // ---------- automatic lyrics downloads ----------
    public static boolean wifiOnlyDownloads() { return b("wifiOnlyDownloads", false); }
    public static void setWifiOnlyDownloads(boolean v) { putBool("wifiOnlyDownloads", v); }

    /** Songs that still need lyrics: "title|artist|durationSec" entries. */
    public static java.util.Set<String> autoRetryKeys() {
        java.util.Set<String> v = p.getStringSet("autoRetryKeys", new HashSet<>());
        return v == null ? new HashSet<>() : new HashSet<>(v);
    }
    public static void setAutoRetryKeys(java.util.Set<String> v) {
        p.edit().putStringSet("autoRetryKeys", v == null ? new HashSet<>() : v).apply();
    }

    // ---------- per-song sync offset memory ----------
    public static String songKey(String title, String artist) {
        String t = (title == null ? "" : title.toLowerCase(java.util.Locale.ROOT)).replaceAll("[^\\p{L}\\p{N} ]+", " ").trim();
        String a = (artist == null ? "" : artist.toLowerCase(java.util.Locale.ROOT)).replaceAll("[^\\p{L}\\p{N} ]+", " ").trim();
        return "off_" + t + "|" + a;
    }
    public static Integer songOffset(String title, String artist) {
        String k = songKey(title, artist);
        return p.contains(k) ? p.getInt(k, 0) : null;
    }
    public static void rememberSongOffset(String title, String artist, int v) {
        putInt(songKey(title, artist), v);
    }

    // ---------- calm typefaces (bundled assets) ----------
    private static Typeface manropeTf;
    private static Typeface nastaliqTf;

    private static Typeface assetTypeface(String path) {
        try {
            Typeface t = Typeface.createFromAsset(appCtx.getAssets(), path);
            if (t != null) {
                try {
                    Typeface b = Typeface.create(t, Typeface.BOLD);
                    if (b != null) return b;
                } catch (Throwable ignored) {}
                return t;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Manrope for Latin, Noto Nastaliq Urdu for Arabic-script lines. */
    public static Typeface calmTypeface(boolean urdu) {
        try {
            if (urdu) {
                if (nastaliqTf == null) nastaliqTf = assetTypeface("fonts/noto_nastaliq_urdu.ttf");
                if (nastaliqTf != null) return nastaliqTf;
            }
            if (manropeTf == null) manropeTf = assetTypeface("fonts/manrope.ttf");
            if (manropeTf != null) return manropeTf;
        } catch (Throwable ignored) {}
        return Typeface.create("sans-serif", Typeface.BOLD);
    }

    public static Typeface typeface() {
        return calmTypeface(false);
    }

    public static boolean isGoogleFont(int idx) {
        return idx >= 0 && idx < FONTS.length && FONTS[idx].length > 3
                && FONTS[idx][3] != null && !FONTS[idx][3].isEmpty();
    }

    public static String googleFamily(int idx) {
        return isGoogleFont(idx) ? FONTS[idx][3] : "";
    }

    public static java.io.File googleFontFile(int idx) {
        if (appCtx == null || idx < 0 || idx >= FONTS.length) return null;
        String slug = FONTS[idx][0].toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]+", "-");
        return new java.io.File(new java.io.File(appCtx.getFilesDir(), "fonts"), slug + ".ttf");
    }

    /** Effective 3-color gradient: album colors > custom > preset. */
    public static int[] resolveColors(Bitmap art) {
        if (albumColors() && art != null) {
            int[] d = Artwork.dominantColors(art, GRADIENTS[gradientPreset()]);
            if (d != null) return d;
        }
        if (customColors()) return new int[]{customA(), customB(), customC()};
        return GRADIENTS[gradientPreset()];
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    public static String colorName(int c) {
        return "#" + Integer.toHexString(c & 0xFFFFFF);
    }

    public static void resetTheme() {
        p.edit().remove("gradPreset").remove("customColors").remove("albumColors")
                .remove("font").remove("textScale").remove("wordEffect").remove("lineEffect")
                .remove("visualizer").remove("bgMode").remove("gradA").remove("gradB").remove("gradC").apply();
    }

    public static float[] rgbOf(int c) {
        return new float[]{Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f};
    }

    public static int makeColor(float r, float g, float b) {
        int ri = Math.round(Math.max(0, Math.min(1, r)) * 255);
        int gi = Math.round(Math.max(0, Math.min(1, g)) * 255);
        int bi = Math.round(Math.max(0, Math.min(1, b)) * 255);
        return Color.rgb(ri, gi, bi);
    }

    public static Set<String> setOf(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
