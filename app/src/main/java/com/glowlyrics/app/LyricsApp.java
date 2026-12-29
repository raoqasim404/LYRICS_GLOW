package com.glowlyrics.app;

import android.app.Application;

/** Application entry point: initializes the settings store. */
public class LyricsApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Settings.init(this);
    }
}
