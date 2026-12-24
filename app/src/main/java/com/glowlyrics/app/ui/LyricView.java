package com.glowlyrics.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.LyricLine;
import com.glowlyrics.app.player.PlaybackState;
import com.glowlyrics.app.util.Translator;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * The glowing lyric surface - v1.3 motion engine.
 *
 *  - Driven by Choreographer: one frame callback per display refresh (60/120Hz),
 *    posted only while something is actually animating (playing, demo, spring
 *    settling, line entrance). Paused + settled = zero redraws, zero battery.
 *  - The lyric column is ONE spring-driven scroll: size and opacity fall off
 *    smoothly with pixel distance from the active line, so lines never jump.
 *  - Signature word effect "Sweep": a soft-edged band of light travels through
 *    each word as it is sung, leaving a gentle glow that fades behind it.
 *  - Instrumental gaps render as three breathing dots that fill with progress.
 *
 * Word effects: 0 Bounce, 1 Sweep, 2 Wave, 3 Pulse, 4 Glow, 5 Colour Fade, 6 Basic.
 * Line effects: 0 Fade rise, 1 Slide up, 2 Pop in, 3 Smooth scroll, 4 None.
 * Visualizers : 0 None, 1 Bars, 2 Mirror, 3 Wave, 4 Dots, 5 Radial, 6 Spectrum.
 */
public class LyricView extends View {
    public interface OnLineTapListener {
        void onLineTap(int lineIndex, long startMs);
    }

    public static final int MODE_FULL = 0;
    public static final int MODE_COMPACT = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final float density;

    // ---- frame loop ----
    private final Choreographer choreographer = Choreographer.getInstance();
    private boolean framePosted;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            framePosted = false;
            if (!isAttachedToWindow()) return;
            invalidate();
            if (needsRedraw()) postFrame();
        }
    };

    // ---- data ----
    private List<LyricLine> lines = new ArrayList<>();
    private List<LyricLine> sourceLines; // identity ref for PlaybackState binding
    private long positionMs;
    private boolean playing = true;
    private boolean demo;
    private long demoStartMs;
    private int mode = MODE_FULL;
    private int[] colors;
    private boolean showVisualizer;
    private boolean tapEnabled;
    private OnLineTapListener lineTapListener;
    private String emptyHint = "Play music to see lyrics glow";

    // ---- animation state ----
    private int lastDrawnIdx = Integer.MIN_VALUE;
    private int lastAnchor = Integer.MIN_VALUE;
    private long lineChangeMs;
    private long lastDrawMs;
    private float scrollY;      // spring offset of the whole column (0 = settled)
    private float scrollVel;
    private boolean springSettled = true;
    private boolean snapNext = true;
    private boolean lastPlayingNow = true;

    // ---- caches ----
    private final IdentityHashMap<LyricLine, List<LyricLine.Word>> synthCache = new IdentityHashMap<>();
    private final IdentityHashMap<LyricLine, Measure> measures = new IdentityHashMap<>();
    private int measureW = -1;
    private float measureScale = -1f;
    private int measureFont = -1;
    private int measureMode = -1;

    private static class Measure {
        float curSize;
        float hCur;
        float hDim;
    }

    // tap bands rebuilt every draw: [y0, y1, lineIndex, startMs]
    private final List<float[]> tapBands = new ArrayList<>();

    public LyricView(Context ctx) { super(ctx); density = getResources().getDisplayMetrics().density; }
    public LyricView(Context ctx, AttributeSet attrs) { super(ctx, attrs); density = getResources().getDisplayMetrics().density; }

    public void setMode(int mode) { this.mode = mode; }
    public void setShowVisualizer(boolean v) { this.showVisualizer = v; invalidate(); }
    public void setTapEnabled(boolean v) { this.tapEnabled = v; }
    public void setOnLineTapListener(OnLineTapListener l) { this.lineTapListener = l; }
    public void setEmptyHint(String h) { this.emptyHint = h; }
    public void setColors(int[] c) { this.colors = c; invalidate(); }

    public void setLines(List<LyricLine> newLines) {
        sourceLines = newLines;
        lines = newLines == null ? new ArrayList<LyricLine>() : new ArrayList<>(newLines);
        measures.clear();
        synthCache.clear();
        lastDrawnIdx = Integer.MIN_VALUE;
        lastAnchor = Integer.MIN_VALUE;
        snapNext = true;
        requestLayout();
        invalidate();
        kickLoop();
    }

    private long lastFedPos = Long.MIN_VALUE;

    public void setPositionMs(long pos) {
        // Hosts feed this every frame; only wake the loop when the position
        // actually moved, so a paused+settled view draws nothing at all.
        if (demo || pos != lastFedPos) {
            positionMs = pos;
            lastFedPos = pos;
            kickLoop();
        }
    }

    public void setPlaying(boolean p) {
        if (p != playing) {
            playing = p;
            kickLoop();
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            demoStartMs = SystemClock.elapsedRealtime();
            lastDrawnIdx = Integer.MIN_VALUE;
            lastAnchor = Integer.MIN_VALUE;
            snapNext = true;
        }
        invalidate();
        kickLoop();
    }

    public boolean isDemo() { return demo; }
    public boolean isPlayingNow() { return lastPlayingNow; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        kickLoop();
    }

    @Override protected void onDetachedFromWindow() {
        choreographer.removeFrameCallback(frameCallback);
        framePosted = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE) kickLoop();
    }

    private void kickLoop() { postFrame(); }

    private void postFrame() {
        if (isAttachedToWindow() && !framePosted) {
            framePosted = true;
            choreographer.postFrameCallback(frameCallback);
        }
    }

    private boolean boundToPlayback() {
        return !demo && sourceLines != null && sourceLines == PlaybackState.lines;
    }

    private boolean needsRedraw() {
        if (demo) return true;
        if (lastPlayingNow) return true;
        if (!springSettled) return true;
        return SystemClock.elapsedRealtime() - lineChangeMs < 900;
    }

    // ---------------- demo song (original placeholder lines, looped) ----------------

    private static final List<LyricLine> DEMO_LINES = buildDemoLines();
    private static final long DEMO_TOTAL = computeDemoTotal(DEMO_LINES);

    private static List<LyricLine> buildDemoLines() {
        String[] texts = {
                "Turn the lights down low tonight",
                "Let the rhythm pull you closer",
                "Every word is glowing brighter",
                "Sing it like you mean it",
                "", // instrumental gap - shows the breathing dots
                "Feel the melody carry you home",
                "And the night turns into gold",
                "Every heartbeat keeps the tempo",
                "We were made to shine like this",
        };
        List<LyricLine> out = new ArrayList<>();
        long t = 600;
        for (String s : texts) {
            LyricLine l = new LyricLine();
            l.startMs = t;
            long dur = s.isEmpty() ? 3000 : 3400;
            l.endMs = t + dur;
            l.text = s;
            out.add(l);
            t += dur;
        }
        return out;
    }

    private static long computeDemoTotal(List<LyricLine> dl) {
        return dl.get(dl.size() - 1).endMs + 1600;
    }

    private long demoPosition() {
        long p = (SystemClock.elapsedRealtime() - demoStartMs) % DEMO_TOTAL;
        return p < 0 ? 0 : p;
    }

    // ---------------- measuring ----------------

    private float dp(float v) { return v * density; }
    private boolean isCompact() { return mode == MODE_COMPACT; }

    private List<LyricLine.Word> effectiveWords(LyricLine line) {
        if (line.words != null && !line.words.isEmpty()) return line.words;
        List<LyricLine.Word> cached = synthCache.get(line);
        if (cached != null) return cached;
        List<LyricLine.Word> out = new ArrayList<>();
        String text = line.text == null ? "" : line.text.trim();
        if (!text.isEmpty()) {
            String[] toks = text.split("\\s+");
            long totalWeight = 0;
            for (String t : toks) totalWeight += t.length() + 1;
            if (totalWeight <= 0) totalWeight = 1;
            long span = Math.max(400, line.endMs - line.startMs);
            long elapsedWeight = 0;
            for (String tok : toks) {
                long wStart = line.startMs + Math.round((double) span * elapsedWeight / (double) totalWeight);
                elapsedWeight += tok.length() + 1;
                long wEnd = line.startMs + Math.round((double) span * elapsedWeight / (double) totalWeight);
                LyricLine.Word word = new LyricLine.Word();
                word.text = tok;
                word.startMs = wStart;
                word.endMs = Math.max(wStart + 80, wEnd);
                word.hasTiming = true;
                out.add(word);
            }
        }
        synthCache.put(line, out);
        return out;
    }

    private static class Row {
        final List<LyricLine.Word> words = new ArrayList<>();
        final List<Float> widths = new ArrayList<>();
        float width;
    }

    private List<Row> splitRows(List<LyricLine.Word> words, float maxWidth, Paint p) {
        float spaceW = p.measureText(" ");
        List<Row> rows = new ArrayList<>();
        Row cur = new Row();
        for (LyricLine.Word w : words) {
            float ww = p.measureText(w.text);
            float need = cur.words.isEmpty() ? ww : cur.width + spaceW + ww;
            if (!cur.words.isEmpty() && need > maxWidth) {
                rows.add(cur);
                cur = new Row();
                need = ww;
            }
            cur.words.add(w);
            cur.widths.add(ww);
            cur.width = need;
        }
        if (!cur.words.isEmpty() || rows.isEmpty()) rows.add(cur);
        return rows;
    }

    private float fitSize(String text, float desired, float maxWidth, Paint p) {
        if (text == null || text.isEmpty()) return desired;
        float size = desired;
        int guard = 0;
        p.setTextSize(size);
        while (p.measureText(text) > maxWidth && size > desired * 0.45f && guard++ < 24) {
            size *= 0.92f;
            p.setTextSize(size);
        }
        return size;
    }

    private float baseCurSize() { return dp(isCompact() ? 19 : 30) * Settings.textScale(); }
    private float neighborFactor() { return isCompact() ? 0.72f : 0.62f; }
    private float lineGapPx() { return dp(isCompact() ? 6 : 10); }

    private Measure measureFor(LyricLine line, int widthPx) {
        int w = Math.max(1, widthPx);
        float scale = Settings.textScale();
        int font = Settings.fontIndex();
        if (w != measureW || scale != measureScale || font != measureFont || mode != measureMode) {
            measures.clear();
            measureW = w;
            measureScale = scale;
            measureFont = font;
            measureMode = mode;
        }
        Measure m = measures.get(line);
        if (m != null) return m;
        m = new Measure();
        float padX = dp(isCompact() ? 16 : 24);
        float maxTextW = Math.max(dp(40), w - padX * 2);
        paint.setTypeface(Settings.typeface());
        float size = baseCurSize();
        List<Row> rows = splitRows(effectiveWords(line), maxTextW, paintAt(size));
        int guard = 0;
        while (rows.size() > 2 && guard++ < 6) {
            size *= 0.88f;
            paint.setTextSize(size);
            rows = splitRows(effectiveWords(line), maxTextW, paint);
        }
        m.curSize = size;
        float h = rows.size() * size * 1.28f;
        // reserve room for the translation strip when one is already available
        if (Settings.translateEnabled() && line.text != null && !line.text.trim().isEmpty()
                && Translator.get(line.text) != null) {
            h += size * 0.62f;
        }
        m.hCur = h;
        m.hDim = size * neighborFactor() * 1.28f;
        measures.put(line, m);
        return m;
    }

    private Paint paintAt(float size) {
        paint.setTextSize(size);
        return paint;
    }

    private float heightFor(LyricLine line, boolean current, int widthPx) {
        Measure m = measureFor(line, widthPx);
        return current ? m.hCur : m.hDim;
    }

    // ---------------- layout helpers ----------------

    private List<LyricLine> activeLines() { return demo ? DEMO_LINES : lines; }

    private long activePosition() {
        if (demo) return demoPosition();
        if (boundToPlayback()) return PlaybackState.positionMs();
        return positionMs;
    }

    private boolean activePlaying() {
        if (demo) return true;
        if (boundToPlayback()) return PlaybackState.isPlaying();
        return playing;
    }

    private int currentIndex(List<LyricLine> ls, long pos) {
        int idx = -1;
        for (int i = 0; i < ls.size(); i++) {
            if (pos >= ls.get(i).startMs) idx = i; else break;
        }
        return idx;
    }

    /** Signed center offset of line i relative to the anchor line, from cached heights. */
    private float relCenter(List<LyricLine> ls, int anchor, int i, int widthPx) {
        if (i == anchor) return 0f;
        float gap = lineGapPx();
        if (i > anchor) {
            float c = 0f;
            for (int k = anchor; k < i; k++) {
                c += heightFor(ls.get(k), k == anchor, widthPx) / 2f + gap
                        + heightFor(ls.get(k + 1), false, widthPx) / 2f;
            }
            return c;
        }
        float c = 0f;
        for (int k = anchor; k > i; k--) {
            c += heightFor(ls.get(k), k == anchor, widthPx) / 2f + gap
                    + heightFor(ls.get(k - 1), false, widthPx) / 2f;
        }
        return -c;
    }

    private void stepSpring(long now) {
        if (springSettled) { lastDrawMs = now; return; }
        float dt = (now - lastDrawMs) / 1000f;
        if (dt <= 0) dt = 0.016f;
        if (dt > 0.05f) dt = 0.05f;
        lastDrawMs = now;
        final float k = 150f;
        final float c = 19f;
        float accel = -k * scrollY - c * scrollVel;
        scrollVel += accel * dt;
        scrollY += scrollVel * dt;
        if (Math.abs(scrollY) < 0.6f && Math.abs(scrollVel) < 6f) {
            scrollY = 0f;
            scrollVel = 0f;
            springSettled = true;
        }
    }

    // ---------------- measure spec ----------------

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (isCompact()) {
            int w = MeasureSpec.getSize(widthSpec);
            if (w > 0) {
                int want = Math.round(desiredHeight(w));
                int hh = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(heightSpec) : want;
                setMeasuredDimension(w, hh);
            }
        }
    }

    private float desiredHeight(int widthPx) {
        List<LyricLine> ls = activeLines();
        float cur = baseCurSize();
        if (ls.isEmpty()) return dp(12) + cur * 1.28f + dp(10);
        int idx = currentIndex(ls, activePosition());
        int anchor = Math.max(0, idx);
        float h = dp(12);
        if (anchor > 0) h += heightFor(ls.get(anchor - 1), false, widthPx) + dp(4);
        h += heightFor(ls.get(anchor), true, widthPx);
        if (anchor + 1 < ls.size()) h += lineGapPx() + heightFor(ls.get(anchor + 1), false, widthPx);
        return h + dp(10);
    }

    // ---------------- drawing ----------------

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.elapsedRealtime();
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        List<LyricLine> ls = activeLines();
        long pos = activePosition();
        boolean isPlaying = activePlaying();
        lastPlayingNow = isPlaying;
        stepSpring(now);

        int[] grad = colors != null ? colors : Settings.resolveColors(null);
        int wordEffect = Settings.wordEffect();
        int lineEffect = Settings.lineEffect();
        float scale = Settings.textScale();
        boolean compact = isCompact();
        float padX = dp(compact ? 16 : 24);
        float maxTextW = Math.max(dp(40), w - padX * 2);

        paint.setTypeface(Settings.typeface());
        paint.clearShadowLayer();
        paint.setShader(null);
        paint.setAlpha(255);

        if (showVisualizer) {
            VisualizerEngine.get().tickFake(pos, isPlaying);
        }

        if (ls.isEmpty()) {
            drawEmpty(canvas, w, h, grad, now);
            return;
        }

        int idx = currentIndex(ls, pos);
        int anchor = Math.max(0, idx);

        // ---- anchor change: keep the column continuous, spring does the slide ----
        if (anchor != lastAnchor || idx != lastDrawnIdx) {
            if (lastAnchor != Integer.MIN_VALUE && anchor != lastAnchor) {
                int delta = anchor - lastAnchor;
                if (snapNext || Math.abs(delta) > 1) {
                    scrollY = 0f;
                    scrollVel = 0f;
                    springSettled = true;
                } else {
                    // continuity: the physical line around the change must not jump
                    float off = relCenter(ls, anchor, lastAnchor, w);
                    scrollY -= off;
                    springSettled = false;
                }
            } else if (snapNext) {
                scrollY = 0f;
                scrollVel = 0f;
                springSettled = true;
            }
            snapNext = false;
            lineChangeMs = now;
            lastAnchor = anchor;
            lastDrawnIdx = idx;
        }

        float focusY = compact
                ? h * 0.44f
                : h * (0.46f + Settings.lyricYOffset() * 0.0016f);

        if (showVisualizer && !compact) {
            int style = Settings.visualizer();
            if (style > 0) drawVisualizer(canvas, style, grad, w, h, now);
        }

        Measure anchorM = measureFor(ls.get(anchor), w);
        float anchorH = anchorM.hCur;

        // entrance progress for the anchor line
        float animDur = 420f;
        float eid = Math.min(1f, (now - lineChangeMs) / animDur);
        float ease = 1f - (1f - eid) * (1f - eid) * (1f - eid);

        float anchorAlpha = 1f;
        float anchorYOff = 0f;
        float anchorScale = 1f;
        if (idx >= 0) {
            if (lineEffect == 0) { anchorAlpha = 0.25f + 0.75f * ease; anchorYOff = (1f - ease) * dp(10); }
            else if (lineEffect == 1) { anchorAlpha = 0.4f + 0.6f * ease; anchorYOff = (1f - ease) * dp(30); }
            else if (lineEffect == 2) { anchorAlpha = 0.3f + 0.7f * ease; anchorScale = 0.94f + 0.06f * ease; }
            else if (lineEffect == 3) { anchorAlpha = 0.55f + 0.45f * ease; }
        }

        int back = compact ? 1 : 3;
        int fwd = compact ? 1 : 3;
        int lo = Math.max(0, anchor - back);
        int hi = Math.min(ls.size() - 1, anchor + fwd);

        tapBands.clear();

        // neighbours first (far to near), anchor on top
        for (int pass = 0; pass < 2; pass++) {
            for (int i = lo; i <= hi; i++) {
                boolean isAnchor = i == anchor;
                if (pass == 0 && isAnchor) continue;
                if (pass == 1 && !isAnchor) continue;
                LyricLine line = ls.get(i);
                boolean isCurrent = isAnchor && idx >= 0;
                float hh = isAnchor ? anchorM.hCur : measureFor(line, w).hDim;
                float centerY = focusY + relCenter(ls, anchor, i, w) + scrollY;
                float top = centerY - hh / 2f;
                if (top + hh < -dp(10) || top > h + dp(10)) continue;

                float norm = anchorH > 0 ? Math.abs(centerY - focusY) / Math.max(1f, anchorH) : 0f;
                float distScale = 1f - 0.16f * Math.min(norm, 1.8f);

                if (isAnchor) {
                    float a = anchorAlpha;
                    float yOff = anchorYOff;
                    if (!isCurrent) a *= 0.55f; // intro preview of first line
                    drawAnchorLine(canvas, line, top + yOff, w, padX, maxTextW, pos, now,
                            grad, wordEffect, a, Math.max(0.85f, distScale * anchorScale), isPlaying, anchorM);
                    tapBands.add(new float[]{top, top + hh, i, line.startMs});
                } else {
                    float ceiling = i < anchor ? 0.55f : 0.75f;
                    float alpha = ceiling * (1f - 0.45f * Math.min(norm, 1.2f));
                    float size = anchorM.curSize * neighborFactor() * distScale;
                    drawDimLine(canvas, line, w, padX, top + (isCompact() ? size * 1.05f : size * 1.02f), size, maxTextW, alpha, now, isPlaying);
                    tapBands.add(new float[]{top, top + hh, i, line.startMs});
                }
            }
        }

        paint.clearShadowLayer();
        paint.setShader(null);
        paint.setAlpha(255);
    }

    private void drawAnchorLine(Canvas canvas, LyricLine line, float blockTop, int viewW,
                                float padX, float maxTextW, long pos, long now,
                                int[] grad, int wordEffect, float blockAlpha, float blockScale,
                                boolean isPlaying, Measure m) {
        float size = m.curSize;
        float lineH = size * 1.28f;
        float cx = viewW / 2f;
        float blockCenterY = blockTop + (m.hCur) / 2f;

        canvas.save();
        if (blockScale != 1f) {
            canvas.translate(cx, blockCenterY);
            canvas.scale(blockScale, blockScale);
            canvas.translate(-cx, -blockCenterY);
        }

        if (line.isInstrumental()) {
            drawBreathingDots(canvas, viewW, blockTop + lineH * 0.62f, size, line, pos, now, grad, blockAlpha, 1f);
        } else {
            paint.setTextSize(size);
            List<LyricLine.Word> words = effectiveWords(line);
            List<Row> rows = splitRows(words, maxTextW, paint);
            int guard = 0;
            while (rows.size() > 2 && guard++ < 5) {
                size *= 0.88f;
                paint.setTextSize(size);
                rows = splitRows(words, maxTextW, paint);
            }
            lineH = size * 1.28f;
            drawCurrentWords(canvas, rows, viewW, blockTop, lineH, size, pos, now,
                    grad, wordEffect, blockAlpha, padX, isPlaying);
            // translation strip under the sung line
            if (Settings.translateEnabled() && line.text != null && !line.text.trim().isEmpty()) {
                final String text = line.text;
                Translator.request(text, () -> { measures.clear(); invalidate(); kickLoop(); });
                String tr = Translator.get(text);
                if (tr != null) {
                    float tSize = size * 0.42f;
                    paint.setShader(null);
                    paint.clearShadowLayer();
                    paint.setTextSize(tSize);
                    paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.78f * blockAlpha));
                    float baseline = blockTop + rows.size() * lineH + tSize * 1.15f;
                    if (Settings.lyricAlign() == 1) {
                        canvas.drawText(tr, padX, baseline, paint);
                    } else {
                        drawCentered(canvas, tr, viewW, baseline);
                    }
                }
            }
        }
        canvas.restore();
    }

    private void drawBreathingDots(Canvas canvas, int viewW, float centerY, float fontSize,
                                   LyricLine line, long pos, long now, int[] grad, float alpha, float dotScale) {
        float span = Math.max(1, line.endMs - line.startMs);
        float progress = Math.min(1f, Math.max(0f, (float) (pos - line.startMs) / (float) span));
        float r = dp(4.5f) * dotScale;
        float spacing = dp(19f) * dotScale;
        float x0 = viewW / 2f - spacing;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.clearShadowLayer();
        for (int i = 0; i < 3; i++) {
            float cx = x0 + i * spacing;
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 0.0042 - i * 1.15);
            float fillF = Math.min(1f, Math.max(0f, progress * 3f - i));
            int col = lerpColor(0xFFFFFFFF, grad[1], fillF);
            float a = (0.22f + 0.55f * pulse * (0.35f + 0.65f * fillF)) * alpha;
            paint.setColor(Settings.withAlpha(col, Math.min(1f, a)));
            canvas.drawCircle(cx, centerY, r * (0.85f + 0.3f * pulse), paint);
        }
        paint.setTextSize(fontSize);
    }

    private static int lerpColor(int c1, int c2, float t) {
        int a1 = (c1 >> 24) & 0xFF, r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int a2 = (c2 >> 24) & 0xFF, r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        int a = (int) (a1 + (a2 - a1) * t), r = (int) (r1 + (r2 - r1) * t);
        int g = (int) (g1 + (g2 - g1) * t), b = (int) (b1 + (b2 - b1) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private void drawEmpty(Canvas canvas, int w, int h, int[] grad, long now) {
        paint.setShader(null);
        paint.clearShadowLayer();
        float cy = h * 0.44f;
        // a single soft ring + the breathing trio, no glyphs
        paint.setStyle(Paint.Style.FILL);
        float ringPulse = 0.10f + 0.04f * (float) Math.sin(now * 0.0022);
        paint.setColor(Settings.withAlpha(grad[1], ringPulse));
        canvas.drawCircle(w / 2f, cy, dp(46), paint);
        LyricLine fake = new LyricLine();
        fake.startMs = now - 900;
        fake.endMs = now + 2100;
        drawBreathingDots(canvas, w, cy, dp(18), fake, now, now, grad, 0.9f, 1.15f);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(dp(mode == MODE_COMPACT ? 15 : 18));
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.55f));
        drawCentered(canvas, emptyHint, w, cy + dp(64));
    }

    private void drawCurrentWords(Canvas canvas, List<Row> rows, int viewW, float blockTop,
                                  float lineH, float fontSize, long pos, long now,
                                  int[] grad, int wordEffect, float blockAlpha,
                                  float blockLeft, boolean isPlaying) {
        float spaceW = paint.measureText(" ");
        float blockRight = viewW - blockLeft;
        int globalIdx = 0;
        float y = blockTop;
        for (Row row : rows) {
            float baseline = y + fontSize * 1.05f;
            float x = Settings.lyricAlign() == 1 ? blockLeft : (viewW - row.width) / 2f;
            float gradShift = (float) Math.sin(now * 0.00045) * dp(18);
            LinearGradient shader = new LinearGradient(blockLeft + gradShift, 0, blockRight + gradShift, 0,
                    grad, null, Shader.TileMode.CLAMP);
            paint.setTextSize(fontSize);
            for (int wi = 0; wi < row.words.size(); wi++) {
                LyricLine.Word word = row.words.get(wi);
                float ww = row.widths.get(wi);
                float p = wordProgress(word, pos);
                float wordYOff = 0;
                float wordScale = 1f;
                if (wordEffect == 2) { // Wave - gentle
                    wordYOff += (float) Math.sin(now * 0.005 + globalIdx * 0.85) * dp(2.2f);
                } else if (wordEffect == 0) { // Bounce - gentle hop while sung
                    if (p > 0 && p < 1) {
                        wordYOff -= (float) Math.sin(p * Math.PI) * dp(5);
                        wordScale = 1f + 0.07f * (float) Math.sin(p * Math.PI);
                    } else if (p <= 0 && word.startMs - pos < 260 && word.startMs - pos > 0 && isPlaying) {
                        float soon = 1f - (word.startMs - pos) / 260f;
                        wordYOff -= soon * dp(2);
                    }
                } else if (wordEffect == 3) { // Pulse - gentle
                    if (p > 0 && p < 1) wordScale = 1f + 0.07f * (float) Math.sin(p * Math.PI);
                }

                float cx = x + ww / 2f;
                float cy = baseline - fontSize * 0.35f;
                canvas.save();
                if (wordYOff != 0) canvas.translate(0, wordYOff);
                if (wordScale != 1f) {
                    canvas.translate(cx, cy);
                    canvas.scale(wordScale, wordScale);
                    canvas.translate(-cx, -cy);
                }

                if (wordEffect == 1) { // Sweep - the signature effect
                    // 1) ghost of the whole word
                    paint.setShader(null);
                    paint.clearShadowLayer();
                    paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.30f * blockAlpha));
                    canvas.drawText(word.text, x, baseline, paint);
                    // 2) gradient fill up to the sweep front (hard clip, softened by pass 3)
                    if (p > 0) {
                        canvas.save();
                        canvas.clipRect(x - 2, baseline - fontSize * 1.1f, x + ww * p + 2, baseline + fontSize * 0.35f);
                        paint.setShader(shader);
                        paint.setAlpha(Math.round(255 * blockAlpha));
                        canvas.drawText(word.text, x, baseline, paint);
                        canvas.restore();
                    }
                    // 3) soft-edged band of light riding the sweep front + fading afterglow
                    float frontX = x + ww * p;
                    float soft = ww * 0.38f + dp(7);
                    if (p > 0 && p < 1) {
                        LinearGradient band = new LinearGradient(frontX - soft, 0, frontX + soft, 0,
                                new int[]{0x00FFFFFF, 0xBFFFFFFF, 0x00FFFFFF},
                                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
                        paint.setShader(band);
                        paint.setAlpha(Math.round(255 * 0.85f * blockAlpha));
                        canvas.drawText(word.text, x, baseline, paint);
                    }
                    if (p >= 1) {
                        float since = Math.min(1f, Math.max(0f, 1f - (pos - word.endMs) / 700f));
                        if (since > 0.02f) {
                            paint.setShader(shader);
                            paint.setShadowLayer(dp(12), 0, 0, Settings.withAlpha(grad[1], 0.55f * since));
                            paint.setAlpha(Math.round(255 * (0.35f + 0.65f * since) * blockAlpha));
                            canvas.drawText(word.text, x, baseline, paint);
                            paint.clearShadowLayer();
                        }
                    }
                } else if (wordEffect == 4) { // Glow
                    boolean sung = p >= 1;
                    boolean singing = p > 0 && p < 1;
                    paint.setShader(shader);
                    if (sung || singing) {
                        float glowA = singing ? 0.65f + 0.35f * (float) Math.sin(p * Math.PI) : 0.55f;
                        paint.setShadowLayer(dp(14), 0, 0, Settings.withAlpha(grad[1], glowA));
                        paint.setAlpha(Math.round(255 * blockAlpha));
                    } else {
                        paint.clearShadowLayer();
                        paint.setShader(null);
                        paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.34f * blockAlpha));
                    }
                    canvas.drawText(word.text, x, baseline, paint);
                    paint.clearShadowLayer();
                } else if (wordEffect == 5) { // Colour Fade
                    paint.setShader(shader);
                    float a = (0.32f + 0.68f * p) * blockAlpha;
                    paint.setAlpha(Math.round(255 * Math.max(0, Math.min(1, a))));
                    canvas.drawText(word.text, x, baseline, paint);
                } else { // Bounce / Wave / Pulse / Basic
                    if (p > 0) {
                        paint.setShader(shader);
                        paint.setAlpha(Math.round(255 * blockAlpha));
                    } else {
                        paint.setShader(null);
                        paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.34f * blockAlpha));
                    }
                    canvas.drawText(word.text, x, baseline, paint);
                }
                canvas.restore();
                globalIdx++;
                x += ww + spaceW;
            }
            y += lineH;
        }
        paint.setShader(null);
        paint.setAlpha(255);
        paint.clearShadowLayer();
    }

    private float wordProgress(LyricLine.Word w, long pos) {
        if (!w.hasTiming || w.endMs <= w.startMs) return pos >= w.startMs ? 1f : 0f;
        float p = (float) (pos - w.startMs) / (float) (w.endMs - w.startMs);
        if (p < 0) p = 0;
        if (p > 1) p = 1;
        return p;
    }

    private void drawDimLine(Canvas canvas, LyricLine line, int viewW, float padX, float baseline, float size,
                             float maxTextW, float alpha, long now, boolean isPlaying) {
        paint.setShader(null);
        paint.clearShadowLayer();
        paint.setTextSize(size);
        if (line.isInstrumental()) {
            LyricLine tmp = new LyricLine();
            tmp.startMs = line.startMs;
            tmp.endMs = line.endMs;
            tmp.text = "";
            float progPos = isPlaying ? Math.min(line.endMs - 1, Math.max(line.startMs, line.startMs + (line.endMs - line.startMs) / 2)) : line.startMs;
            drawBreathingDots(canvas, viewW, baseline - size * 0.35f, size, tmp, progPos, now,
                    colors != null ? colors : Settings.resolveColors(null), alpha, 0.62f);
            return;
        }
        String text = line.text == null ? "" : line.text.trim();
        float s = fitSize(text, size, maxTextW, paint);
        paint.setTextSize(s);
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, alpha));
        if (Settings.lyricAlign() == 1) {
            canvas.drawText(text, padX, baseline, paint);
        } else {
            drawCentered(canvas, text, viewW, baseline);
        }
    }

    private void drawCentered(Canvas canvas, String text, int viewW, float baseline) {
        if (text == null || text.isEmpty()) return;
        float tw = paint.measureText(text);
        canvas.drawText(text, (viewW - tw) / 2f, baseline, paint);
    }

    // ---------------- visualizer ----------------

    private void drawVisualizer(Canvas canvas, int style, int[] grad, int w, int h, long now) {
        float[] bands = VisualizerEngine.get().bands();
        int n = bands.length;
        paint.setShader(null);
        paint.clearShadowLayer();
        if (style == 5) { // Radial halo - kept subtle, a soft ring of light
            float cx = w / 2f, cy = h * 0.46f;
            float baseR = dp(96);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(2.5f));
            for (int i = 0; i < n; i++) {
                double ang = (2 * Math.PI * i) / n - Math.PI / 2;
                float len = dp(8) + bands[i] * dp(80);
                float x1 = cx + (float) Math.cos(ang) * baseR;
                float y1 = cy + (float) Math.sin(ang) * baseR;
                float x2 = cx + (float) Math.cos(ang) * (baseR + len);
                float y2 = cy + (float) Math.sin(ang) * (baseR + len);
                paint.setColor(Settings.withAlpha(grad[i % grad.length], 0.07f + bands[i] * 0.34f));
                canvas.drawLine(x1, y1, x2, y2, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        float bottom = h - dp(10);
        float topY = h * 0.35f;
        float centerY = h * 0.62f;
        float gap = dp(3);
        float barW = (w - gap * (n + 1)) / (float) n;
        if (style == 1 || style == 2) { // Bars / Mirror bars
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < n; i++) {
                float x = gap + i * (barW + gap);
                float len = 6 + bands[i] * (bottom - topY) * (style == 2 ? 0.45f : 0.62f);
                paint.setStrokeWidth(barW * 0.72f);
                paint.setColor(Settings.withAlpha(grad[i % grad.length], 0.22f + bands[i] * 0.45f));
                if (style == 1) {
                    canvas.drawLine(x + barW / 2f, bottom, x + barW / 2f, bottom - len, paint);
                } else {
                    canvas.drawLine(x + barW / 2f, centerY - len, x + barW / 2f, centerY, paint);
                    canvas.drawLine(x + barW / 2f, centerY, x + barW / 2f, centerY + len, paint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        if (style == 4) { // Dots row
            float rowY = h - dp(26);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                float x = gap * (i + 1) + barW * i + barW / 2f;
                float r = dp(2.2f) + bands[i] * dp(7.5f);
                paint.setColor(Settings.withAlpha(grad[i % grad.length], 0.25f + bands[i] * 0.55f));
                canvas.drawCircle(x, rowY, r, paint);
            }
            return;
        }
        // Wave (3) / Spectrum (6) filled smooth path
        Path path = new Path();
        float baseY = style == 3 ? h * 0.82f : bottom;
        float amp = style == 3 ? h * 0.10f : h * 0.38f;
        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = (w * (float) i) / (float) (n - 1);
            ys[i] = baseY - bands[i] * amp;
        }
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n - 1; i++) {
            float mx = (xs[i] + xs[i + 1]) / 2f;
            float my = (ys[i] + ys[i + 1]) / 2f;
            path.quadTo(xs[i], ys[i], mx, my);
        }
        path.lineTo(xs[n - 1], ys[n - 1]);
        if (style == 6) {
            paint.setStyle(Paint.Style.FILL);
            LinearGradient fill = new LinearGradient(0, topY, 0, bottom, grad, null, Shader.TileMode.CLAMP);
            paint.setShader(fill);
            Path filled = new Path(path);
            filled.lineTo(w, bottom);
            filled.lineTo(0, bottom);
            filled.close();
            paint.setAlpha(110);
            canvas.drawPath(filled, paint);
            paint.setAlpha(255);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2.5f));
            paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.5f));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            LinearGradient waveGrad = new LinearGradient(0, 0, w, 0, grad, null, Shader.TileMode.CLAMP);
            paint.setShader(waveGrad);
            paint.setAlpha(160);
            canvas.drawPath(path, paint);
            paint.setAlpha(255);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    // ---------------- touch: tap a line to seek ----------------

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!tapEnabled || lineTapListener == null) return false;
        if (e.getAction() == MotionEvent.ACTION_UP) {
            float y = e.getY();
            for (float[] band : tapBands) {
                if (y >= band[0] && y <= band[1]) {
                    lineTapListener.onLineTap((int) band[2], (long) band[3]);
                    kickLoop();
                    return true;
                }
            }
        }
        return tapEnabled;
    }
}
