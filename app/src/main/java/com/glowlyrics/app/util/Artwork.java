package com.glowlyrics.app.util;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.HashMap;
import java.util.Map;

/** Bitmap helpers: downscaling, cheap box blur for backgrounds, dominant colors for gradients. */
public final class Artwork {
    private Artwork() {}

    public static Bitmap scaled(Bitmap src, int maxDim) {
        if (src == null) return null;
        int w = src.getWidth(), h = src.getHeight();
        if (w <= 0 || h <= 0) return null;
        int m = Math.max(w, h);
        if (m <= maxDim) return src;
        float s = (float) maxDim / (float) m;
        return Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
    }

    /** Two-pass box blur on a tiny copy - plenty for a backdrop behind lyrics. */
    public static Bitmap blurred(Bitmap src) {
        Bitmap small = scaled(src, 72);
        if (small == null) return null;
        try {
            int w = small.getWidth(), h = small.getHeight();
            int[] px = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            int radius = 6;
            px = boxBlur(px, w, h, radius);
            px = boxBlur(px, w, h, radius);
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable t) {
            return small;
        }
    }

    private static int[] boxBlur(int[] px, int w, int h, int r) {
        int[] tmp = new int[px.length];
        // horizontal
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int sr = 0, sg = 0, sb = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int xx = x + k;
                    if (xx < 0 || xx >= w) continue;
                    int c = px[row + xx];
                    sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c); n++;
                }
                tmp[row + x] = Color.rgb(sr / n, sg / n, sb / n);
            }
        }
        // vertical (in place on tmp -> px)
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sr = 0, sg = 0, sb = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int yy = y + k;
                    if (yy < 0 || yy >= h) continue;
                    int c = tmp[yy * w + x];
                    sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c); n++;
                }
                px[y * w + x] = Color.rgb(sr / n, sg / n, sb / n);
            }
        }
        return px;
    }

    /** Quantized dominant-color extraction; returns 3 colors or fallback. */
    public static int[] dominantColors(Bitmap src, int[] fallback) {
        try {
            Bitmap small = scaled(src, 48);
            if (small == null) return fallback;
            int w = small.getWidth(), h = small.getHeight();
            Map<Integer, int[]> buckets = new HashMap<>(); // key -> [count, sumR, sumG, sumB]
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = small.getPixel(x, y);
                    int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                    if (r + g + b < 36) continue; // near-black carries no hue
                    int key = ((r >> 5) << 6) | ((g >> 5) << 3) | (b >> 5);
                    int[] acc = buckets.get(key);
                    if (acc == null) { acc = new int[4]; buckets.put(key, acc); }
                    acc[0]++; acc[1] += r; acc[2] += g; acc[3] += b;
                }
            }
            java.util.List<int[]> sorted = new java.util.ArrayList<>(buckets.values());
            sorted.sort((a, d) -> Integer.compare(d[0], a[0]));
            int[] out = new int[3];
            int filled = 0;
            for (int[] acc : sorted) {
                if (filled >= 3) break;
                int c = Color.rgb(acc[1] / acc[0], acc[2] / acc[0], acc[3] / acc[0]);
                boolean distinct = true;
                for (int i = 0; i < filled; i++) {
                    if (colorDist(c, out[i]) < 90) { distinct = false; break; }
                }
                if (distinct) out[filled++] = lighten(c);
            }
            if (filled == 0) return fallback;
            int[] fb = fallback != null ? fallback : new int[]{0xFF4F7CFF, 0xFF9D5CFF, 0xFFFF5CA8};
            for (int i = filled; i < 3; i++) out[i] = fb[i % fb.length];
            if (filled == 1) { out[1] = shiftHue(out[0], 40); out[2] = shiftHue(out[0], -40); }
            return out;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int lighten(int c) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        int lum = (r * 30 + g * 59 + b * 11) / 100;
        if (lum < 70) { // lift too-dark colors toward a visible glow
            r = Math.min(255, r + 70); g = Math.min(255, g + 70); b = Math.min(255, b + 70);
        }
        return Color.rgb(r, g, b);
    }

    private static int shiftHue(int c, float degrees) {
        float[] hsv = new float[3];
        Color.RGBToHSV(Color.red(c), Color.green(c), Color.blue(c), hsv);
        hsv[0] = (hsv[0] + degrees + 360) % 360;
        if (hsv[1] < 0.35f) hsv[1] = 0.55f;
        if (hsv[2] < 0.45f) hsv[2] = 0.75f;
        return Color.HSVToColor(hsv);
    }

    private static double colorDist(int a, int b) {
        int dr = Color.red(a) - Color.red(b);
        int dg = Color.green(a) - Color.green(b);
        int db = Color.blue(a) - Color.blue(b);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }
}
