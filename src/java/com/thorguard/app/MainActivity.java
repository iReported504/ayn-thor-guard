package com.thorguard.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Screens, in this order: block (only if the console is not the tested one), language (only on
 * first start), notification permission (only if missing) and the main one. From the main one the
 * manual underclock level and the help open.
 *
 * The main screen has two zones. Protection (Memory and Retention) is the core of the app and
 * carries the colour. Tools (Underclock and Sound) are in white. Depending on the width it is laid
 * out in three ways:
 * - 700 dp or more (top screen, 832 dp): protection on top in two halves, tools below.
 * - 500 to 699 dp (bottom screen, 538 dp): protection on the left, tools on the right.
 * - under 500 dp (console rotated): everything in one column.
 * Both screens leave 444 dp of height: the first two layouts fit without scrolling.
 *
 * The background is pure black and there are no cards: the screens are AMOLED and what is off
 * lights no pixels.
 *
 * Memory carries the freeze watchdog: a memory bar with the mark where the chosen mode closes,
 * and the three modes as one-tap buttons. Help shows one sentence per function and opens the rest
 * with a tap; from there the report for other Thor owners is made and shared.
 */
public class MainActivity extends Activity {
    private static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";
    private static final String PREFS = "thorguard";

    private static final int BLACK = 0xFF000000;
    private static final int TEXT = 0xFFF5F5F7;
    private static final int TEXT_2 = 0xFFD6D6DC;
    private static final int BRAND = 0xFFB9B9C2;
    private static final int DIM = 0xFF9A9AA3;
    private static final int DIM_2 = 0xFF8E8E98;
    private static final int LINE = 0xFF1E1E24;
    private static final int TRACK = 0xFF0E0E11;
    /**
     * The card that holds each function (a grey "blanket" per function, like the menu of AYN's
     * button; common region). Very dark grey on the pure black
     * background, a little lighter than TRACK so the tracks inside still show.
     */
    private static final int CARD = 0xFF16161B;
    /** The memory bar's empty part, and the reserve the mode keeps free after its mark. */
    private static final int BAR_TRACK = 0xFF2C2C34;
    private static final int BAR_RESERVE = 0xFFB9A2FF;
    private static final int PRESSED = 0xFF1C1C22;
    private static final int BORDER = 0xFF2C2C33;
    /** Edge of the outline buttons (Help, Back): a lighter grey than BORDER. */
    private static final int OUTLINE = 0xFF6E6E78;
    private static final int SELECTED = 0xFF8A8A94;
    private static final int ACCENT = 0xFFB9A2FF;
    /** Veil of the gamepad focus: the accent at 14 %. Over black it reads as a very dark purple. */
    private static final int FOCUS = 0x24B9A2FF;
    private static final int AMBER = 0xFFF5B041;
    private static final int RED = 0xFFEC7063;

    private static final Typeface FACE_BOLD = Typeface.DEFAULT_BOLD;
    private static final Typeface FACE_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface FACE_CONDENSED = Typeface.create("sans-serif-condensed-medium", Typeface.NORMAL);
    private static final Typeface FACE_CONDENSED_BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    private static final int WIDE = 0;
    private static final int TWO_ZONES = 1;
    private static final int COLUMN = 2;

    private static final int[] GROUPS = {R.string.group_small, R.string.group_medium, R.string.group_prime};
    private static final int[] COLUMNS = {R.string.column_small, R.string.column_medium, R.string.column_prime};
    private static final int[] SOUND_DETAILS = {R.string.profile_intense_detail, R.string.profile_soft_detail};

    /** Set when the language is changed from the help screen, so the rebuilt screen opens the help again. */
    private static boolean reopenHelp;
    /** Set when the language is chosen on first start, so the gamepad focus starts on Memory. */
    private static boolean focusMemory;
    /** The safety shutdown is launched only once per app start. */
    private static boolean safetyOffDone;

    private final Handler h = new Handler(Looper.getMainLooper());
    private int mode;
    private SwitchView memorySwitch;
    private SwitchView retentionSwitch;
    private SwitchView underclockSwitch;
    private SwitchView soundSwitch;
    private TextView memoryTitle;
    private TextView retentionTitle;
    private TextView underclockTitle;
    private TextView soundTitle;
    private TextView memoryStatus;
    private TextView retentionStatus;
    private TextView underclockStatus;
    private TextView soundStatus;
    private TextView pserverWarning;
    private MemoryBarView memoryBar;
    private TextView memoryNumbers;
    /** What is left before the chosen mode closes something: bold, at the end of the numbers. */
    private TextView memoryLeft;
    private TextView modeSentence;
    private final TextView[] modeButtons = new TextView[Watchdog.MODES.length];
    private long modeBusyUntil;
    private boolean inReport;
    private FlowLayout appChips;
    private String appChipsShown = "";
    private final View[] levelButtons = new View[Engine.LEVELS.length];
    private final TextView[] levelNames = new TextView[Engine.LEVELS.length];
    private final TextView[][] levelValues = new TextView[Engine.LEVELS.length][];
    private TextView notSet;
    private View manualValues;
    private View editButton;
    private boolean levelsReady;
    private final View[] soundButtons = new View[Sound.LEVELS.length];
    private final TextView[] soundNames = new TextView[Sound.LEVELS.length];
    private final TextView[] soundDetails = new TextView[Sound.LEVELS.length];
    private View boostButton;
    private TextView boostName;
    private TextView boostDetail;
    private boolean inMain;
    private boolean inEditor;
    private boolean inHelp;
    private boolean inLanguage;
    private boolean rendering;
    private boolean underclockOn;
    private long memoryBusyUntil;
    private long retentionBusyUntil;
    private long underclockBusyUntil;
    private long soundBusyUntil;
    /** A sound profile or the extra volume was just changed: until then the sound card ignores taps. */
    private long soundOptionsUntil;
    /** How long a sound change takes: the switch and the options use the same wait. */
    private static final long SOUND_HOLD_MS = 1500;
    /** Until when the notice that another app adjusts the sound is highlighted (just refused). */
    private volatile long soundRefusedUntil;
    private Engine.State last;

    private final Runnable cycle = new Runnable() {
        @Override
        public void run() {
            render();
            h.postDelayed(this, 2000);
        }
    };

    /** The texts come out in the language chosen in the app, whatever the console's language is. */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Configuration language = Lang.override(base);
        if (language != null) {
            applyOverrideConfiguration(language);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new ColorDrawable(BLACK));
        getWindow().setStatusBarColor(BLACK);
        getWindow().setNavigationBarColor(BLACK);
        proceed();
    }

    /**
     * The view states Android saved are not given back after the process was killed. The screen is
     * always built again from the real state, and its view ids are generated anew in each process,
     * so a saved state could land on another view: a switch given a button's state crashes the
     * screen, and a switch given "on" would run its script. Not calling super restores nothing.
     */
    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
    }

    /** Decides which screen is due. Nothing is turned on in the system without passing the check. */
    private void proceed() {
        inLanguage = false;
        Compat c = Compat.check();
        if (c.level() != Compat.OK) {
            setContentView(blockScreen(c));
            return;
        }
        if (Lang.chosen(this).isEmpty()) {
            setContentView(languageScreen());
            return;
        }
        Engine.prepare(this);
        if (permissionMissing() && !skipNotice()) {
            setContentView(permissionScreen(false));
            return;
        }
        showMain(c);
        refresh();
        if (focusMemory) {
            focusMemory = false;
            focusLater(memorySwitch);
        }
        if (reopenHelp) {
            // The language was changed from the help screen: back to where the user was.
            reopenHelp = false;
            openHelp();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (inMain) {
            refresh();
        } else if (!inEditor && !inHelp && !inLanguage && Compat.allowed(this) && !permissionMissing()) {
            // The permission was granted from Android's settings.
            proceed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(cycle);
    }

    /**
     * The screen is built for the width available at that moment. When the console rotates Android
     * does not restart the activity, so it has to be built again with the new width.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (inReport) {
            openReport();
        } else if (inMain || inEditor || inHelp) {
            showMain(Compat.check());
            refresh();
        } else {
            proceed();
        }
    }

    @Override
    public void onBackPressed() {
        if (inReport) {
            openHelp();
        } else if (inEditor || inHelp) {
            backToMain();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            proceed();
        } else {
            setContentView(permissionScreen(true));
        }
    }

    // ------------------------------------------------------------ 1. safety block

    /**
     * The console is not the tested one. There is no button to continue: the app cannot be used
     * here. If something was on, it is turned off and Thor Guard's changes are removed.
     */
    private View blockScreen(Compat c) {
        inMain = false;
        inEditor = false;
        inHelp = false;
        h.removeCallbacks(cycle);
        final boolean notThor = !c.isThor;
        // A Thor with a different processor: today, the Thor Lite. Its firmware already blocked it;
        // here it is told plainly that the app is not for it, instead of being asked to wait for
        // another version.
        final boolean otherChip = c.isThor && !c.chipTested;
        // A Thor Base, Pro or Max whose AYN service does not answer: it is told to restart the
        // console, not that it is the wrong device. Without the service nothing can be turned off
        // from here, so nothing is said about changes.
        final boolean noService = c.isThor && c.chipTested && !c.pserver;
        LinearLayout column = column();
        column.addView(text(getString(notThor ? R.string.block_title_device
                : otherChip ? R.string.block_title_chip : R.string.block_title_safety), 20, TEXT, FACE_BOLD));

        LinearLayout list = column();
        list.addView(checkLine(c.isThor, getString(c.isThor ? R.string.block_device_ok : R.string.block_device_bad,
                deviceName())));
        if (c.isThor) {
            list.addView(checkLine(c.chipTested, getString(c.chipTested ? R.string.block_chip_ok : R.string.block_chip_bad,
                    c.chip)));
        }
        list.addView(checkLine(c.sdkTested, getString(c.sdkTested ? R.string.block_android_ok : R.string.block_android_bad,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT)));
        list.addView(checkLine(c.firmwareTested, getString(c.firmwareTested ? R.string.block_firmware_ok
                : R.string.block_firmware_bad, c.firmware)));
        if (c.isThor && c.chipTested && !c.firmwareTested) {
            // A Thor Base, Pro or Max with a firmware build that is not in the list: the build as
            // the app sees it, whole (name, fingerprint and kernel). The report cannot be reached
            // from this screen, and these three lines are what tells one build from another.
            TextView build = text(Build.DISPLAY + "\n" + Build.FINGERPRINT + "\n" + System.getProperty("os.version", "?"),
                    10, DIM, Typeface.MONOSPACE);
            build.setTextIsSelectable(true);
            build.setPadding(dp(16), 0, 0, dp(3));
            list.addView(build);
        }
        list.addView(checkLine(c.pserver, getString(c.pserver ? R.string.block_pserver_ok : R.string.block_pserver_bad)));
        column.addView(divider(12));
        column.addView(list, margin(8));
        column.addView(divider(8));

        if (notThor) {
            column.addView(paragraph(getString(R.string.block_not_thor), RED), margin(12));
        } else if (noService) {
            column.addView(paragraph(getString(R.string.pserver_warning), AMBER), margin(12));
        } else {
            if (otherChip) {
                column.addView(paragraph(getString(R.string.block_other_chip), AMBER), margin(12));
            } else {
                column.addView(paragraph(getString(R.string.block_risk), AMBER), margin(12));
            }
            // On a console where nothing could ever be turned on there are no changes to remove.
            boolean hadSomething = Engine.anythingRemembered(this);
            column.addView(paragraph(getString(otherChip && !hadSomething ? R.string.block_nothing_changed
                    : R.string.block_reverted), TEXT), margin(8));
            if (c.pserver && !safetyOffDone && hadSomething) {
                safetyOffDone = true;
                inBackground(new Runnable() {
                    @Override
                    public void run() {
                        Engine.turnAllOff(MainActivity.this);
                    }
                });
            }
        }
        // A Thor Lite is told that there is no version for it. A Thor with an untested firmware gets
        // no advice about updating here: it has been updated already.
        if (otherChip) {
            column.addView(paragraph(getString(R.string.block_no_lite), BRAND), margin(8));
        }

        TextView exit = filledButton(getString(R.string.exit));
        exit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        column.addView(exit, margin(16));
        focusLater(exit);
        return wrap(column, 560);
    }

    /** "AYN Thor": the brand goes first only if the model does not already include it (on the Thor it does). */
    private static String deviceName() {
        String brand = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        if (model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT))) {
            return model;
        }
        return (brand + " " + model).trim();
    }

    private TextView checkLine(boolean ok, String s) {
        TextView t = text((ok ? "✓  " : "✗  ") + s, 13, ok ? TEXT_2 : AMBER, null);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    // ------------------------------------------------------------ language

    /**
     * First start: the app's language. The title and the two names are the same in both languages,
     * because none has been chosen yet. It can be changed later from the help screen.
     */
    private View languageScreen() {
        inMain = false;
        inEditor = false;
        inHelp = false;
        inLanguage = true;
        h.removeCallbacks(cycle);
        LinearLayout column = column();
        column.addView(text(getString(R.string.language_title), 20, TEXT, FACE_BOLD));
        column.addView(paragraph(getString(R.string.language_hint_es), BRAND), margin(10));
        column.addView(paragraph(getString(R.string.language_hint_en), BRAND), margin(2));

        TextView spanish = filledButton(getString(R.string.language_spanish));
        spanish.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLanguage(Lang.SPANISH);
            }
        });
        TextView english = filledButton(getString(R.string.language_english));
        english.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLanguage(Lang.ENGLISH);
            }
        });
        column.addView(grid(new View[] {spanish, english}, 2, 10), margin(16));
        // The gamepad focus starts on the console's own language.
        focusLater(Lang.SPANISH.equals(Lang.current(this)) ? spanish : english);
        return wrap(column, 520);
    }

    /** Keeps the language and builds the screen again in it. From the help, it comes back to the help. */
    private void pickLanguage(String language) {
        if (language.equals(Lang.chosen(this))) {
            return;
        }
        reopenHelp = inHelp;
        focusMemory = inLanguage;
        Lang.choose(this, language);
        recreate();
    }

    // ------------------------------------------------------------ 2. notification permission

    private boolean permissionMissing() {
        return Build.VERSION.SDK_INT >= 33 && checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED;
    }

    private boolean skipNotice() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("no_notice", false);
    }

    private View permissionScreen(boolean denied) {
        inMain = false;
        inEditor = false;
        inHelp = false;
        h.removeCallbacks(cycle);
        LinearLayout column = column();
        column.addView(text(getString(R.string.permission_title), 20, TEXT, FACE_BOLD));
        if (denied) {
            column.addView(paragraph(getString(R.string.permission_denied), AMBER), margin(10));
        } else {
            column.addView(paragraph(getString(R.string.permission_intro), BRAND), margin(10));
            column.addView(paragraph(getString(R.string.permission_prompt), TEXT), margin(6));
        }

        TextView primary = filledButton(getString(denied ? R.string.permission_grant : R.string.permission_continue));
        primary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askPermission();
            }
        });
        column.addView(primary, margin(16));
        focusLater(primary);

        if (denied) {
            TextView skipButton = outlineButton(getString(R.string.permission_skip), 14, 44, 12);
            skipButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("no_notice", true).apply();
                    proceed();
                }
            });
            column.addView(skipButton, margin(4));
        }
        return wrap(column, 520);
    }

    private void askPermission() {
        boolean alreadyAsked = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("permission_asked", false);
        if (!alreadyAsked || shouldShowRequestPermissionRationale(PERMISSION)) {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("permission_asked", true).apply();
            requestPermissions(new String[] {PERMISSION}, 1);
        } else {
            // Android no longer asks: its notification screen for this app is opened.
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        }
    }

    // ------------------------------------------------------------ 3. main screen

    private void showMain(Compat c) {
        inMain = true;
        inEditor = false;
        inHelp = false;
        float width = widthDp();
        mode = width >= 700 ? WIDE : width >= 500 ? TWO_ZONES : COLUMN;
        boolean wide = mode == WIDE;
        // Protection is the core of the app: it is drawn large whenever there is room, which is
        // everywhere except with the console rotated. On the bottom screen that is how it fills its
        // column.
        boolean large = mode != COLUMN;
        float statusSp = mode == WIDE ? 13 : mode == TWO_ZONES ? 14 : 12;

        // Protection carries the colour; the tools, white. That shows which part is the main one.
        memorySwitch = new SwitchView(this, ACCENT, large ? 52 : 46, large ? 30 : 26, !wide);
        retentionSwitch = new SwitchView(this, ACCENT, large ? 52 : 46, large ? 30 : 26, !wide);
        underclockSwitch = new SwitchView(this, TEXT, 46, 26, !wide);
        soundSwitch = new SwitchView(this, TEXT, 46, 26, !wide);
        memorySwitch.setContentDescription(getString(R.string.fn_memory));
        retentionSwitch.setContentDescription(getString(R.string.fn_retention));
        underclockSwitch.setContentDescription(getString(R.string.fn_underclock));
        soundSwitch.setContentDescription(getString(R.string.fn_sound));

        memoryTitle = text(getString(R.string.fn_memory), large ? 20 : 16, TEXT_2, FACE_BOLD);
        retentionTitle = text(getString(R.string.fn_retention), large ? 20 : 16, TEXT_2, FACE_BOLD);
        underclockTitle = text(getString(R.string.fn_underclock), 16, TEXT_2, FACE_BOLD);
        soundTitle = text(getString(R.string.fn_sound), 16, TEXT_2, FACE_BOLD);

        memoryStatus = paragraph("", DIM);
        retentionStatus = paragraph("", DIM);
        memoryStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, statusSp);
        retentionStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, statusSp);
        if (wide) {
            // On the top screen the status of each tool is a short line under its name.
            underclockStatus = text("", 12.5f, DIM, FACE_CONDENSED);
            soundStatus = text("", 12.5f, DIM, FACE_CONDENSED);
        } else {
            underclockStatus = paragraph("", DIM);
            soundStatus = paragraph("", DIM);
            underclockStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            soundStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        }

        appChips = new FlowLayout(this, dp(6));
        appChips.setVisibility(View.GONE);
        appChipsShown = "";

        pserverWarning = paragraph(getString(R.string.pserver_warning), AMBER);
        pserverWarning.setVisibility(View.GONE);

        TextView helpButton = outlineButton(getString(R.string.help), 13, wide ? 32 : 30, 16);
        helpButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHelp();
            }
        });

        LinearLayout root = column();
        if (mode == WIDE) {
            root.setPadding(dp(24), dp(8), dp(24), dp(10));
            LinearLayout header = row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(appName(15), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(helpButton);
            root.addView(header);
            root.addView(pserverWarning, margin(4));

            // The two protections side by side, each in its card (the cards replace the line between
            // them), as tall as each other.
            LinearLayout pair = row();
            // Width by content (Retention had a lot of empty room): Memory two
            // thirds, Retention one third; its apps fill more rows there, its content stays on top.
            pair.addView(card(memoryBlock()), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2f));
            LinearLayout.LayoutParams pr = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            pr.leftMargin = dp(12);
            pair.addView(card(block(retentionTitle, retentionSwitch, retentionStatus, appChips)), pr);
            FrameLayout hero = new FrameLayout(this);
            hero.addView(pair, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
            root.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            root.addView(card(toolRow(underclockTitle, underclockSwitch, underclockStatus, levelSegments())), margin(8));
            root.addView(card(toolRow(soundTitle, soundSwitch, soundStatus, soundControls(true, 48, 14))), margin(6));
            root.addView(footer(c, 11.5f), margin(4));
        } else if (mode == TWO_ZONES) {
            root.setPadding(dp(14), dp(6), dp(14), dp(4));
            root.addView(pserverWarning);
            // The name on the left and Help on the right, over the underclock card with a gap, so a
            // tap meant for one does not land on the other.
            LinearLayout header = row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView brand = appName(14);
            brand.setMinHeight(dp(32));
            header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(helpButton);
            root.addView(header);
            // A 2 x 2 grid: Memory and Underclock in one row, as tall as each
            // other; Retention and Sound in the next, also as tall as each other. Protection stays
            // on the left and the tools on the right.
            LinearLayout first = row();
            first.addView(card(memoryBlock()), new LinearLayout.LayoutParams(dp(214), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            p1.leftMargin = dp(10);
            first.addView(underclockCard(), p1);
            root.addView(first, margin(6));
            LinearLayout second = row();
            second.addView(card(block(retentionTitle, retentionSwitch, retentionStatus, appChips)),
                    new LinearLayout.LayoutParams(dp(214), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            p2.leftMargin = dp(10);
            second.addView(soundCard(), p2);
            root.addView(second, margin(6));
            root.addView(new Space(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            root.addView(footer(c, 11f), margin(4));
            noClip(root, first, second);
            // With the D-pad, down from Memory goes to its modes and then to Retention; Help, top
            // right, sits over the underclock switch.
            memorySwitch.setId(View.generateViewId());
            retentionSwitch.setId(View.generateViewId());
            helpButton.setId(View.generateViewId());
            underclockSwitch.setId(View.generateViewId());
            View chosenMode = modeButtons[Math.max(0, Watchdog.modeIndex(Engine.wdMode(this)))];
            memorySwitch.setNextFocusDownId(chosenMode.getId());
            for (View m : modeButtons) {
                m.setNextFocusUpId(memorySwitch.getId());
                m.setNextFocusDownId(retentionSwitch.getId());
            }
            retentionSwitch.setNextFocusUpId(chosenMode.getId());
            helpButton.setNextFocusDownId(underclockSwitch.getId());
            underclockSwitch.setNextFocusUpId(helpButton.getId());
        } else {
            root.setPadding(dp(14), dp(8), dp(14), dp(10));
            LinearLayout header = row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(appName(14), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(helpButton);
            root.addView(header);
            root.addView(pserverWarning, margin(4));
            root.addView(card(memoryBlock()), margin(10));
            root.addView(card(block(retentionTitle, retentionSwitch, retentionStatus, appChips)), margin(8));
            root.addView(text(getString(R.string.tools), 13, DIM, FACE_MEDIUM), margin(14));
            addTools(root);
            root.addView(new Space(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            root.addView(footer(c, 11f), margin(12));
        }
        levelsReady = true;

        memorySwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean turnOn) {
                onToggle(Engine.MEMORY, turnOn);
            }
        });
        retentionSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean turnOn) {
                onToggle(Engine.RETENTION, turnOn);
            }
        });
        underclockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean turnOn) {
                onToggle(Engine.UNDERCLOCK, turnOn);
            }
        });
        soundSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean turnOn) {
                onToggle(Engine.SOUND, turnOn);
            }
        });
        editButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openEditor();
            }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BLACK);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // If the gamepad focus ever lands on the scroll container, Android must not grey the whole screen.
        scroll.setDefaultFocusHighlightEnabled(false);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    /**
     * A protection: its name, its switch and a sentence with what is happening right now. On the
     * top screen the switch goes before the name; on the others, at the end of the row.
     */
    private LinearLayout block(TextView name, SwitchView switchView, TextView status, View extra) {
        LinearLayout b = column();
        LinearLayout f = row();
        f.setGravity(Gravity.CENTER_VERTICAL);
        if (mode == WIDE) {
            f.addView(switchView);
            f.addView(name);
        } else {
            f.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            f.addView(switchView);
        }
        b.addView(f);
        b.addView(status, margin(mode == WIDE ? 3 : mode == TWO_ZONES ? 2 : 0));
        if (extra != null) {
            b.addView(extra, margin(mode == COLUMN ? 6 : 8));
        }
        // How far the focus frame sticks out depends on the room around it on each screen.
        if (mode == WIDE) {
            frame(b, f, 10, 8, 8);
        } else if (mode == TWO_ZONES) {
            frame(b, f, 8, 10, 10);
        } else {
            frame(b, f, 8, 6, 6);
        }
        return b;
    }

    /**
     * Memory with the freeze watchdog: the protection's block (name, switch, sentence, framed
     * by the gamepad focus as before) and under it, outside the frame and with room around it, the
     * memory bar with its numbers, the three modes and one short line about the chosen one.
     * Laid out again because everything looked cramped, following these design laws:
     * - proximity and common region: the bar and its numbers are one group, the modes another, each
     *   with clear room before the next; the switch keeps a wide gap from the bar, so a tap meant
     *   for the bar or the modes does not land on it;
     * - cognitive load and progressive disclosure: one mark on the bar, one short line per mode; the
     *   numbers are in Help;
     * - similarity: the modes are drawn like the underclock levels, words and no numbers;
     * - serial position and uniform connection: from the most careful to the one that waits longest,
     *   the same way the mark moves on the bar;
     * - default effect: "Normal" is set on install.
     */
    private LinearLayout memoryBlock() {
        LinearLayout box = column();
        box.addView(block(memoryTitle, memorySwitch, memoryStatus, null));
        box.addView(memoryControls(), margin(mode == WIDE ? 12 : 14));
        noClip(box);
        return box;
    }

    /**
     * Memory's options: the bar with its numbers, the three modes and one short line about the chosen
     * one. The numbers go under the bar, used and total on the left and what is left on the right,
     * on every screen.
     */
    private LinearLayout memoryControls() {
        boolean narrow = mode == TWO_ZONES;
        boolean wide = mode == WIDE;
        LinearLayout box = column();
        // The empty part a little lighter than the card, so the end of the bar shows; the reserve
        // after the mark in the same purple as the mark, one colour.
        memoryBar = new MemoryBarView(this, BAR_TRACK, DIM_2, ACCENT, BAR_RESERVE);
        memoryBar.setContentDescription(getString(R.string.wd_bar_description));
        memoryNumbers = text("", 12, DIM, FACE_CONDENSED);
        memoryLeft = text("", 12, TEXT, FACE_CONDENSED_BOLD);
        box.addView(memoryBar);
        LinearLayout numbersRow = row();
        numbersRow.setGravity(Gravity.CENTER_VERTICAL);
        numbersRow.addView(memoryNumbers, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        numbersRow.addView(memoryLeft, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(numbersRow, margin(4));
        LinearLayout track = row();
        track.setBackground(shape(TRACK, 14));
        int tp = narrow ? 2 : 3;
        track.setPadding(dp(tp), dp(tp), dp(tp), dp(tp));
        for (int i = 0; i < Watchdog.MODES.length; i++) {
            final String m = Watchdog.MODES[i];
            // On the bottom screen each mode has about 59 dp: the narrow face, and two lines if a
            // name needs them (the Spanish name of the no-limit mode was cut to its first word).
            TextView b = text(Watchdog.modeName(this, m), narrow ? 13 : 13.5f, TEXT_2, narrow ? FACE_CONDENSED : FACE_BOLD);
            b.setGravity(Gravity.CENTER);
            // The same shape as the sound options, a size smaller: those are
            // about twice as wide as tall, and these are narrower, so they are lower.
            b.setMinHeight(dp(narrow ? 30 : wide ? 36 : 40));
            b.setMaxLines(2);
            b.setLineSpacing(0f, 0.95f);
            b.setPadding(dp(2), dp(2), dp(2), dp(2));
            b.setFocusable(true);
            b.setClickable(true);
            b.setId(View.generateViewId());
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onModeTap(m);
                }
            });
            modeButtons[i] = b;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) {
                p.leftMargin = dp(narrow ? 3 : 4);
            }
            track.addView(b, p);
        }
        box.addView(track, margin(wide ? 10 : narrow ? 12 : 14));
        modeSentence = text("", narrow ? 12 : 12.5f, DIM, null);
        modeSentence.setLineSpacing(0f, 1.18f);
        box.addView(modeSentence, margin(6));
        noClip(box);
        return box;
    }

    /** A mode tapped: only "No limit" asks first, because the console may stall before its close. */
    private void onModeTap(final String picked) {
        if (last != null && !last.pserver) {
            return;
        }
        if (SystemClock.uptimeMillis() < Math.max(modeBusyUntil, memoryBusyUntil)) {
            // The last mode or the Memory switch is still being applied.
            return;
        }
        if (picked.equals(Engine.wdMode(this))) {
            return;
        }
        if (Watchdog.NOLIMIT.equals(picked)) {
            final AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Watchdog.modeName(this, picked))
                    .setMessage(R.string.wd_nolimit_confirm)
                    .setPositiveButton(R.string.wd_nolimit_yes, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            chooseMode(picked);
                        }
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            // The accept button waits 5 seconds, counting down, so the warning gets read. Cancel
            // works at once.
            final TextView yes = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            final String label = getString(R.string.wd_nolimit_yes);
            if (yes != null) {
                yes.setEnabled(false);
                final int[] left = {5};
                yes.setText(label + " (" + left[0] + ")");
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!dialog.isShowing()) {
                            return;
                        }
                        left[0]--;
                        if (left[0] > 0) {
                            yes.setText(label + " (" + left[0] + ")");
                            h.postDelayed(this, 1000);
                        } else {
                            yes.setText(label);
                            yes.setEnabled(true);
                        }
                    }
                }, 1000);
            }
            return;
        }
        chooseMode(picked);
    }

    private void chooseMode(final String picked) {
        Engine.chooseWdMode(this, picked);
        boolean running = last != null && last.memory;
        if (running) {
            modeBusyUntil = SystemClock.uptimeMillis() + 4000;
            lockControls();
            status(modeSentence, "", getString(R.string.wd_switching, Watchdog.modeName(this, picked)), DIM, DIM);
            visible(modeSentence, true, View.GONE);
        }
        render();
        inBackground(new Runnable() {
            @Override
            public void run() {
                Engine.applyWdMode(MainActivity.this);
            }
        });
    }

    /**
     * The bar, its numbers, the modes and the sentence. The memory is read here, without root, and
     * only while this screen is open. The mode is filled when the watchdog runs with it, outlined
     * when it is chosen but not running (Memory off).
     */
    private void renderMemory(Engine.State e, long now) {
        if (memoryBar == null) {
            return;
        }
        String chosen = Engine.wdMode(this);
        boolean applied = e.memory && e.wdAlive;
        for (int i = 0; i < modeButtons.length; i++) {
            boolean match = Watchdog.MODES[i].equals(chosen);
            background(modeButtons[i], match, applied, 10);
            color(modeButtons[i], match && applied ? BLACK : match ? TEXT : TEXT_2);
            modeButtons[i].setAlpha(e.pserver ? 1f : 0.5f);
        }
        Watchdog.Mem m = Watchdog.readMem();
        if (m.ok) {
            long cap = m.capacityKb();
            long top = cap;
            // One mark: where the chosen mode starts closing (in the 1-GB mode, prudent, the 1 GB line; the
            // 512 line under it is in Help). Two lines were one too many.
            long[] marks = {top - Watchdog.closeLine(chosen)};
            memoryBar.set(cap, m.usedKb(), marks);
            putText(memoryNumbers, getString(R.string.wd_bar_numbers, Watchdog.gb(this, m.usedKb()), Watchdog.gb(this, cap)), DIM);
            String left = "";
            if (e.memory && e.wdAlive && e.wdMarginKb >= 0) {
                // What is left before the chosen mode closes something: the notification's number.
                left = getString(R.string.wd_bar_margin,
                        Watchdog.size(this, Math.max(0, e.wdMarginKb - Watchdog.closeLine(chosen))));
            }
            putText(memoryLeft, left, TEXT);
            visible(memoryLeft, !left.isEmpty(), View.GONE);
        }
        if (now < modeBusyUntil) {
            return;
        }
        // One short line per mode; the one of "No limit" is a
        // warning, in amber. The line also carries a fault, or the test door's mark.
        boolean noLimit = Watchdog.NOLIMIT.equals(chosen);
        String sentence = Watchdog.modeSentence(this, chosen);
        int tone = noLimit ? AMBER : DIM;
        if (e.memory && !e.wdAlive && now >= memoryBusyUntil + 15000) {
            // Memory is on and no watchdog gave a sign of life: the check of every minute starts it
            // again.
            sentence = getString(R.string.wd_not_running);
            tone = AMBER;
        } else if (applied && !e.wdProtectOk) {
            sentence = (sentence.isEmpty() ? "" : sentence + " ") + getString(R.string.wd_protect_incomplete);
            tone = AMBER;
        }
        if (e.wdDry) {
            sentence = (sentence.isEmpty() ? "" : sentence + " ") + getString(R.string.wd_dry_mark);
        }
        status(modeSentence, "", sentence, tone, tone);
        visible(modeSentence, !sentence.isEmpty(), View.GONE);
    }

    /** A tool on the top screen: name and switch on the left, its options on the right. */
    private LinearLayout toolRow(TextView name, SwitchView switchView, TextView status, View controls) {
        LinearLayout f = row();
        f.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout leftSide = column();
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(switchView);
        header.addView(name);
        leftSide.addView(header);
        LinearLayout.LayoutParams pe = margin(0);
        pe.topMargin = -dp(3);
        leftSide.addView(status, pe);
        // The switch row already has room above it; the status sentence, below, does not.
        frame(leftSide, header, 8, 2, 6);
        noClip(f);
        f.addView(leftSide, new LinearLayout.LayoutParams(dp(190), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams pc = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pc.leftMargin = dp(16);
        f.addView(controls, pc);
        return f;
    }

    /** The two tools, one under the other, for the bottom screen and for the rotated console. */
    /** The two tools one under the other, in their cards: for the rotated console. */
    private void addTools(LinearLayout target) {
        target.addView(underclockCard(), margin(6));
        target.addView(soundCard(), margin(8));
    }

    /** Underclock in its card: name, switch and sentence, and the levels as a table. */
    private LinearLayout underclockCard() {
        LinearLayout ucRow = row();
        ucRow.setGravity(Gravity.CENTER_VERTICAL);
        ucRow.addView(underclockTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ucRow.addView(underclockSwitch);
        LinearLayout ucGroup = column();
        ucGroup.addView(ucRow);
        LinearLayout.LayoutParams pe = margin(0);
        pe.topMargin = -dp(3);
        ucGroup.addView(underclockStatus, pe);
        frame(ucGroup, ucRow, 8, 2, 7);
        LinearLayout uc = column();
        uc.addView(ucGroup);
        uc.addView(levelTable(), margin(mode == TWO_ZONES ? 4 : 8));
        return card(uc);
    }

    /** Sound in its card: name, switch and sentence, and the profiles with the extra volume. */
    private LinearLayout soundCard() {
        LinearLayout soundRow = row();
        soundRow.setGravity(Gravity.CENTER_VERTICAL);
        soundRow.addView(soundTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        soundRow.addView(soundSwitch);
        LinearLayout soundGroup = column();
        soundGroup.addView(soundRow);
        LinearLayout.LayoutParams ps = margin(0);
        ps.topMargin = -dp(3);
        soundGroup.addView(soundStatus, ps);
        frame(soundGroup, soundRow, 8, 2, 7);
        LinearLayout sound = column();
        sound.addView(soundGroup);
        // The bottom screen has to fit without scrolling: compact there.
        boolean tight = mode == TWO_ZONES;
        sound.addView(soundControls(false, tight ? 40 : 44, 13), margin(tight ? 6 : 10));
        return card(sound);
    }

    /**
     * A function's card: a rounded, very dark grey region around everything that belongs to it
     * (common region). The gamepad focus is its edge: the card takes the state of what it holds, so
     * the ring shows while the D-pad is on anything inside it, with nothing repainted by hand.
     */
    private LinearLayout card(View content) {
        LinearLayout c = column();
        c.setBackground(new CardBackground(CARD, FOCUS, ACCENT, dp(16), dp(2)));
        // Padding after the background (a background can override it).
        if (mode == TWO_ZONES) {
            c.setPadding(dp(8), dp(5), dp(8), dp(7));
        } else if (mode == WIDE) {
            c.setPadding(dp(14), dp(8), dp(14), dp(8));
        } else {
            c.setPadding(dp(12), dp(10), dp(12), dp(12));
        }
        c.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        statesFromChildren(c);
        return c;
    }

    /** Every group inside a card passes its children's states up, so the card knows about the focus. */
    private static void statesFromChildren(View v) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            g.setAddStatesFromChildren(true);
            for (int i = 0; i < g.getChildCount(); i++) {
                statesFromChildren(g.getChildAt(i));
            }
        }
    }

    /** Underclock levels on a single track: one tap picks one. The pencil opens the manual level. */
    private LinearLayout levelSegments() {
        LinearLayout track = row();
        track.setBackground(shape(TRACK, 14));
        track.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < Engine.LEVELS.length; i++) {
            final String level = Engine.LEVELS[i];
            LinearLayout s = column();
            s.setGravity(Gravity.CENTER);
            s.setMinimumHeight(dp(48));
            s.setFocusable(true);
            s.setClickable(true);
            levelNames[i] = text(Engine.levelName(this, level), 13.5f, TEXT_2, FACE_BOLD);
            levelNames[i].setGravity(Gravity.CENTER);
            levelValues[i] = new TextView[] {text("", 11.5f, DIM, FACE_CONDENSED)};
            levelValues[i][0].setGravity(Gravity.CENTER);
            s.addView(levelNames[i]);
            s.addView(levelValues[i][0]);
            s.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onLevelTap(level);
                }
            });
            levelButtons[i] = s;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) {
                p.leftMargin = dp(4);
            }
            track.addView(s, p);
        }
        notSet = null;
        manualValues = null;
        editButton = pencil(18, 11);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT);
        pl.leftMargin = dp(4);
        track.addView(editButton, pl);
        return track;
    }

    /** The same levels as a table: one row per level and one column per core group. */
    private LinearLayout levelTable() {
        LinearLayout table = column();
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), 0, 0, 0);
        header.addView(text(getString(R.string.cap_header), 11, DIM_2, FACE_CONDENSED),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        for (int c : COLUMNS) {
            TextView t = text(getString(c), 11, DIM_2, FACE_CONDENSED);
            t.setGravity(Gravity.CENTER);
            header.addView(t, new LinearLayout.LayoutParams(dp(50), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        header.addView(new Space(this), new LinearLayout.LayoutParams(dp(34), 0));
        table.addView(header);

        // Top to bottom: from the one that limits least to the one that limits most, and the manual
        // one last. That way the caps go down as you go down the table and the deepest one sits
        // right above the manual one.
        int fixedCount = Engine.LEVELS.length - 1;
        for (int slot = 0; slot < Engine.LEVELS.length; slot++) {
            final int i = slot < fixedCount ? fixedCount - 1 - slot : slot;
            final String level = Engine.LEVELS[i];
            boolean manual = Engine.MANUAL.equals(level);
            LinearLayout button = row();
            button.setGravity(Gravity.CENTER_VERTICAL);
            button.setPadding(dp(12), 0, 0, 0);
            button.setMinimumHeight(dp(mode == TWO_ZONES ? 34 : 36));
            button.setFocusable(true);
            button.setClickable(true);
            levelNames[i] = text(Engine.levelName(this, level), 13.5f, TEXT_2, FACE_BOLD);
            button.addView(levelNames[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout trio = row();
            levelValues[i] = new TextView[3];
            for (int k = 0; k < 3; k++) {
                levelValues[i][k] = text("", 13, DIM, FACE_CONDENSED);
                levelValues[i][k].setGravity(Gravity.CENTER);
                trio.addView(levelValues[i][k], new LinearLayout.LayoutParams(dp(50), ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            FrameLayout values = new FrameLayout(this);
            values.addView(trio, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
            if (manual) {
                notSet = text(getString(R.string.level_not_set), 13, DIM, FACE_CONDENSED);
                notSet.setGravity(Gravity.CENTER);
                notSet.setVisibility(View.INVISIBLE);
                values.addView(notSet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
                manualValues = trio;
            }
            button.addView(values, new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onLevelTap(level);
                }
            });
            levelButtons[i] = button;

            LinearLayout row = row();
            row.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (manual) {
                editButton = pencil(17, 9);
                row.addView(editButton, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                row.addView(new Space(this), new LinearLayout.LayoutParams(dp(34), 0));
            }
            table.addView(row, margin(2));
        }
        return table;
    }

    private View pencil(float sideDp, int radiusDp) {
        IconView v = new IconView(this, IconView.PENCIL, sideDp, DIM);
        v.setFocusable(true);
        v.setClickable(true);
        v.setContentDescription(getString(R.string.edit_manual));
        background(v, false, false, radiusDp);
        return v;
    }

    /** Sound profile (one of two) and the extra volume (added or not). */
    private LinearLayout soundControls(boolean withDetail, int heightDp, int trackRadiusDp) {
        LinearLayout f = row();
        LinearLayout profiles = row();
        profiles.setBackground(shape(TRACK, trackRadiusDp));
        profiles.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < Sound.LEVELS.length; i++) {
            final String level = Sound.LEVELS[i];
            LinearLayout s = column();
            s.setGravity(Gravity.CENTER);
            s.setMinimumHeight(dp(heightDp));
            s.setFocusable(true);
            s.setClickable(true);
            soundNames[i] = text(Sound.levelName(this, level), 13.5f, TEXT_2, FACE_BOLD);
            soundNames[i].setGravity(Gravity.CENTER);
            s.addView(soundNames[i]);
            soundDetails[i] = null;
            if (withDetail && i < SOUND_DETAILS.length) {
                soundDetails[i] = text(getString(SOUND_DETAILS[i]), 11.5f, DIM, FACE_CONDENSED);
                soundDetails[i].setGravity(Gravity.CENTER);
                s.addView(soundDetails[i]);
            }
            s.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onSoundTap(level);
                }
            });
            soundButtons[i] = s;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) {
                p.leftMargin = dp(4);
            }
            profiles.addView(s, p);
        }

        final int extra = Sound.BOOSTS[Sound.BOOSTS.length - 1];
        LinearLayout volume = row();
        volume.setBackground(shape(TRACK, trackRadiusDp));
        volume.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout s = column();
        s.setGravity(Gravity.CENTER);
        s.setMinimumHeight(dp(heightDp));
        s.setFocusable(true);
        s.setClickable(true);
        boostName = text("+" + extra + " dB", 13.5f, TEXT_2, FACE_BOLD);
        boostName.setGravity(Gravity.CENTER);
        s.addView(boostName);
        boostDetail = null;
        if (withDetail) {
            boostDetail = text(getString(R.string.boost_detail), 11.5f, DIM, FACE_CONDENSED);
            boostDetail.setGravity(Gravity.CENTER);
            s.addView(boostDetail);
        }
        s.setContentDescription(getString(R.string.boost_description, extra));
        s.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBoostTap(Sound.boost(MainActivity.this) > 0 ? 0 : extra);
            }
        });
        boostButton = s;
        volume.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        f.addView(profiles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        LinearLayout.LayoutParams pv = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pv.leftMargin = dp(8);
        f.addView(volume, pv);
        return f;
    }

    /** The last line of the screen: the warning to keep in mind. */
    private LinearLayout footer(Compat c, float sp) {
        LinearLayout f = row();
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.addView(new IconView(this, IconView.WARNING, 12, DIM), new LinearLayout.LayoutParams(dp(12), dp(14)));
        TextView t = text(getString(R.string.footer, c.firmware), sp, DIM, FACE_CONDENSED);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = dp(6);
        f.addView(t, p);
        return f;
    }

    private void refresh() {
        inBackground(new Runnable() {
            @Override
            public void run() {
                Sound.sync(MainActivity.this);
                Engine.requestStatus(MainActivity.this);
            }
        });
        Engine.updateService(this);
        h.removeCallbacks(cycle);
        h.post(cycle);
    }

    private void onToggle(final String which, final boolean turnOn) {
        if (rendering) {
            return;
        }
        // Turning retention off waits for the watcher to stop; the rest takes a couple of seconds.
        long holdMs = 5000;
        if (which.equals(Engine.RETENTION) && !turnOn) {
            holdMs = 12000;
        } else if (which.equals(Engine.UNDERCLOCK)) {
            holdMs = 4000;
        } else if (which.equals(Engine.SOUND)) {
            holdMs = SOUND_HOLD_MS;
        }
        setBusy(which, SystemClock.uptimeMillis() + holdMs);
        if (which.equals(Engine.UNDERCLOCK)) {
            // The levels follow the switch at once. Before, they waited for the console's answer,
            // and a level picked in those seconds was saved but not applied.
            underclockOn = turnOn;
            renderLevels();
        }
        status(statusOf(which), getString(turnOn ? R.string.state_turning_on : R.string.state_turning_off), "", DIM, DIM);
        inBackground(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Engine.toggle(MainActivity.this, which, turnOn);
                if (turnOn && which.equals(Engine.SOUND) && !Sound.busy().isEmpty()) {
                    soundRefusedUntil = SystemClock.uptimeMillis() + 8000;
                }
                if (!ok) {
                    h.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!inMain) {
                                return;
                            }
                            setBusy(which, 0);
                            render();
                            status(statusOf(which), getString(R.string.state_rejected), getString(R.string.state_unchanged), AMBER, AMBER);
                        }
                    });
                }
            }
        });
    }

    private TextView statusOf(String which) {
        if (which.equals(Engine.MEMORY)) {
            return memoryStatus;
        }
        if (which.equals(Engine.SOUND)) {
            return soundStatus;
        }
        return which.equals(Engine.RETENTION) ? retentionStatus : underclockStatus;
    }

    private void setBusy(String which, long until) {
        if (which.equals(Engine.MEMORY)) {
            memoryBusyUntil = until;
        } else if (which.equals(Engine.RETENTION)) {
            retentionBusyUntil = until;
        } else if (which.equals(Engine.SOUND)) {
            soundBusyUntil = until;
        } else {
            underclockBusyUntil = until;
        }
        lockControls();
    }

    /**
     * While a change is still being applied, its card ignores taps: the switch and its options (a
     * wait before touching again, so nothing bad happens). Memory and its modes
     * share one lock, because both start or stop the watchdog.
     */
    private void lockControls() {
        if (memorySwitch == null) {
            return;
        }
        memorySwitch.lockUntil(Math.max(memoryBusyUntil, modeBusyUntil));
        retentionSwitch.lockUntil(retentionBusyUntil);
        underclockSwitch.lockUntil(underclockBusyUntil);
        soundSwitch.lockUntil(Math.max(soundBusyUntil, soundOptionsUntil));
    }

    /** True while the sound card is applying a change. */
    private boolean soundLocked() {
        return SystemClock.uptimeMillis() < Math.max(soundBusyUntil, soundOptionsUntil);
    }

    /** Picks the sound profile. If sound is on, applies it right away. */
    private void onSoundTap(final String level) {
        if (level.equals(Sound.level(this)) || soundLocked()) {
            return;
        }
        soundOptionsUntil = SystemClock.uptimeMillis() + SOUND_HOLD_MS;
        lockControls();
        inBackground(new Runnable() {
            @Override
            public void run() {
                Sound.setLevel(MainActivity.this, level);
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        render();
                    }
                });
            }
        });
    }

    /** Adds or removes the extra volume. If sound is on, applies it right away. */
    private void onBoostTap(final int db) {
        if (db == Sound.boost(this) || soundLocked()) {
            return;
        }
        soundOptionsUntil = SystemClock.uptimeMillis() + SOUND_HOLD_MS;
        lockControls();
        inBackground(new Runnable() {
            @Override
            public void run() {
                Sound.setBoost(MainActivity.this, db);
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        render();
                    }
                });
            }
        });
    }

    private void renderSound() {
        if (!levelsReady) {
            return;
        }
        String chosen = Sound.level(this);
        boolean switchedOn = last != null && last.sound != Sound.OFF;
        int radius = mode == WIDE ? 11 : 10;
        for (int i = 0; i < soundButtons.length; i++) {
            boolean match = Sound.LEVELS[i].equals(chosen);
            background(soundButtons[i], match, switchedOn, radius);
            color(soundNames[i], match && switchedOn ? BLACK : match ? TEXT : TEXT_2);
            if (soundDetails[i] != null) {
                color(soundDetails[i], match && switchedOn ? BLACK : DIM);
            }
        }
        boolean extra = Sound.boost(this) > 0;
        background(boostButton, extra, switchedOn, radius);
        color(boostName, extra && switchedOn ? BLACK : extra ? TEXT : TEXT_2);
        if (boostDetail != null) {
            color(boostDetail, extra && switchedOn ? BLACK : DIM);
        }
    }

    /** Picks that level. If the underclock is on, applies it right away. */
    private void onLevelTap(String picked) {
        if (last != null && !last.pserver) {
            return;
        }
        if (SystemClock.uptimeMillis() < underclockBusyUntil) {
            // The switch or the last level is still being applied.
            return;
        }
        if (Engine.MANUAL.equals(picked) && Engine.manualCaps(this) == null) {
            // There is no manual level yet: it has to be chosen first.
            openEditor();
            return;
        }
        if (!picked.equals(Engine.level(this))) {
            chooseLevel(picked);
        }
    }

    /** Marks the chosen level: filled if it is applied, outline only if the underclock is off. */
    private void renderLevels() {
        if (!levelsReady) {
            return;
        }
        String chosen = Engine.level(this);
        boolean pserver = last == null || last.pserver;
        int radius = mode == WIDE ? 11 : 9;
        for (int i = 0; i < Engine.LEVELS.length; i++) {
            String n = Engine.LEVELS[i];
            boolean manual = Engine.MANUAL.equals(n);
            int[] t = null;
            if (manual) {
                t = Engine.manualCaps(this);
            } else if (last != null) {
                t = last.ucLevels.get(n);
            }
            boolean match = n.equals(chosen);
            boolean inUse = match && underclockOn;
            int valueColor = inUse ? BLACK : DIM;
            color(levelNames[i], inUse ? BLACK : match ? TEXT : TEXT_2);
            if (levelValues[i].length == 1) {
                putText(levelValues[i][0], t != null && t.length == 3 ? threeNumbers(t)
                        : manual ? getString(R.string.level_not_set) : "…", valueColor);
            } else {
                boolean known = t != null && t.length == 3;
                for (int k = 0; k < 3; k++) {
                    putText(levelValues[i][k], known ? number(t[k]) : k == 1 && !manual ? "…" : "", valueColor);
                }
                if (manual && notSet != null) {
                    visible(notSet, !known, View.INVISIBLE);
                    visible(manualValues, known, View.INVISIBLE);
                    color(notSet, valueColor);
                }
            }
            background(levelButtons[i], match, underclockOn, radius);
            levelButtons[i].setAlpha(pserver ? 1f : 0.5f);
        }
    }

    private void chooseLevel(String picked) {
        final boolean active = underclockOn;
        Engine.setLevel(this, picked);
        if (active) {
            underclockBusyUntil = SystemClock.uptimeMillis() + 4000;
            lockControls();
            status(underclockStatus, getString(R.string.underclock_switching, Engine.levelName(this, picked)), "", DIM, DIM);
            renderLevels();
        } else {
            render();
        }
        inBackground(new Runnable() {
            @Override
            public void run() {
                Engine.applyLevel(MainActivity.this, active);
            }
        });
    }

    /**
     * Refreshes the screen. It is called every 2 seconds and almost never changes anything, so each
     * piece is touched only if its value is different: rewriting the same text or moving a switch
     * to where it already is forces Android to redraw, and the idle screen has to draw zero frames.
     */
    private void render() {
        if (!inMain) {
            return;
        }
        Engine.State e = Engine.readState(this);
        last = e;
        long now = SystemClock.uptimeMillis();
        boolean brief = mode == WIDE;
        // A screen built again (back from Help) has new switches: they get the locks too.
        lockControls();
        rendering = true;
        String on = getString(R.string.state_on);
        String off = getString(R.string.state_off);
        String unsupported = getString(R.string.state_unsupported);
        String failed = getString(R.string.state_failed);
        String checking = getString(R.string.state_checking);

        if (now >= memoryBusyUntil) {
            memorySwitch.snapTo(e.memory);
            color(memoryTitle, e.memory ? TEXT : TEXT_2);
            if (!e.hasData) {
                status(memoryStatus, checking, "", DIM, DIM);
            } else if (e.memory) {
                // On the top screen the sentence stays (there is room); on the others the word
                // alone, and the line under the modes says what the watchdog will do.
                status(memoryStatus, on, mode == WIDE ? getString(R.string.memory_on) : "", TEXT, DIM);
            } else if (!e.unsupportedMemory.isEmpty()) {
                status(memoryStatus, unsupported, Engine.reason(this, e.unsupportedMemory) + ".", AMBER, AMBER);
            } else if (Engine.remembered(this, Engine.MEMORY) && !e.memoryError.isEmpty()) {
                status(memoryStatus, failed, Engine.reason(this, e.memoryError) + ".", AMBER, AMBER);
            } else {
                status(memoryStatus, off, getString(R.string.memory_off), TEXT_2, DIM);
            }
        }

        if (now >= retentionBusyUntil) {
            retentionSwitch.snapTo(e.retention);
            color(retentionTitle, e.retention ? TEXT : TEXT_2);
            boolean hasApps = e.retention && !e.protectedApps.isEmpty();
            if (hasApps) {
                status(retentionStatus, on, getString(R.string.retention_protecting), TEXT, DIM);
            } else if (e.retention) {
                status(retentionStatus, on, getString(R.string.retention_no_apps), TEXT, DIM);
            } else if (!e.unsupportedRetention.isEmpty()) {
                status(retentionStatus, unsupported, Engine.reason(this, e.unsupportedRetention) + ".", AMBER, AMBER);
            } else {
                status(retentionStatus, off, getString(R.string.retention_off), TEXT_2, DIM);
            }
            renderChips(hasApps ? e : null);
        }

        if (now >= underclockBusyUntil) {
            underclockOn = e.underclock;
            underclockSwitch.snapTo(e.underclock);
            color(underclockTitle, e.underclock ? TEXT : TEXT_2);
            boolean wanted = Engine.remembered(this, Engine.UNDERCLOCK);
            if (!e.hasData) {
                status(underclockStatus, checking, "", DIM, DIM);
            } else if (e.underclock) {
                if (brief) {
                    status(underclockStatus, "", Engine.ghz(this, e.ucCaps), DIM, DIM);
                } else {
                    status(underclockStatus, on, getString(R.string.underclock_on, Engine.ghz(this, e.ucCaps)), TEXT, DIM);
                }
            } else if (!e.unsupportedUnderclock.isEmpty()) {
                status(underclockStatus, unsupported, Engine.reason(this, e.unsupportedUnderclock) + ".", AMBER, AMBER);
            } else if (e.ucBusy) {
                int tone = wanted ? AMBER : DIM;
                if (brief) {
                    status(underclockStatus, "", getString(R.string.underclock_busy_short), tone, tone);
                } else {
                    status(underclockStatus, off, getString(R.string.underclock_busy),
                            wanted ? AMBER : TEXT_2, tone);
                }
                if (wanted) {
                    // It could not be turned on: the switch stays really off, also across a reboot.
                    Engine.remember(this, Engine.UNDERCLOCK, false);
                }
            } else if (wanted && !e.ucError.isEmpty()) {
                status(underclockStatus, failed, Engine.reason(this, e.ucError) + ".", AMBER, AMBER);
            } else if (brief) {
                status(underclockStatus, "", getString(R.string.state_off_short), DIM, DIM);
            } else {
                status(underclockStatus, off, getString(R.string.underclock_off), TEXT_2, DIM);
            }
        }

        if (now >= soundBusyUntil) {
            soundSwitch.snapTo(e.sound != Sound.OFF);
            color(soundTitle, e.sound != Sound.OFF ? TEXT : TEXT_2);
            String profile = Sound.profileLabel(this);
            if (e.sound == Sound.ACTIVE) {
                if (brief) {
                    status(soundStatus, "", profile, DIM, DIM);
                } else {
                    status(soundStatus, on, getString(R.string.sound_on, profile), TEXT, DIM);
                }
            } else if (e.sound == Sound.PAUSED) {
                if (brief) {
                    status(soundStatus, "", getString(R.string.sound_paused_short), DIM, DIM);
                } else {
                    status(soundStatus, getString(R.string.state_paused), getString(R.string.sound_paused), TEXT, DIM);
                }
            } else if (!e.unsupportedSound.isEmpty()) {
                status(soundStatus, unsupported, Engine.reason(this, e.unsupportedSound) + ".", AMBER, AMBER);
            } else if (!e.soundBusy.isEmpty()) {
                String who = Sound.OTHER_APP.equals(e.soundBusy) ? ""
                        : " (" + (Sound.UNNAMED.equals(e.soundBusy) ? getString(R.string.sound_unnamed_effect) : e.soundBusy) + ")";
                int tone = now < soundRefusedUntil ? AMBER : DIM;
                if (brief) {
                    status(soundStatus, "", getString(R.string.sound_busy_short, who), tone, tone);
                } else {
                    status(soundStatus, off, getString(R.string.sound_busy, who),
                            now < soundRefusedUntil ? AMBER : TEXT_2, tone);
                }
            } else if (!e.soundError.isEmpty()) {
                status(soundStatus, failed, Engine.reason(this, e.soundError) + ".", AMBER, AMBER);
            } else if (brief) {
                status(soundStatus, "", getString(R.string.state_off_short), DIM, DIM);
            } else {
                status(soundStatus, off, getString(R.string.sound_off), TEXT_2, DIM);
            }
        }

        renderMemory(e, now);
        renderLevels();
        renderSound();
        rendering = false;

        visible(pserverWarning, !e.pserver, View.GONE);
        // Turning off is always possible. Turning on, only if the function is supported on this
        // console.
        memorySwitch.setEnabled(e.pserver && (e.memory || e.unsupportedMemory.isEmpty()));
        retentionSwitch.setEnabled(e.pserver && (e.retention || e.unsupportedRetention.isEmpty()));
        underclockSwitch.setEnabled(e.pserver && (e.underclock || e.unsupportedUnderclock.isEmpty()));
        soundSwitch.setEnabled(e.sound != Sound.OFF || e.unsupportedSound.isEmpty());
        boolean editable = e.pserver && hasSteps(e);
        if (editButton.isEnabled() != editable) {
            editButton.setEnabled(editable);
            editButton.setAlpha(editable ? 1f : 0.4f);
        }
    }

    /** One chip per protected app. They are rebuilt only when the list changes. */
    private void renderChips(Engine.State e) {
        if (e == null) {
            if (!appChipsShown.isEmpty()) {
                appChipsShown = "";
                appChips.removeAllViews();
            }
            visible(appChips, false, View.GONE);
            return;
        }
        String key = e.protectedApps.toString();
        if (!key.equals(appChipsShown)) {
            appChipsShown = key;
            appChips.removeAllViews();
            boolean large = mode != COLUMN;
            float sp = mode == WIDE ? 14 : mode == TWO_ZONES ? 13.5f : 12.5f;
            for (String pkg : e.protectedApps) {
                TextView t = text(Engine.appNames(this, Collections.singletonList(pkg)), sp, TEXT, FACE_BOLD);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setMinHeight(dp(large ? 28 : 24));
                t.setPadding(dp(large ? 12 : 10), 0, dp(large ? 12 : 10), 0);
                // A single line, without setSingleLine: that method wipes the minimum height just
                // set.
                t.setMaxLines(1);
                GradientDrawable border = shape(0, large ? 14 : 12);
                border.setStroke(dp(1.5f), ACCENT);
                t.setBackground(border);
                appChips.addView(t, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        visible(appChips, true, View.GONE);
    }

    private void backToMain() {
        inEditor = false;
        inHelp = false;
        inReport = false;
        showMain(Compat.check());
        refresh();
    }

    // ------------------------------------------------------------ 4. manual underclock level

    private static boolean hasSteps(Engine.State e) {
        return e != null && e.ucSteps[0] != null && e.ucSteps[1] != null && e.ucSteps[2] != null;
    }

    private void openEditor() {
        Engine.State e = last != null ? last : Engine.readState(this);
        if (!hasSteps(e)) {
            status(underclockStatus, getString(R.string.underclock_no_data), getString(R.string.underclock_wait), AMBER, AMBER);
            return;
        }
        setContentView(manualScreen(e));
    }

    /**
     * Manual level: one cap per core group. Only the steps sent by the console are offered, already
     * cut at the bottom at the minimum AYN uses. The script that applies them checks them again, so
     * no dangerous value can be set from here.
     */
    private View manualScreen(final Engine.State e) {
        inMain = false;
        inEditor = true;
        inHelp = false;
        levelsReady = false;
        h.removeCallbacks(cycle);
        boolean wide = widthDp() >= 700;
        LinearLayout column = column();
        column.addView(text(getString(R.string.manual_title), 20, TEXT, FACE_BOLD));
        column.addView(paragraph(getString(R.string.manual_intro), DIM), margin(4));

        int[] base = Engine.manualCaps(this);
        if (base == null) {
            base = Engine.capsOf(this, e, Engine.level(this));
        }
        final int[] chosen = new int[3];
        for (int g = 0; g < 3; g++) {
            final int group = g;
            final int[] steps = e.ucSteps[g];
            chosen[g] = position(steps, base == null ? 0 : base[g]);

            final TextView title = text("", 13, TEXT_2, FACE_MEDIUM);
            column.addView(divider(g == 0 ? 12 : 10));
            column.addView(title, margin(8));
            final TextView[] stepChips = new TextView[steps.length];
            final Runnable show = new Runnable() {
                @Override
                public void run() {
                    title.setText(getString(R.string.manual_group, getString(GROUPS[group]), number(steps[chosen[group]])));
                    for (int i = 0; i < stepChips.length; i++) {
                        boolean match = i == chosen[group];
                        background(stepChips[i], match, true, 9);
                        color(stepChips[i], match ? BLACK : TEXT_2);
                    }
                }
            };
            for (int i = 0; i < steps.length; i++) {
                final int step = i;
                stepChips[i] = text(number(steps[i]), 13, TEXT_2, FACE_CONDENSED);
                stepChips[i].setGravity(Gravity.CENTER);
                stepChips[i].setMinHeight(dp(38));
                stepChips[i].setFocusable(true);
                stepChips[i].setClickable(true);
                stepChips[i].setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        chosen[group] = step;
                        show.run();
                    }
                });
            }
            LinearLayout track = grid(stepChips, wide ? 12 : 6, 4);
            track.setBackground(shape(TRACK, 12));
            track.setPadding(dp(3), dp(3), dp(3), dp(3));
            column.addView(track, margin(6));
            show.run();
        }

        TextView save = filledButton(getString(R.string.manual_save));
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int[] t = new int[3];
                for (int g = 0; g < 3; g++) {
                    t[g] = e.ucSteps[g][chosen[g]];
                }
                Engine.setManual(MainActivity.this, t);
                backToMain();
                chooseLevel(Engine.MANUAL);
            }
        });
        TextView cancel = outlineButton(getString(R.string.cancel), 14, 44, 12);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                backToMain();
            }
        });
        column.addView(grid(new View[] {save, cancel}, 2, 10), margin(14));
        focusLater(save);
        return wrap(column, 820);
    }

    /** Position of a value in the list of steps: the same one, or the first that is not lower. */
    private static int position(int[] steps, int value) {
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] >= value) {
                return i;
            }
        }
        return steps.length - 1;
    }

    // ------------------------------------------------------------ 5. help

    private void openHelp() {
        setContentView(helpScreen());
    }

    /**
     * What each switch does and what it changes on the console, in detail. This is where what does
     * not fit on the main screen goes.
     */
    private View helpScreen() {
        inMain = false;
        inEditor = false;
        inHelp = true;
        inReport = false;
        levelsReady = false;
        h.removeCallbacks(cycle);
        Compat c = Compat.check();
        LinearLayout column = column();

        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text(getString(R.string.help), 20, TEXT, FACE_BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView back = outlineButton(getString(R.string.back), 13, 32, 16);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                backToMain();
            }
        });
        header.addView(back);
        column.addView(header);
        column.addView(paragraph(getString(R.string.help_intro), DIM), margin(2));

        // Level and profile names come from where they are defined, so the help does not go stale.
        String deep = Engine.levelName(this, Engine.LEVELS[0]);
        String moderate = Engine.levelName(this, Engine.LEVELS[1]);
        String relaxed = Engine.levelName(this, Engine.LEVELS[2]);
        String manual = Engine.levelName(this, Engine.MANUAL);
        String intense = Sound.levelName(this, Sound.LEVELS[0]);
        String soft = Sound.levelName(this, Sound.LEVELS[1]);
        int extra = Sound.BOOSTS[Sound.BOOSTS.length - 1];
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ex) {
            // It stays without a number.
        }
        String what = getString(R.string.help_what);
        String how = getString(R.string.help_how);
        String notes = getString(R.string.help_notes);
        String whenOff = getString(R.string.help_when_off);

        // The English help text is a translation of the Spanish one. Neither says "factory
        // settings": the app never uses that expression because it reads like a wipe. Only "what it
        // does" is in sight, one sentence per function; the rest opens with a tap.
        // The last close is not shown here: the notice after a close says it, and the report keeps
        // the earlier ones.
        // The modes as on the main screen: each name with its own line, one per line, with fewer
        // details (no seconds and no 60 MB).
        StringBuilder modes = new StringBuilder();
        for (String m : Watchdog.MODES) {
            String line = Watchdog.modeSentence(this, m);
            line = line.isEmpty() ? line : line.substring(0, 1).toLowerCase(Locale.getDefault()) + line.substring(1);
            modes.append(modes.length() > 0 ? "\n" : "").append(Watchdog.modeName(this, m)).append(": ").append(line);
        }
        // The order: how it works, if memory runs out, modes, Swap 4G, notes, when off.
        // There is no separate recommendation for Swap 4G: its line says what it gives and what it
        // costs.
        fold(column, getString(R.string.fn_memory), getString(R.string.help_memory_what),
                how, getString(R.string.help_memory_how),
                getString(R.string.help_watchdog_label), getString(R.string.help_watchdog_how),
                getString(R.string.help_watchdog_modes_label), modes.toString(),
                // "Swap 4G" is the name used by AYN's settings app, which is in English.
                getString(R.string.help_swap_label), getString(R.string.help_swap_wear),
                notes, getString(R.string.help_memory_notes),
                whenOff, getString(R.string.help_memory_off));

        fold(column, getString(R.string.fn_retention), getString(R.string.help_retention_what),
                how, getString(R.string.help_retention_how),
                notes, getString(R.string.help_retention_notes),
                whenOff, getString(R.string.help_retention_off));

        fold(column, getString(R.string.fn_underclock), getString(R.string.help_underclock_what),
                how, getString(R.string.help_underclock_how),
                getString(R.string.help_levels), getString(R.string.help_underclock_levels, deep, moderate, relaxed, manual),
                notes, getString(R.string.help_underclock_notes),
                whenOff, getString(R.string.help_underclock_off));

        fold(column, getString(R.string.fn_sound), getString(R.string.help_sound_what),
                how, getString(R.string.help_sound_how),
                getString(R.string.help_profiles), getString(R.string.help_sound_profiles, intense, soft, extra),
                notes, getString(R.string.help_sound_notes),
                whenOff, getString(R.string.help_sound_off));

        fold(column, getString(R.string.help_safety), "",
                getString(R.string.help_permissions_label), getString(R.string.help_permissions),
                // Which Thor models work is told in the README, not in the app.
                getString(R.string.help_firmware_label), getString(R.string.help_firmware, c.firmware),
                getString(R.string.help_reboot_label), getString(R.string.help_reboot),
                getString(R.string.help_uninstall_label), getString(R.string.help_uninstall),
                getString(R.string.help_network_label), getString(R.string.help_network));

        fold(column, getString(R.string.help_system), "",
                getString(R.string.help_device_label), Build.MODEL + " · Android " + Build.VERSION.RELEASE + " · FW " + c.firmware,
                getString(R.string.help_pserver_label), getString(c.pserver ? R.string.help_pserver_ok : R.string.help_pserver_bad),
                getString(R.string.help_app_label), "v" + version);

        // The report for owners of other Thor consoles: seen whole before it is shared.
        column.addView(divider(12));
        LinearLayout reportRow = row();
        reportRow.setGravity(Gravity.CENTER_VERTICAL);
        reportRow.addView(paragraph(getString(R.string.report_row), BRAND),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reportButton = outlineButton(getString(R.string.report_open), 13, 32, 16);
        reportButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openReport();
            }
        });
        LinearLayout.LayoutParams prb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        prb.leftMargin = dp(12);
        reportRow.addView(reportButton, prb);
        column.addView(reportRow, margin(10));

        // The language can be changed here at any time. The label is the same in both languages, so
        // it can be found from either.
        TextView languageLabel = paragraph("", BRAND);
        status(languageLabel, getString(R.string.help_language_label), "", TEXT, BRAND);
        LinearLayout languages = row();
        languages.setBackground(shape(TRACK, 13));
        languages.setPadding(dp(3), dp(3), dp(3), dp(3));
        String current = Lang.current(this);
        final String[] codes = {Lang.SPANISH, Lang.ENGLISH};
        int[] names = {R.string.language_spanish, R.string.language_english};
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            boolean match = code.equals(current);
            TextView option = text(getString(names[i]), 13.5f, match ? BLACK : TEXT_2, FACE_BOLD);
            option.setGravity(Gravity.CENTER);
            option.setMinHeight(dp(38));
            option.setPadding(dp(18), 0, dp(18), 0);
            option.setFocusable(true);
            option.setClickable(true);
            background(option, match, true, 10);
            option.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickLanguage(code);
                }
            });
            LinearLayout.LayoutParams po = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                po.leftMargin = dp(4);
            }
            languages.addView(option, po);
        }
        LinearLayout languageRow = row();
        languageRow.setGravity(Gravity.CENTER_VERTICAL);
        languageRow.addView(languageLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        languageRow.addView(languages, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(languageRow, margin(10));

        focusLater(back);
        return wrap(column, 680);
    }

    /**
     * A help section that opens with a tap: its title, the one sentence of what it does (may be
     * empty), and pairs of "entry in bold" + explanation that show only when it is open. A null
     * entry is left out. Works the same with touch and with the D-pad.
     */
    private void fold(LinearLayout target, String title, String summary, String... entries) {
        target.addView(divider(12));
        final LinearLayout head = column();
        head.setFocusable(true);
        head.setClickable(true);
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(title, 16, TEXT, FACE_BOLD), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView sign = text("+", 18, DIM, FACE_BOLD);
        top.addView(sign);
        head.addView(top);
        if (!summary.isEmpty()) {
            head.addView(paragraph(summary, BRAND), margin(4));
        }
        background(head, false, false, 12);
        // Padding after the background: a background can override padding set before it.
        head.setPadding(dp(8), dp(8), dp(8), dp(8));
        final LinearLayout details = column();
        details.setPadding(dp(8), 0, dp(8), dp(4));
        details.setVisibility(View.GONE);
        for (int i = 0; i + 1 < entries.length; i += 2) {
            if (entries[i] != null) {
                entry(details, entries[i], entries[i + 1]);
            }
        }
        head.setContentDescription(title);
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = details.getVisibility() != View.VISIBLE;
                details.setVisibility(open ? View.VISIBLE : View.GONE);
                sign.setText(open ? "\u2212" : "+");
            }
        });
        target.addView(head, margin(6));
        target.addView(details);
    }

    // ------------------------------------------------------------ 6. report

    private void openReport() {
        setContentView(reportScreen());
    }

    /**
     * The report for owners of other Thor consoles (Pro, Max, a Base with UFS 3.1): shown whole,
     * then shared through Android's share menu. The app has no internet permission: the person sends it, wherever
     * they want.
     */
    private View reportScreen() {
        inMain = false;
        inEditor = false;
        inHelp = true;
        inReport = true;
        levelsReady = false;
        h.removeCallbacks(cycle);
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ex) {
            // It stays without a number.
        }
        Engine.State st = Engine.readState(this);
        // Made once: the screen shows these three parts and "Compartir" sends the same three.
        final String closesPart = Watchdog.reportCloses(this);
        final String summaryPart = Watchdog.reportSummary(this, st);
        final String logPart = Watchdog.reportLog(this, st, version);
        final String report = Watchdog.reportText(this, closesPart, summaryPart, logPart);

        // Fixed on top, so "Compartir" is always in sight: the title, Share and Back.
        LinearLayout screen = column();
        screen.setBackgroundColor(BLACK);
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(10), dp(16), dp(6));
        header.addView(text(getString(R.string.report_title), 20, TEXT, FACE_BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView share = filledButton(getString(R.string.report_share));
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, "Thor Guard report");
                send.putExtra(Intent.EXTRA_TEXT, report);
                try {
                    startActivity(Intent.createChooser(send, getString(R.string.report_share)));
                } catch (Exception ex) {
                    // No app can receive it: the text stays on screen to be copied.
                }
            }
        });
        header.addView(share);
        TextView back = outlineButton(getString(R.string.back), 13, 32, 16);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHelp();
            }
        });
        LinearLayout.LayoutParams pb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pb.leftMargin = dp(10);
        header.addView(back, pb);
        screen.addView(header);

        // What is shared, in the same order: the last closes first, then the console, then the log.
        LinearLayout column = column();
        column.addView(paragraph(getString(R.string.report_intro), DIM));
        // Where to send it: one sentence, still to be written (empty means it is not shown).
        String where = getString(R.string.report_where);
        if (!where.trim().isEmpty()) {
            column.addView(paragraph(where, TEXT_2), margin(6));
        }
        column.addView(text(getString(R.string.report_closes_title), 16, TEXT, FACE_BOLD), margin(14));
        TextView closes = paragraph(closesPart, TEXT_2);
        closes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        column.addView(closes, margin(6));
        column.addView(text(getString(R.string.report_summary_title), 16, TEXT, FACE_BOLD), margin(14));
        column.addView(paragraph(summaryPart, TEXT_2), margin(6));
        // The technical log, folded: it is for whoever adjusts the app.
        column.addView(divider(14));
        final LinearLayout logHead = row();
        logHead.setGravity(Gravity.CENTER_VERTICAL);
        logHead.setFocusable(true);
        logHead.setClickable(true);
        logHead.addView(text(getString(R.string.report_log_title), 16, TEXT, FACE_BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView sign = text("+", 18, DIM, FACE_BOLD);
        logHead.addView(sign);
        background(logHead, false, false, 12);
        logHead.setPadding(dp(8), dp(8), dp(8), dp(8));
        final TextView log = text(logPart, 11, TEXT_2, Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        log.setLineSpacing(0f, 1.1f);
        log.setVisibility(View.GONE);
        logHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = log.getVisibility() != View.VISIBLE;
                log.setVisibility(open ? View.VISIBLE : View.GONE);
                sign.setText(open ? "\u2212" : "+");
            }
        });
        column.addView(logHead, margin(6));
        column.addView(log, margin(4));
        View body = wrap(column, 760);
        screen.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        focusLater(back);
        return screen;
    }

    /** A help entry: a few words in bold and, after them, their explanation. */
    private void entry(LinearLayout target, String label, String explanation) {
        TextView t = paragraph("", BRAND);
        status(t, label, explanation, TEXT, BRAND);
        target.addView(t, margin(6));
    }

    // ------------------------------------------------------------ screen parts

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    /** Secondary screens: a centred column, with a maximum width, that can scroll. */
    private View wrap(LinearLayout column, int maxWidthDp) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BLACK);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // If the gamepad focus ever lands on the scroll container, Android must not grey the whole screen.
        scroll.setDefaultFocusHighlightEnabled(false);
        LinearLayout root = column();
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(16));
        int width = Math.min(dp(maxWidthDp), getResources().getDisplayMetrics().widthPixels - dp(32));
        root.addView(column, new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private float widthDp() {
        return getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
    }

    /** Spreads items over rows of equal width. The last row is padded with gaps. */
    private LinearLayout grid(View[] items, int perRow, int gapDp) {
        LinearLayout rows = column();
        for (int i = 0; i < items.length; i += perRow) {
            LinearLayout row = row();
            for (int j = 0; j < perRow; j++) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (j > 0) {
                    p.leftMargin = dp(gapDp);
                }
                // The filler is a Space: it asks for no height of its own. A plain View stretched
                // the whole row, and a filler without "full height" made the row collapse to zero.
                row.addView(i + j < items.length ? items[i + j] : new Space(this), p);
            }
            LinearLayout.LayoutParams pf = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                pf.topMargin = dp(gapDp);
            }
            rows.addView(row, pf);
        }
        return rows;
    }

    /**
     * Thin line from side to side, with its gap above. It carries its own height: a plain View left
     * to "whatever height it wants" takes all the room there is.
     */
    private View divider(int topDp) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        p.topMargin = dp(topDp);
        v.setLayoutParams(p);
        return v;
    }

    private GradientDrawable shape(int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusDp * getResources().getDisplayMetrics().density);
        return g;
    }

    /**
     * Background of an option picked with one tap: filled if it is chosen and applied, outline only
     * if it is chosen but not applied. The gamepad focus and the pressed state live in the
     * background itself, so nothing has to be repainted when the focus moves.
     */
    private void background(View v, boolean selected, boolean applied, float radiusDp) {
        // If the background it needs is the one it already has, no other is set: changing it
        // redraws the screen.
        Integer key = (selected ? 1 : 0) | (applied ? 2 : 0);
        if (key.equals(v.getTag())) {
            return;
        }
        v.setTag(key);
        boolean filled = selected && applied;
        GradientDrawable normal = shape(filled ? TEXT : 0, radiusDp);
        if (selected && !applied) {
            normal.setStroke(dp(1.5f), SELECTED);
        }
        GradientDrawable pressed = shape(filled ? TEXT_2 : PRESSED, radiusDp);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, pressed);
        s.addState(new int[] {android.R.attr.state_focused}, filled ? focusFilled(TEXT, radiusDp) : focusHollow(radiusDp));
        s.addState(new int[0], normal);
        v.setBackground(s);
    }

    /**
     * Gamepad focus on something without a fill: a ring in the accent colour and, inside, a veil of
     * the same colour. It is the same drawing across the app: purple marks where the D-pad is.
     */
    private Drawable focusHollow(float radiusDp) {
        GradientDrawable g = shape(FOCUS, radiusDp);
        g.setStroke(dp(2), ACCENT);
        return g;
    }

    /**
     * Gamepad focus on something filled in white: the accent ring outside, a black gap and the fill
     * inside, a little smaller. A purple ring glued to a white fill is almost invisible.
     */
    private Drawable focusFilled(int fill, float radiusDp) {
        GradientDrawable ring = shape(0, radiusDp);
        ring.setStroke(dp(2), ACCENT);
        LayerDrawable layers = new LayerDrawable(new Drawable[] {ring, shape(fill, Math.max(2f, radiusDp - 4f))});
        layers.setLayerInset(1, dp(4), dp(4), dp(4), dp(4));
        return layers;
    }

    /**
     * Gamepad focus frame around a whole function: its name, its switch and its status sentence.
     * The group takes the state of what it holds, so the frame appears when the D-pad is on the
     * switch with nothing repainted by hand. It sticks out of the group a little so it does not hug
     * the text: whatever contains it has to go through noClip().
     */
    private void frame(LinearLayout group, LinearLayout switchRow, float outXDp, float topDp, float bottomDp) {
        // The focus ring is drawn by the function's card (card()); the group only passes the
        // switch's state up to it.
        switchRow.setAddStatesFromChildren(true);
        group.setAddStatesFromChildren(true);
    }

    /**
     * Puts the gamepad focus on a view once the screen is laid out. Asked before that, the request can
     * be lost and the scroll container takes the focus instead. With touch it does nothing.
     */
    private static void focusLater(final View v) {
        v.post(new Runnable() {
            @Override
            public void run() {
                v.requestFocus();
            }
        });
    }

    /** Lets what is inside draw a little outside its box: that is how the focus frame fits. */
    private static void noClip(ViewGroup... groups) {
        for (ViewGroup g : groups) {
            g.setClipChildren(false);
            g.setClipToPadding(false);
        }
    }

    /** The app's name with its logo in front: the bare silhouette on black, no background. */
    private TextView appName(float sp) {
        TextView t = text(getString(R.string.app_name), sp, BRAND, FACE_BOLD);
        String name = getString(R.string.app_name);
        String version = null;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ex) {
            // the name alone
        }
        if (version != null && !version.isEmpty()) {
            // The version beside the name, small and dim.
            SpannableString s = new SpannableString(name + "  " + version);
            int a = name.length() + 2;
            s.setSpan(new RelativeSizeSpan(0.6f), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(DIM_2), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setText(s);
        }
        t.setGravity(Gravity.CENTER_VERTICAL);
        Drawable logo = getDrawable(R.drawable.ic_brand).mutate();
        logo.setTint(TEXT);
        logo.setBounds(0, 0, dp(22), dp(22));
        t.setCompoundDrawablesRelative(logo, null, null, null);
        t.setCompoundDrawablePadding(dp(8));
        return t;
    }

    private TextView filledButton(String s) {
        TextView b = text(s, 14, BLACK, FACE_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(52));
        b.setFocusable(true);
        b.setClickable(true);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_pressed}, shape(TEXT_2, 12));
        background.addState(new int[] {android.R.attr.state_focused}, focusFilled(TEXT, 12));
        background.addState(new int[0], shape(TEXT, 12));
        // Padding is set after the background: a background with insets overrides any padding set
        // before.
        b.setBackground(new InsetDrawable(background, 0, dp(4), 0, dp(4)));
        b.setPadding(dp(18), 0, dp(18), 0);
        return b;
    }

    /** Secondary button: outline only. The visible height is heightDp; the touch target is 8 dp taller. */
    private TextView outlineButton(String s, float sp, int heightDp, float radiusDp) {
        TextView b = text(s, sp, TEXT_2, FACE_MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(heightDp + 8));
        b.setFocusable(true);
        b.setClickable(true);
        // A lighter grey edge, so the button shows on black (the same for every button of this
        // kind).
        GradientDrawable normal = shape(0, radiusDp);
        normal.setStroke(dp(1.5f), OUTLINE);
        GradientDrawable pressed = shape(PRESSED, radiusDp);
        pressed.setStroke(dp(1.5f), OUTLINE);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_pressed}, pressed);
        background.addState(new int[] {android.R.attr.state_focused}, focusHollow(radiusDp));
        background.addState(new int[0], normal);
        b.setBackground(new InsetDrawable(background, 0, dp(4), 0, dp(4)));
        b.setPadding(dp(14), 0, dp(14), 0);
        return b;
    }

    /**
     * A status sentence: a word in bold and, after it, the detail. It is rewritten only if it
     * changes. Every status sentence goes through here, so the mark of "what is already shown" does
     * not go stale.
     */
    private void status(TextView t, String word, String detail, int wordColor, int detailColor) {
        String key = word + '\u0001' + detail + '\u0001' + wordColor + '\u0001' + detailColor;
        if (key.equals(t.getTag())) {
            return;
        }
        t.setTag(key);
        if (t.getCurrentTextColor() != detailColor) {
            t.setTextColor(detailColor);
        }
        if (word.isEmpty()) {
            t.setText(detail);
            return;
        }
        SpannableString s = new SpannableString(detail.isEmpty() ? word : word + " " + detail);
        s.setSpan(new StyleSpan(Typeface.BOLD), 0, word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(wordColor), 0, word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(s);
    }

    /** Sets a text and its colour only if they change. */
    private void putText(TextView t, String text, int color) {
        if (!text.contentEquals(t.getText())) {
            t.setText(text);
        }
        color(t, color);
    }

    private static void color(TextView t, int color) {
        if (t.getCurrentTextColor() != color) {
            t.setTextColor(color);
        }
    }

    private static void visible(View v, boolean yes, int otherwise) {
        int want = yes ? View.VISIBLE : otherwise;
        if (v.getVisibility() != want) {
            v.setVisibility(want);
        }
    }

    /** "1.46 / 1.79 / 1.84", without the unit. */
    private String threeNumbers(int[] khz) {
        return number(khz[0]) + " / " + number(khz[1]) + " / " + number(khz[2]);
    }

    private String number(int khz) {
        return Engine.number(this, khz);
    }

    private TextView text(String s, float sp, int color, Typeface type) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (type != null) {
            t.setTypeface(type);
        }
        return t;
    }

    /** Multi-line text, with a little more room between lines. */
    private TextView paragraph(String s, int color) {
        TextView t = text(s, 13, color, null);
        t.setLineSpacing(0f, 1.18f);
        return t;
    }

    private LinearLayout.LayoutParams margin(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static void inBackground(Runnable r) {
        new Thread(r, "thorguard").start();
    }

    /**
     * Gamepad focus frame. It is drawn only when the view's state includes focus, and a little
     * outside its box: a veil in the accent colour and its ring.
     */
    private static final class FocusFrame extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float outX;
        private final float outTop;
        private final float outBottom;
        private final float radius;
        private final float thickness;
        private boolean focused;

        FocusFrame(float outXPx, float outTopPx, float outBottomPx, float radiusPx, float thicknessPx) {
            outX = outXPx;
            outTop = outTopPx;
            outBottom = outBottomPx;
            radius = radiusPx;
            thickness = thicknessPx;
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] states) {
            boolean now = false;
            for (int e : states) {
                if (e == android.R.attr.state_focused) {
                    now = true;
                }
            }
            if (now == focused) {
                return false;
            }
            focused = now;
            return true;
        }

        @Override
        public void draw(Canvas canvas) {
            if (!focused) {
                return;
            }
            Rect b = getBounds();
            float m = thickness / 2f;
            box.set(b.left - outX + m, b.top - outTop + m, b.right + outX - m, b.bottom + outBottom - m);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(FOCUS);
            canvas.drawRoundRect(box, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thickness);
            paint.setColor(ACCENT);
            canvas.drawRoundRect(box, radius, radius, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            // Always the same.
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            // No filter.
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * A function's card: a rounded fill and, while the gamepad focus is inside it, the accent veil and
     * ring on its edge. It redraws only when that state changes.
     */
    private static final class CardBackground extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final int fill;
        private final int veil;
        private final int ring;
        private final float radius;
        private final float thickness;
        private boolean focused;

        CardBackground(int fillColor, int veilColor, int ringColor, float radiusPx, float thicknessPx) {
            fill = fillColor;
            veil = veilColor;
            ring = ringColor;
            radius = radiusPx;
            thickness = thicknessPx;
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] states) {
            boolean now = false;
            for (int e : states) {
                if (e == android.R.attr.state_focused) {
                    now = true;
                }
            }
            if (now == focused) {
                return false;
            }
            focused = now;
            return true;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            box.set(b);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(box, radius, radius, paint);
            if (!focused) {
                return;
            }
            paint.setColor(veil);
            canvas.drawRoundRect(box, radius, radius, paint);
            float m = thickness / 2f;
            box.set(b.left + m, b.top + m, b.right - m, b.bottom - m);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thickness);
            paint.setColor(ring);
            canvas.drawRoundRect(box, radius, radius, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            // Always the same.
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            // No filter.
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** A thin line on one side of a zone, to separate it from the next one without boxing it in. */
    private static final class SideLine extends Drawable {
        private final Paint paint = new Paint();
        private final int thickness;
        private final boolean onRight;

        SideLine(int color, int thicknessPx, boolean onRight) {
            paint.setColor(color);
            thickness = thicknessPx;
            this.onRight = onRight;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (onRight) {
                canvas.drawRect(b.right - thickness, b.top, b.right, b.bottom, paint);
            } else {
                canvas.drawRect(b.left, b.top, b.left + thickness, b.bottom, paint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            // Always opaque.
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            // No filter.
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
