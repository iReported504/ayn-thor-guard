package com.thorguard.app;

import android.content.Context;
import android.os.Build;

/**
 * Checks where the app is running before anything is allowed to touch the system. Thor Guard
 * changes parts of the system with root permissions, so it only works on the exact combination it
 * was tested on: an AYN Thor, Android 13 and a firmware build from the list. Anywhere else the app
 * turns itself off and lets nothing be turned on. There is no way around it from inside the app.
 */
final class Compat {
    static final int OK = 0;
    /** It is a Thor with AYN's PServer, but Android or the firmware are not the tested ones. */
    static final int UNTESTED = 1;
    /** It is not a Thor, or it has no PServer. */
    static final int BLOCKED = 2;

    /**
     * Tested firmware builds, by their full fingerprint (ro.build.fingerprint). The fingerprint
     * changes with any system update. Each one has to be in common.sh too, where each function
     * also checks the system files it uses.
     */
    private static final String[] TESTED_FINGERPRINTS = {
        "qti/kalama/kalama:13/TKQ1.231222.001/eng.Thor.20260206.163241:user/release-keys", // 1.0.0.377
        "qti/kalama/kalama:13/TKQ1.231222.001/eng.Thor.20261211.192957:user/release-keys", // 1.0.0.492
    };
    private static final int TESTED_SDK = 33;
    /**
     * Processor of the Thor Base, Pro and Max (Snapdragon 8 Gen 2, which the console reports as
     * QCS8550). The Thor Lite has a different one, the 865, with a different firmware. This does
     * not decide whether the app can be used: the firmware fingerprint does. It is only there to
     * explain the block to whoever opens the app on a Lite.
     */
    private static final String TESTED_CHIP = "8550";

    final boolean isThor;
    final boolean chipTested;
    final boolean sdkTested;
    final boolean firmwareTested;
    final boolean pserver;
    final String firmware;
    final String chip;

    private Compat() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        isThor = manufacturer.equalsIgnoreCase("AYN") && model.toLowerCase().contains("thor");
        String soc = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE;
        chip = soc == null ? "" : soc;
        chipTested = chip.contains(TESTED_CHIP);
        sdkTested = Build.VERSION.SDK_INT == TESTED_SDK;
        firmware = firmwareVersion();
        boolean tested = false;
        for (String h : TESTED_FINGERPRINTS) {
            if (h.equals(Build.FINGERPRINT)) {
                tested = true;
            }
        }
        firmwareTested = tested;
        pserver = PServer.available();
    }

    static Compat check() {
        return new Compat();
    }

    /** "Thor_V1.0.0.377_20260206_165408_user" -> "1.0.0.377". If it does not have that shape, the whole text. */
    private static String firmwareVersion() {
        String d = Build.DISPLAY == null ? "" : Build.DISPLAY;
        int a = d.indexOf("_V");
        if (a >= 0) {
            int b = d.indexOf('_', a + 2);
            if (b > a + 2) {
                return d.substring(a + 2, b);
            }
        }
        return d;
    }

    int level() {
        if (!isThor || !pserver) {
            return BLOCKED;
        }
        if (!sdkTested || !firmwareTested) {
            return UNTESTED;
        }
        return OK;
    }

    /** true only if everything is the tested one. This is the only key to touching the system. */
    static boolean allowed(Context c) {
        return check().level() == OK;
    }
}
