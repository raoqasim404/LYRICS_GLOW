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
    private volatile String lastSource = "";
    private volatile boolean lastWasPlain;

    public String lastSource() { return lastSource; }
    public boolean lastWasPlain() { return lastWasPlain; }

    /** True when the source text carries no per-line timestamps (plain lyrics). */
    static boolean textIsPlain(String text) {
        if (text == null) return true;
        if (text.contains("-->")) return false; // SRT is timed
        return !java.util.regex.Pattern.compile("\\[\\d{1,2}:\\d{2}").matcher(text).find();
    }

    private void markPlain(String text) { lastWasPlain = textIsPlain(text); }

    public LyricsRepository(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public List<LyricLine> load(Track t) {
        if (t == null) return new ArrayList<>();
        try {
            String local = findLocalText(t);
            if (local != null && !local.trim().isEmpty()) {
                List<LyricLine> parsed = LrcParser.parse(local, t.durationMs);
                if (!parsed.isEmpty()) { lastSource = "your files"; markPlain(local); return parsed; }
            }
        } catch (Throwable ignored) {}
        try {
            String cached = readCache(t);
            if (cached != null && !cached.trim().isEmpty()) {
                List<LyricLine> parsed = LrcParser.parse(cached, t.durationMs);
                if (!parsed.isEmpty()) { lastSource = "cache"; markPlain(cached); return parsed; }
            }
        } catch (Throwable ignored) {}
        try {
            String online = fetchOnline(t);
            if (online != null && !online.trim().isEmpty()) {
                saveCache(t, online);
                lastSource = "LRCLIB online";
                markPlain(online);
                return LrcParser.parse(online, t.durationMs);
            }
        } catch (Throwable ignored) {}
        lastSource = "not found";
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

        // Collect lyric files: picked folder plus up to two levels of subfolders.
        List<String[]> lyricFiles = new ArrayList<>(); // [documentId, displayName]
        java.util.ArrayDeque<String[]> queue = new java.util.ArrayDeque<>();
        queue.add(new String[]{rootId, "0"});
        while (!queue.isEmpty() && lyricFiles.size() < 400) {
            String[] cur = queue.poll();
            int depth = Integer.parseInt(cur[1]);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, cur[0]);
            String[] proj = {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(children, proj, null, null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        String id = c.getString(0);
                        String name = c.getString(1);
                        String mime = c.getString(2);
                        if (id == null || name == null) continue;
                        String lower = name.toLowerCase(java.util.Locale.US);
                        boolean isLyric = lower.endsWith(".lrc") || lower.endsWith(".elrc")
                                || lower.endsWith(".srt") || lower.endsWith(".txt");
                        boolean isFolder = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                        if (isLyric) {
                            if (lyricFiles.size() < 400) lyricFiles.add(new String[]{id, name});
                        } else if (isFolder && depth < 2) {
                            queue.add(new String[]{id, String.valueOf(depth + 1)});
                        }
                    }
                }
            } finally {
                if (c != null) c.close();
            }
        }
        if (lyricFiles.isEmpty()) return null;

        String titleNorm = norm(t.title);
        String artistNorm = norm(t.artist);
        String bestDoc = null;
        int bestScore = -1;
        for (String[] f : lyricFiles) {
            int score = filenameScore(f[1], titleNorm, artistNorm);
            if (score > bestScore) { bestScore = score; bestDoc = f[0]; }
        }

        // Filenames on phones are often messy - also peek at [ti:]/[ar:] tags
        // inside promising candidates and let the tags vote too.
        int checked = 0;
        for (String[] f : lyricFiles) {
            if (checked >= 60) break;
            int fscore = filenameScore(f[1], titleNorm, artistNorm);
            boolean promising = fscore >= 2 || bestScore < 6;
            if (!promising) continue;
            checked++;
            String header = readHeaderText(tree, f[0], 6000);
            if (header == null) continue;
            int score = fscore;
            String ti = extractTag(header, "ti");
            String ar = extractTag(header, "ar");
            if (ti != null) {
                String tiNorm = norm(ti);
                if (!titleNorm.isEmpty() && tiNorm.equals(titleNorm)) score += 8;
                else score += tokenOverlap(tiNorm, titleNorm) * 2;
            }
            if (ar != null && !artistNorm.isEmpty()) {
                String arNorm = norm(ar);
                if (arNorm.equals(artistNorm)) score += 3;
                else if (tokenOverlap(arNorm, artistNorm) > 0) score += 1;
            }
            if (score > bestScore) { bestScore = score; bestDoc = f[0]; }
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

    private static int filenameScore(String fileName, String titleNorm, String artistNorm) {
        String fn = norm(fileName);
        int score = 0;
        if (!titleNorm.isEmpty() && fn.contains(titleNorm)) score += 4;
        else if (!titleNorm.isEmpty() && fn.contains(firstToken(titleNorm))) score += 2;
        if (!artistNorm.isEmpty() && fn.contains(artistNorm)) score += 3;
        else if (!artistNorm.isEmpty() && fn.contains(firstToken(artistNorm))) score += 1;
        return score;
    }

    private static int tokenOverlap(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        java.util.Set<String> setA = new java.util.HashSet<>();
        java.util.Set<String> setB = new java.util.HashSet<>();
        for (String tok : a.split("\\s+")) if (!tok.isEmpty()) setA.add(tok);
        for (String tok : b.split("\\s+")) if (!tok.isEmpty()) setB.add(tok);
        int n = 0;
        for (String tok : setA) if (setB.contains(tok)) n++;
        return n;
    }

    private static String extractTag(String text, String key) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?im)^\\[" + key + ":([^\\]]*)\\]").matcher(text);
            if (m.find()) {
                String v = m.group(1);
                return v == null ? null : v.trim();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private String readHeaderText(Uri tree, String docId, int maxBytes) {
        InputStream in = null;
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, docId);
            in = ctx.getContentResolver().openInputStream(doc);
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int remaining = maxBytes;
            int n;
            while (remaining > 0 && (n = in.read(buf, 0, Math.min(buf.length, remaining))) > 0) {
                bos.write(buf, 0, n);
                remaining -= n;
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String firstToken(String normalized) {
        String[] parts = normalized.split(" ");
        return parts.length > 0 ? parts[0] : normalized;
    }

    /**
     * Unicode-aware normalization: keeps letters, digits and combining marks
     * from EVERY script (Urdu, Hindi, Korean, Japanese, Arabic...) instead of
     * deleting everything outside a-z. Latin diacritics are folded (é -> e)
     * via NFD + dropping Latin combining marks; Indic vowel signs survive.
     */
    static String norm(String s) {
        if (s == null) return "";
        String nfd = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(nfd.length());
        int lastKept = -1;
        for (int i = 0; i < nfd.length(); ) {
            int cp = nfd.codePointAt(i);
            i += Character.charCount(cp);
            cp = Character.toLowerCase(cp);
            int type = Character.getType(cp);
            boolean keep;
            if (type == Character.NON_SPACING_MARK) {
                // fold Latin/Greek/Cyrillic accents away; keep marks for other scripts
                keep = !(lastKept >= 0 && lastKept < 0x0250);
            } else {
                keep = Character.isLetterOrDigit(cp)
                        || type == Character.COMBINING_SPACING_MARK
                        || type == Character.ENCLOSING_MARK;
            }
            if (keep) {
                sb.appendCodePoint(cp);
                lastKept = cp;
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
        }
        // recompose (NFD splits Hangul syllables into Jamo; NFC restores them)
        return java.text.Normalizer.normalize(sb.toString().replaceAll("\\s+", " ").trim(),
                java.text.Normalizer.Form.NFC);
    }

    // ---------- cache index (for export/import) ----------

    private static final Object INDEX_LOCK = new Object();

    private File indexFile() { return new File(cacheDir(), "cache_index.tsv"); }

    private java.util.LinkedHashMap<String, String[]> readIndex() {
        java.util.LinkedHashMap<String, String[]> map = new java.util.LinkedHashMap<>();
        try {
            File f = indexFile();
            if (!f.exists()) return map;
            String content = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (String ln : content.split("\n")) {
                if (ln.isEmpty()) continue;
                String[] parts = ln.split("\t", -1);
                if (parts.length >= 4) {
                    map.put(parts[0], new String[]{unesc(parts[1]), unesc(parts[2]), parts[3]});
                }
            }
        } catch (Throwable ignored) {}
        return map;
    }

    private void writeIndex(java.util.LinkedHashMap<String, String[]> map) {
        try {
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, String[]> e : map.entrySet()) {
                sb.append(e.getKey()).append('\t')
                        .append(esc(e.getValue()[0])).append('\t')
                        .append(esc(e.getValue()[1])).append('\t')
                        .append(e.getValue()[2]).append('\n');
            }
            java.nio.file.Files.write(indexFile().toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {}
    }

    private static String esc(String v) {
        if (v == null) return "";
        return v.replace("%", "%25").replace("\t", "%09").replace("\n", "%0A").replace("\r", "%0D");
    }

    private static String unesc(String v) {
        if (v == null) return "";
        return v.replace("%0D", "\r").replace("%0A", "\n").replace("%09", "\t").replace("%25", "%");
    }

    private void indexPut(Track t) {
        try {
            synchronized (INDEX_LOCK) {
                java.util.LinkedHashMap<String, String[]> map = readIndex();
                String sha = cacheFile(t).getName().replace(".lrc", "");
                map.put(sha, new String[]{t.title == null ? "" : t.title,
                        t.artist == null ? "" : t.artist, String.valueOf(Math.max(0, t.durationMs / 1000))});
                writeIndex(map);
            }
        } catch (Throwable ignored) {}
    }

    public boolean isCached(Track t) {
        try {
            if (t == null) return false;
            File f = resolveCacheFile(t);
            return f.exists() && f.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Bundle every saved lyric + remembered offsets into one JSON document. */
    public String exportLibraryJson() throws Exception {
        JSONObject root = new JSONObject();
        JSONArray songs = new JSONArray();
        synchronized (INDEX_LOCK) {
            java.util.LinkedHashMap<String, String[]> map = readIndex();
            File dir = cacheDir();
            for (java.util.Map.Entry<String, String[]> e : map.entrySet()) {
                File f = new File(dir, e.getKey() + ".lrc");
                if (!f.exists()) continue;
                String text = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                JSONObject o = new JSONObject();
                o.put("title", e.getValue()[0]);
                o.put("artist", e.getValue()[1]);
                o.put("durationSec", Long.parseLong(e.getValue()[2]));
                o.put("text", text);
                songs.put(o);
            }
        }
        root.put("app", "LyricsGlow");
        root.put("version", 1);
        root.put("songs", songs);
        JSONObject offsets = new JSONObject();
        try {
            for (java.util.Map.Entry<?, ?> e : Settings.get().getAll().entrySet()) {
                String k = String.valueOf(e.getKey());
                if ((k.startsWith("off_") || k.startsWith("dev_"))
                        && e.getValue() instanceof Integer) {
                    offsets.put(k, e.getValue());
                }
            }
        } catch (Throwable ignored) {}
        root.put("offsets", offsets);
        return root.toString();
    }

    /** Restore a bundle produced by exportLibraryJson. Returns songs imported. */
    public int importLibraryJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONArray songs = root.optJSONArray("songs");
        int count = 0;
        if (songs != null) {
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) continue;
                String text = o.optString("text", "");
                if (text.trim().isEmpty()) continue;
                Track t = new Track();
                t.title = o.optString("title", "");
                t.artist = o.optString("artist", "");
                t.durationMs = o.optLong("durationSec", 0) * 1000L;
                saveCache(t, text);
                count++;
            }
        }
        JSONObject offsets = root.optJSONObject("offsets");
        if (offsets != null) {
            try {
                android.content.SharedPreferences.Editor ed = Settings.get().edit();
                java.util.Iterator<String> it = offsets.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (k.startsWith("off_") || k.startsWith("dev_")) {
                        ed.putInt(k, offsets.optInt(k, 0));
                    }
                }
                ed.apply();
            } catch (Throwable ignored) {}
        }
        return count;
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


    /**
     * Cache lookup that tolerates the small real differences between
     * sources: MediaStore duration (bulk download) vs player session
     * duration (playback) routinely differ by a second or two, and titles
     * by bracketed suffixes like "(Official Audio)". The exact-second hash
     * missed in all those cases and showed "no lyrics" for songs whose
     * lyrics were already downloaded.
     */
    private File resolveCacheFile(Track t) {
        File exact = cacheFile(t);
        if (exact.exists()) return exact;
        try {
            String sha = bestCacheMatch(readIndex(), t.title, t.artist, t.durationMs);
            if (sha != null) {
                File f = new File(cacheDir(), sha + ".lrc");
                if (f.exists()) return f;
            }
        } catch (Throwable ignored) {}
        return exact;
    }

    private static String stripBrackets(String s) {
        if (s == null) return "";
        return s.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}", " ");
    }

    /**
     * Pure matcher (unit-tested). Index maps sha -> [title, artist, durationSec].
     * Returns the best-matching sha, or null. Title must match (exact, bracket-
     * stripped, or containment), artist must match/contain or be unknown, and
     * durations must agree within 3 seconds when both are known.
     */
    static String bestCacheMatch(java.util.Map<String, String[]> index,
                                 String title, String artist, long durationMs) {
        if (index == null || index.isEmpty()) return null;
        String wantT = norm(title);
        String wantTs = norm(stripBrackets(title));
        String wantA = norm(artist);
        long wantSec = durationMs > 0 ? durationMs / 1000 : -1;
        String best = null;
        long bestDelta = Long.MAX_VALUE;
        int bestScore = -1;
        for (java.util.Map.Entry<String, String[]> e : index.entrySet()) {
            String[] v = e.getValue();
            if (v == null || v.length < 3) continue;
            String t = norm(v[0]);
            String ts = norm(stripBrackets(v[0]));
            String a = norm(v[1]);
            int score;
            if (wantT.equals(t) && !wantT.isEmpty()) score = 3;
            else if (!wantTs.isEmpty() && wantTs.equals(ts)) score = 2;
            else if (wantTs.length() >= 4 && ts.length() >= 4
                    && (ts.contains(wantTs) || wantTs.contains(ts))) score = 1;
            else continue;
            boolean artistOk = wantA.isEmpty() || a.isEmpty() || wantA.equals(a)
                    || a.contains(wantA) || wantA.contains(a);
            if (!artistOk) continue;
            if (wantA.equals(a) && !wantA.isEmpty()) score += 1;
            long sec = -1;
            try { sec = Long.parseLong(v[2]); } catch (Throwable ignored) {}
            long delta = (wantSec >= 0 && sec >= 0) ? Math.abs(wantSec - sec) : 0;
            if (wantSec >= 0 && sec >= 0 && delta > 3) continue;
            if (score > bestScore || (score == bestScore && delta < bestDelta)) {
                best = e.getKey();
                bestScore = score;
                bestDelta = delta;
            }
        }
        return best;
    }

    private String readCache(Track t) throws Exception {
        File f = resolveCacheFile(t);
        if (!f.exists()) return null;
        FileInputStream in = new FileInputStream(f);
        try { return readAll(in); } finally { in.close(); }
    }

    private void saveCache(Track t, String text) {
        try {
            FileOutputStream out = new FileOutputStream(cacheFile(t));
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.close();
            indexPut(t);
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
        String title0 = t.title == null ? "" : t.title.trim();
        if (title0.isEmpty()) return null;
        String artist0 = t.artist == null ? "" : t.artist.trim();

        // Query variants: exact metadata, cleaned metadata (no feat./remaster/live),
        // cleaned title alone, exact title alone.
        List<String[]> variants = new ArrayList<>();
        addVariant(variants, title0, artist0);
        addVariant(variants, cleanTitle(title0), cleanArtist(artist0));
        addVariant(variants, cleanTitle(title0), "");
        addVariant(variants, title0, "");

        // 1) Exact-match endpoint with duration (first two variants)
        if (t.durationMs > 3000) {
            for (int i = 0; i < Math.min(2, variants.size()); i++) {
                String[] v = variants.get(i);
                String url = "https://lrclib.net/api/get?track_name=" + enc(v[0])
                        + "&artist_name=" + enc(v[1])
                        + "&duration=" + Math.max(1, t.durationMs / 1000);
                String body = httpGet(url);
                if (body == null) continue;
                JSONObject o = new JSONObject(body);
                if (o.optBoolean("instrumental", false)) continue;
                String synced = optString(o, "syncedLyrics");
                if (synced != null && !synced.trim().isEmpty()) return synced;
                String plain = optString(o, "plainLyrics");
                if (plain != null && !plain.trim().isEmpty()) return plain;
            }
        }

        // 2) Search variants and score every candidate: title/artist similarity +
        // duration closeness. Synced lyrics are strongly preferred.
        JSONObject bestSynced = null;
        double bestSyncedScore = -1;
        double bestSyncedTitleJac = -1;
        JSONObject bestAny = null;
        double bestAnyScore = -1;
        for (int vi = 0; vi < Math.min(3, variants.size()); vi++) {
            String[] v = variants.get(vi);
            String url = "https://lrclib.net/api/search?track_name=" + enc(v[0])
                    + (v[1].isEmpty() ? "" : "&artist_name=" + enc(v[1]));
            String body = httpGet(url);
            if (body == null) continue;
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || o.optBoolean("instrumental", false)) continue;
                String synced = optString(o, "syncedLyrics");
                String plain = optString(o, "plainLyrics");
                boolean hasSynced = synced != null && !synced.trim().isEmpty();
                boolean hasPlain = plain != null && !plain.trim().isEmpty();
                if (!hasSynced && !hasPlain) continue;
                double score = scoreCandidate(o, t);
                if (hasSynced && score > bestSyncedScore) {
                    bestSyncedScore = score;
                    bestSynced = o;
                    bestSyncedTitleJac = jaccard(norm(optString(o, "trackName")), norm(t.title));
                }
                if (score > bestAnyScore) { bestAnyScore = score; bestAny = o; }
            }
        }
        if (bestSynced != null && bestSyncedScore >= 30) return optString(bestSynced, "syncedLyrics");
        if (bestAny != null && bestAnyScore >= 35) {
            String synced = optString(bestAny, "syncedLyrics");
            if (synced != null && !synced.trim().isEmpty()) return synced;
            return optString(bestAny, "plainLyrics");
        }
        // Borderline synced match: only trust it when the TITLE is a strong
        // match. Showing the wrong song's lyrics is worse than none at all.
        if (bestSynced != null && bestSyncedScore >= 24 && bestSyncedTitleJac >= 0.55) {
            return optString(bestSynced, "syncedLyrics");
        }
        return null;
    }

    /** One LRCLIB search hit, for the "wrong song? pick another match" picker. */
    public static final class Candidate {
        public String title = "";
        public String artist = "";
        public String album = "";
        public long durationSec;
        public boolean synced;
        public double score;
        public String lyricsText = "";
    }

    /** Ranked online candidates for a track (best first). Blocking IO. */
    public List<Candidate> fetchCandidates(Track t) throws Exception {
        List<Candidate> out = new ArrayList<>();
        if (t == null || t.title == null || t.title.trim().isEmpty()) return out;
        String title0 = t.title.trim();
        String artist0 = t.artist == null ? "" : t.artist.trim();
        List<String[]> variants = new ArrayList<>();
        addVariant(variants, title0, artist0);
        addVariant(variants, cleanTitle(title0), cleanArtist(artist0));
        addVariant(variants, cleanTitle(title0), "");
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int vi = 0; vi < Math.min(3, variants.size()); vi++) {
            String[] v = variants.get(vi);
            String url = "https://lrclib.net/api/search?track_name=" + enc(v[0])
                    + (v[1].isEmpty() ? "" : "&artist_name=" + enc(v[1]));
            String body = httpGet(url);
            if (body == null) continue;
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length() && out.size() < 24; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || o.optBoolean("instrumental", false)) continue;
                String synced = optString(o, "syncedLyrics");
                String plain = optString(o, "plainLyrics");
                boolean hasSynced = synced != null && !synced.trim().isEmpty();
                boolean hasPlain = plain != null && !plain.trim().isEmpty();
                if (!hasSynced && !hasPlain) continue;
                String key = norm(optString(o, "trackName")) + "|" + norm(optString(o, "artistName"))
                        + "|" + o.optLong("duration", 0);
                if (!seen.add(key)) continue;
                Candidate c = new Candidate();
                c.title = optString(o, "trackName") == null ? "" : optString(o, "trackName");
                c.artist = optString(o, "artistName") == null ? "" : optString(o, "artistName");
                c.album = optString(o, "albumName") == null ? "" : optString(o, "albumName");
                c.durationSec = o.optLong("duration", 0);
                c.synced = hasSynced;
                c.score = scoreCandidate(o, t);
                c.lyricsText = hasSynced ? synced : plain;
                out.add(c);
            }
        }
        out.sort((a, b) -> Double.compare(b.score, a.score));
        if (out.size() > 8) return new ArrayList<>(out.subList(0, 8));
        return out;
    }

    /** Apply a user-picked candidate: cache it for this track and parse it. */
    public List<LyricLine> applyCandidate(Track t, Candidate c) {
        if (t == null || c == null || c.lyricsText == null || c.lyricsText.trim().isEmpty()) {
            return new ArrayList<>();
        }
        saveCache(t, c.lyricsText);
        lastSource = "picked by you";
        markPlain(c.lyricsText);
        return LrcParser.parse(c.lyricsText, t.durationMs);
    }

    private static void addVariant(List<String[]> variants, String title, String artist) {
        String ti = title == null ? "" : title.trim();
        String ar = artist == null ? "" : artist.trim();
        if (ti.isEmpty()) return;
        for (String[] v : variants) if (v[0].equals(ti) && v[1].equals(ar)) return;
        variants.add(new String[]{ti, ar});
    }

    private static String cleanTitle(String title) {
        if (title == null) return "";
        String s = title;
        s = s.replaceAll("(?i)\\s*[-\\(\\[][^\\]\\)]*(feat\\.|ft\\.|featuring)[^\\]\\)]*[\\]\\)]", "");
        s = s.replaceAll("(?i)\\s+-\\s+(remaster.*|live.*|optimized.*|karaoke.*|instrumental.*|sped up.*|slowed.*|8d.*)$", "");
        s = s.replaceAll("(?i)\\s*\\(\\s*(remaster.*|live.*|karaoke.*|instrumental.*|sped up.*|slowed.*|explicit.*|dirty.*|clean.*|radio edit.*|extended.*)\\)", "");
        s = s.replaceAll("(?i)\\s+(feat\\.|ft\\.|featuring)\\s+.*$", "");
        s = s.replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? title.trim() : s;
    }

    private static String cleanArtist(String artist) {
        if (artist == null) return "";
        String s = artist.split("(?i)\\s+(feat\\.|ft\\.|featuring|with)\\s+")[0];
        s = s.split(",")[0].split(" & ")[0].trim();
        return s;
    }

    private double scoreCandidate(JSONObject o, Track t) {
        double score = 0;
        String candTitle = norm(optString(o, "trackName") == null ? "" : optString(o, "trackName"));
        String myTitle = norm(t.title);
        score += 50 * jaccard(candTitle, myTitle);
        String candArtist = norm(optString(o, "artistName") == null ? "" : optString(o, "artistName"));
        String myArtist = norm(cleanArtist(t.artist));
        if (!myArtist.isEmpty()) score += 30 * jaccard(candArtist, myArtist);
        else score += 10;
        long dur = o.optLong("duration", 0) * 1000L;
        if (t.durationMs > 3000 && dur > 0) {
            long diffSec = Math.abs(dur - t.durationMs) / 1000;
            if (diffSec <= 2) score += 20;
            else if (diffSec <= 5) score += 12;
            else if (diffSec <= 10) score += 4;
            else score -= Math.min(40, diffSec);
            if (diffSec > 10) score -= 25; // remix/live/sped-up lengths rarely match
        }
        int want = Settings.scriptPref();
        if (want > 0) {
            int pref = scriptOfCandidate(o);
            if (pref == want) score += 18;
            else if (pref != 0) score -= 10;
        }
        return score;
    }

    static double jaccard(String a, String b) {
        java.util.Set<String> sa = tokenSet(a);
        java.util.Set<String> sb = tokenSet(b);
        if (sa.isEmpty() || sb.isEmpty()) return 0;
        int inter = 0;
        for (String x : sa) if (sb.contains(x)) inter++;
        int union = sa.size() + sb.size() - inter;
        return union == 0 ? 0 : (double) inter / (double) union;
    }

    private static java.util.Set<String> tokenSet(String s) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (s != null) for (String tok : s.split("\\s+")) if (!tok.isEmpty()) out.add(tok);
        return out;
    }

    private int scriptOfCandidate(JSONObject o) {
        String s = optString(o, "syncedLyrics");
        if (s == null || s.trim().isEmpty()) s = optString(o, "plainLyrics");
        return detectScript(s);
    }

    /** 0 unknown, 1 romanised/Latin, 2 Hindi, 3 Japanese, 4 Korean, 5 Chinese, 6 Russian, 7 Arabic. */
    private static int detectScript(String text) {
        if (text == null || text.isEmpty()) return 0;
        int latin = 0, deva = 0, kana = 0, hangul = 0, han = 0, cyrl = 0, arab = 0;
        int limit = Math.min(text.length(), 4000);
        for (int i = 0; i < limit; i++) {
            char ch = text.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) latin++;
            else if (ch >= 0x0900 && ch <= 0x097F) deva++;
            else if (ch >= 0x3040 && ch <= 0x30FF) kana++;
            else if (ch >= 0xAC00 && ch <= 0xD7AF) hangul++;
            else if (ch >= 0x4E00 && ch <= 0x9FFF) han++;
            else if (ch >= 0x0400 && ch <= 0x04FF) cyrl++;
            else if (ch >= 0x0600 && ch <= 0x06FF) arab++;
        }
        int best = 1, bestN = latin;
        if (deva > bestN) { best = 2; bestN = deva; }
        if (kana > bestN) { best = 3; bestN = kana; }
        if (hangul > bestN) { best = 4; bestN = hangul; }
        if (han > bestN) { best = 5; bestN = han; }
        if (cyrl > bestN) { best = 6; bestN = cyrl; }
        if (arab > bestN) { best = 7; bestN = arab; }
        return bestN == 0 ? 0 : best;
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
