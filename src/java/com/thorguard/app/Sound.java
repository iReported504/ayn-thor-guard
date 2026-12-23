package com.thorguard.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Sound tuned to the Thor's speakers. It uses Android's standard dynamics processing on the global
 * output mix (session 0): an equalizer and, after it, a limiter.
 *
 * It uses no root and touches no system files or settings. The effect lives in this process: if
 * the app is closed, uninstalled or has its data cleared, Android removes it by itself and nothing
 * is left behind.
 *
 * Safeguards:
 * - It only turns on if the system library that does the work is the tested one.
 * - No band is raised by more than MAX_BOOST_DB and the limiter is always on. The output signal
 *   never goes past digital full scale, which is what the console already accepts without the app.
 * - The curve is made for the speakers: with headphones, Bluetooth, USB or HDMI the effect pauses.
 * - It does not stack on top of another sound correction. If the system has a non-stock effect
 *   loaded (JamesDSP, for example) it does not turn on, and if another app takes control of the
 *   effect, it yields.
 */
final class Sound {
    static final int OFF = 0;
    static final int ACTIVE = 1;
    /** On, but not acting because the sound is going out through something other than the speakers. */
    static final int PAUSED = 2;
    /** Value of busy() when another app took control of the effect and it is not known which one. */
    static final String OTHER_APP = "other app";
    /** Value of busy() for a foreign effect that has no usable name: the screen writes "unnamed effect". */
    static final String UNNAMED = "?";

    private static final String TAG = "ThorGuardSound";
    /** History of what the module does, in the app's folder. Android's log only lasts minutes. */
    private static final String HISTORY = "sound.log";
    private static final int MAX_HISTORY = 16384;
    private static final String LIBRARY = "/vendor/lib64/soundfx/libdynproc.so";
    private static final String TESTED_LIBRARY = "c1bbdb9722f7ab7c1fc5b230424c57d99979f2ca729e124bbb24ae9e44194a44";

    /**
     * Sound effects shipped with the tested console, by implementation UUID (the 21 that "dumpsys
     * media.audio_flinger" lists on firmware 1.0.0.377). If the system offers any other, somebody
     * loaded a foreign effect: JamesDSP mounted by O2P Tweaks or ThorTune, the thor-speaker-eq
     * module, ViPER... Two speaker corrections in a row add up their volume boosts, so in that case
     * Sound does not turn on.
     */
    private static final Set<String> STOCK_EFFECTS = new HashSet<>(Arrays.asList(
        "71d0e2ee-e44d-483d-a809-09e75ee55ecd", // QTI Spatial Audio Renderer
        "184e62ab-2d19-4364-9d1b-c0a40733866c", // Qualcomm Audio Sphere
        "0b776dde-0590-11e5-81ba-0025b32654a0", // Volume listener: notification
        "0ace5c08-0590-11e5-ae9e-0025b32654a0", // Volume listener: voice call
        "09f303e2-0590-11e5-8fdb-0025b32654a0", // Volume listener: alarm
        "0956df94-0590-11e5-bdbe-0025b32654a0", // Volume listener: ring
        "08b8b058-0590-11e5-ac71-0025b32654a0", // Volume listener: music
        "1d97bb0b-9e2f-4403-9ae3-58c2554306f8", // Noise Suppression
        "0f8d0d2a-59e5-45fe-b6e4-248c8a799109", // Acoustic Echo Canceler
        "1d0a1a53-7d5d-48f2-8e71-27fbd10d842c", // Visualizer
        "f3e178d2-ebcb-408e-8357-0002a5d5c51b", // Insert Preset Reverb
        "1b78f587-6d1c-422e-8b84-0002a5d5c51b", // Auxiliary Preset Reverb
        "b707403a-a1c1-4291-9573-0002a5d5c51b", // Insert Environmental Reverb
        "48404ac9-d202-4ccc-bf84-0002a5d5c51b", // Auxiliary Environmental Reverb
        "c8e70ecd-48ca-456e-8a4f-0002a5d5c51b", // Equalizer
        "d3467faa-acc7-4d34-acaf-0002a5d5c51b", // Virtualizer
        "14804144-a5ee-4d24-aa88-0002a5d5c51b", // Dynamic Bass Boost
        "e0e6539b-1781-7261-676f-6d7573696340", // Dynamics Processing
        "fa415329-2034-4bea-b5dc-5b381c8d1e2c", // Loudness Enhancer
        "93f04452-e4fe-41cc-91f9-e475b6d1d69f", // Multichannel Downmix To Stereo
        "119341a0-8469-11df-81f9-0002a5d5c51b"  // Volume
    ));
    /**
     * Priority the effect is requested with: the lowest. Android gives control of the effect to
     * whoever asks with a priority equal to or higher than the current owner's. This way the module
     * never takes it from another app that already uses it, and any app that asks later gets it.
     */
    private static final int PRIORITY = -1000000;
    /** "Any implementation" in the language of Android effects. */
    private static final UUID ANY_IMPLEMENTATION = UUID.fromString("ec7178ec-e5e1-4432-a3f4-4657e6795210");

    /** Limits no curve may exceed, wherever it comes from. */
    private static final float MAX_BOOST_DB = 12f;
    private static final float MAX_CUT_DB = -30f;
    private static final int MAX_BANDS = 16;
    /** Levels: how strong the correction is. The first one is the default. */
    static final String[] LEVELS = {"intense", "soft"};
    private static final int[] LEVEL_NAMES = {R.string.profile_intense, R.string.profile_soft};
    /**
     * Limiter of each level: {threshold in dB, ratio, release in ms, attack in ms}. Android's
     * limiter measures the mean energy of each block, not the peak: that is why the threshold sits
     * well below zero. The intense level kicks in a little later (6 ms instead of 1) to let the
     * start of each hit through, for a little more punch.
     */
    private static final float[][] LIMITER = {
        {-7f, 20f, 250f, 6f},
        {-7f, 20f, 250f, 1f},
    };
    /**
     * Extra volume, in dB, added to everything before the equalizer. The default is the second one.
     * With the intense level and +3 dB the result is close to the JamesDSP preset that became
     * popular on the Thor (negative equalizer, +15 dB at the end and a limiter). Whatever gets past
     * the limiter is clipped by Android at digital full scale: the more extra volume, the easier it
     * distorts with the console turned up. There used to be a +6 dB step: it was removed because it
     * went beyond what the community has been using for months.
     */
    static final int[] BOOSTS = {0, 3};
    private static final int DEFAULT_BOOST = 3;
    /** Size of the processing block. Longer sharpens the bass but delays the sound more. */
    private static final float BLOCK_MS = 10f;

    /**
     * Soft curve: {highest frequency of the band in Hz, gain in dB}. It has the same shape as the
     * intense one, which is the one that compensates what was measured on the speakers, at a bit
     * more than half strength. The first version only raised 235 to 900 Hz and left the treble
     * alone: it sounded dull, because the speakers drop about 14 dB above 7 kHz.
     */
    private static final float[][] CURVE_SOFT = {
        {90f, -24f},
        {140f, -12f},
        {235f, 5f},
        {330f, 6f},
        {470f, 4f},
        {620f, 2f},
        {900f, 0f},
        {1500f, -1f},
        {4200f, -2f},
        {5600f, 1f},
        {7500f, 4f},
        {20000f, 7f},
    };

    /**
     * Intense curve, the default: it really compensates the speakers' roll-off, and by doing so raises
     * the volume.
     * - Below 140 Hz: removed. The speakers give nothing that stands out from noise below 150 Hz and
     *   the amplifier would waste power on it.
     * - 140 to 470 Hz: +7 to +11 dB. There the speakers give between 20 and 13 dB less than at 1 kHz.
     *   From 140 to 330 Hz it used to be +9 and +10; it went up to +10.5 and +11, and the cut from 90
     *   to 140 Hz went from -12 to -9, for a bit more punch. This is where the
     *   body of the kick and the snare sits.
     * - 470 to 900 Hz: goes down from +7 to 0 to join the mids.
     * - 900 Hz to 4.2 kHz: -2 to -4 dB. This is where they are loudest, and lowering it a little
     *   leaves room for the rest.
     * - Above 5.6 kHz: +7 to +11 dB. Both recordings drop about 14 dB above 7 kHz.
     * A similar shape was reached by ear with another equalizer.
     */
    private static final float[][] CURVE_INTENSE = {
        {90f, -24f},
        {140f, -9f},
        {235f, 10.5f},
        {330f, 11f},
        {470f, 7f},
        {620f, 3f},
        {900f, 0f},
        {1500f, -2f},
        {4200f, -4f},
        {5600f, 2f},
        {7500f, 7f},
        {20000f, 11f},
    };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Used to ask Android where music would come out right now (games use the same route). */
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();

    private static volatile DynamicsProcessing effect;
    private static float[][] appliedCurve;
    private static float[][] testCurve;
    private static int appliedLimiter = -1;
    private static int appliedBoost = -1;
    private static int state = OFF;
    private static String error = "";
    /** Who is already adjusting the sound: "" if nobody, the name of a foreign effect, or OTHER_APP. */
    private static String busy = "";
    private static Boolean libraryTested;
    private static boolean effectsChecked;
    private static boolean hasDynamics;
    /**
     * When the file above can be read, its hash decides, as always. When it cannot be read, the
     * effect the system offers is looked at instead: with AYN's "Force SeLinux" switch on, apps are
     * not let read that file, and a failed read used to be taken for a foreign file (Sound said the
     * system's sound processor was not the tested one, which was not true).
     * The dynamics processing implementation that ships with the tested console (it is in
     * STOCK_EFFECTS):
     */
    private static final String STOCK_DYNAMICS = "e0e6539b-1781-7261-676f-6d7573696340";
    /** Whether the system offers that implementation as its dynamics processing effect. */
    private static boolean stockDynamics;
    private static boolean unreadNoted;
    private static String foreignEffect = "";
    /** Android's notice that another app took control of the effect. */
    private static volatile boolean lostControl;
    private static AudioDeviceCallback deviceListener;
    private static Context app;
    /** Only for tests from the PC. */
    private static String testForeignEffect;
    /** Only for tests from the PC: pretends the file of the effect cannot be read. */
    private static boolean testUnreadable;
    private static DynamicsProcessing intruder;
    /** To measure what each variant costs: block size in ms (0 = the default) and limiter. */
    private static float testBlockMs;
    private static boolean testNoLimiter;

    private Sound() {
    }

    static synchronized int state() {
        return state;
    }

    /** Chosen level; if there is none, the first one. */
    static String level(Context c) {
        String n = c.getSharedPreferences("thorguard", Context.MODE_PRIVATE).getString("sound_level", LEVELS[0]);
        return index(n) >= 0 ? n : LEVELS[0];
    }

    /** Saves the level and, if sound is on, applies it. */
    static void setLevel(Context c, String level) {
        if (index(level) < 0) {
            return;
        }
        c.getSharedPreferences("thorguard", Context.MODE_PRIVATE).edit().putString("sound_level", level).apply();
        sync(c);
    }

    /** Chosen extra volume, in dB; always one of BOOSTS. */
    static int boost(Context c) {
        int r = c.getSharedPreferences("thorguard", Context.MODE_PRIVATE).getInt("sound_boost", DEFAULT_BOOST);
        for (int v : BOOSTS) {
            if (v == r) {
                return r;
            }
        }
        return DEFAULT_BOOST;
    }

    /** Saves the extra volume and, if sound is on, applies it. Only accepts values from the list. */
    static void setBoost(Context c, int db) {
        for (int v : BOOSTS) {
            if (v == db) {
                c.getSharedPreferences("thorguard", Context.MODE_PRIVATE).edit().putInt("sound_boost", db).apply();
                sync(c);
                return;
            }
        }
    }

    static String levelName(Context c, String level) {
        int i = index(level);
        return i < 0 ? level : c.getString(LEVEL_NAMES[i]);
    }

    /** The chosen profile as the screen and the notification write it: "Intense +3 dB". */
    static String profileLabel(Context c) {
        return levelName(c, level(c)) + (boost(c) > 0 ? " +" + boost(c) + " dB" : "");
    }

    private static int index(String level) {
        for (int i = 0; i < LEVELS.length; i++) {
            if (LEVELS[i].equals(level)) {
                return i;
            }
        }
        return -1;
    }

    /** Why the last attempt to turn on failed (the name of the exception Android threw); empty if it did not fail. */
    static synchronized String error() {
        return error;
    }

    /** Why it cannot be turned on on this console, as a code; empty if it can. */
    static synchronized String unsupported() {
        boolean unread = false;
        if (libraryTested == null) {
            String hash = testUnreadable ? "" : sha256(new File(LIBRARY));
            if (hash.isEmpty()) {
                // The file could not be read. That says nothing about the file, so it is not
                // remembered (the next call reads again) and the effect itself decides below.
                unread = true;
            } else {
                libraryTested = TESTED_LIBRARY.equals(hash);
            }
        }
        if (!unread && !libraryTested) {
            return "sound_library";
        }
        if (!effectsChecked) {
            scanEffects();
        }
        if (unread) {
            if (!stockDynamics) {
                return "sound_library";
            }
            if (!unreadNoted) {
                unreadNoted = true;
                log("library: the file could not be read; the system offers the stock dynamics processing, so that is taken");
            }
        }
        return hasDynamics ? "" : "no_dynamics";
    }

    /**
     * Who is already adjusting the sound, if anyone: the name of a non-stock effect, or OTHER_APP
     * if another app took control of the effect. Empty if nobody. With somebody there, Sound does
     * not turn on.
     */
    static synchronized String busy() {
        return busy;
    }

    /**
     * Looks at the effects the system offers right now: whether the one used here is there and
     * whether there is a foreign one.
     */
    private static void scanEffects() {
        boolean dynamics = false;
        boolean stock = false;
        String other = "";
        AudioEffect.Descriptor[] effects = null;
        try {
            effects = AudioEffect.queryEffects();
        } catch (RuntimeException e) {
            // The audio server does not answer: treated as if there were no dynamics processing.
        }
        if (effects != null) {
            for (AudioEffect.Descriptor d : effects) {
                if (d == null) {
                    continue;
                }
                if (AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.equals(d.type)) {
                    dynamics = true;
                }
                String id = d.uuid == null ? "" : d.uuid.toString().toLowerCase(Locale.ROOT);
                if (STOCK_DYNAMICS.equals(id) && AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.equals(d.type)) {
                    stock = true;
                }
                if (other.isEmpty() && !STOCK_EFFECTS.contains(id)) {
                    other = cleanName(d.name);
                }
            }
        }
        if (testForeignEffect != null) {
            other = testForeignEffect;
        }
        hasDynamics = dynamics;
        stockDynamics = stock;
        foreignEffect = other;
        effectsChecked = true;
    }

    /** An effect's name, trimmed and with only letters, digits and little else: it goes on screen. */
    private static String cleanName(String raw) {
        StringBuilder sb = new StringBuilder();
        if (raw != null) {
            for (int i = 0; i < raw.length() && sb.length() < 24; i++) {
                char ch = raw.charAt(i);
                if (Character.isLetterOrDigit(ch) || ch == ' ' || ch == '-' || ch == '.' || ch == '_') {
                    sb.append(ch);
                }
            }
        }
        String clean = sb.toString().trim();
        return clean.isEmpty() ? UNNAMED : clean;
    }

    /**
     * Leaves the effect as it should be: applied if the switch is on, the console is the tested
     * one, nobody else is adjusting the sound and it is coming out of the speakers; paused if there
     * is another output; removed in any other case. It can be called as often as needed: if things
     * are already right, nothing changes.
     */
    static synchronized void sync(Context c) {
        app = c.getApplicationContext();
        if (!Compat.allowed(app)) {
            removeEffect();
            return;
        }
        boolean wanted = Engine.remembered(app, Engine.SOUND);
        scanEffects();
        if (!foreignEffect.isEmpty()) {
            // The system has a non-stock effect loaded. They do not stack: this one does not turn
            // on.
            removeEffect();
            busy = foreignEffect;
            if (wanted) {
                // The switch stays really off, also across a reboot.
                Engine.remember(app, Engine.SOUND, false);
                log("yields: the system has the foreign effect " + foreignEffect + " loaded");
            }
            return;
        }
        if (!OTHER_APP.equals(busy)) {
            busy = "";
        }
        if (!wanted || !unsupported().isEmpty()) {
            removeEffect();
            return;
        }
        int level = Math.max(index(level(app)), 0);
        float[][] curve = testCurve != null ? testCurve : "intense".equals(LEVELS[level]) ? CURVE_INTENSE : CURVE_SOFT;
        int boost = boost(app);
        try {
            if (effect != null && (lostControl || !effect.hasControl())) {
                if (lostControl || alive()) {
                    giveWay("another app took control of the effect");
                    return;
                }
                // The audio server restarted and took the effect with it: it is created again.
                log("the audio server restarted: creating the effect again");
                drop();
            }
            if (effect == null || appliedCurve != curve || appliedLimiter != level) {
                drop();
                if (!create(curve, level, boost)) {
                    giveWay("another app already uses the effect on the global output");
                    return;
                }
            }
            if (appliedBoost != boost) {
                effect.setInputGainAllChannelsTo((float) boost);
                appliedBoost = boost;
                log("extra volume +" + boost + " dB");
            }
            listen();
            String external = externalOutput();
            boolean shouldRun = external.isEmpty();
            if (effect.getEnabled() != shouldRun) {
                effect.setEnabled(shouldRun);
                log((shouldRun ? "active" : "paused because of " + external) + " (outputs " + outputs() + ")");
            }
            state = shouldRun ? ACTIVE : PAUSED;
            error = "";
            busy = "";
        } catch (RuntimeException e) {
            drop();
            state = OFF;
            error = "sound_rejected " + e.getClass().getSimpleName();
            log("failed: " + e);
        }
    }

    /**
     * Light check for the notification loop, every few seconds: true if the effect no longer
     * belongs to this module (another app took control or the audio server restarted) or if it is
     * active when it should be paused, or the other way round. It asks Android one short question
     * only: where music is coming out. If it returns true, sync has to be called, and sync decides
     * what to do.
     */
    static boolean needsSync() {
        DynamicsProcessing e = effect;
        if (e == null) {
            return false;
        }
        try {
            if (lostControl || !e.hasControl()) {
                return true;
            }
            // The output may have changed without Android's callback arriving: with headphones
            // plugged in the effect cannot stay active even for a few seconds.
            return e.getEnabled() != externalOutput().isEmpty();
        } catch (RuntimeException ex) {
            return true;
        }
    }

    /**
     * Another app has control of the effect: this module steps aside and turns its switch off. It
     * does not try again by itself; it will when the user turns it on again.
     */
    private static void giveWay(String reason) {
        removeEffect();
        busy = OTHER_APP;
        Engine.remember(app, Engine.SOUND, false);
        log("yields: " + reason);
    }

    /** true if the effect is still alive in the audio server, even if this module no longer controls it. */
    private static boolean alive() {
        try {
            effect.getChannelCount();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Removes the effect and stops watching the outputs. Nothing is left running. */
    static synchronized void removeEffect() {
        drop();
        if (deviceListener != null && app != null) {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            am.unregisterAudioDeviceCallback(deviceListener);
            deviceListener = null;
        }
        if (state != OFF) {
            log("removed");
        }
        state = OFF;
    }

    /**
     * The user turns it on again: the previous failure and the notice that another app was in
     * charge are forgotten.
     */
    static synchronized void clearNotices() {
        error = "";
        if (OTHER_APP.equals(busy)) {
            busy = "";
        }
    }

    // ------------------------------------------------------------ test door for the PC

    /**
     * Orders from DiagReceiver ("--es sound ORDER"), to tune the curve by measuring without rebuilding:
     *   status               reports the whole state to the log
     *   history              dumps the last 80 lines of the module's history to the log
     *   curve                applies the curve given in "--es values 90:-24,140:-18,..." (not saved)
     *   flat                 leaves the effect on without changing anything, to measure only its delay
     *   normal               goes back to the stock curve
     *   on, off              the same as the switch on the screen
     *   foreign, noforeign   pretends the system has a non-stock effect loaded
     *   unreadable, readable pretends the file of the effect cannot be read (what AYN's "Force
     *                        SeLinux" switch does to apps)
     *   intruder, nointruder creates (and drops) the same effect the way another app would, with
     *                        normal priority
     *   session              creates and drops the effect on a private session, like a player with an
     *                        equalizer
     *   block, limiter       to measure cost: "--es values 20" changes the processing block (ms; 0 = the
     *                        default) and "--es values no|yes" removes or restores the limiter. Not saved.
     * Test curves go through the same limits as the stock one.
     */
    static synchronized void testCommand(Context c, String command, String values) {
        if ("history".equals(command)) {
            // Dumps the history to Android's log, which is what can be read from the PC.
            app = c.getApplicationContext();
            try {
                String[] lines = new String(readAll(new File(Engine.dir(app), HISTORY)), StandardCharsets.UTF_8).split("\n");
                for (int i = Math.max(0, lines.length - 80); i < lines.length; i++) {
                    Log.i(TAG, "history: " + lines[i]);
                }
            } catch (IOException e) {
                Log.i(TAG, "history: empty");
            }
            return;
        }
        if ("curve".equals(command)) {
            float[][] parsed = parseCurve(values);
            if (parsed == null) {
                log("curve: invalid values");
                return;
            }
            testCurve = parsed;
            sync(c);
        } else if ("flat".equals(command)) {
            testCurve = new float[][] {{20000f, 0f}};
            sync(c);
        } else if ("normal".equals(command)) {
            testCurve = null;
            sync(c);
        } else if ("on".equals(command) || "off".equals(command)) {
            Engine.toggle(c, Engine.SOUND, "on".equals(command));
        } else if ("foreign".equals(command) || "noforeign".equals(command)) {
            testForeignEffect = "foreign".equals(command) ? "JamesDSP (test)" : null;
            sync(c);
        } else if ("unreadable".equals(command) || "readable".equals(command)) {
            testUnreadable = "unreadable".equals(command);
            libraryTested = null;
            unreadNoted = false;
            sync(c);
        } else if ("intruder".equals(command)) {
            dropIntruder();
            try {
                intruder = new DynamicsProcessing(0, 0, null);
                log("intruder: created, control=" + intruder.hasControl());
            } catch (RuntimeException e) {
                log("intruder: could not create: " + e);
            }
        } else if ("block".equals(command)) {
            float ms = 0f;
            try {
                ms = Float.parseFloat(String.valueOf(values));
            } catch (NumberFormatException e) {
                // The default stays.
            }
            testBlockMs = ms >= 2f && ms <= 60f ? ms : 0f;
            drop();
            sync(c);
        } else if ("limiter".equals(command)) {
            testNoLimiter = "no".equals(values);
            drop();
            sync(c);
        } else if ("nointruder".equals(command)) {
            dropIntruder();
            log("intruder: dropped");
        } else if ("session".equals(command)) {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            int session = am.generateAudioSessionId();
            boolean before = effect != null && effect.hasControl();
            try {
                DynamicsProcessing d = new DynamicsProcessing(0, session, null);
                boolean during = effect != null && effect.hasControl();
                log("session " + session + ": the session's control=" + d.hasControl()
                        + ", ours before=" + before + " during=" + during);
                d.release();
            } catch (RuntimeException e) {
                log("session " + session + ": could not create: " + e);
            }
        }
        float[][] curve = appliedCurve != null ? appliedCurve : CURVE_SOFT;
        StringBuilder sb = new StringBuilder("level=" + level(c) + " extra=+" + boost(c) + "dB ");
        for (float[] b : curve) {
            sb.append(String.format(Locale.ROOT, "%.0f:%+.1f ", b[0], b[1]));
        }
        Log.i(TAG, command + ": state=" + state + " wanted=" + Engine.remembered(c, Engine.SOUND) + " error=[" + error
                + "] unsupported=[" + unsupported() + "] foreign=[" + foreignEffect + "] busy=[" + busy + "] effect="
                + (effect == null ? "no" : "control=" + effect.hasControl() + ",active=" + effect.getEnabled())
                + " test=" + (testCurve != null) + " outputs=[" + outputs() + "] curve=" + sb.toString().trim());
    }

    /** "90:-24,140:-18" -> valid bands, or null. Increasing frequencies; gains within the limits. */
    private static float[][] parseCurve(String values) {
        if (values == null || !values.matches("[0-9:,.+-]{3,200}")) {
            return null;
        }
        String[] parts = values.split(",");
        if (parts.length > MAX_BANDS - 1) {
            return null;
        }
        boolean closed = false;
        float[][] bands = new float[parts.length + 1][];
        float previous = 19f;
        try {
            for (int i = 0; i < parts.length; i++) {
                String[] p = parts[i].split(":");
                if (p.length != 2) {
                    return null;
                }
                float hz = Float.parseFloat(p[0]);
                float db = Float.parseFloat(p[1]);
                if (!(hz > previous) || hz > 20000f || Float.isNaN(db)) {
                    return null;
                }
                previous = hz;
                closed = hz >= 20000f;
                bands[i] = new float[] {hz, db};
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (closed) {
            float[][] exact = new float[parts.length][];
            System.arraycopy(bands, 0, exact, 0, parts.length);
            return exact;
        }
        bands[parts.length] = new float[] {20000f, 0f};
        return bands;
    }

    // ------------------------------------------------------------ internals

    /**
     * Creates the effect. Returns false if another app already has this same effect on the global
     * output: in that case nothing of theirs is touched.
     */
    private static boolean create(float[][] curve, int level, int boost) {
        int n = curve.length;
        DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, n);
        for (int i = 0; i < n; i++) {
            float db = Math.max(MAX_CUT_DB, Math.min(MAX_BOOST_DB, curve[i][1]));
            eq.setBand(i, new DynamicsProcessing.EqBand(true, curve[i][0], db));
        }
        float[] l = LIMITER[level];
        DynamicsProcessing.Limiter limiter = new DynamicsProcessing.Limiter(true, true, 0, l[3], l[2], l[1], l[0], 0f);
        DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, n, false, 0, false, 0, !testNoLimiter)
                .setPreferredFrameDuration(testBlockMs > 0f ? testBlockMs : BLOCK_MS)
                .setInputGainAllChannelsTo((float) boost)
                .setPreEqAllChannelsTo(eq)
                .setLimiterAllChannelsTo(limiter)
                .build();
        lostControl = false;
        if (Boolean.TRUE.equals(otherOwner())) {
            return false;
        }
        effect = acquire(config);
        if (effect == null) {
            // Another app got in between the probe and the request. The half-built object stays
            // attached to the effect until Java collects it: nothing references it any more, so
            // Java is asked to collect it now.
            System.gc();
            System.runFinalization();
            return false;
        }
        if (!effect.hasControl()) {
            drop();
            return false;
        }
        effect.setControlStatusListener(new AudioEffect.OnControlStatusChangeListener() {
            @Override
            public void onControlStatusChange(AudioEffect which, boolean granted) {
                if (!granted && which == effect) {
                    // Another app requested this same effect and Android gave it control.
                    lostControl = true;
                    recheck();
                }
            }
        });
        appliedCurve = curve;
        appliedLimiter = level;
        appliedBoost = boost;
        log("created with " + n + " bands, level " + LEVELS[level] + ", extra volume +" + boost + " dB"
                + (testBlockMs > 0f ? ", TEST block " + testBlockMs + " ms" : "")
                + (testNoLimiter ? ", TEST no limiter" : ""));
        return true;
    }

    /**
     * Checks whether another app already has this same effect on the global output, without
     * touching it: it requests the effect with the lowest priority and no configuration, checks
     * whether Android grants control and releases it. true if there is another owner, false if not,
     * null if it could not be checked. It uses AudioEffect's general constructor, which the SDK
     * does not publish; that is why it goes through reflection and, if one day it is gone, the
     * module carries on without the probe.
     */
    private static Boolean otherOwner() {
        AudioEffect probe = null;
        try {
            Constructor<AudioEffect> generic = AudioEffect.class.getConstructor(UUID.class, UUID.class, int.class, int.class);
            probe = generic.newInstance(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING, ANY_IMPLEMENTATION, PRIORITY, 0);
            return !probe.hasControl();
        } catch (ReflectiveOperationException | RuntimeException e) {
            log("no probe: " + e);
            return null;
        } finally {
            if (probe != null) {
                probe.release();
            }
        }
    }

    /**
     * Requests the effect already configured. Returns null if Android rejects the configuration
     * because another app has control. It is a separate method on purpose: on return, nothing
     * points to the half-built object any more and Java can collect it.
     */
    private static DynamicsProcessing acquire(DynamicsProcessing.Config config) {
        try {
            return new DynamicsProcessing(PRIORITY, 0, config);
        } catch (UnsupportedOperationException e) {
            if (!String.valueOf(e.getMessage()).contains("parameter")) {
                throw e;
            }
            return null;
        }
    }

    private static void drop() {
        if (effect != null) {
            try {
                effect.setEnabled(false);
            } catch (RuntimeException e) {
                // It was no longer ours: releasing it is enough.
            }
            effect.release();
            effect = null;
        }
        appliedCurve = null;
        appliedLimiter = -1;
        appliedBoost = -1;
        lostControl = false;
    }

    private static void dropIntruder() {
        if (intruder != null) {
            intruder.release();
            intruder = null;
        }
    }

    /** Tells when a sound output is connected or removed, to pause or resume right away. */
    private static void listen() {
        if (deviceListener != null) {
            return;
        }
        deviceListener = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                recheck();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                recheck();
            }
        };
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        am.registerAudioDeviceCallback(deviceListener, MAIN);
    }

    private static void recheck() {
        final Context c = app;
        if (c == null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                sync(c);
            }
        }, "thorguard-sound").start();
    }

    /**
     * Where the sound is going out right now, if not through the console's speakers; empty if
     * through them. Android is asked for the output it really uses for music, not for what is
     * plugged in. Only the built-in speaker counts as "speakers": anything else, known or not,
     * pauses the effect. If Android does not answer, what is connected is checked with the same
     * rule.
     */
    private static String externalOutput() {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                List<AudioDeviceInfo> route = am.getAudioDevicesForAttributes(MEDIA);
                if (route != null && !route.isEmpty()) {
                    for (AudioDeviceInfo d : route) {
                        if (!isSpeaker(d.getType())) {
                            return outputName(d.getType());
                        }
                    }
                    return "";
                }
            } catch (RuntimeException e) {
                // Carry on with the list of what is connected.
            }
        }
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int deviceType = d.getType();
            if (!isSpeaker(deviceType) && deviceType != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE && deviceType != AudioDeviceInfo.TYPE_TELEPHONY) {
                return outputName(deviceType);
            }
        }
        return "";
    }

    private static boolean isSpeaker(int deviceType) {
        return deviceType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || deviceType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE;
    }

    private static String outputName(int deviceType) {
        switch (deviceType) {
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:
            case AudioDeviceInfo.TYPE_AUX_LINE:
                return "headphones or cable";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
            case AudioDeviceInfo.TYPE_BLE_BROADCAST:
            case AudioDeviceInfo.TYPE_HEARING_AID:
                return "Bluetooth";
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY:
            case AudioDeviceInfo.TYPE_DOCK:
                return "USB";
            case AudioDeviceInfo.TYPE_HDMI:
            case AudioDeviceInfo.TYPE_HDMI_ARC:
            case AudioDeviceInfo.TYPE_HDMI_EARC:
                return "HDMI";
            default:
                return "other output (type " + deviceType + ")";
        }
    }

    /**
     * For the log: what is connected and, after the slash, where music is going out. They are
     * AudioDeviceInfo types.
     */
    private static String outputs() {
        if (app == null) {
            return "";
        }
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        StringBuilder sb = new StringBuilder();
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            sb.append(sb.length() > 0 ? "," : "").append(d.getType());
        }
        sb.append(" / ");
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                boolean first = true;
                for (AudioDeviceInfo d : am.getAudioDevicesForAttributes(MEDIA)) {
                    sb.append(first ? "" : ",").append(d.getType());
                    first = false;
                }
            } catch (RuntimeException e) {
                sb.append("?");
            }
        }
        return sb.toString();
    }

    private static String sha256(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] block = new byte[16384];
            int n;
            while ((n = in.read(block)) > 0) {
                md.update(block, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            return "";
        }
    }

    /** Writes it to Android's log and saves it in the history with its time. */
    private static void log(String s) {
        Log.i(TAG, s);
        Context c = app;
        if (c == null) {
            return;
        }
        File f = new File(Engine.dir(c), HISTORY);
        try {
            if (f.length() > MAX_HISTORY) {
                // Keeps the most recent half, starting at the beginning of a line.
                byte[] all = readAll(f);
                int from = all.length / 2;
                while (from < all.length && all[from] != '\n') {
                    from++;
                }
                try (FileOutputStream out = new FileOutputStream(f, false)) {
                    out.write(all, Math.min(from + 1, all.length), Math.max(all.length - from - 1, 0));
                }
            }
            String stamp = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((stamp + " " + s + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            // Without the history nothing breaks: it is only there to look at later.
        }
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] data = new byte[(int) f.length()];
        int got = 0;
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while (got < data.length && (n = in.read(data, got, data.length - got)) > 0) {
                got += n;
            }
        }
        return got == data.length ? data : Arrays.copyOf(data, got);
    }
}
