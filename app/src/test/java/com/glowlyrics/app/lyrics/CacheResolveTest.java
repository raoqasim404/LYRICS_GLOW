package com.glowlyrics.app.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

/**
 * Regression guard for the 1.7 "downloaded but says no lyrics" bug: the
 * bulk downloader keys cache entries by MediaStore duration, playback
 * looks them up by media-session duration, and those routinely differ by
 * a second or two. The tolerant matcher must bridge that gap (and real
 * title variants) without ever matching a genuinely different song.
 */
public class CacheResolveTest {

    private static Map<String, String[]> index(String... flat) {
        Map<String, String[]> m = new LinkedHashMap<>();
        for (int i = 0; i < flat.length; i += 4) {
            m.put(flat[i], new String[]{flat[i + 1], flat[i + 2], flat[i + 3]});
        }
        return m;
    }

    @Test
    public void durationOffByOneSecondStillHits() {
        Map<String, String[]> idx = index("shaA", "Midnight Drive", "Neon Coast", "213");
        assertEquals("shaA", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 214_000));
    }

    @Test
    public void durationOffByThreeHitsFourMisses() {
        Map<String, String[]> idx = index("shaA", "Midnight Drive", "Neon Coast", "213");
        assertEquals("shaA", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 216_000));
        assertNull(LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 217_500));
    }

    @Test
    public void bracketedSuffixVariantHits() {
        Map<String, String[]> idx = index("shaB", "Midnight Drive (Official Music Video)", "Neon Coast", "213");
        assertEquals("shaB", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 213_400));
    }

    @Test
    public void containmentVariantHits() {
        Map<String, String[]> idx = index("shaC", "Midnight Drive - Remastered 2024", "Neon Coast", "214");
        assertEquals("shaC", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 213_800));
    }

    @Test
    public void differentSongNeverMatches() {
        Map<String, String[]> idx = index("shaA", "Midnight Drive", "Neon Coast", "213");
        assertNull(LyricsRepository.bestCacheMatch(idx, "Morning Walk", "Neon Coast", 213_000));
        assertNull(LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Someone Else", 213_000));
    }

    @Test
    public void closestDurationWinsAmongVersions() {
        Map<String, String[]> idx = index(
                "shaShort", "Midnight Drive", "Neon Coast", "180",
                "shaAlbum", "Midnight Drive", "Neon Coast", "214");
        assertEquals("shaAlbum", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 213_500));
    }

    @Test
    public void unknownDurationAndArtistAreWildcards() {
        Map<String, String[]> idx = index("shaD", "Midnight Drive", "", "213");
        assertEquals("shaD", LyricsRepository.bestCacheMatch(idx, "Midnight Drive", "Neon Coast", 0));
    }

    @Test
    public void emptyIndexMisses() {
        assertNull(LyricsRepository.bestCacheMatch(new LinkedHashMap<String, String[]>(), "X", "Y", 1000));
        assertNull(LyricsRepository.bestCacheMatch(null, "X", "Y", 1000));
    }
}
