package com.thorguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * When the console boots: checks that it is still the tested one and only then turns back on what
 * was on. If Android or the firmware changed, it does the opposite: turns everything off, forgets
 * it and tells the user. After an app update, it installs the new scripts.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        final boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!boot && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Compat c = Compat.check();
                    if (c.level() == Compat.OK) {
                        // At boot and after an app update: turn back on what was on. Each script
                        // first checks whether its change is already applied, so running it again
                        // changes nothing.
                        Engine.onBoot(app);
                        Engine.requestStatus(app);
                    } else if (c.pserver && Engine.anythingRemembered(app)) {
                        Engine.turnAllOff(app);
                        StatusService.notifySafetyOff(app, Lang.texts(app).getString(R.string.safety_body));
                    }
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}
