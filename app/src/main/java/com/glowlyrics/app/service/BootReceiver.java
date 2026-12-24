package com.glowlyrics.app.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.lyrics.LibraryDownloader;

/** After reboot, re-arm the foreground service when a surface is enabled. Best effort. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)
                && !"com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }
        try {
            Settings.init(context);
            if (Settings.onboardingDone() && Settings.anySurface()) {
                LyricsService.ensureStarted(context);
            }
            if (Settings.onboardingDone()) {
                LibraryDownloader.scheduleTriggered(context);
            }
        } catch (Throwable ignored) {}
    }
}
