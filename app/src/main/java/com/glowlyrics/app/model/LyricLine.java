package com.glowlyrics.app.model;

import java.util.List;

/** One timed lyric line; word timings are present only for enhanced (word-timed) LRC. */
public class LyricLine {
    public long startMs;
    public long endMs;
    public String text = "";
    public List<Word> words; // null when the source only times whole lines

    public static class Word {
        public String text = "";
        public long startMs;
        public long endMs;
        public boolean hasTiming;
    }

    public boolean isInstrumental() {
        return text == null || text.trim().isEmpty();
    }
}
