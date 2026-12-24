package com.glowlyrics.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.BlurMaskFilter;
import android.graphics.MaskFilter;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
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
 * The lyric surface — calm edition (v1.4).
 *
 *  - Pure black stage, warm-white words (#F5F3EE sung, 30% white unsung).
 *    Colour lives only in the background artwork, never in the text.
 *  - Choreographer frame loop at the display refresh rate; fully stops when
 *    paused, settled, or off-screen.
 *  - One spring-driven column (barely-there overshoot, ~500ms settle) with a
 *    40ms-per-line cascade as each new line takes focus.
 *  - Signature sweep: a soft band of light one letter wide travels through
 *    each word; sung words lift 2dp and stay; long held notes swell faintly.
 *  - Distant lines fade and blur slightly (RenderEffect, Android 12+).
 *  - Manrope for Latin, Noto Nastaliq Urdu for Arabic-script lines (right-aligned).
 *  - Gestures: tap a line to jump, drag to browse (glides back after 3s),
 *    swipe sideways for prev/next song, long-press to share the line.
 */
public class LyricView extends View {
    public interface OnLineTapListener { void onLineTap(int lineIndex, long startMs); }
    public interface OnLineLongPressListener { void onLineLongPress(int lineIndex, long startMs, String text); }
    public interface OnSwipeListener { void onSwipe(int direction); } // +1 next, -1 previous
    public interface OnEmptyTapListener { void onEmptyTap(); }

    public static final int MODE_FULL = 0;
    public static final int MODE_COMPACT = 1;

    private static final int SUNG = 0xFFF5F3EE;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private MaskFilter blurMask;
    private float blurMaskRadius = -1f;
    private final float density;
    private final float scaledDensity;

    // ---- frame loop ----
    private final Choreographer choreographer = Choreographer.getInstance();
    private boolean framePosted;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            framePosted = false;
            if (!isAttachedToWindow() || !isShown()) return; // visibility kick restarts us
            invalidate();
            if (needsRedraw()) postFrame();
        }
    };

    // ---- data ----
    private List<LyricLine> lines = new ArrayList<>();
    private List<LyricLine> sourceLines;
    private long positionMs;
    private boolean playing = true;
    private boolean demo;
    private long demoStartMs;
    private int mode = MODE_FULL;
    private boolean tapEnabled;
    private OnLineTapListener lineTapListener;
    private OnLineLongPressListener longPressListener;
    private OnSwipeListener swipeListener;
    private OnEmptyTapListener emptyTapListener;
    private String emptyHint = "Play music to see lyrics glow";

    // ---- animation state ----
    private int lastDrawnIdx = Integer.MIN_VALUE;
    private int lastAnchor = Integer.MIN_VALUE;
    private long lineChangeMs;
    private long lastDrawMs;
    private float scrollY;
    private float scrollVel;
    private boolean springSettled = true;
    private boolean snapNext = true;
    private boolean lastPlayingNow = true;

    // ---- browse-drag state ----
    private float browseY;
    private float browseVel;
    private float browseStartY;
    private float browseVelSmooth;
    private float browseMin;
    private float browseMax;
    private boolean browseSpringing;
    private long browseReturnAt;
    private long lastMoveMs;
    private float lastMoveY;
    private boolean longPressFired;
    private boolean plainMode;
    private boolean drawPlain;
    private float[] centerOffs;
    private final Paint filterPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap blurBmp;
    private Bitmap blurSmallBmp;
    private Canvas blurCanvas;
    private Canvas blurSmallCanvas;
    private int blurBmpW = -1, blurBmpH = -1;
    private boolean blurBroken;
    private boolean interacting;
    private boolean dragging;
    private float touchDownX, touchDownY;
    private float touchLastX, touchLastY;

    private final List<float[]> tapBands = new ArrayList<>();

    private final Runnable longPressRunnable = () -> {
        if (dragging || longPressListener == null) return;
        List<LyricLine> ls = activeLines();
        for (float[] band : tapBands) {
            if (touchDownY >= band[0] && touchDownY <= band[1]) {
                int idx = (int) band[2];
                if (idx >= 0 && idx < ls.size()) {
                    try { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); } catch (Throwable ignored) {}
                    longPressFired = true;
                    longPressListener.onLineLongPress(idx, (long) band[3], ls.get(idx).text);
                }
                return;
            }
        }
    };

    // ---- caches ----
    private final IdentityHashMap<LyricLine, List<LyricLine.Word>> synthCache = new IdentityHashMap<>();
    private final IdentityHashMap<LyricLine, Measure> measures = new IdentityHashMap<>();
    private int measureW = -1;
    private float measureScale = -1f;
    private int measureMode = -1;

    private static class Measure {
        float curSize;
        float hCur;
        float hDim;
    }


    public LyricView(Context ctx) {
        super(ctx);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
    }
    public LyricView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
    }

    public void setMode(int mode) { this.mode = mode; }
    /** Visualizers are gone in the calm design; kept for API compatibility. */
    public void setShowVisualizer(boolean v) { invalidate(); }
    public void setTapEnabled(boolean v) { this.tapEnabled = v; }
    public void setOnLineTapListener(OnLineTapListener l) { this.lineTapListener = l; }
    public void setOnLineLongPressListener(OnLineLongPressListener l) { this.longPressListener = l; }
    public void setOnSwipeListener(OnSwipeListener l) { this.swipeListener = l; }
    public void setOnEmptyTapListener(OnEmptyTapListener l) { this.emptyTapListener = l; }
    public void setEmptyHint(String h) { this.emptyHint = h; }
    /** Text colour is fixed warm white now; accepting gradients for compatibility. */
    public void setColors(int[] c) { invalidate(); }

    public void setLines(List<LyricLine> newLines) {
        sourceLines = newLines;
        lines = newLines == null ? new ArrayList<LyricLine>() : new ArrayList<>(newLines);
        measures.clear();
        synthCache.clear();
        browseY = 0f;
        browseVel = 0f;
        browseReturnAt = 0;
        lastDrawnIdx = Integer.MIN_VALUE;
        lastAnchor = Integer.MIN_VALUE;
        snapNext = true;
        requestLayout();
        invalidate();
        kickLoop();
    }

    private long lastFedPos = Long.MIN_VALUE;

    public void setPositionMs(long pos) {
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

    public void setPlainMode(boolean p) { this.plainMode = p; invalidate(); }

    public boolean isDemo() { return demo; }
    public boolean isPlayingNow() { return lastPlayingNow; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        kickLoop();
    }

    @Override protected void onDetachedFromWindow() {
        choreographer.removeFrameCallback(frameCallback);
        framePosted = false;
        HANDLER.removeCallbacks(longPressRunnable);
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
        if (interacting) return true;
        if (browseVel != 0f || browseSpringing) return true;
        long now = SystemClock.elapsedRealtime();
        if (browseY != 0f && browseReturnAt > 0 && now >= browseReturnAt) return true;
        if (lastPlayingNow) return true;
        if (!springSettled) return true;
        return now - lineChangeMs < 900;
    }

    // ---------------- demo song ----------------

    private static final List<LyricLine> DEMO_LINES = buildDemoLines();
    private static final long DEMO_TOTAL = computeDemoTotal(DEMO_LINES);

    private static List<LyricLine> buildDemoLines() {
        String[] texts = {
                "Turn the lights down low tonight",
                "Let the rhythm pull you closer",
                "Every word is glowing brighter",
                "Sing it like you mean it",
                "",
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

    // ---------------- script helpers ----------------

    static boolean isArabicScript(String s) {
        if (s == null || s.isEmpty()) return false;
        int arabic = 0, letters = 0;
        for (int i = 0; i < s.length() && letters < 60; ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) continue;
            letters++;
            if ((cp >= 0x0600 && cp <= 0x06FF) || (cp >= 0x0750 && cp <= 0x077F)
                    || (cp >= 0x08A0 && cp <= 0x08FF) || (cp >= 0xFB50 && cp <= 0xFDFF)
                    || (cp >= 0xFE70 && cp <= 0xFEFF)) {
                arabic++;
            }
        }
        return letters > 0 && arabic * 2 > letters;
    }

    private float lineFactor(LyricLine line) {
        return isArabicScript(line.text) ? 1.9f : 1.28f;
    }

    private float baselineFactor(LyricLine line) {
        return isArabicScript(line.text) ? 1.32f : 1.05f;
    }

    /** 0 center, 1 left, 2 right. Arabic-script lines always right-align. */
    private int alignFor(LyricLine line) {
        if (isArabicScript(line.text)) return 2;
        return Settings.lyricAlign();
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

    private float baseCurSize() {
        return (isCompact() ? 19f : 32f) * scaledDensity * Settings.textScale();
    }

    private float neighborFactor() { return isCompact() ? 0.72f : 0.62f; }
    private float lineGapPx() { return dp(isCompact() ? 6 : 12); }

    private Measure measureFor(LyricLine line, int widthPx) {
        int w = Math.max(1, widthPx);
        float scale = Settings.textScale();
        if (w != measureW || scale != measureScale || mode != measureMode) {
            measures.clear();
            measureW = w;
            measureScale = scale;
            measureMode = mode;
        }
        Measure m = measures.get(line);
        if (m != null) return m;
        m = new Measure();
        float padX = dp(isCompact() ? 16 : 24);
        float maxTextW = Math.max(dp(40), w - padX * 2);
        paint.setTypeface(Settings.calmTypeface(isArabicScript(line.text)));
        float factor = lineFactor(line);
        float size = baseCurSize();
        paint.setTextSize(size);
        List<Row> rows = splitRows(effectiveWords(line), maxTextW, paint);
        int guard = 0;
        while (rows.size() > 2 && guard++ < 6) {
            size *= 0.88f;
            paint.setTextSize(size);
            rows = splitRows(effectiveWords(line), maxTextW, paint);
        }
        m.curSize = size;
        float hh = rows.size() * size * factor;
        if (Settings.translateEnabled() && line.text != null && !line.text.trim().isEmpty()
                && Translator.get(line.text) != null) {
            hh += size * 0.62f * factor;
        }
        m.hCur = hh;
        m.hDim = size * neighborFactor() * factor;
        measures.put(line, m);
        return m;
    }

    private float heightFor(LyricLine line, boolean current, int widthPx) {
        Measure m = measureFor(line, widthPx);
        return current ? m.hCur : m.hDim;
    }

    // ---------------- layout + springs ----------------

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

    /** Cumulative center offsets for every line relative to the anchor (one O(n) pass). */
    private float[] computeCenterOffs(List<LyricLine> ls, int anchor, int widthPx) {
        if (centerOffs == null || centerOffs.length != ls.size()) {
            centerOffs = new float[ls.size()];
        }
        float gap = lineGapPx();
        if (ls.isEmpty()) return centerOffs;
        centerOffs[anchor] = 0f;
        for (int i = anchor + 1; i < ls.size(); i++) {
            centerOffs[i] = centerOffs[i - 1]
                    + heightFor(ls.get(i - 1), i - 1 == anchor, widthPx) / 2f + gap
                    + heightFor(ls.get(i), false, widthPx) / 2f;
        }
        for (int i = anchor - 1; i >= 0; i--) {
            centerOffs[i] = centerOffs[i + 1]
                    - (heightFor(ls.get(i), false, widthPx) / 2f + gap
                    + heightFor(ls.get(i + 1), i + 1 == anchor, widthPx) / 2f);
        }
        return centerOffs;
    }

    private void stepSprings(long now) {
        float dt = (now - lastDrawMs) / 1000f;
        lastDrawMs = now;
        if (dt <= 0) dt = 0.016f;
        if (dt > 0.05f) dt = 0.05f;
        final float k = 170f;
        final float c = 24f;
        if (!springSettled) {
            float accel = -k * scrollY - c * scrollVel;
            scrollVel += accel * dt;
            scrollY += scrollVel * dt;
            if (Math.abs(scrollY) < 0.6f && Math.abs(scrollVel) < 6f) {
                scrollY = 0f;
                scrollVel = 0f;
                springSettled = true;
            }
        }
        // browse: momentum glide after release, 3s hold, then spring home
        if (!interacting && (browseY != 0f || browseVel != 0f || browseSpringing)) {
            if (!browseSpringing) {
                if (browseVel != 0f) {
                    browseY += browseVel * dt;
                    browseVel *= (float) Math.exp(-2.2 * dt);
                    if (browseY < browseMin) { browseY = browseMin; browseVel = 0f; }
                    if (browseY > browseMax) { browseY = browseMax; browseVel = 0f; }
                    if (Math.abs(browseVel) < 24) browseVel = 0f;
                }
                if (now >= browseReturnAt && browseReturnAt > 0) {
                    if (browseVel == 0f && browseY != 0f) browseSpringing = true;
                    else if (browseVel == 0f) browseReturnAt = 0;
                }
            } else {
                float accel = -k * browseY - c * browseVel;
                browseVel += accel * dt;
                browseY += browseVel * dt;
                if (Math.abs(browseY) < 0.6f && Math.abs(browseVel) < 8f) {
                    browseY = 0f;
                    browseVel = 0f;
                    browseSpringing = false;
                    browseReturnAt = 0;
                }
            }
        }
        if (interacting) browseSpringing = false;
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
        stepSprings(now);

        boolean compact = isCompact();
        float padX = dp(compact ? 16 : 24);
        float maxTextW = Math.max(dp(40), w - padX * 2);

        paint.setShader(null);
        paint.clearShadowLayer();
        paint.setMaskFilter(null);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);

        if (ls.isEmpty()) {
            drawEmpty(canvas, w, h, now);
            return;
        }

        int idx = currentIndex(ls, pos);
        int anchor = Math.max(0, idx);
        drawPlain = boundToPlayback() ? PlaybackState.plainLyrics : plainMode;
        float[] offs = computeCenterOffs(ls, anchor, w);
        if (!ls.isEmpty()) {
            browseMin = -offs[ls.size() - 1];
            browseMax = -offs[0];
        }

        if (anchor != lastAnchor || idx != lastDrawnIdx) {
            if (lastAnchor != Integer.MIN_VALUE && anchor != lastAnchor) {
                int delta = anchor - lastAnchor;
                if (snapNext || Math.abs(delta) > 1) {
                    scrollY = 0f;
                    scrollVel = 0f;
                    springSettled = true;
                } else {
                    float off = offs[lastAnchor];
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
                : h * (0.36f + Settings.lyricYOffset() * 0.0016f);
        float totalScroll = scrollY + browseY;

        Measure anchorM = measureFor(ls.get(anchor), w);
        float anchorH = anchorM.hCur;

        int back = compact ? 1 : 3;
        int fwd = compact ? 1 : 3;
        int lo = Math.max(0, anchor - back);
        int hi = Math.min(ls.size() - 1, anchor + fwd);

        // while browsing, also draw the window around where the finger has taken us
        int browseAnchor = anchor;
        boolean browsingFar = Math.abs(browseY) > 2f;
        if (browsingFar) {
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < ls.size(); i++) {
                float d = Math.abs(offs[i] + browseY);
                if (d < bestD) { bestD = d; browseAnchor = i; }
            }
        }
        int lo2 = browsingFar ? Math.max(0, browseAnchor - back) : 0;
        int hi2 = browsingFar ? Math.min(ls.size() - 1, browseAnchor + fwd) : -1;
        int rangeLo = Math.min(lo, browsingFar ? lo2 : lo);
        int rangeHi = Math.max(hi, hi2);

        tapBands.clear();

        for (int pass = 0; pass < 2; pass++) {
            for (int i = rangeLo; i <= rangeHi; i++) {
                boolean inWin = (i >= lo && i <= hi) || (browsingFar && i >= lo2 && i <= hi2);
                if (!inWin) continue;
                boolean isAnchor = i == anchor;
                if (pass == 0 && isAnchor) continue;
                if (pass == 1 && !isAnchor) continue;
                LyricLine line = ls.get(i);
                boolean isCurrent = isAnchor && idx >= 0;
                float hh = isAnchor ? anchorM.hCur : measureFor(line, w).hDim;
                float centerY = focusY + offs[i] + totalScroll;
                float top = centerY - hh / 2f;
                if (top + hh < -dp(10) || top > h + dp(10)) continue;

                float norm = anchorH > 0 ? Math.abs(centerY - (focusY + browseY)) / Math.max(1f, anchorH) : 0f;
                float distScale = 1f - 0.16f * Math.min(norm, 1.8f);

                // cascade: each line below starts 40ms after the one above it
                float cascadeAlpha = 1f;
                float cascadeY = 0f;
                if (i >= anchor && browseY == 0f) {
                    long delay = (long) (i - anchor) * 40L;
                    float cp = Math.min(1f, Math.max(0f, (now - lineChangeMs - delay) / 340f));
                    float ce = 1f - (1f - cp) * (1f - cp) * (1f - cp);
                    cascadeAlpha = 0.3f + 0.7f * ce;
                    if (i > anchor) cascadeY = (1f - ce) * dp(5);
                }

                if (isAnchor) {
                    float a = cascadeAlpha;
                    if (!isCurrent) a *= 0.55f; // intro preview of the first line
                    // finale: the last line dissolves as the song (and colours) move on
                    if (isCurrent && idx == ls.size() - 1 && line.endMs > line.startMs && isPlaying) {
                        long remaining = line.endMs - pos;
                        if (remaining < 1500) {
                            a *= 0.3f + 0.7f * Math.max(0f, remaining / 1500f);
                        }
                    }
                    drawAnchorLine(canvas, line, top + cascadeY, w, padX, maxTextW, pos, now,
                            a, distScale, isPlaying, anchorM);
                    tapBands.add(new float[]{top, top + hh, i, line.startMs});
                } else {
                    float ceiling = i < anchor ? 0.42f : 0.60f;
                    float alpha = ceiling * (1f - 0.45f * Math.min(norm, 1.2f)) * cascadeAlpha;
                    float size = anchorM.curSize * neighborFactor() * distScale;

                    // depth cue: distant lines soften via a downscale/upscale pass
                    boolean blurredOk = false;
                    if (!compact && norm > 0.35f && !line.isInstrumental() && !blurBroken) {
                        try {
                            drawDimBlurred(canvas, line, w, padX, top, cascadeY, size, maxTextW, alpha, pos, now, isPlaying);
                            blurredOk = true;
                        } catch (Throwable t) {
                            blurBroken = true;
                        }
                    }
                    if (!blurredOk) {
                        drawDimLine(canvas, line, w, padX, top + cascadeY + size * baselineFactor(line),
                                size, maxTextW, alpha, pos, now, isPlaying);
                    }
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
                                float blockAlpha, float blockScale,
                                boolean isPlaying, Measure m) {
        float size = m.curSize;
        float factor = lineFactor(line);
        float lineH = size * factor;
        float cx = viewW / 2f;
        float blockCenterY = blockTop + m.hCur / 2f;

        canvas.save();
        if (blockScale != 1f) {
            canvas.translate(cx, blockCenterY);
            canvas.scale(blockScale, blockScale);
            canvas.translate(-cx, -blockCenterY);
        }

        paint.setTypeface(Settings.calmTypeface(isArabicScript(line.text)));

        if (line.isInstrumental()) {
            drawBreathingDots(canvas, viewW, blockTop + lineH * 0.55f, size, line, pos, now, blockAlpha, 1f);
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
            lineH = size * factor;
            drawCurrentWords(canvas, rows, viewW, blockTop, lineH, size, pos, now,
                    blockAlpha, padX, isPlaying, baselineFactor(line), alignFor(line));
            if (Settings.translateEnabled() && line.text != null && !line.text.trim().isEmpty()) {
                final String text = line.text;
                Translator.request(text, () -> { measures.clear(); invalidate(); kickLoop(); });
                String tr = Translator.get(text);
                if (tr != null) {
                    float tSize = size * 0.42f;
                    paint.setShader(null);
                    paint.clearShadowLayer();
                    paint.setTypeface(Settings.calmTypeface(isArabicScript(tr)));
                    paint.setTextSize(tSize);
                    paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.60f * blockAlpha));
                    float baseline = blockTop + rows.size() * lineH + tSize * (isArabicScript(tr) ? 1.5f : 1.15f);
                    int al = alignFor(line);
                    if (al == 1) {
                        canvas.drawText(tr, padX, baseline, paint);
                    } else if (al == 2) {
                        float tw = paint.measureText(tr);
                        canvas.drawText(tr, viewW - padX - tw, baseline, paint);
                    } else {
                        drawCentered(canvas, tr, viewW, baseline);
                    }
                }
            }
        }
        canvas.restore();
    }

    private void drawBreathingDots(Canvas canvas, int viewW, float centerY, float fontSize,
                                   LyricLine line, long pos, long now, float alpha, float dotScale) {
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
            int col = lerpColor(0xFFFFFFFF, SUNG, 0.35f + 0.65f * fillF);
            float a = (0.20f + 0.55f * pulse * (0.35f + 0.65f * fillF)) * alpha;
            paint.setColor(Settings.withAlpha(col, Math.min(1f, a)));
            canvas.drawCircle(cx, centerY, r * (0.85f + 0.3f * pulse), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(fontSize);
    }

    private static int lerpColor(int c1, int c2, float t) {
        int a1 = (c1 >> 24) & 0xFF, r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int a2 = (c2 >> 24) & 0xFF, r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        int a = (int) (a1 + (a2 - a1) * t), r = (int) (r1 + (r2 - r1) * t);
        int g = (int) (g1 + (g2 - g1) * t), b = (int) (b1 + (b2 - b1) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private void drawEmpty(Canvas canvas, int w, int h, long now) {
        paint.setShader(null);
        paint.clearShadowLayer();
        paint.setStyle(Paint.Style.FILL);
        float cy = h * 0.44f;
        LyricLine fake = new LyricLine();
        fake.startMs = now - 900;
        fake.endMs = now + 2100;
        drawBreathingDots(canvas, w, cy, dp(18), fake, now, now, 0.85f, 1.15f);
        paint.setTextSize(dp(mode == MODE_COMPACT ? 15 : 18));
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.55f));
        drawCentered(canvas, emptyHint, w, cy + dp(64));
    }

    /** The calm sweep: ghost words, a soft band of light at the sweep front,
     *  sung words lifted 2dp in warm white, long notes swelling faintly. */
    private void drawCurrentWords(Canvas canvas, List<Row> rows, int viewW, float blockTop,
                                  float lineH, float fontSize, long pos, long now,
                                  float blockAlpha, float blockLeft, boolean isPlaying,
                                  float baselineFactor, int align) {
        float spaceW = paint.measureText(" ");
        float blockRight = viewW - blockLeft;
        float y = blockTop;
        for (Row row : rows) {
            float baseline = y + fontSize * baselineFactor;
            float x = align == 1 ? blockLeft
                    : align == 2 ? blockRight - row.width
                    : (viewW - row.width) / 2f;
            paint.setTextSize(fontSize);
            for (int wi = 0; wi < row.words.size(); wi++) {
                LyricLine.Word word = row.words.get(wi);
                float ww = row.widths.get(wi);
                if (drawPlain) {
                    // plain lyrics: steady warm-white lines, scrollable, no fake highlighting
                    paint.setShader(null);
                    paint.clearShadowLayer();
                    paint.setColor(Settings.withAlpha(SUNG, blockAlpha));
                    canvas.drawText(word.text, x, baseline, paint);
                    x += ww + spaceW;
                    continue;
                }
                float p = wordProgress(word, pos);
                boolean longNote = (word.endMs - word.startMs) > 1000;

                float lift = -dp(2) * Math.min(1f, p * 1.5f);
                float wordScale = 1f;
                if (longNote && p > 0 && p < 1) {
                    wordScale = 1f + 0.04f * (float) Math.sin(p * Math.PI);
                }

                float cx = x + ww / 2f;
                float cy = baseline - fontSize * 0.35f;
                canvas.save();
                if (lift != 0) canvas.translate(0, lift);
                if (wordScale != 1f) {
                    canvas.translate(cx, cy);
                    canvas.scale(wordScale, wordScale);
                    canvas.translate(-cx, -cy);
                }

                // 1) unsung ghost at 30%
                paint.setShader(null);
                paint.clearShadowLayer();
                paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.30f * blockAlpha));
                canvas.drawText(word.text, x, baseline, paint);

                // 2) sung portion in warm white (hard clip; softened by pass 3)
                if (p > 0) {
                    canvas.save();
                    canvas.clipRect(x - 2, baseline - fontSize * 1.2f, x + ww * p + 2, baseline + fontSize * 0.5f);
                    paint.setColor(Settings.withAlpha(SUNG, blockAlpha));
                    canvas.drawText(word.text, x, baseline, paint);
                    canvas.restore();
                }

                // 3) soft-edged band of light, about one letter wide, at the front
                if (p > 0 && p < 1) {
                    float frontX = x + ww * p;
                    float soft = fontSize * 0.55f;
                    LinearGradient band = new LinearGradient(frontX - soft, 0, frontX + soft, 0,
                            new int[]{0x00FFFFFF, 0x8CFFFFFF, 0x00FFFFFF},
                            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
                    paint.setShader(band);
                    paint.setAlpha(Math.round(255 * 0.9f * blockAlpha));
                    canvas.drawText(word.text, x, baseline, paint);
                    paint.setShader(null);
                    paint.setAlpha(255);
                }

                // long held notes: a faint white glow while they ring
                if (longNote && p > 0 && p < 1) {
                    float glow = 0.22f * (float) Math.sin(p * Math.PI);
                    paint.setColor(Settings.withAlpha(SUNG, blockAlpha));
                    paint.setShadowLayer(dp(10), 0, 0, Settings.withAlpha(0xFFFFFFFF, glow));
                    canvas.drawText(word.text, x, baseline, paint);
                    paint.clearShadowLayer();
                }
                canvas.restore();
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

    /** Renders a distant line through a 1/4-size offscreen pass for a soft depth blur. */
    private void drawDimBlurred(Canvas canvas, LyricLine line, int viewW, float padX, float top, float cascadeY,
                                float size, float maxTextW, float alpha, long pos, long now, boolean isPlaying) {
        float factor = lineFactor(line);
        int blockH = Math.max(8, Math.round(size * factor + dp(10)));
        int bw = Math.max(8, viewW);
        if (blurBmp == null || blurBmpW != bw || blurBmpH != blockH) {
            blurBmp = Bitmap.createBitmap(bw, blockH, Bitmap.Config.ARGB_8888);
            blurCanvas = new Canvas(blurBmp);
            int sw = Math.max(4, bw / 4), sh = Math.max(4, blockH / 4);
            blurSmallBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            blurSmallCanvas = new Canvas(blurSmallBmp);
            blurBmpW = bw;
            blurBmpH = blockH;
        }
        int sw = blurSmallBmp.getWidth(), sh = blurSmallBmp.getHeight();
        blurCanvas.drawColor(0, PorterDuff.Mode.CLEAR);
        float localBaseline = size * baselineFactor(line) + dp(4);
        drawDimLine(blurCanvas, line, viewW, padX, localBaseline, size, maxTextW, alpha, pos, now, isPlaying);
        blurSmallCanvas.drawColor(0, PorterDuff.Mode.CLEAR);
        blurSmallCanvas.drawBitmap(blurBmp, null, new Rect(0, 0, sw, sh), filterPaint);
        float destTop = top + cascadeY - dp(4);
        canvas.drawBitmap(blurSmallBmp, null, new RectF(0, destTop, bw, destTop + blockH), filterPaint);
    }

    private void drawDimLine(Canvas canvas, LyricLine line, int viewW, float padX, float baseline, float size,
                             float maxTextW, float alpha, long pos, long now, boolean isPlaying) {
        paint.setShader(null);
        paint.clearShadowLayer();
        paint.setTypeface(Settings.calmTypeface(isArabicScript(line.text)));
        paint.setTextSize(size);
        if (line.isInstrumental()) {
            drawBreathingDots(canvas, viewW, baseline - size * 0.4f, size, line, pos, now, alpha, 0.62f);
            return;
        }
        String text = line.text == null ? "" : line.text.trim();
        float s = fitSize(text, size, maxTextW, paint);
        paint.setTextSize(s);
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, alpha));
        int al = alignFor(line);
        if (al == 1) {
            canvas.drawText(text, padX, baseline, paint);
        } else if (al == 2) {
            float tw = paint.measureText(text);
            canvas.drawText(text, viewW - padX - tw, baseline, paint);
        } else {
            drawCentered(canvas, text, viewW, baseline);
        }
    }

    private void drawCentered(Canvas canvas, String text, int viewW, float baseline) {
        if (text == null || text.isEmpty()) return;
        float tw = paint.measureText(text);
        canvas.drawText(text, (viewW - tw) / 2f, baseline, paint);
    }

    // ---------------- touch: tap / browse / swipe / long-press ----------------

    @Override public boolean onTouchEvent(MotionEvent e) {
        boolean interactive = tapEnabled || swipeListener != null
                || longPressListener != null || emptyTapListener != null;
        if (!interactive) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = x;
                touchDownY = y;
                touchLastX = x;
                touchLastY = y;
                dragging = false;
                interacting = true;
                longPressFired = false;
                browseStartY = browseY;      // continue from where the last drag ended
                browseSpringing = false;
                browseReturnAt = 0;
                browseVel = 0f;
                browseVelSmooth = 0f;
                lastMoveMs = SystemClock.elapsedRealtime();
                lastMoveY = y;
                HANDLER.removeCallbacks(longPressRunnable);
                if (longPressListener != null) HANDLER.postDelayed(longPressRunnable, 450);
                kickLoop();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = x - touchDownX;
                float dy = y - touchDownY;
                touchLastX = x;
                touchLastY = y;
                if (!dragging && Math.abs(dy) > dp(10) && Math.abs(dy) > Math.abs(dx) * 0.7f) {
                    dragging = true;
                    HANDLER.removeCallbacks(longPressRunnable);
                }
                if (Math.abs(dx) > dp(70)) HANDLER.removeCallbacks(longPressRunnable);
                if (dragging) {
                    browseY = Math.max(browseMin, Math.min(browseMax, browseStartY + dy));
                    long tNow = SystemClock.elapsedRealtime();
                    float dtm = (tNow - lastMoveMs) / 1000f;
                    if (dtm > 0.004f) {
                        float inst = (y - lastMoveY) / dtm;
                        browseVelSmooth = 0.65f * browseVelSmooth + 0.35f * inst;
                        lastMoveMs = tNow;
                        lastMoveY = y;
                    }
                    kickLoop();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                interacting = false;
                HANDLER.removeCallbacks(longPressRunnable);
                float dx = touchLastX - touchDownX;
                float dy = touchLastY - touchDownY;
                boolean wasDragging = dragging;
                dragging = false;
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // sideways swipe -> prev/next song
                    if (swipeListener != null && !wasDragging
                            && Math.abs(dx) > dp(80) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        swipeListener.onSwipe(dx < 0 ? 1 : -1);
                        return true;
                    }
                    if (wasDragging) {
                        // fling with momentum, hold 3s, then glide home
                        browseVel = Math.max(-4200f, Math.min(4200f, browseVelSmooth));
                        browseReturnAt = SystemClock.elapsedRealtime() + 3000;
                        HANDLER.postDelayed(this::kickLoop, 3000);
                        kickLoop();
                        return true;
                    }
                    if (longPressFired) {
                        // a long-press shares only — never seek, never close
                        longPressFired = false;
                        return true;
                    }
                    // tap: seek if a line band was hit, else notify empty tap
                    boolean hit = false;
                    if (tapEnabled && lineTapListener != null) {
                        for (float[] band : tapBands) {
                            if (y >= band[0] && y <= band[1]) {
                                lineTapListener.onLineTap((int) band[2], (long) band[3]);
                                hit = true;
                                break;
                            }
                        }
                    }
                    if (!hit && emptyTapListener != null) emptyTapListener.onEmptyTap();
                    kickLoop();
                    return true;
                }
                return true;
            }
            default:
                return true;
        }
    }
}
