package com.thorguard.app;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: turns the two protections on or off together. */
public class ProtectionTile extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        Engine.State e = Engine.readState(this);
        render(e.memory && e.retention, e.memory || e.retention);
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!Compat.allowed(this)) {
            Tile t = getQsTile();
            if (t != null) {
                t.setState(Tile.STATE_UNAVAILABLE);
                t.setSubtitle(Lang.texts(this).getString(R.string.tile_open_app));
                t.updateTile();
            }
            return;
        }
        Engine.State e = Engine.readState(this);
        final boolean turnOn = !(e.memory && e.retention);
        render(turnOn, turnOn);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Engine.toggle(ProtectionTile.this, Engine.MEMORY, turnOn);
                Engine.toggle(ProtectionTile.this, Engine.RETENTION, turnOn);
            }
        }).start();
    }

    private void render(boolean all, boolean any) {
        Tile t = getQsTile();
        if (t == null) {
            return;
        }
        t.setState(any ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel(getString(R.string.tile_label));
        t.setSubtitle(Lang.texts(this).getString(all ? R.string.tile_on : any ? R.string.tile_partial : R.string.tile_off));
        t.updateTile();
    }
}
