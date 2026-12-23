package com.thorguard.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns the two protections and the underclock on and off, and reads their state. The work is done
 * by the scripts in assets, which run as root through PServer. No frequency and no limit lives
 * here: all of that is in the scripts and arrives through status.txt.
 */
final class Engine {
    static final String MEMORY = "memory";
    static final String RETENTION = "retention";
    static final String UNDERCLOCK = "underclock";
    /** Sound uses no scripts and no root: Sound.java handles it inside this process. */
    static final String SOUND = "sound";

    /** Underclock levels. The first three are defined in uc_common.sh; the manual one is chosen by the user. */
    static final String MANUAL = "manual";
    static final String[] LEVELS = {"deep", "moderate", "relaxed", MANUAL};
    /** Their names on screen, in the same order: from the one that runs coolest to the one that limits least. */
    private static final int[] LEVEL_NAMES = {
        R.string.level_deep, R.string.level_moderate, R.string.level_relaxed, R.string.level_manual
    };

    private static final String[] SCRIPTS = {
        "common.sh", "uc_common.sh", "guard.sh", "sentinel.sh", "status.sh", "rearm.sh", "shutdown.sh",
        "memory_on.sh", "memory_off.sh", "retention_on.sh", "retention_off.sh",
        "underclock_on.sh", "underclock_off.sh", "diag.sh", "logger.sh", "measure.sh",
        "watchdog.sh", "watchdog_lib.sh", "screen.sh", "watchdog_mode.sh"
    };
    /** Scripts that may be running with the old code in memory: if they change, they have to be rearmed. */
    private static final String[] RESIDENT = {"common.sh", "uc_common.sh", "guard.sh", "sentinel.sh",
        "watchdog.sh", "watchdog_lib.sh", "screen.sh"};
    private static final String PREFS = "thorguard";
    private static final String THIS_APP = "com.thorguard.app";
    private static final Map<String, String> LABELS = new HashMap<>();

    static final class State {
        boolean pserver;
        boolean hasData;
        /** Memory protection: the lmkd settings are applied. */
        boolean memory;
        /** Retention: the watcher is running. */
        boolean retention;
        /** Apps on screen the watcher protects right now (not counting this app). */
        final List<String> protectedApps = new ArrayList<>();
        /** Underclock: the CPU caps belong to Thor Guard, are locked and hold the requested values. */
        boolean underclock;
        /** Caps currently set on the three core groups, in kHz. */
        int[] ucCaps = new int[0];
        /** Another app already holds the caps locked. */
        boolean ucBusy;
        /** Why it could not be turned on last time, as a code; empty if nothing failed. */
        String ucError = "";
        String memoryError = "";
        /** Why a function cannot be turned on on this console, as a code; empty if it can. */
        String unsupportedMemory = "";
        String unsupportedRetention = "";
        String unsupportedUnderclock = "";
        /** Sound: Sound.OFF, ACTIVE or PAUSED. */
        int sound;
        String soundError = "";
        String unsupportedSound = "";
        /** Who is already adjusting the sound: empty, the name of a foreign effect or Sound.OTHER_APP. */
        String soundBusy = "";
        /** Freeze watchdog: its mode as the scripts read it, and whether it only writes down (test door). */
        String wdMode = "";
        boolean wdDry;
        /** A watchdog (the main one or its twin) gave a sign of life in the last 15 seconds. */
        boolean wdAlive;
        /** The margin in its last sign of life, in KiB, or -1. */
        long wdMarginKb = -1;
        /** Its list of protected apps is complete (without it, it closes nothing in the background). */
        boolean wdProtectOk = true;
        /** The three pieces as status.sh saw them (once a minute). */
        boolean wdMainRunning;
        boolean wdTwinRunning;
        boolean wdScreenRunning;
        /** Storage, for the report: UFS version and wear meters, as the kernel gives them. */
        String ufsSpec = "";
        String ufsWear = "";
        /** Steps that can be chosen as a cap for each group (small, medium, prime), in kHz. */
        final int[][] ucSteps = new int[3][];
        /** Caps of the fixed levels, by name. */
        final Map<String, int[]> ucLevels = new HashMap<>();
    }

    private Engine() {
    }

    static File dir(Context c) {
        return c.getFilesDir();
    }

    private static String path(Context c, String script) {
        return new File(dir(c), script).getAbsolutePath();
    }

    /** Copies the scripts to the app's folder, which is where root reads them from. */
    static void prepare(Context c) {
        boolean residentChanged = false;
        for (String name : SCRIPTS) {
            File target = new File(dir(c), name);
            try (InputStream in = c.getAssets().open(name)) {
                byte[] data = readAll(in);
                boolean existed = target.exists();
                if (existed && Arrays.equals(data, readFile(target))) {
                    continue;
                }
                // Written to a side file and renamed: the script never stops existing. The watcher
                // and the sentinel take a missing script file to mean the app was uninstalled.
                File fresh = new File(dir(c), name + ".new");
                try (FileOutputStream out = new FileOutputStream(fresh)) {
                    out.write(data);
                }
                if (!fresh.renameTo(target)) {
                    fresh.delete();
                    continue;
                }
                if (existed && Arrays.asList(RESIDENT).contains(name)) {
                    residentChanged = true;
                }
                if (name.equals("common.sh") || name.equals("uc_common.sh")) {
                    // The data these scripts compute once per boot is no longer valid.
                    new File(dir(c), "supported.txt").delete();
                }
            } catch (IOException e) {
                // If a script is missing, the command will do nothing and the screen will show it.
            }
        }
        migrateLevel(c);
        writeLevel(c);
        writeWdMode(c);
        // After an app update, the watcher, the sentinel and the freeze watchdog that are running are
        // the old ones.
        if (residentChanged && (new File(dir(c), "guard.pid").exists() || new File(dir(c), "sentinel.pid").exists()
                || new File(dir(c), "watchdog.pid").exists() || new File(dir(c), "watchdog_twin.pid").exists())) {
            PServer.exec("sh " + path(c, "rearm.sh"));
        }
    }

    private static boolean runScript(Context c, String name) {
        prepare(c);
        return PServer.exec("sh " + path(c, name));
    }

    /** Turns one thing on or off: MEMORY, RETENTION, UNDERCLOCK or SOUND. */
    static boolean toggle(Context c, String which, boolean turnOn) {
        if (SOUND.equals(which)) {
            Sound.clearNotices();
            remember(c, SOUND, turnOn);
            Sound.sync(c);
            if (turnOn && Sound.state() == Sound.OFF) {
                // It failed: the switch stays really off, also across a reboot.
                remember(c, SOUND, false);
            }
            updateService(c);
            return true;
        }
        remember(c, which, turnOn);
        boolean ok = runScript(c, which + (turnOn ? "_on.sh" : "_off.sh"));
        updateService(c);
        return ok;
    }

    /**
     * When the console boots: turns back on what was on. Each script first checks that the system
     * parts it uses are the tested ones.
     */
    static void onBoot(Context c) {
        if (remembered(c, MEMORY)) {
            runScript(c, "memory_on.sh");
        }
        if (remembered(c, RETENTION)) {
            runScript(c, "retention_on.sh");
        }
        if (remembered(c, UNDERCLOCK)) {
            runScript(c, "underclock_on.sh");
        }
        Sound.sync(c);
        updateService(c);
    }

    static boolean anythingRemembered(Context c) {
        return remembered(c, MEMORY) || remembered(c, RETENTION) || remembered(c, UNDERCLOCK) || remembered(c, SOUND);
    }

    /**
     * Turns everything off and forgets it. Used by the safety check when the console is no longer
     * the tested one. The off scripts only delete settings and give permissions back: they are
     * valid on any firmware.
     */
    static void turnAllOff(Context c) {
        remember(c, SOUND, false);
        Sound.removeEffect();
        remember(c, UNDERCLOCK, false);
        remember(c, RETENTION, false);
        remember(c, MEMORY, false);
        runScript(c, "underclock_off.sh");
        runScript(c, "retention_off.sh");
        runScript(c, "memory_off.sh");
        StatusService.stop(c);
    }

    /**
     * The console is shutting down or rebooting: removes what would survive the reboot (the lmkd
     * settings and the cleaner's list). That way it always boots unmodified and the app decides at
     * boot. Waits for the script to finish, for no more than three seconds.
     */
    static void shutdown(Context c) {
        File done = new File(dir(c), "shutdown.done");
        done.delete();
        if (!PServer.exec("sh " + path(c, "shutdown.sh"))) {
            return;
        }
        long end = SystemClock.uptimeMillis() + 3000;
        while (!done.exists() && SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(50);
        }
    }

    /**
     * Asks for the status. On the way the script looks after what is on: it restores the underclock
     * lock and the sentinel.
     */
    static boolean requestStatus(Context c) {
        prepare(c);
        return PServer.exec("sh " + path(c, "status.sh") + " watch");
    }

    /** Read-only log for a number of seconds; it runs detached so it does not depend on who started it. */
    static boolean logger(Context c, int seconds) {
        prepare(c);
        int s = Math.max(30, Math.min(1800, seconds));
        return PServer.exec("nohup setsid sh " + path(c, "logger.sh") + " " + s + " >/dev/null 2>&1 </dev/null &");
    }

    /** Read-only diagnosis; the tag arrives already validated (letters, digits and underscore). */
    static boolean diagnose(Context c, String tag) {
        prepare(c);
        return PServer.exec("sh " + path(c, "diag.sh") + " " + tag);
    }

    /** Read-only: leaves in /data/local/tmp/thorguard_uc.txt what the underclock would do if turned on. */
    static boolean checkUnderclock(Context c) {
        prepare(c);
        return PServer.exec("sh " + path(c, "underclock_on.sh") + " check");
    }

    /**
     * Underclock measurement level by level (measure.sh). Only for tests from the PC. It switches
     * levels with the same scripts and limits as the screen and restores the previous level when it
     * ends.
     */
    static boolean measure(Context c, String levels, int seconds) {
        prepare(c);
        if ("stop".equals(levels)) {
            // Stops the measurement and puts back the level the user has chosen.
            boolean ok = PServer.exec("sh " + path(c, "measure.sh") + " stop");
            SystemClock.sleep(700);
            applyLevel(c, readState(c).underclock);
            return ok;
        }
        int s = Math.max(10, Math.min(300, seconds));
        return PServer.exec("nohup setsid sh " + path(c, "measure.sh") + " " + s + " " + levels + " >/dev/null 2>&1 </dev/null &");
    }

    /**
     * For tests from the PC: sends to Android's log the last lines of one of the journals in the
     * app's folder (the watcher's, the underclock's or the sound's).
     */
    static void dumpJournal(Context c, String which) {
        String file = "guard".equals(which) ? "guard.log" : "uc".equals(which) ? "uc.log" : "sound".equals(which) ? "sound.log"
                : "watchdog".equals(which) ? "watchdog.log" : "twin".equals(which) ? "watchdog_twin.log"
                : "closed".equals(which) ? "watchdog.closed" : "screen".equals(which) ? "screen.txt" : null;
        if (file == null) {
            return;
        }
        String[] lines = text(new File(dir(c), file)).split("\n");
        for (int i = Math.max(0, lines.length - 60); i < lines.length; i++) {
            android.util.Log.i("ThorGuardJournal", which + ": " + lines[i]);
        }
    }

    static void updateService(Context c) {
        if (anythingRemembered(c)) {
            StatusService.launch(c);
        } else {
            StatusService.stop(c);
        }
    }

    // ------------------------------------------------------------ underclock

    private static int index(String level) {
        for (int i = 0; i < LEVELS.length; i++) {
            if (LEVELS[i].equals(level)) {
                return i;
            }
        }
        return -1;
    }

    /** Chosen level; by default, the first one. */
    static String level(Context c) {
        String n = prefs(c).getString("uc_level", LEVELS[0]);
        return index(n) >= 0 ? n : LEVELS[0];
    }

    static void setLevel(Context c, String level) {
        if (index(level) >= 0) {
            prefs(c).edit().putString("uc_level", level).apply();
        }
    }

    static String levelName(Context c, String level) {
        int i = index(level);
        return i < 0 ? level : c.getString(LEVEL_NAMES[i]);
    }

    /** The three caps of the manual level in kHz, or null if none has been chosen yet. */
    static int[] manualCaps(Context c) {
        int[] t = ints(prefs(c).getString("uc_manual", ""));
        return t.length == 3 ? t : null;
    }

    static void setManual(Context c, int[] caps) {
        if (caps != null && caps.length == 3) {
            prefs(c).edit().putString("uc_manual", caps[0] + " " + caps[1] + " " + caps[2]).apply();
        }
    }

    /** The caps a level would set, or null if they are not known yet. */
    static int[] capsOf(Context c, State e, String level) {
        if (MANUAL.equals(level)) {
            int[] p = manualCaps(c);
            return p != null ? p : e.ucLevels.get(LEVELS[0]);
        }
        return e.ucLevels.get(level);
    }

    /**
     * Takes the chosen level to the console; if the underclock is on, applies it again with that
     * level. One at a time: with two quick taps, the second waits and the last chosen level wins.
     */
    static synchronized boolean applyLevel(Context c, boolean active) {
        if (!active) {
            writeLevel(c);
            return true;
        }
        return runScript(c, "underclock_on.sh");
    }

    /**
     * Caps in kHz the way a person reads them: "1.46 / 1.92 / 1.84 GHz", with the decimal mark of
     * the app's language.
     */
    static String ghz(Context c, int[] khz) {
        if (khz == null || khz.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int v : khz) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(number(c, v));
        }
        return sb.append(" GHz").toString();
    }

    /** One frequency in GHz with two decimals and the decimal mark of the app's language: "1.46". */
    static String number(Context c, int khz) {
        return String.format(Locale.ROOT, "%.2f", khz / 1000000.0).replace(".", c.getString(R.string.decimal_separator));
    }

    /** Leaves the chosen level in a file, which is where underclock_on.sh reads it from. The script validates it. */
    private static void writeLevel(Context c) {
        String n = level(c);
        String want = n;
        if (MANUAL.equals(n)) {
            int[] p = manualCaps(c);
            want = p == null ? LEVELS[0] : n + " " + p[0] + " " + p[1] + " " + p[2];
        }
        want += "\n";
        File f = new File(dir(c), "uc.level");
        if (f.exists() && want.equals(text(f))) {
            return;
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(want.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Without the file, the script uses the first level.
        }
    }

    /**
     * If the saved level no longer exists (the levels changed from one version to the next), what
     * the user has applied is not lost: if the underclock is on, its caps become the manual level.
     */
    private static void migrateLevel(Context c) {
        SharedPreferences p = prefs(c);
        String n = p.getString("uc_level", null);
        if (n == null || index(n) >= 0) {
            return;
        }
        State e = readState(c);
        if (e.underclock && e.ucCaps.length == 3) {
            p.edit().putString("uc_manual", e.ucCaps[0] + " " + e.ucCaps[1] + " " + e.ucCaps[2])
                    .putString("uc_level", MANUAL).apply();
        } else {
            p.edit().remove("uc_level").apply();
        }
    }

    // ------------------------------------------------------------ freeze watchdog

    /** The watchdog's mode chosen by the user; "512" (line512) until one is chosen. */
    static String wdMode(Context c) {
        String m = prefs(c).getString("wd_mode", Watchdog.DEFAULT_MODE);
        return Watchdog.modeIndex(m) >= 0 ? m : Watchdog.DEFAULT_MODE;
    }

    /** Keeps the chosen mode (the screen shows it at once); applyWdMode takes it to the watchdog. */
    static void chooseWdMode(Context c, String mode) {
        if (Watchdog.modeIndex(mode) >= 0) {
            prefs(c).edit().putString("wd_mode", mode).apply();
        }
    }

    /**
     * Leaves the chosen mode where the watchdog reads it. If the watchdog is running, both start
     * again with it, one after the other (watchdog_mode.sh), so one is always watching. With two
     * quick taps the second waits, and the last mode chosen wins.
     */
    static synchronized boolean applyWdMode(Context c) {
        writeWdMode(c);
        if (new File(dir(c), "memory.on").exists()) {
            return runScript(c, "watchdog_mode.sh");
        }
        return true;
    }

    static boolean setWdMode(Context c, String mode) {
        if (Watchdog.modeIndex(mode) < 0) {
            return false;
        }
        chooseWdMode(c, mode);
        return applyWdMode(c);
    }

    /**
     * Test door only: the watchdog writes down what it would close and closes nothing (dry), or
     * closes for real. It starts again with the change if it is running.
     */
    static synchronized boolean setWdDry(Context c, boolean dry) {
        File f = new File(dir(c), "watchdog.dry");
        try {
            if (dry) {
                new FileOutputStream(f).close();
            } else if (f.exists() && !f.delete()) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        if (new File(dir(c), "memory.on").exists()) {
            return runScript(c, "watchdog_mode.sh");
        }
        return true;
    }

    /** Leaves the chosen mode in watchdog.mode. The watchdog checks it and takes anything else as "512". */
    private static void writeWdMode(Context c) {
        String want = wdMode(c) + "\n";
        File f = new File(dir(c), "watchdog.mode");
        if (f.exists() && want.equals(text(f))) {
            return;
        }
        File fresh = new File(dir(c), "watchdog.mode.new");
        try (FileOutputStream out = new FileOutputStream(fresh)) {
            out.write(want.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (!fresh.renameTo(f)) {
            fresh.delete();
        }
    }

    // ------------------------------------------------------------ remembered switches

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void remember(Context c, String key, boolean value) {
        prefs(c).edit().putBoolean(key, value).apply();
    }

    static boolean remembered(Context c, String key) {
        return prefs(c).getBoolean(key, false);
    }

    // ------------------------------------------------------------ status

    static State readState(Context c) {
        State e = new State();
        e.pserver = PServer.available();
        e.sound = Sound.state();
        e.soundError = Sound.error();
        e.unsupportedSound = Sound.unsupported();
        e.soundBusy = Sound.busy();

        File f = new File(dir(c), "status.txt");
        if (f.exists()) {
            e.hasData = true;
            String strategy = "";
            String critical = "";
            for (String line : text(f).split("\n")) {
                int k = line.indexOf('=');
                if (k <= 0) {
                    continue;
                }
                String key = line.substring(0, k).trim();
                String value = line.substring(k + 1).trim();
                if (key.equals("strategy")) {
                    strategy = value;
                } else if (key.equals("critical")) {
                    critical = value;
                } else if (key.equals("underclock")) {
                    e.underclock = value.startsWith("active");
                    e.ucBusy = value.equals("busy");
                } else if (key.equals("uc_caps")) {
                    e.ucCaps = ints(value);
                } else if (key.equals("uc_error")) {
                    e.ucError = value;
                } else if (key.equals("memory_error")) {
                    e.memoryError = value;
                } else if (key.equals("supported_memory")) {
                    e.unsupportedMemory = value.equals("ok") ? "" : value;
                } else if (key.equals("supported_retention")) {
                    e.unsupportedRetention = value.equals("ok") ? "" : value;
                } else if (key.equals("supported_underclock")) {
                    e.unsupportedUnderclock = value.equals("ok") ? "" : value;
                } else if (key.equals("uc_steps0")) {
                    e.ucSteps[0] = steps(value);
                } else if (key.equals("uc_steps3")) {
                    e.ucSteps[1] = steps(value);
                } else if (key.equals("uc_steps7")) {
                    e.ucSteps[2] = steps(value);
                } else if (key.equals("wd_mode")) {
                    e.wdMode = value;
                } else if (key.equals("wd_dry")) {
                    e.wdDry = value.equals("1");
                } else if (key.equals("wd_watchdog")) {
                    e.wdMainRunning = value.equals("running");
                } else if (key.equals("wd_watchdog_twin")) {
                    e.wdTwinRunning = value.equals("running");
                } else if (key.equals("wd_screen")) {
                    e.wdScreenRunning = value.equals("running");
                } else if (key.equals("ufs_spec")) {
                    e.ufsSpec = value;
                } else if (key.equals("ufs_wear")) {
                    e.ufsWear = value;
                } else if (key.startsWith("uc_level_")) {
                    int[] t = ints(value);
                    if (t.length == 3) {
                        e.ucLevels.put(key.substring("uc_level_".length()), t);
                    }
                }
            }
            e.memory = "false".equals(strategy) && "201".equals(critical);
        }

        // The watcher rewrites guard.state when the list changes and, as a heartbeat, every 9
        // seconds: if it is old, the watcher is not running.
        File g = new File(dir(c), "guard.state");
        if (g.exists()) {
            String s = text(g).trim();
            boolean recent = System.currentTimeMillis() - g.lastModified() < 25000;
            if (recent && s.startsWith("running")) {
                e.retention = true;
                String[] parts = s.split(" ", 3);
                if (parts.length == 3) {
                    for (String app : parts[2].split(",")) {
                        String a = app.trim();
                        if (!a.isEmpty() && !a.equals(THIS_APP)) {
                            e.protectedApps.add(a);
                        }
                    }
                }
            }
        }
        // Each watchdog rewrites its state every 5 seconds while it runs ("running <pid> mode=...
        // margin_kB=... protect=ok|incomplete ..."): if both are old, none is running.
        for (String name : new String[] {"watchdog.state", "watchdog_twin.state"}) {
            File w = new File(dir(c), name);
            if (!w.exists() || System.currentTimeMillis() - w.lastModified() > 15000) {
                continue;
            }
            String s = text(w).trim();
            if (!s.startsWith("running")) {
                continue;
            }
            boolean first = !e.wdAlive;
            e.wdAlive = true;
            for (String part : s.split(" ")) {
                if (first && part.startsWith("margin_kB=")) {
                    try {
                        e.wdMarginKb = Long.parseLong(part.substring(10));
                    } catch (NumberFormatException ex) {
                        // It stays unknown.
                    }
                } else if (part.equals("protect=incomplete")) {
                    e.wdProtectOk = false;
                }
            }
        }
        return e;
    }

    /** Numbers separated by spaces; anything that is not a number is skipped. */
    private static int[] ints(String s) {
        String[] parts = s.trim().split("\\s+");
        int[] tmp = new int[parts.length];
        int n = 0;
        for (String p : parts) {
            try {
                tmp[n] = Integer.parseInt(p);
                n++;
            } catch (NumberFormatException ex) {
                // Not a number.
            }
        }
        return Arrays.copyOf(tmp, n);
    }

    private static int[] steps(String s) {
        int[] t = ints(s);
        return t.length > 0 ? t : null;
    }

    /**
     * The text for a reason code sent by the scripts or by Sound.java: why a function cannot be
     * turned on here, or why turning it on failed. A code may carry arguments after a space. An
     * unknown code is shown as it comes.
     */
    static String reason(Context c, String code) {
        String[] p = code.trim().split("\\s+", 2);
        String arg = p.length > 1 ? p[1] : "";
        switch (p[0]) {
            case "firmware":
                return c.getString(R.string.reason_firmware);
            case "lmkd":
                return c.getString(R.string.reason_lmkd);
            case "lmkd_config":
                return c.getString(R.string.reason_lmkd_config);
            case "framework":
                return c.getString(R.string.reason_framework);
            case "assistant":
                return c.getString(R.string.reason_assistant);
            case "kernel":
                return c.getString(R.string.reason_kernel);
            case "pservice":
                return c.getString(R.string.reason_pservice);
            case "sound_library":
                return c.getString(R.string.reason_sound_library);
            case "no_dynamics":
                return c.getString(R.string.reason_no_dynamics);
            case "sound_rejected":
                return c.getString(R.string.reason_sound_rejected, arg);
            case "unsupported":
                return c.getString(R.string.reason_unsupported, reason(c, arg));
            case "unknown_level":
                return c.getString(R.string.reason_unknown_level);
            case "bad_cap":
                return c.getString(R.string.reason_bad_cap, arg);
            case "missing_file":
                return c.getString(R.string.reason_missing_file, arg);
            case "cap_not_allowed": {
                String[] a = arg.split("\\s+");
                return c.getString(R.string.reason_cap_not_allowed, a[0], a.length > 1 ? a[1] : "");
            }
            case "cap_not_applied":
                return c.getString(R.string.reason_cap_not_applied);
            case "lmkd_not_applied":
                return c.getString(R.string.reason_lmkd_not_applied);
            default:
                return code;
        }
    }

    /** The apps' names, as the user sees them, separated by commas. */
    static String appNames(Context c, List<String> packages) {
        PackageManager pm = c.getPackageManager();
        StringBuilder sb = new StringBuilder();
        for (String p : packages) {
            // An app's name does not change: it is asked once and kept. This is called every few
            // seconds from the screen and from the notification.
            String name;
            synchronized (LABELS) {
                name = LABELS.get(p);
            }
            if (name == null) {
                name = p;
                try {
                    name = pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString();
                    synchronized (LABELS) {
                        if (LABELS.size() > 200) {
                            LABELS.clear();
                        }
                        LABELS.put(p, name);
                    }
                } catch (Exception ex) {
                    // The package name stays.
                }
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(name);
        }
        return sb.toString();
    }

    private static String text(File f) {
        try {
            return new String(readFile(f), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static byte[] readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            return readAll(in);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
