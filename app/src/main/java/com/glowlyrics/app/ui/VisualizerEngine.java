package com.glowlyrics.app.ui;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

import com.glowlyrics.app.Settings;

/**
 * Supplies 48 normalized band levels (0..1) to the visualizer painters.
 * Real FFT capture when the microphone permission is granted (Accurate Mode),
 * otherwise a beat-synthesized signal derived from playback position.
 *
 * Platform notes that matter here:
 *  - Capture rate must be <= Visualizer.getMaxCaptureRate() (typically 20000 mHz);
 *    asking for more fails silently on many devices.
 *  - FFT bytes are SIGNED Java bytes: magnitude = sqrt(re^2 + im^2) directly.
 *    Treating them as unsigned makes silence look like full volume.
 *  - Every setter returns a status code - check SUCCESS before trusting it.
 */
public final class VisualizerEngine {
    public static final int BANDS = 48;
    private static final VisualizerEngine INSTANCE = new VisualizerEngine();

    public static VisualizerEngine get() { return INSTANCE; }

    private final float[] bands = new float[BANDS];
    private Visualizer visualizer;
    private volatile boolean realActive;
    private boolean started;

    private VisualizerEngine() {
        for (int i = 0; i < BANDS; i++) bands[i] = 0.08f;
    }

    public float[] bands() { return bands; }
    public boolean isReal() { return realActive; }

    public synchronized void start(Context ctx) {
        if (started) return;
        started = true;
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        try {
            Visualizer v = new Visualizer(0);
            boolean ok = true;

            // Capture size: largest supported, verified.
            try {
                int[] range = v.getCaptureSizeRange();
                int cap = range[1];
                if (v.setCaptureSize(cap) != Visualizer.SUCCESS) {
                    cap = range[0];
                    if (v.setCaptureSize(cap) != Visualizer.SUCCESS) ok = false;
                }
            } catch (Throwable ignored) {}

            // Capture rate: never above the device maximum.
            int rate = 20000;
            try {
                int maxRate = Visualizer.getMaxCaptureRate();
                if (maxRate > 0) rate = Math.min(rate, maxRate);
            } catch (Throwable ignored) {}
            if (rate < 1000) rate = 1000;

            if (ok) {
                int rc = v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                    @Override public void onWaveFormDataCapture(Visualizer vv, byte[] waveform, int samplingRate) {}
                    @Override public void onFftDataCapture(Visualizer vv, byte[] fft, int samplingRate) {
                        convertFft(fft);
                    }
                }, rate, false, true);
                if (rc != Visualizer.SUCCESS) ok = false;
            }
            if (ok && v.setEnabled(true) != Visualizer.SUCCESS) ok = false;

            if (ok) {
                visualizer = v;
                realActive = true;
            } else {
                try { v.release(); } catch (Throwable ignored) {}
                realActive = false;
            }
        } catch (Throwable t) {
            releaseQuietly();
            realActive = false;
        }
    }

    public synchronized void stop() {
        started = false;
        releaseQuietly();
        realActive = false;
    }

    private void releaseQuietly() {
        try { if (visualizer != null) visualizer.release(); } catch (Throwable ignored) {}
        visualizer = null;
    }

    private void convertFft(byte[] fft) {
        if (fft == null || fft.length < 4) return;
        int n = fft.length / 2 - 1; // pairs after the two header bytes
        if (n <= 0) return;
        for (int i = 0; i < BANDS; i++) {
            float pos = (float) i / (float) BANDS;
            float warped = pos * pos * 0.75f + pos * 0.25f; // more resolution down low
            int idx = Math.min(n - 1, Math.round(warped * (n - 1)));
            // Java bytes are signed - that IS the FFT component value.
            double re = fft[2 + idx * 2];
            double im = fft[3 + idx * 2];
            double mag = Math.sqrt(re * re + im * im);
            float level = (float) (Math.log10(1.0 + mag) * 0.42);
            if (level < 0) level = 0;
            if (level > 1) level = 1;
            float cur = bands[i];
            bands[i] = level > cur ? level : Math.max(level, cur * 0.82f);
        }
    }

    /** Fake-but-musical levels when no real capture is available. Called on the frame tick. */
    public void tickFake(long positionMs, boolean playing) {
        if (realActive) return;
        double t = positionMs;
        double beat = playing ? Math.max(0, Math.sin(t * 0.0105)) : 0;
        beat = Math.pow(beat, 3);
        double beat2 = playing ? Math.max(0, Math.sin(t * 0.0052 + 1.3)) : 0;
        for (int i = 0; i < BANDS; i++) {
            double fall = 1.0 - (double) i / BANDS;
            double v = 0.16
                    + 0.26 * Math.sin(t * 0.004 + i * 1.7)
                    + 0.20 * Math.sin(t * 0.011 + i * 0.7)
                    + 0.14 * Math.sin(t * 0.023 + i * 2.9);
            v += beat * 0.38 * (0.35 + 0.65 * fall) + beat2 * 0.22 * fall;
            if (!playing) v = 0.05 + 0.03 * Math.sin(t * 0.001 + i);
            if (v < 0.02) v = 0.02;
            if (v > 1) v = 1;
            float target = (float) v;
            bands[i] += (target - bands[i]) * 0.35f;
        }
    }

    public static boolean wantsRealVisualizer(Context ctx) {
        return Settings.visualizer() > 0
                && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }
}
