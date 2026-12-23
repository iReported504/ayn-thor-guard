package com.thorguard.app;

import android.os.SystemClock;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: turns the two protections on or off together. */
public class ProtectionTile extends TileService {
    /** Until this moment (uptime) a tap does nothing: the last change is still being applied. */
    private static long lockedUntil;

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
        long now = SystemClock.uptimeMillis();
        if (now < lockedUntil) {
            // The same waits as the app's switches: 5 s to turn on, 12 s to
            // turn off, which is how long the cleaner takes to stop.
            return;
        }
        Engine.State e = Engine.readState(this);
        final boolean turnOn = !(e.memory && e.retention);
        lockedUntil = now + (turnOn ? 5000 : 12000);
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
