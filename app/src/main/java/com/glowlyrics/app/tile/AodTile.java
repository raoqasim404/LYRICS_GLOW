package com.glowlyrics.app.tile;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.glowlyrics.app.R;
import com.glowlyrics.app.ui.AodActivity;

/** Quick-settings tile opening the full-screen lock-screen lyric view. */
public class AodTile extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        try {
            Tile tile = getQsTile();
            if (tile != null) {
                if (android.os.Build.VERSION.SDK_INT >= 29) tile.setLabel("Lock-screen lyrics");
                tile.setIcon(Icon.createWithResource(this, R.drawable.ic_stat_note));
                tile.setState(Tile.STATE_INACTIVE);
                tile.updateTile();
            }
        } catch (Throwable ignored) {}
    }

    @Override public void onClick() {
        super.onClick();
        try {
            Intent i = new Intent(this, AodActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 555, i,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(i);
            }
        } catch (Throwable ignored) {}
    }
}
