package com.glowlyrics.app.util;

import android.os.Handler;
import android.os.Looper;
import android.text.Html;

import com.glowlyrics.app.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Translates the current lyric line under the lyrics (free MyMemory API).
 * Best-effort by design: results are cached in memory, failures stay silent,
 * and the UI simply shows no translation when the network/API can't answer.
 * Source language is detected from the dominant script of the line.
 */
public final class Translator {
    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = new HashSet<>();
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Translator() {}

    /** Cached translation or null. Never blocks. */
    public static String get(String lineText) {
        if (lineText == null || lineText.trim().isEmpty()) return null;
        return CACHE.get(key(lineText));
    }

    /** Kick off an async translation if enabled, uncached and not already running. */
    public static void request(String lineText, Runnable onReady) {
        if (!Settings.translateEnabled()) return;
        String text = lineText == null ? "" : lineText.trim();
        if (text.isEmpty() || text.length() > 480) return;
        String src = detectSource(text);
        String tgt = Settings.translateLang();
        if (src.equals(tgt)) return;
        String k = src + "|" + tgt + "|" + text;
        if (CACHE.containsKey(k)) return;
        synchronized (IN_FLIGHT) {
            if (!IN_FLIGHT.add(k)) return;
        }
        EXEC.execute(() -> {
            String out = null;
            try {
                out = fetch(text, src, tgt);
            } catch (Throwable ignored) {}
            synchronized (IN_FLIGHT) { IN_FLIGHT.remove(k); }
            if (out != null && !out.isEmpty() && !out.equalsIgnoreCase(text)) {
                CACHE.put(k, out);
                if (onReady != null) {
                    final Runnable r = onReady;
                    MAIN.post(r::run);
                }
            }
        });
    }

    private static String key(String text) {
        String t = text.trim();
        return detectSource(t) + "|" + Settings.translateLang() + "|" + t;
    }

    private static String fetch(String text, String src, String tgt) throws Exception {
        String url = "https://api.mymemory.translated.net/get?q="
                + URLEncoder.encode(text, "UTF-8")
                + "&langpair=" + src + "|" + tgt;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", "LyricsGlow/1.3 (Android)");
        try {
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            JSONObject o = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            JSONObject data = o.optJSONObject("responseData");
            if (data == null) return null;
            String t = data.optString("translatedText", "");
            if (t.isEmpty() || t.toUpperCase().contains("MYMEMORY WARNING")
                    || t.toUpperCase().contains("QUOTA") || t.toUpperCase().contains("INVALID")) {
                return null;
            }
            try {
                t = Html.fromHtml(t, Html.FROM_HTML_MODE_LEGACY).toString().trim();
            } catch (Throwable ignored) {}
            return t;
        } finally {
            conn.disconnect();
        }
    }

    /** Dominant-script source language guess (good enough for lyric lines). */
    static String detectSource(String s) {
        int deva = 0, arab = 0, hangul = 0, kana = 0, han = 0, cyr = 0, latin = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0x0900 && cp <= 0x097F) deva++;
            else if (cp >= 0x0600 && cp <= 0x06FF) arab++;
            else if (cp >= 0xAC00 && cp <= 0xD7AF) hangul++;
            else if ((cp >= 0x3040 && cp <= 0x30FF)) kana++;
            else if (cp >= 0x4E00 && cp <= 0x9FFF) han++;
            else if (cp >= 0x0400 && cp <= 0x04FF) cyr++;
            else if (Character.isLetter(cp)) latin++;
        }
        int max = Math.max(Math.max(deva, arab), Math.max(hangul, Math.max(kana, Math.max(han, Math.max(cyr, latin)))));
        if (max == deva && deva > 0) return "hi";
        if (max == arab && arab > 0) return "ur";
        if (max == hangul && hangul > 0) return "ko";
        if (max == kana && kana > 0) return "ja";
        if (max == han && han > 0) return "zh";
        if (max == cyr && cyr > 0) return "ru";
        return "en";
    }
}
