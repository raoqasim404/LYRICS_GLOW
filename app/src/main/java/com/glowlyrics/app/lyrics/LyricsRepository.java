package com.glowlyrics.app.lyrics;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.LyricLine;
import com.glowlyrics.app.model.Track;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds synced lyrics for a track, in order:
 * 1) the user's own lyric folder (.lrc/.elrc/.srt/.txt)
 * 2) on-device cache
 * 3) LRCLIB (lrclib.net) - free community database, keyed by title/artist/duration
 * Blocking IO - always call from a background thread.
 */
public class LyricsRepository {
    private final Context ctx;

    public LyricsRepository(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public List<LyricLine> load(Track t) {
        if (t == null) return new ArrayList<>();
        try {
            String local = findLocalText(t);
            if (local != null && !local.trim().isEmpty()) {
                List<LyricLine> parsed = LrcParser.parse(local, t.durationMs);
                if (!parsed.isEmpty()) return parsed;
            }
        } catch (Throwable ignored) {}
        try {
            String cached = readCache(t);
            if (cached != null && !cached.trim().isEmpty()) {
                List<LyricLine> parsed = LrcParser.parse(cached, t.durationMs);
                if (!parsed.isEmpty()) return parsed;
            }
        } catch (Throwable ignored) {}
        try {
            String online = fetchOnline(t);
            if (online != null && !online.trim().isEmpty()) {
                saveCache(t, online);
                return LrcParser.parse(online, t.durationMs);
            }
        } catch (Throwable ignored) {}
        return new ArrayList<>();
    }

    public void clearCache() {
        try {
            File d = cacheDir();
            File[] fs = d.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        } catch (Throwable ignored) {}
    }

    // ---------- your own files ----------

    private String findLocalText(Track t) throws Exception {
        String uriStr = Settings.lyricsTreeUri();
        if (uriStr == null || uriStr.isEmpty()) return null;
        Uri tree = Uri.parse(uriStr);
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
        String[] proj = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
        };
        String titleNorm = norm(t.title);
        String artistNorm = norm(t.artist);
        String artistFirst = artistNorm.isEmpty() ? "" : firstToken(artistNorm);
        String bestDoc = null;
        int bestScore = -1;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(children, proj, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    if (name == null) continue;
                    String lower = name.toLowerCase();
                    if (!(lower.endsWith(".lrc") || lower.endsWith(".elrc") || lower.endsWith(".srt") || lower.endsWith(".txt"))) continue;
                    String fn = norm(name);
                    int score = 0;
                    if (!titleNorm.isEmpty() && fn.contains(titleNorm)) score += 4;
                    else if (!titleNorm.isEmpty() && fn.contains(firstToken(titleNorm))) score += 2;
                    if (!artistNorm.isEmpty() && fn.contains(artistNorm)) score += 3;
                    else if (!artistFirst.isEmpty() && fn.contains(artistFirst)) score += 1;
                    if (score > bestScore) { bestScore = score; bestDoc = c.getString(0); }
                }
            }
        } finally {
            if (c != null) c.close();
        }
        if (bestDoc == null || bestScore < 4) return null;
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, bestDoc);
        InputStream in = ctx.getContentResolver().openInputStream(doc);
        if (in == null) return null;
        try {
            return readAll(in);
        } finally {
            in.close();
        }
    }

    private static String firstToken(String normalized) {
        String[] parts = normalized.split(" ");
        return parts.length > 0 ? parts[0] : normalized;
    }

    private static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    // ---------- cache ----------

    private File cacheDir() {
        File d = new File(ctx.getFilesDir(), "lyrics_cache");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File cacheFile(Track t) {
        String key = (t.title == null ? "" : t.title.toLowerCase().trim()) + "|"
                + (t.artist == null ? "" : t.artist.toLowerCase().trim()) + "|"
                + (t.durationMs / 1000);
        return new File(cacheDir(), sha1(key) + ".lrc");
    }

    private String readCache(Track t) throws Exception {
        File f = cacheFile(t);
        if (!f.exists()) return null;
        FileInputStream in = new FileInputStream(f);
        try { return readAll(in); } finally { in.close(); }
    }

    private void saveCache(Track t, String text) {
        try {
            FileOutputStream out = new FileOutputStream(cacheFile(t));
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable ignored) {}
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s.hashCode());
        }
    }

    // ---------- LRCLIB ----------

    private String fetchOnline(Track t) throws Exception {
        String title = t.title == null ? "" : t.title.trim();
        String artist = t.artist == null ? "" : t.artist.trim();
        if (title.isEmpty()) return null;

        // 1) exact get (best match when duration is known)
        if (t.durationMs > 3000) {
            String url = "https://lrclib.net/api/get?track_name=" + enc(title)
                    + "&artist_name=" + enc(artist)
                    + "&duration=" + Math.max(1, t.durationMs / 1000);
            String body = httpGet(url);
            if (body != null) {
                JSONObject o = new JSONObject(body);
                String synced = optString(o, "syncedLyrics");
                if (synced != null && !synced.trim().isEmpty() && !o.optBoolean("instrumental", false)) return synced;
                String plain = optString(o, "plainLyrics");
                if (plain != null && !plain.trim().isEmpty() && !o.optBoolean("instrumental", false)) return plain;
            }
        }
        // 2) search, choose the result whose duration is closest
        String url = "https://lrclib.net/api/search?track_name=" + enc(title)
                + (artist.isEmpty() ? "" : "&artist_name=" + enc(artist));
        String body = httpGet(url);
        if (body == null) return null;
        JSONArray arr = new JSONArray(body);
        JSONObject best = null;
        long bestDiff = Long.MAX_VALUE;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optBoolean("instrumental", false)) continue;
            String synced = optString(o, "syncedLyrics");
            String plain = optString(o, "plainLyrics");
            if ((synced == null || synced.trim().isEmpty()) && (plain == null || plain.trim().isEmpty())) continue;
            long dur = o.optLong("duration", 0) * 1000;
            long diff = (t.durationMs > 0 && dur > 0) ? Math.abs(dur - t.durationMs) : (i * 1000L);
            if (diff < bestDiff) { bestDiff = diff; best = o; }
        }
        if (best == null) return null;
        String synced = optString(best, "syncedLyrics");
        if (synced != null && !synced.trim().isEmpty()) return synced;
        return optString(best, "plainLyrics");
    }

    private static String optString(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return null;
        return o.optString(k, null);
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "LyricsGlow/1.0 (Android)");
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code != 200) return null;
            return readAll(conn.getInputStream());
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        byte[] data;
        InputStream use = in;
        while ((n = use.read(buf)) > 0) bos.write(buf, 0, n);
        data = bos.toByteArray();
        return new String(data, StandardCharsets.UTF_8);
    }
}
