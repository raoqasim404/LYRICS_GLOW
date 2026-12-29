package com.glowlyrics.app.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.glowlyrics.app.model.LyricLine;

import org.junit.Test;

import java.util.List;

/** Lyric-file reading: offset sign, enhanced word timing, SRT, plain text. */
public class LrcParserTest {

    @Test
    public void positiveOffsetShowsLyricsEarlier() {
        // LRC convention: [offset:+500] means display 500ms EARLIER.
        List<LyricLine> lines = LrcParser.parse("[offset:500]\n[00:10.00]hello world", 60000);
        assertEquals(1, lines.size());
        assertEquals(9500, lines.get(0).startMs);
    }

    @Test
    public void negativeOffsetShowsLyricsLater() {
        List<LyricLine> lines = LrcParser.parse("[offset:-500]\n[00:10.00]hello world", 60000);
        assertEquals(1, lines.size());
        assertEquals(10500, lines.get(0).startMs);
    }

    @Test
    public void enhancedWordTimingsParsed() {
        String lrc = "[00:10.00]<00:10.00>hello <00:10.50>world";
        List<LyricLine> lines = LrcParser.parse(lrc, 60000);
        assertEquals(1, lines.size());
        assertEquals("hello world", lines.get(0).text);
        assertTrue(lines.get(0).words != null && lines.get(0).words.size() >= 2);
        assertEquals(10500, lines.get(0).words.get(1).startMs);
    }

    @Test
    public void srtTimestampsParsed() {
        String srt = "1\n00:00:01,000 --> 00:00:03,500\nHello SRT world\n\n2\n00:00:04,000 --> 00:00:06,000\nSecond line";
        List<LyricLine> lines = LrcParser.parse(srt, 60000);
        assertEquals(2, lines.size());
        assertEquals(1000, lines.get(0).startMs);
        assertEquals(3500, lines.get(0).endMs);
        assertEquals("Hello SRT world", lines.get(0).text);
    }

    @Test
    public void plainTextGetsProportionalTiming() {
        String plain = "line one\nline two\nline three\nline four";
        List<LyricLine> lines = LrcParser.parse(plain, 80000);
        assertEquals(4, lines.size());
        assertEquals(0, lines.get(0).startMs);
        assertEquals(20000, lines.get(1).startMs);
        assertEquals("line three", lines.get(2).text);
    }

    @Test
    public void multiTagLineExpands() {
        List<LyricLine> lines = LrcParser.parse("[00:05.00][00:20.00]chorus", 60000);
        assertEquals(2, lines.size());
        assertEquals(5000, lines.get(0).startMs);
        assertEquals(20000, lines.get(1).startMs);
    }

    @Test
    public void plainDetection() {
        org.junit.Assert.assertTrue(LyricsRepository.textIsPlain("just some words\nmore words"));
        org.junit.Assert.assertFalse(LyricsRepository.textIsPlain("[00:12.34]timed line"));
        org.junit.Assert.assertFalse(LyricsRepository.textIsPlain("1\n00:00:01,000 --> 00:00:02,000\nx"));
    }
}
