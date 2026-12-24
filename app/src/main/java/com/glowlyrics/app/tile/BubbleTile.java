package com.glowlyrics.app.tile;

import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.glowlyrics.app.R;
import com.glowlyrics.app.Settings;
import com.glowlyrics.app.service.LyricsService;

/** Quick-settings tile toggling the floating lyric bubble. */
public class BubbleTile extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override public void onClick() {
        super.onClick();
        try {
            Settings.init(this);
            boolean on = !Settings.overlayEnabled();
            Settings.setOverlayEnabled(on);
            if (on) LyricsService.ensureStarted(this);
            LyricsService.toggleOverlay(this, on);
            refresh();
        } catch (Throwable ignored) {}
    }

    private void refresh() {
        try {
            Settings.init(this);
            Tile tile = getQsTile();
            if (tile == null) return;
            boolean on = Settings.overlayEnabled();
            tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            if (android.os.Build.VERSION.SDK_INT >= 29) tile.setLabel("Floating lyrics");
            tile.setIcon(Icon.createWithResource(this, R.drawable.ic_stat_note));
            tile.updateTile();
        } catch (Throwable ignored) {}
    }
}
