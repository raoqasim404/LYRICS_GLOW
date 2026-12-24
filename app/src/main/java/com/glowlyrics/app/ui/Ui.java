package com.glowlyrics.app.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.glowlyrics.app.Settings;

/** Small programmatic view builders shared by all screens (dark glassy theme, no AndroidX). */
public final class Ui {
    public static final int BG = 0xFF0B0B10;
    public static final int CARD = 0xFF17171F;
    public static final int CARD_STROKE = 0xFF2A2A38;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFF9A9AB0;
    public static final int TEXT_FAINT = 0xFF6B6B80;
    public static final int GREEN = 0xFF3DDC84;
    public static final int RED = 0xFFFF5C6C;

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable roundRect(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(c, radiusDp));
        d.setColor(color);
        return d;
    }

    public static GradientDrawable roundRectStroke(int color, int strokeColor, float radiusDp, Context c) {
        GradientDrawable d = roundRect(color, radiusDp, c);
        d.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return d;
    }

    public static GradientDrawable gradientBg(int[] colors, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, colors);
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static int[] darkened(int[] colors, float factor) {
        int[] out = new int[colors.length];
        for (int i = 0; i < colors.length; i++) {
            int col = colors[i];
            out[i] = Color.rgb(
                    Math.round(Color.red(col) * factor),
                    Math.round(Color.green(col) * factor),
                    Math.round(Color.blue(col) * factor));
        }
        return out;
    }

    public static TextView text(Context c, String s, float sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        return t;
    }

    public static TextView text(Context c, String s, float sizeSp, int color, boolean bold) {
        TextView t = text(c, s, sizeSp, color);
        if (bold) t.setTypeface(t.getTypeface(), Typeface.BOLD);
        return t;
    }

    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRectStroke(CARD, CARD_STROKE, 18, c));
        int pad = dp(c, 16);
        card.setPadding(pad, dp(c, 14), pad, dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 12);
        card.setLayoutParams(lp);
        return card;
    }

    public static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 12, Settings.resolveColors(null)[1]);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 10);
        t.setLayoutParams(lp);
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(0xFF23232F);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.topMargin = dp(c, 10);
        lp.bottomMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    public interface ToggleListener { void onToggle(boolean on); }

    public static LinearLayout toggleRow(Context c, String title, String subtitle, boolean initial, ToggleListener listener) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(c, title, 15, TEXT, true);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(c, subtitle, 12, TEXT_DIM);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(c, 2);
            s.setLayoutParams(slp);
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(c);
        sw.setChecked(initial);
        int accent = Settings.resolveColors(null)[0];
        sw.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked}},
                new int[]{accent, 0xFF33333F}));
        sw.setThumbTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked}},
                new int[]{0xFFFFFFFF, 0xFFB8B8C8}));
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (listener != null) listener.onToggle(checked);
        });
        row.addView(sw);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 6);
        lp.bottomMargin = dp(c, 6);
        row.setLayoutParams(lp);
        return row;
    }

    public interface SeekListener { void onSeek(int value); }

    public static LinearLayout seekRow(Context c, String title, int min, int max, int value,
                                       java.util.function.IntFunction<String> labeler, SeekListener listener) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        TextView t = text(c, title, 14, TEXT, true);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = text(c, labeler.apply(value), 13, TEXT_DIM);
        head.addView(val);
        col.addView(head);
        SeekBar bar = new SeekBar(c);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                val.setText(labeler.apply(progress));
                if (fromUser && listener != null) listener.onSeek(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (listener != null) listener.onSeek(sb.getProgress());
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(c, 4);
        bar.setLayoutParams(blp);
        col.addView(bar);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 4);
        col.setLayoutParams(lp);
        return col;
    }

    /** Buttons shrink to 96% with a whisper of haptics when pressed. */
    public static void pressEffect(final View v) {
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                try { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Throwable ignored) {}
            } else if (a == android.view.MotionEvent.ACTION_UP
                    || a == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });
    }

    public static TextView primaryButton(Context c, String label, View.OnClickListener listener) {
        TextView b = text(c, label, 15, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(0xFF000000);
        b.setBackground(roundRect(0xFFF5F3EE, 16, c));
        int padV = dp(c, 13);
        b.setPadding(dp(c, 18), padV, dp(c, 18), padV);
        b.setClickable(true);
        b.setFocusable(true);
        if (listener != null) b.setOnClickListener(listener);
        pressEffect(b);
        return b;
    }

    public static TextView ghostButton(Context c, String label, View.OnClickListener listener) {
        TextView b = text(c, label, 14, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundRectStroke(0xFF1E1E2A, CARD_STROKE, 14, c));
        int padV = dp(c, 11);
        b.setPadding(dp(c, 16), padV, dp(c, 16), padV);
        b.setClickable(true);
        b.setFocusable(true);
        if (listener != null) b.setOnClickListener(listener);
        pressEffect(b);
        return b;
    }

    public static TextView smallButton(Context c, String label, View.OnClickListener listener) {
        TextView b = text(c, label, 12, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(0xFF000000);
        b.setBackground(roundRect(0xFFF5F3EE, 20, c));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        b.setClickable(true);
        if (listener != null) b.setOnClickListener(listener);
        pressEffect(b);
        return b;
    }

    /** Horizontally scrollable single-choice chips. */
    public static class ChipGroup {
        public interface OnSelect { void onSelect(int index); }

        private final LinearLayout container;
        private final TextView[] chips;
        private int selected;
        private OnSelect listener;

        public ChipGroup(Context c, String[] labels, int initial, OnSelect listener) {
            this.listener = listener;
            this.selected = initial;
            container = new LinearLayout(c);
            container.setOrientation(LinearLayout.HORIZONTAL);
            chips = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView chip = text(c, labels[i], 13, TEXT);
                chip.setSingleLine(true);
                chip.setPadding(dp(c, 13), dp(c, 7), dp(c, 13), dp(c, 7));
                chip.setClickable(true);
                chip.setOnClickListener(v -> select(idx, true));
                pressEffect(chip);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = dp(c, 8);
                chip.setLayoutParams(lp);
                container.addView(chip);
                chips[i] = chip;
            }
            paint();
        }

        public View asView() { return container; }

        public void select(int idx, boolean notify) {
            selected = idx;
            paint();
            if (notify && listener != null) listener.onSelect(idx);
        }

        public int selected() { return selected; }

        private void paint() {
            int[] cols = Settings.resolveColors(null);
            for (int i = 0; i < chips.length; i++) {
                boolean on = i == selected;
                chips[i].setTextColor(on ? TEXT : TEXT_DIM);
                chips[i].setTypeface(chips[i].getTypeface(), on ? Typeface.BOLD : Typeface.NORMAL);
                chips[i].setBackground(on
                        ? gradientBg(new int[]{cols[0], cols[cols.length - 1]}, 20, chips[i].getContext())
                        : roundRectStroke(0xFF1E1E2A, CARD_STROKE, 20, chips[i].getContext()));
            }
        }
    }

    public static String formatMs(long ms) {
        if (ms < 0) ms = 0;
        long sec = ms / 1000;
        long m = sec / 60;
        long s = sec % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }
}
