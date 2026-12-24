package com.glowlyrics.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.model.LyricLine;

import java.util.ArrayList;
import java.util.List;

/**
 * The glowing lyric surface. Draws previous / current / next lines with
 * word-by-word karaoke timing, gradient text, line entrance animation and
 * an optional audio visualizer behind the words.
 *
 * Word effects: 0 Bounce, 1 Karaoke sweep, 2 Wave, 3 Pulse, 4 Glow, 5 Fade, 6 Basic.
 * Line effects: 0 Fade rise, 1 Slide up, 2 Pop in, 3 None.
 * Visualizers : 0 None, 1 Bars, 2 Mirror, 3 Wave, 4 Dots, 5 Radial, 6 Spectrum.
 */
public class LyricView extends View {
    public interface OnLineTapListener {
        void onLineTap(int lineIndex, long startMs);
    }

    public static final int MODE_FULL = 0;
    public static final int MODE_COMPACT = 1;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final float density;
    private final Runnable demoTicker = new Runnable() {
        @Override public void run() {
            if (demo && isAttachedToWindow()) {
                invalidate();
                HANDLER.postDelayed(this, 33);
            }
        }
    };

    private List<LyricLine> lines = new ArrayList<>();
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

    private int lastIndex = Integer.MIN_VALUE;
    private long animStartMs;
    private float lastLinesHeight = -1;

    // tap bands rebuilt every draw: [y0, y1, lineIndex, startMs]
    private final List<float[]> tapBands = new ArrayList<>();

    public LyricView(Context ctx) { super(ctx); density = getResources().getDisplayMetrics().density; }
    public LyricView(Context ctx, AttributeSet attrs) { super(ctx, attrs); density = getResources().getDisplayMetrics().density; }

    public void setMode(int mode) { this.mode = mode; }
    public void setShowVisualizer(boolean v) { this.showVisualizer = v; }
    public void setTapEnabled(boolean v) { this.tapEnabled = v; }
    public void setOnLineTapListener(OnLineTapListener l) { this.lineTapListener = l; }
    public void setEmptyHint(String h) { this.emptyHint = h; }
    public void setColors(int[] c) { this.colors = c; invalidate(); }

    public void setLines(List<LyricLine> newLines) {
        lines = newLines == null ? new ArrayList<LyricLine>() : new ArrayList<>(newLines);
        lastIndex = Integer.MIN_VALUE;
        requestLayout();
        invalidate();
    }

    public void setPositionMs(long pos) {
        positionMs = pos;
        if (!demo) invalidate();
    }

    public void setPlaying(boolean p) { playing = p; }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            demoStartMs = SystemClock.elapsedRealtime();
            lastIndex = Integer.MIN_VALUE;
            HANDLER.removeCallbacks(demoTicker);
            HANDLER.post(demoTicker);
        } else {
            HANDLER.removeCallbacks(demoTicker);
        }
        invalidate();
    }

    public boolean isDemo() { return demo; }
    public boolean isPlayingNow() { return playing; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (demo) { HANDLER.removeCallbacks(demoTicker); HANDLER.post(demoTicker); }
    }

    @Override protected void onDetachedFromWindow() {
        HANDLER.removeCallbacks(demoTicker);
        super.onDetachedFromWindow();
    }

    // ---------------- demo song (original placeholder lines, looped) ----------------
    private static List<LyricLine> demoLines() {
        String[] texts = {
                "Turn the lights down low tonight",
                "Let the rhythm pull you closer",
                "Every word is glowing brighter",
                "Sing it like you mean it",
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
            l.endMs = t + 3400;
            l.text = s;
            out.add(l);
            t += 3400;
        }
        return out;
    }

    private long demoPosition() {
        List<LyricLine> dl = demoLines();
        long total = dl.get(dl.size() - 1).endMs + 1600;
        long p = (SystemClock.elapsedRealtime() - demoStartMs) % total;
        return p < 0 ? 0 : p;
    }

    // ---------------- measuring helpers ----------------

    private float dp(float v) { return v * density; }

    private List<LyricLine.Word> effectiveWords(LyricLine line) {
        List<LyricLine.Word> out = new ArrayList<>();
        if (line.words != null && !line.words.isEmpty()) {
            out.addAll(line.words);
            return out;
        }
        String text = line.text == null ? "" : line.text.trim();
        if (text.isEmpty()) return out;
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
        return out;
    }

    private static class Row {
        final List<LyricLine.Word> words = new ArrayList<>();
        final List<Float> widths = new ArrayList<>();
        float width;
    }

    private List<Row> splitRows(List<LyricLine.Word> words, float fontSize, float maxWidth, Paint p) {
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
        while (p.measureText(text) > maxWidth && size > desired * 0.45f && guard++ < 24) {
            size *= 0.92f;
            p.setTextSize(size);
        }
        return size;
    }

    // ---------------- drawing ----------------

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (mode == MODE_COMPACT) {
            int w = MeasureSpec.getSize(widthSpec);
            if (w > 0) {
                float h = desiredHeight(w);
                int want = Math.round(h);
                int hh = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(heightSpec) : want;
                setMeasuredDimension(MeasureSpec.getSize(widthSpec), hh);
            }
        }
    }

    private float desiredHeight(int widthPx) {
        List<LyricLine> ls = demo ? demoLines() : lines;
        float padX = dp(16);
        float curSize = dp(19) * Settings.textScale();
        paint.setTypeface(Settings.typeface());
        paint.setTextSize(curSize);
        int idx = currentIndex(ls, demo ? demoPosition() : positionMs);
        float h = dp(12);
        if (idx > 0) h += curSize * 0.9f;
        if (idx >= 0 && idx < ls.size()) {
            List<LyricLine.Word> words = effectiveWords(ls.get(idx));
            List<Row> rows = splitRows(words, curSize, widthPx - padX * 2, paint);
            h += rows.size() * curSize * 1.28f;
        } else {
            h += curSize * 1.28f;
        }
        if (idx + 1 < ls.size()) h += curSize * 0.72f * 1.28f;
        return h + dp(10);
    }

    private int currentIndex(List<LyricLine> ls, long pos) {
        int idx = -1;
        for (int i = 0; i < ls.size(); i++) {
            if (pos >= ls.get(i).startMs) idx = i; else break;
        }
        return idx;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.elapsedRealtime();
        List<LyricLine> ls = demo ? demoLines() : lines;
        long pos = demo ? demoPosition() : positionMs;
        boolean isPlaying = demo || playing;

        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        int[] grad = colors != null ? colors : Settings.resolveColors(null);
        int wordEffect = Settings.wordEffect();
        int lineEffect = Settings.lineEffect();
        Typeface typeface = Settings.typeface();
        float scale = Settings.textScale();
        boolean compact = mode == MODE_COMPACT;

        paint.setTypeface(typeface);
        paint.clearShadowLayer();

        // pixel-shift drift (OLED care) on the full surface
        if (!compact && Settings.pixelShift()) {
            float sx = (float) Math.sin(now / 47000.0) * dp(2.5f);
            float sy = (float) Math.cos(now / 39000.0) * dp(2.5f);
            canvas.translate(sx, sy);
        }

        if (ls.isEmpty()) {
            drawEmpty(canvas, w, h, grad);
            return;
        }

        int idx = currentIndex(ls, pos);
        if (idx != lastIndex) {
            lastIndex = idx;
            animStartMs = now;
        }
        float animDur = lineEffect == 3 ? 480f : 380f;
        float animT = Math.min(1f, (now - animStartMs) / animDur);
        float ease = 1f - (1f - animT) * (1f - animT) * (1f - animT);

        float padX = dp(compact ? 16 : 24);
        float maxTextW = w - padX * 2;
        float curSize = dp(compact ? 19 : 30) * scale;
        float lineGap = curSize * 0.28f;

        // current line words + rows (shrink to at most 2 rows)
        LyricLine curLine = (idx >= 0 && idx < ls.size()) ? ls.get(idx) : null;
        List<LyricLine.Word> curWords = curLine == null ? new ArrayList<>() : effectiveWords(curLine);
        paint.setTextSize(curSize);
        List<Row> rows = splitRows(curWords, curSize, maxTextW, paint);
        int guard = 0;
        while (rows.size() > 2 && guard++ < 5) {
            curSize *= 0.88f;
            paint.setTextSize(curSize);
            rows = splitRows(curWords, curSize, maxTextW, paint);
        }
        float curLineH = curSize * 1.28f;
        float curBlockH = rows.size() * curLineH;

        float prevSize = curSize * (compact ? 0.66f : 0.60f);
        float nextSize = curSize * (compact ? 0.78f : 0.62f);
        float prevH = prevSize * 1.28f;
        float nextH = nextSize * 1.28f;

        boolean hasPrev = idx - 1 >= 0;
        boolean hasNext = idx + 1 < ls.size() && ls.get(idx + 1) != null;
        boolean hasNext2 = !compact && idx + 2 < ls.size();

        float curTop;
        if (compact) {
            curTop = dp(12) + (hasPrev ? prevH + dp(4) : 0);
        } else {
            float centerY = h * (0.46f + Settings.lyricYOffset() * 0.0016f);
            curTop = centerY - curBlockH / 2f;
        }

        if (showVisualizer && !compact) {
            int style = Settings.visualizer();
            if (style > 0) drawVisualizer(canvas, style, grad, w, h, now);
        }

        tapBands.clear();

        // ---- previous line ----
        if (hasPrev) {
            LyricLine prev = ls.get(idx - 1);
            float yTop = curTop - (compact ? dp(2) : lineGap) - prevH;
            float yOff = lineEffect == 3 ? -ease * dp(24) : (compact ? 0 : -ease * dp(8));
            drawDimLine(canvas, prev, w, yTop + prevSize, prevSize, maxTextW,
                    compact ? 0.28f : 0.36f * (1f - ease * 0.25f), yOff);
            tapBands.add(new float[]{yTop, yTop + prevH, idx - 1, prev.startMs});
        }

        // ---- current line block (entrance transform) ----
        float curAlpha = 1f;
        float curYOff = 0;
        float curScaleT = 1f;
        if (lineEffect == 0) { curAlpha = 0.35f + 0.65f * ease; curYOff = (1 - ease) * dp(22); }
        else if (lineEffect == 1) { curAlpha = 0.45f + 0.55f * ease; curYOff = (1 - ease) * dp(54); }
        else if (lineEffect == 2) { curAlpha = ease; curScaleT = 0.92f + 0.08f * ease; }
        else if (lineEffect == 3) { curAlpha = 0.55f + 0.45f * ease; curYOff = (1 - ease) * dp(72); }

        canvas.save();
        if (curScaleT != 1f) {
            float cx = w / 2f;
            float cy = curTop + curBlockH / 2f;
            canvas.translate(cx, cy);
            canvas.scale(curScaleT, curScaleT);
            canvas.translate(-cx, -cy);
        }
        float blockLeft = padX;
        float blockRight = w - padX;
        if (curLine != null && curLine.isInstrumental()) {
            float baseline = curTop + curSize * 1.05f;
            float pulse = 0.55f + 0.25f * (float) Math.sin(now * 0.004);
            paint.setColor(Settings.withAlpha(0xFFFFFFFF, pulse * curAlpha));
            paint.setTextSize(curSize);
            String dots = "♪  ♪  ♪";
            drawCentered(canvas, dots, w, baseline);
            tapBands.add(new float[]{curTop, curTop + curBlockH, idx, curLine.startMs});
        } else if (curLine != null) {
            drawCurrentWords(canvas, rows, w, curTop, curLineH, curSize, pos, now,
                    grad, wordEffect, curAlpha, curYOff, blockLeft, blockRight, isPlaying);
            float y = curTop;
            for (int r = 0; r < rows.size(); r++) {
                tapBands.add(new float[]{y, y + curLineH, idx, curLine.startMs});
                y += curLineH;
            }
        } else {
            // intro: before first line starts - show it as a soft preview
            if (!ls.isEmpty()) {
                LyricLine first = ls.get(0);
                float baseline = curTop + curSize * 1.05f;
                drawDimLine(canvas, first, w, baseline, curSize * 0.9f, maxTextW, 0.4f, 0);
            }
        }
        canvas.restore();

        // ---- next line(s) ----
        float nextTop = curTop + curBlockH + (compact ? dp(6) : lineGap);
        if (hasNext) {
            LyricLine next = ls.get(idx + 1);
            drawDimLine(canvas, next, w, nextTop + nextSize, nextSize, maxTextW, compact ? 0.55f : 0.62f, 0);
            tapBands.add(new float[]{nextTop, nextTop + nextH, idx + 1, next.startMs});
            if (hasNext2) {
                LyricLine n2 = ls.get(idx + 2);
                float t2 = nextTop + nextH + dp(2);
                drawDimLine(canvas, n2, w, t2 + nextSize * 0.9f, nextSize * 0.9f, maxTextW, 0.34f, 0);
            }
        }

        lastLinesHeight = curTop + curBlockH;
        paint.clearShadowLayer();
    }

    private void drawEmpty(Canvas canvas, int w, int h, int[] grad) {
        paint.setShader(null);
        paint.setTextSize(dp(44));
        paint.setColor(Settings.withAlpha(grad[0], 0.75f));
        drawCentered(canvas, "♪", w, h * 0.44f);
        paint.setTextSize(dp(mode == MODE_COMPACT ? 15 : 18));
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.55f));
        drawCentered(canvas, emptyHint, w, h * 0.44f + dp(34));
    }

    private void drawCurrentWords(Canvas canvas, List<Row> rows, int viewW, float blockTop,
                                  float lineH, float fontSize, long pos, long now,
                                  int[] grad, int wordEffect, float blockAlpha, float blockYOff,
                                  float blockLeft, float blockRight, boolean isPlaying) {
        float spaceW = paint.measureText(" ");
        int globalIdx = 0;
        float y = blockTop;
        for (Row row : rows) {
            float baseline = y + fontSize * 1.05f + blockYOff;
            float x = Settings.lyricAlign() == 1 ? blockLeft : (viewW - row.width) / 2f;
            float gradShift = (float) Math.sin(now * 0.00045) * dp(30);
            LinearGradient shader = new LinearGradient(blockLeft + gradShift, 0, blockRight + gradShift, 0,
                    grad, null, Shader.TileMode.CLAMP);
            paint.setTextSize(fontSize);
            for (int wi = 0; wi < row.words.size(); wi++) {
                LyricLine.Word word = row.words.get(wi);
                float ww = row.widths.get(wi);
                float p = wordProgress(word, pos);
                float wordYOff = 0;
                float wordScale = 1f;
                if (wordEffect == 2) { // Wave
                    wordYOff += (float) Math.sin(now * 0.006 + globalIdx * 0.9) * dp(4.5f);
                } else if (wordEffect == 0) { // Bounce
                    if (p > 0 && p < 1) {
                        wordYOff -= (float) Math.sin(p * Math.PI) * dp(9);
                        wordScale = 1f + 0.16f * (float) Math.sin(p * Math.PI);
                    } else if (p <= 0 && word.startMs - pos < 260 && word.startMs - pos > 0 && isPlaying) {
                        float soon = 1f - (word.startMs - pos) / 260f;
                        wordYOff -= soon * dp(3);
                    }
                } else if (wordEffect == 3) { // Pulse
                    if (p > 0 && p < 1) wordScale = 1f + 0.15f * (float) Math.sin(p * Math.PI);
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

                if (wordEffect == 1) { // Karaoke sweep fill
                    paint.setShader(null);
                    paint.setColor(Settings.withAlpha(0xFFFFFFFF, 0.34f * blockAlpha));
                    canvas.drawText(word.text, x, baseline, paint);
                    if (p > 0) {
                        canvas.save();
                        canvas.clipRect(x - 2, baseline - fontSize * 1.1f, x + ww * Math.min(1f, p) + 2, baseline + fontSize * 0.35f);
                        paint.setShader(shader);
                        paint.setAlpha(Math.round(255 * blockAlpha));
                        canvas.drawText(word.text, x, baseline, paint);
                        canvas.restore();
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
                } else if (wordEffect == 5) { // Fade ramp
                    paint.setShader(shader);
                    float a = (0.32f + 0.68f * Math.max(0, Math.min(1, p))) * blockAlpha;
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
    }

    private float wordProgress(LyricLine.Word w, long pos) {
        if (!w.hasTiming || w.endMs <= w.startMs) return pos >= w.startMs ? 1f : 0f;
        float p = (float) (pos - w.startMs) / (float) (w.endMs - w.startMs);
        if (p < 0) p = 0;
        if (p > 1) p = 1;
        return p;
    }

    private void drawDimLine(Canvas canvas, LyricLine line, int viewW, float baseline, float size,
                             float maxTextW, float alpha, float yOff) {
        String text = line == null || line.text == null ? "" : line.text.trim();
        paint.setShader(null);
        paint.setTextSize(size);
        if (text.isEmpty()) text = "♪ ♪ ♪";
        float s = fitSize(text, size, maxTextW, paint);
        paint.setTextSize(s);
        paint.setColor(Settings.withAlpha(0xFFFFFFFF, alpha));
        if (Settings.lyricAlign() == 1) {
            float lx = (viewW - maxTextW) / 2f;
            canvas.drawText(text, lx, baseline + yOff, paint);
        } else {
            drawCentered(canvas, text, viewW, baseline + yOff);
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
        if (style == 5) { // Radial spokes around lyric center
            float cx = w / 2f, cy = h * 0.46f;
            float baseR = dp(88);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(3.5f));
            for (int i = 0; i < n; i++) {
                double ang = (2 * Math.PI * i) / n - Math.PI / 2;
                float len = dp(10) + bands[i] * dp(95);
                float x1 = cx + (float) Math.cos(ang) * baseR;
                float y1 = cy + (float) Math.sin(ang) * baseR;
                float x2 = cx + (float) Math.cos(ang) * (baseR + len);
                float y2 = cy + (float) Math.sin(ang) * (baseR + len);
                paint.setColor(Settings.withAlpha(grad[i % grad.length], 0.10f + bands[i] * 0.4f));
                canvas.drawLine(x1, y1, x2, y2, paint);
            }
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
            return;
        }
        if (style == 4) { // Dots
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
                    return true;
                }
            }
        }
        return tapEnabled;
    }
}
