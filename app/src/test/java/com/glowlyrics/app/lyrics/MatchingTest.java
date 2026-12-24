package com.glowlyrics.app.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Song-matching primitives: Unicode-aware normalization (Urdu/Hindi/Korean
 * titles must survive) and token similarity used by candidate scoring.
 */
public class MatchingTest {

    @Test
    public void urduTitleSurvivesNormalization() {
        String n = LyricsRepository.norm("اردو گانا");
        assertFalse(n.isEmpty());
        assertTrue(n.contains("اردو"));
    }

    @Test
    public void hindiTitleSurvivesNormalization() {
        String n = LyricsRepository.norm("हिंदी गाना");
        assertFalse(n.isEmpty());
        assertTrue(n.contains("गाना") || n.contains("हनद"));
    }

    @Test
    public void koreanAndJapaneseSurvive() {
        assertTrue(LyricsRepository.norm("사랑 노래").contains("사랑"));
        assertTrue(LyricsRepository.norm("愛の歌").contains("愛"));
    }

    @Test
    public void latinDiacriticsFold() {
        assertEquals("beyonce halo", LyricsRepository.norm("Beyoncé — Halo!"));
    }

    @Test
    public void punctuationBecomesSpace() {
        assertEquals("hello world 2024", LyricsRepository.norm("Hello,   World (2024)"));
    }

    @Test
    public void nullAndEmptyAreSafe() {
        assertEquals("", LyricsRepository.norm(null));
        assertEquals("", LyricsRepository.norm(""));
        assertEquals("", LyricsRepository.norm("!!!"));
    }

    @Test
    public void jaccardIdenticalAndDisjoint() {
        assertEquals(1.0, LyricsRepository.jaccard("a b c", "a b c"), 0.001);
        assertEquals(0.0, LyricsRepository.jaccard("a b", "c d"), 0.001);
        assertEquals(0.5, LyricsRepository.jaccard("a b c", "a b d"), 0.01);
    }

    @Test
    public void urduCandidateMatchesItselfStrongly() {
        String mine = LyricsRepository.norm("محبت کرتے ہو");
        String cand = LyricsRepository.norm("محبت کرتے ہو");
        assertEquals(1.0, LyricsRepository.jaccard(mine, cand), 0.001);
    }
}
