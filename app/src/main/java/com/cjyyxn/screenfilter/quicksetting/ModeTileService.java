package com.cjyyxn.screenfilter.quicksetting;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.cjyyxn.screenfilter.AppConfig;

abstract class ModeTileService extends TileService implements SharedPreferences.OnSharedPreferenceChangeListener {
    abstract boolean isModeEnabled();

    @Override
    public void onStartListening() {
        super.onStartListening();
        AppConfig.getPreferences(this).registerOnSharedPreferenceChangeListener(this);
        refreshTile();
    }

    @Override
    public void onStopListening() {
        AppConfig.getPreferences(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onStopListening();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        refreshTile();
    }

    private void refreshTile() {
        Tile tile = getQsTile();
        int state = isModeEnabled() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
        if (tile != null && tile.getState() != state) {
            tile.setState(state);
            tile.updateTile();
        }
    }
}
