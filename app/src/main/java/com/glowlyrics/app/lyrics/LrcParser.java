package com.glowlyrics.app.lyrics;

import com.glowlyrics.app.model.LyricLine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parsers for .lrc / enhanced .elrc (word-timed), .srt and plain .txt lyrics.
 * Pure Java - no Android dependencies, so timing logic stays easy to reason about.
 */
public final class LrcParser {
    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>");
    private static final Pattern OFFSET_TAG = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]");
    private static final Pattern SRT_TIME = Pattern.compile("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})");

    private LrcParser() {}

    public static List<LyricLine> parse(String content, long durationMs) {
        List<LyricLine> out = new ArrayList<>();
        if (content == null || content.trim().isEmpty()) return out;
        try {
            if (content.contains("-->")) {
                parseSrt(content, out);
            } else {
                parseLrc(content, out);
                if (out.isEmpty()) parsePlain(content, durationMs, out);
            }
        } catch (Throwable ignored) {
            // never let a weird file crash the lyric pipeline
        }
        finish(out, durationMs);
        return out;
    }

    private static void parseLrc(String content, List<LyricLine> out) {
        Matcher om = OFFSET_TAG.matcher(content);
        long offset = 0;
        if (om.find()) {
            try { offset = Long.parseLong(om.group(1)); } catch (Throwable ignored) {}
        }
        String[] rawLines = content.split("\\r?\\n");
        for (String raw : rawLines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            // collect leading [mm:ss.xx] tags (a line can carry several)
            List<Long> tags = new ArrayList<>();
            Matcher m = TIME_TAG.matcher(line);
            int consumedEnd = 0;
            while (true) {
                m.region(consumedEnd, line.length());
                if (m.lookingAt()) {
                    tags.add(toMs(m.group(1), m.group(2), m.group(3)) - offset); // positive offset = earlier
                    consumedEnd = m.end();
                } else break;
            }
            if (tags.isEmpty()) continue; // metadata lines like [ti:...] [ar:...]
            String rest = line.substring(consumedEnd).trim();
            for (long start : tags) {
                LyricLine ll = new LyricLine();
                ll.startMs = Math.max(0, start);
                parseWords(rest, ll, offset);
                out.add(ll);
            }
        }
    }

    /** Extracts enhanced-LRC word timings (<mm:ss.xx>word) when present. */
    private static void parseWords(String rest, LyricLine ll, long offset) {
        Matcher wm = WORD_TAG.matcher(rest);
        List<LyricLine.Word> words = new ArrayList<>();
        int lastTagEnd = -1;
        long lastTagTime = 0;
        boolean found = false;
        while (wm.find()) {
            found = true;
            if (lastTagEnd >= 0) {
                addWordChunk(rest.substring(lastTagEnd, wm.start()), lastTagTime, words);
            }
            lastTagTime = Math.max(0, toMs(wm.group(1), wm.group(2), wm.group(3)) - offset);
            lastTagEnd = wm.end();
        }
        if (found) {
            if (lastTagEnd >= 0) addWordChunk(rest.substring(lastTagEnd), lastTagTime, words);
            // text before the first word tag belongs to the first word's chunk handling:
            // if the line starts with plain text, give it to the first word.
            String before = rest.substring(0, rest.indexOf('<')).trim();
            if (!before.isEmpty() && !words.isEmpty()) {
                words.get(0).text = before + (words.get(0).text.isEmpty() ? "" : " ") + words.get(0).text;
                words.get(0).startMs = ll.startMs;
                words.get(0).hasTiming = true;
            }
            if (!words.isEmpty()) {
                ll.words = words;
                StringBuilder sb = new StringBuilder();
                for (LyricLine.Word w : words) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(w.text);
                }
                ll.text = sb.toString().trim();
                return;
            }
        }
        ll.text = WORD_TAG.matcher(rest).replaceAll("").trim();
    }

    private static void addWordChunk(String chunk, long atMs, List<LyricLine.Word> words) {
        String[] tokens = chunk.trim().split("\\s+");
        for (String tok : tokens) {
            if (tok.isEmpty()) continue;
            LyricLine.Word w = new LyricLine.Word();
            w.text = tok;
            w.startMs = atMs;
            w.hasTiming = true;
            words.add(w);
        }
    }

    private static void parseSrt(String content, List<LyricLine> out) {
        String[] blocks = content.split("\\r?\\n\\s*\\r?\\n");
        for (String block : blocks) {
            Matcher m = SRT_TIME.matcher(block);
            if (!m.find()) continue;
            LyricLine ll = new LyricLine();
            ll.startMs = srtMs(m.group(1), m.group(2), m.group(3), m.group(4));
            ll.endMs = srtMs(m.group(5), m.group(6), m.group(7), m.group(8));
            String tail = block.substring(m.end()).trim();
            tail = tail.replaceAll("<[^>]+>", "").replaceAll("\\{[^}]+\\}", "").trim();
            ll.text = tail.replaceAll("\\s+", " ");
            if (!ll.text.isEmpty()) out.add(ll);
        }
    }

    private static void parsePlain(String content, long durationMs, List<LyricLine> out) {
        String[] rawLines = content.split("\\r?\\n");
        List<String> texts = new ArrayList<>();
        for (String r : rawLines) {
            String t = r.trim();
            if (!t.isEmpty()) texts.add(t);
        }
        if (texts.isEmpty()) return;
        long step = durationMs > 0 ? Math.max(1500, durationMs / texts.size()) : 4000;
        long t = 0;
        for (String s : texts) {
            LyricLine ll = new LyricLine();
            ll.startMs = t;
            ll.endMs = t + step;
            ll.text = s;
            out.add(ll);
            t += step;
        }
    }

    private static void finish(List<LyricLine> out, long durationMs) {
        Collections.sort(out, new Comparator<LyricLine>() {
            @Override public int compare(LyricLine a, LyricLine b) {
                return Long.compare(a.startMs, b.startMs);
            }
        });
        // drop exact duplicates created by multi-tag lines
        List<LyricLine> dedup = new ArrayList<>();
        for (LyricLine l : out) {
            if (!dedup.isEmpty()) {
                LyricLine prev = dedup.get(dedup.size() - 1);
                if (prev.startMs == l.startMs && eq(prev.text, l.text)) continue;
            }
            dedup.add(l);
        }
        out.clear();
        out.addAll(dedup);
        for (int i = 0; i < out.size(); i++) {
            LyricLine l = out.get(i);
            long defEnd = (i + 1 < out.size()) ? out.get(i + 1).startMs
                    : (durationMs > l.startMs ? durationMs : l.startMs + 6000);
            if (l.endMs <= l.startMs) l.endMs = defEnd;
            if (l.endMs <= l.startMs) l.endMs = l.startMs + 2000;
            // chain word timings: word end = next word start, last = line end
            if (l.words != null && !l.words.isEmpty()) {
                for (int w = 0; w < l.words.size(); w++) {
                    LyricLine.Word word = l.words.get(w);
                    if (!word.hasTiming) {
                        word.startMs = (w == 0) ? l.startMs : l.words.get(w - 1).startMs;
                        word.hasTiming = true;
                    }
                    if (word.startMs < l.startMs) word.startMs = l.startMs;
                    word.endMs = (w + 1 < l.words.size()) ? l.words.get(w + 1).startMs : l.endMs;
                    if (word.endMs <= word.startMs) word.endMs = word.startMs + 120;
                }
            }
        }
    }

    private static boolean eq(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        return x.equals(y);
    }

    private static long toMs(String min, String sec, String frac) {
        long m = parseLong(min), s = parseLong(sec);
        long f = 0;
        if (frac != null && !frac.isEmpty()) {
            String p = (frac + "000").substring(0, 3);
            f = parseLong(p);
        }
        return m * 60000 + s * 1000 + f;
    }

    private static long srtMs(String h, String m, String s, String frac) {
        String p = (frac + "000").substring(0, 3);
        return parseLong(h) * 3600000 + parseLong(m) * 60000 + parseLong(s) * 1000 + parseLong(p);
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Throwable t) { return 0; }
    }
}
