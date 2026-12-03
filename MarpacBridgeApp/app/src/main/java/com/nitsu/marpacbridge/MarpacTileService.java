package com.nitsu.marpacbridge;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.nitsu.marpacbridge.data.MarpacPrefs;
import com.nitsu.marpacbridge.engine.MarpacCommandDispatcher;

public class MarpacTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTileState();
    }

    private void updateTileState() {
        Tile tile = getQsTile();
        if (tile != null) {
            MarpacPrefs prefs = new MarpacPrefs(this);
            tile.setState(prefs.isPowerOn() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        Tile tile = getQsTile();
        MarpacPrefs prefs = new MarpacPrefs(this);
        if (tile == null || !prefs.isMacValid()) {
            return;
        }
        boolean nextState = !prefs.isPowerOn();
        tile.setState(nextState ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
        MarpacCommandDispatcher.execute(this, MarpacCommandDispatcher.CMD_POWER_TOGGLE, null);
    }
}
