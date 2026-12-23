package com.thorguard.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The freeze watchdog, seen from the app. The watchdog itself is watchdog.sh, run as root
 * twice next to screen.sh while Memory is applied (common.sh starts and stops them). Here: the
 * memory numbers for the bar, the closes the watchdog wrote down (for the notice after a close
 * and the history in Help) and the report the user can send. Nothing here asks for root.
 */
final class Watchdog {
    /** The modes, as written in watchdog.mode. On screen from the most careful to the one that waits longest. */
    static final String PRUDENT = "prudent";
    static final String LINE512 = "line512";
    static final String NOLIMIT = "nolimit";
    static final String[] MODES = {PRUDENT, LINE512, NOLIMIT};
    /**
     * The mode set when the app is installed: the 1-GB one, "Normal" on screen. The scripts keep
     * line512 as their own fallback when watchdog.mode is missing; the app always writes the file.
     */
    static final String DEFAULT_MODE = PRUDENT;
    private static final int[] MODE_NAMES = {R.string.wd_mode_prudent, R.string.wd_mode_line512, R.string.wd_mode_nolimit};
    private static final int[] MODE_SENTENCES = {R.string.wd_mode_prudent_detail, R.string.wd_mode_line512_detail,
        R.string.wd_mode_nolimit_detail};

    /** The watchdog's numbers (watchdog.sh), in KiB: the RAM floor it does not count, and where each mode closes. */
    static final long FLOOR_KB = 153600;
    static final long LINE_KB = 524288;
    static final long PATIENT_KB = 1048576;
    static final long NET_KB = 61440;

    private static final String PREFS = "thorguard";
    private static final int HISTORY = 30;
    /** Two notices less than this apart are one close (the two watchdogs write one each). */
    private static final double SAME_CLOSE_S = 5.0;

    private static long seenLength = -1;
    private static long seenModified = -1;

    private Watchdog() {
    }

    static int modeIndex(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) {
                return i;
            }
        }
        return -1;
    }

    static String modeName(Context c, String mode) {
        int i = modeIndex(mode);
        return c.getString(MODE_NAMES[i < 0 ? modeIndex(DEFAULT_MODE) : i]);
    }

    static String modeSentence(Context c, String mode) {
        int i = modeIndex(mode);
        return c.getString(MODE_SENTENCES[i < 0 ? modeIndex(DEFAULT_MODE) : i]);
    }

    /** Where the chosen mode closes, in KiB of margin (the first mark of the bar). */
    static long closeLine(String mode) {
        return NOLIMIT.equals(mode) ? NET_KB : PRUDENT.equals(mode) ? PATIENT_KB : LINE_KB;
    }

    // ------------------------------------------------------------ memory

    /** /proc/meminfo, which any app can read. The margin is the watchdog's own number. */
    static final class Mem {
        boolean ok;
        long totalKb;
        long availableKb;
        long swapTotalKb;
        long swapFreeKb;

        /** Free swap plus the RAM available above the floor: the watchdog's margin. */
        long marginKb() {
            return swapFreeKb + Math.max(0, availableKb - FLOOR_KB);
        }

        /** RAM and swap together: the whole bar. */
        long capacityKb() {
            return totalKb + swapTotalKb;
        }

        /**
         * What the bar shows as used: everything but the margin (the RAM floor counts as used), so
         * that the bar's "left" is the notification's "Quedan" and the mark falls where the margin
         * meets the mode's line.
         */
        long usedKb() {
            return Math.max(0, capacityKb() - marginKb());
        }
    }

    static Mem readMem() {
        Mem m = new Mem();
        String t = text(new File("/proc/meminfo"));
        int found = 0;
        for (String line : t.split("\n")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 2) {
                continue;
            }
            long v;
            try {
                v = Long.parseLong(p[1]);
            } catch (NumberFormatException ex) {
                continue;
            }
            switch (p[0]) {
                case "MemTotal:":
                    m.totalKb = v;
                    found++;
                    break;
                case "MemAvailable:":
                    m.availableKb = v;
                    found++;
                    break;
                case "SwapTotal:":
                    m.swapTotalKb = v;
                    found++;
                    break;
                case "SwapFree:":
                    m.swapFreeKb = v;
                    found++;
                    break;
                default:
                    break;
            }
        }
        m.ok = found == 4 && m.totalKb > 0;
        return m;
    }

    /** "2,3 GB" with one decimal and the app's decimal mark; "475 MB" under 1 GB. */
    static String size(Context c, long kb) {
        if (kb < 1024 * 1000) {
            return Math.max(0, kb / 1024) + " MB";
        }
        return String.format(Locale.ROOT, "%.1f", kb / 1048576.0).replace(".", c.getString(R.string.decimal_separator)) + " GB";
    }

    /** A size in GB with one decimal and no unit, for the bar's "2,9 / 11,0 GB". */
    static String gb(Context c, long kb) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0, kb) / 1048576.0).replace(".", c.getString(R.string.decimal_separator));
    }

    // ------------------------------------------------------------ closes

    /** One close: the apps closed together, why, and how low the memory got. */
    static final class Notice {
        final List<String> packages = new ArrayList<>();
        String rule = "";
        String mode = "";
        long lowMarginKb = -1;
        long lowSwapKb = -1;
        long belowCs = -1;
        double uptime;
        long wallMs;
        boolean dry;

        /** In the 1-GB mode (prudent), closed by the patient line: the notice tells the time under 1 GB. */
        boolean patient() {
            return rule.startsWith("patient");
        }

        /**
         * What was left at the lowest point, as the notice says it: the margin, which is the free swap
         * plus the RAM that can still be used. It is 0 only when both ran out.
         */
        long leftKb() {
            return Math.max(0, lowMarginKb);
        }
    }

    /** What parse() found: the closes, and up to where (hundredths of a second since boot) they were seen. */
    static final class Parsed {
        final List<Notice> notices = new ArrayList<>();
        long uptoCs;
        /** A notice was too fresh to take: the file has to be read again later. */
        boolean waiting;
    }

    /**
     * The closes in the text of watchdog.closed that come after this boot's mark and after uptoCs.
     * Notices less than SAME_CLOSE_S apart, one after the other, are one close (the two watchdogs
     * write one each; the bottom app and the game go 0.3 s apart). A notice younger than
     * SAME_CLOSE_S at "now" (seconds since boot) is not taken yet, and neither is any notice chained
     * to it: they all come together next time (otherwise the first one could come
     * alone and the rest later, as a second notice of the same close). Only java.*: tested on the
     * PC (NoticeTest).
     */
    static Parsed parse(String text, String boot, long uptoCs, double now) {
        Parsed r = new Parsed();
        r.uptoCs = uptoCs;
        List<Notice> found = new ArrayList<>();
        boolean thisBoot = false;
        double waitAt = -1;
        for (String line : text.split("\n")) {
            String[] w = line.trim().split("\\s+");
            if (w.length >= 2 && w[0].equals("boot")) {
                thisBoot = !boot.isEmpty() && w[1].equals(boot);
                continue;
            }
            if (!thisBoot || w.length < 3 || !w[1].equals("notice")) {
                continue;
            }
            double t;
            try {
                t = Double.parseDouble(w[0]);
            } catch (NumberFormatException ex) {
                continue;
            }
            if (Math.round(t * 100) <= uptoCs) {
                continue;
            }
            if (now - t < SAME_CLOSE_S) {
                // The other watchdog may still write its notice of this close: next time.
                waitAt = t;
                break;
            }
            Notice n = new Notice();
            n.uptime = t;
            for (String pkg : w[2].split(",")) {
                if (pkg.matches("[A-Za-z0-9._]+") && !n.packages.contains(pkg)) {
                    n.packages.add(pkg);
                }
            }
            for (int i = 3; i < w.length; i++) {
                int k = w[i].indexOf('=');
                if (k <= 0) {
                    continue;
                }
                String key = w[i].substring(0, k);
                String value = w[i].substring(k + 1);
                if (key.equals("rule")) {
                    n.rule = value;
                } else if (key.equals("mode")) {
                    n.mode = value;
                } else if (key.equals("low_margin_kB")) {
                    n.lowMarginKb = number(value);
                } else if (key.equals("low_swap_kB")) {
                    n.lowSwapKb = number(value);
                } else if (key.equals("below_cs")) {
                    n.belowCs = number(value);
                }
            }
            if (!n.packages.isEmpty()) {
                found.add(n);
            }
        }
        if (waitAt >= 0) {
            r.waiting = true;
            // Whatever is chained to the notice that waits stays for next time with it.
            double next = waitAt;
            while (!found.isEmpty() && next - found.get(found.size() - 1).uptime < SAME_CLOSE_S) {
                next = found.remove(found.size() - 1).uptime;
            }
        }
        if (found.isEmpty()) {
            return r;
        }
        r.uptoCs = Math.round(found.get(found.size() - 1).uptime * 100);
        Notice cur = null;
        double prev = -1;
        for (Notice n : found) {
            if (cur != null && n.uptime - prev < SAME_CLOSE_S) {
                for (String pkg : n.packages) {
                    if (!cur.packages.contains(pkg)) {
                        cur.packages.add(pkg);
                    }
                }
                if (n.lowMarginKb >= 0 && (cur.lowMarginKb < 0 || n.lowMarginKb < cur.lowMarginKb)) {
                    cur.lowMarginKb = n.lowMarginKb;
                }
                if (n.lowSwapKb >= 0 && (cur.lowSwapKb < 0 || n.lowSwapKb < cur.lowSwapKb)) {
                    cur.lowSwapKb = n.lowSwapKb;
                }
                cur.belowCs = Math.max(cur.belowCs, n.belowCs);
                prev = n.uptime;
                continue;
            }
            cur = n;
            prev = n.uptime;
            r.notices.add(cur);
        }
        return r;
    }

    /**
     * New closes since the last call (see parse), each one put into the history. Called by the
     * status service only, every few seconds: the file is read only when it changed or a notice was
     * waiting.
     */
    static synchronized List<Notice> newNotices(Context c) {
        File f = new File(Engine.dir(c), "watchdog.closed");
        if (!f.exists()) {
            return Collections.emptyList();
        }
        long length = f.length();
        long modified = f.lastModified();
        if (length == seenLength && modified == seenModified) {
            return Collections.emptyList();
        }
        double now = SystemClock.elapsedRealtime() / 1000.0;
        String boot = text(new File("/proc/sys/kernel/random/boot_id")).trim();
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // Up to where (seconds since boot, in hundredths: a float would round them) this boot's notices were seen.
        long upto = boot.equals(p.getString("wd_notice_boot", "")) ? p.getLong("wd_notice_upto_cs", 0) : 0;
        Parsed r = parse(text(f), boot, upto, now);
        if (!r.waiting) {
            seenLength = length;
            seenModified = modified;
        }
        if (r.notices.isEmpty()) {
            return r.notices;
        }
        p.edit().putString("wd_notice_boot", boot).putLong("wd_notice_upto_cs", r.uptoCs).apply();
        boolean dry = new File(Engine.dir(c), "watchdog.dry").exists();
        long wallNow = System.currentTimeMillis();
        for (Notice n : r.notices) {
            n.dry = dry;
            n.wallMs = wallNow - Math.round((now - n.uptime) * 1000);
            addHistory(c, n);
        }
        return r.notices;
    }

    /** The last closes, newest first (kept by the app with the time it learned of them). */
    static synchronized List<Notice> history(Context c) {
        List<Notice> list = new ArrayList<>();
        for (String line : text(new File(Engine.dir(c), "closes_history.txt")).split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 8) {
                continue;
            }
            Notice n = new Notice();
            n.wallMs = number(p[0]);
            n.mode = p[1];
            n.rule = p[2];
            n.lowMarginKb = number(p[3]);
            n.lowSwapKb = number(p[4]);
            n.belowCs = number(p[5]);
            n.dry = "1".equals(p[6]);
            n.packages.addAll(Arrays.asList(p[7].split(",")));
            list.add(0, n);
        }
        return list;
    }

    private static void addHistory(Context c, Notice n) {
        File f = new File(Engine.dir(c), "closes_history.txt");
        List<String> lines = new ArrayList<>();
        for (String line : text(f).split("\n")) {
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        StringBuilder pk = new StringBuilder();
        for (String s : n.packages) {
            pk.append(pk.length() > 0 ? "," : "").append(s);
        }
        lines.add(n.wallMs + "\t" + n.mode + "\t" + n.rule + "\t" + n.lowMarginKb + "\t" + n.lowSwapKb + "\t" + n.belowCs
                + "\t" + (n.dry ? 1 : 0) + "\t" + pk);
        StringBuilder out = new StringBuilder();
        for (int i = Math.max(0, lines.size() - HISTORY); i < lines.size(); i++) {
            out.append(lines.get(i)).append('\n');
        }
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(out.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // The history is only for the user to look at.
        }
    }

    /** The notice's second line: "475 MB were left", or in the 1-GB mode by the patient line "3 s under 1 GB". */
    static String noticeDetail(Context c, Notice n) {
        if (n.patient() && n.belowCs >= 0) {
            return c.getString(R.string.wd_notice_patient, Math.max(1, Math.round(n.belowCs / 100.0)));
        }
        return c.getString(R.string.wd_notice_left, size(c, n.leftKb()));
    }

    /** One line of the history in Help: "dd/MM HH:mm · Game name · 475 MB were left". */
    static String historyLine(Context c, Notice n) {
        String when = new SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(new Date(n.wallMs));
        String s = when + " · " + Engine.appNames(c, n.packages) + " · " + noticeDetail(c, n);
        if (NOLIMIT.equals(n.mode)) {
            s += " · " + modeName(c, NOLIMIT);
        }
        if (n.dry) {
            s += " · " + c.getString(R.string.wd_dry_mark);
        }
        return s;
    }

    // ------------------------------------------------------------ report

    /** How many closes the report shows in words: the last 5. */
    static final int REPORT_CLOSES = 5;

    /**
     * The report a user with another Thor (Pro, Max, a Base with UFS 3.1) can send, in three parts and
     * in this order (the last 5 closes first, easy to read and to find): the last closes in words, a short summary of the console, and the technical
     * log for whoever adjusts the app. No accounts and no files; it does carry the names of the apps
     * that were closed or were on screen, and the screen says so before it is shared. The parts are
     * the ones the screen shows (reportCloses, reportSummary and reportLog, made once), so what is
     * shared is exactly what was seen.
     */
    static String reportText(Context c, String closes, String summary, String log) {
        // Where the text is read as Markdown, single line breaks are joined:
        // the lines of the first two parts end in two spaces, which keeps them apart there and shows
        // nowhere else, and the log goes between two fence lines.
        return c.getString(R.string.report_closes_title) + "  \n" + closes.replace("\n", "  \n") + "\n\n"
                + c.getString(R.string.report_summary_title) + "  \n" + summary.replace("\n", "  \n") + "\n\n"
                + c.getString(R.string.report_log_title) + "\n```\n" + log + (log.endsWith("\n") ? "" : "\n") + "```\n";
    }

    /** The last closes, newest first, one per line as in Help: "dd/MM HH:mm · Game name · 475 MB were left". */
    static String reportCloses(Context c) {
        List<Notice> list = history(c);
        if (list.isEmpty()) {
            return c.getString(R.string.wd_no_closes);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(REPORT_CLOSES, list.size()); i++) {
            sb.append(i > 0 ? "\n" : "").append(historyLine(c, list.get(i)));
        }
        return sb.toString();
    }

    /** The console in four plain lines: no kB and no keys. */
    static String reportSummary(Context c, Engine.State e) {
        Mem m = readMem();
        String mode = modeName(c, e.wdMode.isEmpty() ? Engine.wdMode(c) : e.wdMode);
        // The model often carries the maker already ("AYN Thor"): it is not repeated.
        String model = Build.MODEL.toLowerCase(Locale.ROOT).startsWith(Build.MANUFACTURER.toLowerCase(Locale.ROOT))
                ? Build.MODEL : Build.MANUFACTURER + " " + Build.MODEL;
        return c.getString(R.string.report_console, model, Compat.check().firmware) + "\n"
                + c.getString(R.string.report_memory, size(c, m.totalKb), size(c, m.swapTotalKb)) + "\n"
                + c.getString(e.memory ? R.string.report_mode_on : R.string.report_mode_off, mode);
    }

    /**
     * The technical part: the console, its build and the state of the four functions in plain keys,
     * 10 closes, what the scripts last saw and the last lines of the journals. The build goes whole
     * (fingerprint, kernel), because that is what decides whether the app may run on a console, and
     * the memory numbers go with the kernel's own settings, because the watchdog's margin rests on
     * them and a Thor Pro or Max has more RAM than the console the app was tested on. Only what the
     * app already has or any app can read: nothing here asks for root.
     */
    static String reportLog(Context c, Engine.State e, String version) {
        Mem m = readMem();
        Compat k = Compat.check();
        StringBuilder sb = new StringBuilder();
        sb.append("Thor Guard ").append(version).append(" (").append(versionCode(c)).append(")\n");
        sb.append("Model: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE).append(")\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(") · firmware ")
                .append(k.firmware).append('\n');
        sb.append("Build: ").append(Build.DISPLAY).append('\n');
        sb.append("Fingerprint: ").append(Build.FINGERPRINT).append('\n');
        sb.append("Kernel: ").append(System.getProperty("os.version", "?")).append(" · chip: ").append(k.chip.isEmpty() ? "?" : k.chip)
                .append('\n');
        sb.append("Checks: thor=").append(yes(k.isThor)).append(" chip=").append(yes(k.chipTested)).append(" android=")
                .append(yes(k.sdkTested)).append(" firmware=").append(yes(k.firmwareTested)).append(" pserver=").append(yes(k.pserver))
                .append('\n');
        sb.append("RAM: ").append(m.totalKb).append(" kB · swap: ").append(m.swapTotalKb).append(" kB\n");
        sb.append("Storage: UFS ").append(e.ufsSpec.isEmpty() ? "?" : e.ufsSpec).append(" · wear a/b: ")
                .append(e.ufsWear.isEmpty() ? "?" : e.ufsWear).append('\n');
        sb.append("Memory: ").append(e.memory ? "on" : "off").append(" · mode: ").append(e.wdMode.isEmpty() ? "-" : e.wdMode)
                .append(" · watchdog: ").append(e.wdAlive ? "running" : "not running").append(e.wdDry ? " (log only)" : "").append('\n');
        sb.append("  pieces: main=").append(yes(e.wdMainRunning)).append(" twin=").append(yes(e.wdTwinRunning)).append(" screen=")
                .append(yes(e.wdScreenRunning)).append(" · protected list: ").append(e.wdProtectOk ? "ok" : "incomplete")
                .append(" · error: ").append(orDash(e.memoryError)).append(" · cannot be used: ").append(orDash(e.unsupportedMemory))
                .append('\n');
        sb.append("Retention: ").append(e.retention ? "on" : "off").append(" · protecting ").append(e.protectedApps.size())
                .append(" apps · cannot be used: ").append(orDash(e.unsupportedRetention)).append('\n');
        StringBuilder caps = new StringBuilder();
        for (int v : e.ucCaps) {
            caps.append(caps.length() > 0 ? " " : "").append(v);
        }
        sb.append("Underclock: ").append(e.underclock ? "on" : e.ucBusy ? "busy (another app holds the caps)" : "off")
                .append(" · level: ").append(Engine.level(c)).append(" · caps now: ").append(orDash(caps.toString()))
                .append(" · error: ").append(orDash(e.ucError)).append(" · cannot be used: ").append(orDash(e.unsupportedUnderclock))
                .append('\n');
        sb.append("Sound: ").append(e.sound == Sound.ACTIVE ? "active" : e.sound == Sound.PAUSED ? "paused" : "off")
                .append(" · level: ").append(Sound.level(c)).append(" +").append(Sound.boost(c)).append(" dB · error: ")
                .append(orDash(e.soundError)).append(" · cannot be used: ").append(orDash(e.unsupportedSound))
                .append(" · another effect: ").append(orDash(e.soundBusy)).append('\n');
        sb.append("Chosen on: memory=").append(yes(Engine.remembered(c, Engine.MEMORY))).append(" retention=")
                .append(yes(Engine.remembered(c, Engine.RETENTION))).append(" underclock=")
                .append(yes(Engine.remembered(c, Engine.UNDERCLOCK))).append(" sound=").append(yes(Engine.remembered(c, Engine.SOUND)))
                .append('\n');
        sb.append("Now: margin ").append(m.marginKb()).append(" kB, free swap ").append(m.swapFreeKb).append(" kB, available RAM ")
                .append(m.availableKb).append(" kB\n");
        // The journals count in seconds since boot: with the two clocks of this moment they can be
        // turned into the time of day.
        sb.append("Time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date())).append(" · uptime ")
                .append(String.format(Locale.ROOT, "%.2f", SystemClock.elapsedRealtime() / 1000.0)).append(" s\n");
        sb.append("Kernel memory settings:");
        for (String name : new String[] {"min_free_kbytes", "extra_free_kbytes", "watermark_scale_factor", "swappiness"}) {
            sb.append(' ').append(name).append('=').append(orDash(text(new File("/proc/sys/vm/" + name)).trim()));
        }
        sb.append('\n');
        sb.append("\n== Closes (newest first)\n");
        List<Notice> list = history(c);
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            Notice n = list.get(i);
            sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(n.wallMs)))
                    .append(" mode=").append(n.mode).append(" rule=").append(n.rule)
                    .append(" low_margin_kB=").append(n.lowMarginKb).append(" low_swap_kB=").append(n.lowSwapKb)
                    .append(" below_cs=").append(n.belowCs).append(n.dry ? " log_only" : "")
                    .append(" apps=").append(join(n.packages)).append('\n');
        }
        sb.append("\n== status.txt (what the scripts last saw)\n")
                .append(statusForReport(text(new File(Engine.dir(c), "status.txt"))));
        // The watchdog's starts and the scripts' notes can be older than the last lines of its journal.
        sb.append("\n== watchdog.log (starts and notes, last ").append(NOTES).append(")\n")
                .append(matching(text(new File(Engine.dir(c), "watchdog.log")), NOTE_KEYS, NOTES));
        appendTail(c, sb, "watchdog.log", 100);
        appendTail(c, sb, "watchdog_twin.log", 30);
        appendTail(c, sb, "watchdog.closed", 30);
        appendTail(c, sb, "uc.log", 20);
        appendTail(c, sb, "sound.log", 20);
        String meminfo = text(new File("/proc/meminfo"));
        sb.append("\n== /proc/meminfo\n").append(meminfo).append(meminfo.endsWith("\n") ? "" : "\n");
        return sb.toString();
    }

    /** How many of the watchdog's starts and notes the report carries. */
    static final int NOTES = 20;
    /**
     * Lines of watchdog.log worth keeping whatever their age: each start with its settings and what
     * it found, and what the scripts wrote there (Memory's values put back, a piece started again).
     */
    static final String[] NOTE_KEYS = {
        " start version=", " memory_total_kB=", " protected_list_incomplete", " screen_list_stale", " swap_total_changed",
        " memory: ", " restart piece=", " stop piece=", " lock taken over"
    };

    /**
     * status.txt for the report, line by line as the scripts wrote it, except AYN's Clean Memory
     * list: it can hold apps the user added by hand, which are nobody's business, so only how many
     * it has is told. Only java.*: tested on the PC (NoticeTest).
     */
    static String statusForReport(String text) {
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            if (line.trim().isEmpty()) {
                continue;
            }
            if (line.startsWith("whitelist=")) {
                String v = line.substring("whitelist=".length()).trim();
                int n = 0;
                if (!v.isEmpty() && !v.equals("null")) {
                    for (String app : v.split(",")) {
                        if (!app.trim().isEmpty()) {
                            n++;
                        }
                    }
                }
                line = "whitelist=(" + n + (n == 1 ? " app)" : " apps)");
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** The last "max" lines of the text that hold any of the keys, oldest first. Only java.*: tested on the PC. */
    static String matching(String text, String[] keys, int max) {
        List<String> found = new ArrayList<>();
        for (String line : text.split("\n")) {
            for (String key : keys) {
                if (line.contains(key)) {
                    found.add(line);
                    break;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, found.size() - max); i < found.size(); i++) {
            sb.append(found.get(i)).append('\n');
        }
        return sb.toString();
    }

    private static String versionCode(Context c) {
        try {
            return String.valueOf(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode());
        } catch (Exception ex) {
            return "?";
        }
    }

    private static String yes(boolean b) {
        return b ? "yes" : "no";
    }

    private static String orDash(String s) {
        return s == null || s.isEmpty() ? "-" : s;
    }

    private static void appendTail(Context c, StringBuilder sb, String name, int lines) {
        String[] all = text(new File(Engine.dir(c), name)).split("\n");
        sb.append("\n== ").append(name).append(" (last ").append(Math.min(lines, all.length)).append(" lines)\n");
        for (int i = Math.max(0, all.length - lines); i < all.length; i++) {
            sb.append(all[i]).append('\n');
        }
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            sb.append(sb.length() > 0 ? "," : "").append(s);
        }
        return sb.toString();
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    static String text(File f) {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }
}
