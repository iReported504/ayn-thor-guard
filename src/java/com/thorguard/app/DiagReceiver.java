package com.thorguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Test door for the PC. It runs the read-only diagnosis with
 *   adb shell am broadcast -n com.thorguard.app/.DiagReceiver --es tag TEXT
 * The manifest requires the DUMP permission from the sender, which adb has and a normal app does not.
 * With "--ei logger SECONDS" it runs logger.sh instead, a continuous log kept on the console.
 * With "--es uc check" it asks the underclock what it would do if turned on, without turning it on;
 * the answer is left in /data/local/tmp/thorguard_uc.txt.
 * Those three orders only read: they change no setting.
 * With "--es measure LEVELS --ei seconds N" it runs measure.sh, which does change the underclock
 * level: it steps through the requested levels (separated by colons), measures each one and restores
 * the level that was set.
 * With "--es toggle memory|retention|underclock|sound --es value on|off" it does the same as the
 * switch on the screen, with the same checks. Useful for testing without touching the console.
 * With "--es journal guard|uc|sound|watchdog|twin|closed|screen" it sends the last lines of that
 * journal to Android's log (tag ThorGuardJournal).
 * The freeze watchdog: "--es watchdog dry" makes it write down what it would close and close
 * nothing, "--es watchdog real" makes it close again; "--es wdmode
 * prudent|line512|nolimit" picks the mode, like the buttons. If it is running it starts again with
 * the change.
 * With "--es sound status|curve|flat|normal" it tries sound curves without rebuilding (see
 * Sound.java). It only acts while the sound switch is on, and with the same limits as the stock curve.
 * With "--es language es|en" it sets the app's language, like the choice on first start. An open
 * screen shows it the next time it is opened.
 */
public class DiagReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Compat.allowed(context)) {
            return;
        }
        String tag = intent.getStringExtra("tag");
        if (tag == null || !tag.matches("[A-Za-z0-9_]{1,32}")) {
            tag = "untagged";
        }
        final String finalTag = tag;
        final int seconds = intent.getIntExtra("logger", 0);
        final boolean checkUc = "check".equals(intent.getStringExtra("uc"));
        String m = intent.getStringExtra("measure");
        final String measure = m != null && m.matches("[a-z0-9,:]{1,150}") ? m : null;
        final int measureSeconds = intent.getIntExtra("seconds", 90);
        String snd = intent.getStringExtra("sound");
        final String sound = snd != null && snd.matches("[a-z]{1,16}") ? snd : null;
        final String values = intent.getStringExtra("values");
        String tgl = intent.getStringExtra("toggle");
        final String toggle = Engine.MEMORY.equals(tgl) || Engine.RETENTION.equals(tgl) || Engine.UNDERCLOCK.equals(tgl)
                || Engine.SOUND.equals(tgl) ? tgl : null;
        final String value = intent.getStringExtra("value");
        final String journal = intent.getStringExtra("journal");
        final String wd = intent.getStringExtra("watchdog");
        final String wdMode = intent.getStringExtra("wdmode");
        final String language = intent.getStringExtra("language");
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (language != null) {
                        Lang.choose(app, language);
                    } else if ("dry".equals(wd) || "real".equals(wd)) {
                        Engine.setWdDry(app, "dry".equals(wd));
                    } else if (wdMode != null && Watchdog.modeIndex(wdMode) >= 0) {
                        Engine.setWdMode(app, wdMode);
                    } else if (journal != null) {
                        Engine.dumpJournal(app, journal);
                    } else if (toggle != null && ("on".equals(value) || "off".equals(value))) {
                        Engine.toggle(app, toggle, "on".equals(value));
                    } else if (sound != null) {
                        Sound.testCommand(app, sound, values);
                    } else if (measure != null) {
                        Engine.measure(app, measure, measureSeconds);
                    } else if (checkUc) {
                        Engine.checkUnderclock(app);
                    } else if (seconds > 0) {
                        Engine.logger(app, seconds);
                    } else {
                        Engine.diagnose(app, finalTag);
                    }
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}
