package com.glowlyrics.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

import java.util.HashMap;

/**
 * Living lock-screen background: three/four large soft colour blobs sampled
 * from the album artwork (darkened to ~30% brightness) drifting slowly over
 * 20-30 seconds on pure black. Changing songs crossfades over 800ms.
 * Colour lives here only — never in the words.
 */
public class ArtBackgroundView extends View {
    private static final int BLOBS = 4;
    private static final float[] BX = {0.22f, 0.85f, 0.72f, 0.12f};
    private static final float[] BY = {0.28f, 0.16f, 0.88f, 0.84f};
    private static final float[] BR = {0.62f, 0.50f, 0.72f, 0.54f};
    private static final float[] PERIOD = {26f, 22f, 30f, 24f};
    private static final float[] PHASE = {0.3f, 2.1f, 4.0f, 5.2f};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF scratchRect = new RectF();
    private final Choreographer choreographer = Choreographer.getInstance();
    private boolean framePosted;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            framePosted = false;
            if (!isAttachedToWindow() || !isShown()) return;
            invalidate();
            // Stop once the crossfade is done and the drift is frozen: a
            // permanent 60fps full-screen redraw was pure battery + jank.
            if (blending || !frozen) postFrame();
        }
    };

    private int[] fromColors = {0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000};
    private int[] toColors = {0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000};
    private long blendStartMs;
    private boolean blending;

    private final HashMap<Integer, Bitmap> spriteCache = new HashMap<>();
    private boolean frozen;
    private long driftAccumMs;
    private long lastDrawMs;

    public ArtBackgroundView(Context ctx) { super(ctx); setBackgroundColor(Color.BLACK); }

    /** Pause the drift (music paused) while keeping the frame loop cheap. */
    public void setFrozen(boolean f) {
        if (f == frozen) return;
        frozen = f;
        lastDrawMs = SystemClock.elapsedRealtime();
        invalidate();
        postFrame();
    }

    /** New artwork palette (3-4 colors). Crossfades over 800ms. */
    public void setColors(int[] cols) {
        if (cols == null || cols.length == 0) return;
        int[] next = new int[BLOBS];
        for (int i = 0; i < BLOBS; i++) {
            int c = cols[Math.min(i, cols.length - 1)];
            if (i == 3 && cols.length >= 2) c = mix(cols[0], cols[cols.length - 1], 0.5f);
            next[i] = darken(c, 0.5f);
        }
        fromColors = toColors;
        toColors = next;
        blendStartMs = SystemClock.elapsedRealtime();
        blending = true;
        invalidate();
        postFrame();
    }

    private static int darken(int c, float f) {
        int r = Math.min(255, Math.round(Color.red(c) * f));
        int g = Math.min(255, Math.round(Color.green(c) * f));
        int b = Math.min(255, Math.round(Color.blue(c) * f));
        return Color.rgb(r, g, b);
    }

    private static int mix(int c1, int c2, float t) {
        int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
        int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
        int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
        return Color.rgb(r, g, b);
    }

    private Bitmap spriteFor(int color) {
        Bitmap b = spriteCache.get(color);
        if (b != null) return b;
        b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int a = Color.alpha(color);
        int rgb = color & 0x00FFFFFF;
        RadialGradient g = new RadialGradient(64, 64, 64,
                new int[]{(200 << 24) | rgb, (110 << 24) | rgb, rgb & 0x00FFFFFF},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        p.setShader(g);
        c.drawRect(0, 0, 128, 128, p);
        spriteCache.put(color, b);
        return b;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postFrame();
    }

    @Override protected void onDetachedFromWindow() {
        choreographer.removeFrameCallback(frameCallback);
        framePosted = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE) postFrame();
    }

    private void postFrame() {
        if (isAttachedToWindow() && !framePosted) {
            framePosted = true;
            choreographer.postFrameCallback(frameCallback);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        canvas.drawColor(Color.BLACK);

        long now = SystemClock.elapsedRealtime();
        if (!frozen) {
            long delta = now - lastDrawMs;
            if (delta > 0 && delta < 1000) driftAccumMs += delta;
        }
        lastDrawMs = now;
        float blend = 1f;
        if (blending) {
            blend = Math.min(1f, (now - blendStartMs) / 800f);
            float e = blend * blend * (3f - 2f * blend);
            blend = e;
            if (blend >= 1f) blending = false;
        }
        if (blend < 1f) drawSet(canvas, fromColors, 1f - blend, w, h, driftAccumMs);
        drawSet(canvas, toColors, blending ? blend : 1f, w, h, driftAccumMs);
    }

    private void drawSet(Canvas canvas, int[] cols, float alpha, int w, int h, long now) {
        if (alpha <= 0.003f) return;
        float maxDim = Math.max(w, h);
        float tSec = now / 1000f;
        paint.setAlpha(255);
        for (int i = 0; i < BLOBS; i++) {
            float driftX = (float) Math.sin((tSec / PERIOD[i]) * 2 * Math.PI + PHASE[i]) * 0.055f;
            float driftY = (float) Math.cos((tSec / PERIOD[i]) * 2 * Math.PI + PHASE[i] * 1.7f) * 0.045f;
            float cx = (BX[i] + driftX) * w;
            float cy = (BY[i] + driftY) * h;
            float r = maxDim * BR[i] * 0.62f;
            int a = Math.round(255 * alpha * 0.85f);
            paint.setAlpha(a);
            Bitmap sprite = spriteFor(cols[i]);
            scratchRect.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawBitmap(sprite, null, scratchRect, paint);
        }
        paint.setAlpha(255);
    }
}
