package com.thorguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.List;

/**
 * Silent ongoing notification: what is on and, on a second line while the freeze watchdog runs,
 * how much memory is left ("On: Memory, Retention" / "2.3 GB left"). The number comes
 * from the file the watchdog already writes every 5 seconds and changes on screen at most every 20
 * seconds, and never with the screen off. While it lives the service also tells the user when the watchdog has
 * closed an app (one notice after the close, none before), and listens for the console shutting
 * down, to remove Thor Guard's settings before the reboot. It only runs while something is on:
 * with everything off it stops itself.
 */
public class StatusService extends Service {
    private static final String CHANNEL = "status";
    /** The notice after a close: its own channel, so it shows in the status bar (silent). */
    private static final String CLOSES = "closes";
    private static final int ID = 1;
    private static final int CLOSE_ID = 3;
    /** The margin left changes on the notification at most this often. */
    private static final long MARGIN_EVERY_MS = 20000;
    /** In the last 500 MB before the chosen mode closes, the notification says so instead of a number. */
    private static final long LOW_KB = 512000;

    private final Handler h = new Handler(Looper.getMainLooper());
    private String last = "";
    private int ticks;
    private int offTicks;
    private Context texts;
    private String textsLanguage;
    private String marginShown = "";
    private String modeShown = "";
    private String languageShown = "";
    private long marginAt;
    private boolean lowShown;

    /**
     * The console is shutting down or rebooting. Android waits for this broadcast to finish before
     * going on, and only delivers it to receivers registered at run time, like this one.
     */
    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            h.removeCallbacks(cycle);
            Engine.shutdown(StatusService.this);
        }
    };

    private final Runnable cycle = new Runnable() {
        @Override
        public void run() {
            ticks++;
            if (ticks % 12 == 0) {
                // Once a minute, ask the console how everything is.
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Engine.requestStatus(StatusService.this);
                        // With sound on, check it again: if a foreign effect showed up or the audio
                        // server restarted, it is time to yield or to create the effect again.
                        if (Engine.remembered(StatusService.this, Engine.SOUND)) {
                            Sound.sync(StatusService.this);
                        }
                    }
                }, "thorguard-status").start();
            }
            if (Sound.needsSync()) {
                // The sound effect is no longer ours: check it now instead of waiting for the
                // minute.
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Sound.sync(StatusService.this);
                    }
                }, "thorguard-sound").start();
            }
            Engine.State e = Engine.readState(StatusService.this);
            if (!e.memory && !e.retention && !e.underclock && e.sound == Sound.OFF) {
                offTicks++;
                if (offTicks >= 3) {
                    stopForeground(true);
                    stopSelf();
                    return;
                }
            } else {
                offTicks = 0;
            }
            checkCloses();
            String key = line(e);
            if (!key.equals(last)) {
                last = key;
                manager().notify(ID, buildNotice(key));
            }
            h.postDelayed(this, 5000);
        }
    };

    static void launch(Context c) {
        try {
            c.startForegroundService(new Intent(c, StatusService.class));
        } catch (Exception ex) {
            // Android does not allow starting it from here; it will show up when the app is opened.
        }
    }

    static void stop(Context c) {
        try {
            c.stopService(new Intent(c, StatusService.class));
        } catch (Exception ex) {
            // Nothing to stop.
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        texts();
        registerReceiver(shutdownReceiver, new IntentFilter(Intent.ACTION_SHUTDOWN));
        // The sound effect lives in this process: if Android restarts it, the effect has to be
        // created again.
        new Thread(new Runnable() {
            @Override
            public void run() {
                Sound.sync(StatusService.this);
            }
        }, "thorguard-sound").start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Engine.State e = Engine.readState(this);
        last = line(e);
        startForeground(ID, buildNotice(last));
        offTicks = 0;
        h.removeCallbacks(cycle);
        h.postDelayed(cycle, 3000);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(cycle);
        try {
            unregisterReceiver(shutdownReceiver);
        } catch (Exception ex) {
            // It was not registered.
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * A context that gives the texts in the app's language. It is built again when the language
     * changes, and with it the notification channel, whose name Android shows in its settings.
     */
    private Context texts() {
        String language = Lang.chosen(this);
        if (texts == null || !language.equals(textsLanguage)) {
            texts = Lang.texts(this);
            textsLanguage = language;
            NotificationChannel channel = new NotificationChannel(CHANNEL, texts.getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(texts.getString(R.string.channel_description));
            channel.setShowBadge(false);
            manager().createNotificationChannel(channel);
            NotificationChannel closes = new NotificationChannel(CLOSES, texts.getString(R.string.wd_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT);
            closes.setDescription(texts.getString(R.string.wd_channel_description));
            closes.setSound(null, null);
            closes.enableVibration(false);
            closes.setShowBadge(false);
            manager().createNotificationChannel(closes);
        }
        return texts;
    }

    /**
     * The watchdog closed something: one notice with the app's name first and one number, the
     * lowest the memory got (the margin: "0 MB were left" only if the swap and the RAM both ran out;
     * in the 1-GB mode, by the patient line, the time under 1 GB). In "No limit" the notice says
     * "Memory ran out" and "Thor Guard closed Eden with 55 MB left": it has to be true with 0 MB too,
     * so it never says the console was saved. In the test door's dry mode nothing was closed: that
     * goes to the history only.
     */
    private void checkCloses() {
        List<Watchdog.Notice> list = Watchdog.newNotices(this);
        for (Watchdog.Notice n : list) {
            if (n.dry) {
                continue;
            }
            Context t = texts();
            String names = Engine.appNames(this, n.packages);
            boolean noLimit = Watchdog.NOLIMIT.equals(n.mode);
            try {
                PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
                Notification notice = new Notification.Builder(this, CLOSES)
                        .setSmallIcon(R.drawable.ic_brand)
                        .setContentTitle(noLimit ? t.getString(R.string.wd_notice_nolimit_title)
                                : t.getString(R.string.wd_notice_title, names))
                        .setContentText(noLimit ? t.getString(R.string.wd_notice_nolimit_text, names, Watchdog.size(t, n.leftKb()))
                                : Watchdog.noticeDetail(t, n))
                        .setWhen(n.wallMs)
                        .setShowWhen(true)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build();
                manager().notify(CLOSE_ID, notice);
            } catch (Exception ex) {
                // Without the notification permission there is no way to tell; the history keeps it.
            }
        }
    }

    /**
     * The second line while the watchdog runs, else nothing: what is left before the chosen mode
     * closes something, "2.3 GB left". In the last 500 MB it says "Low margin · Protection active"
     * instead, and in "No limit" only "Low margin", because that mode closes nothing early. The
     * number changes at most every 20 s and never
     * with the screen off, so the notification is not redrawn for nothing; going into or out of the
     * low text, a new mode or a new language show at the next cycle (5 s).
     */
    private String marginText(Engine.State e) {
        if (!e.memory || !e.wdAlive || e.wdMarginKb < 0) {
            marginShown = "";
            lowShown = false;
            return "";
        }
        Context t = texts();
        String mode = Watchdog.modeIndex(e.wdMode) >= 0 ? e.wdMode : Engine.wdMode(this);
        long toLine = e.wdMarginKb - Watchdog.closeLine(mode);
        boolean low = toLine < LOW_KB;
        long now = SystemClock.elapsedRealtime();
        if (!marginShown.isEmpty() && low == lowShown && mode.equals(modeShown) && textsLanguage.equals(languageShown)
                && (now - marginAt < MARGIN_EVERY_MS || !interactive())) {
            return marginShown;
        }
        marginAt = now;
        lowShown = low;
        modeShown = mode;
        languageShown = textsLanguage;
        if (low) {
            marginShown = t.getString(Watchdog.NOLIMIT.equals(mode) ? R.string.notice_low_nolimit : R.string.notice_low);
        } else {
            marginShown = t.getString(R.string.notice_left, Watchdog.size(t, toLine));
        }
        return marginShown;
    }

    private boolean interactive() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }

    private NotificationManager manager() {
        return (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /**
     * The notification's text: what is on and, with the watchdog running, the memory left on a second
     * line (after a line break, which no text of the app contains).
     */
    private String line(Engine.State e) {
        String title = title(e);
        String margin = marginText(e);
        return margin.isEmpty() ? title : title + "\n" + margin;
    }

    private String title(Engine.State e) {
        Context t = texts();
        StringBuilder sb = new StringBuilder();
        if (e.memory) {
            // "No limit" is named, so that mode can be seen in the notification.
            sb.append(Watchdog.NOLIMIT.equals(Engine.wdMode(this)) ? t.getString(R.string.wd_memory_nolimit)
                    : t.getString(R.string.fn_memory));
        }
        if (e.retention) {
            sb.append(sb.length() > 0 ? ", " : "").append(t.getString(R.string.fn_retention));
        }
        if (e.underclock) {
            sb.append(sb.length() > 0 ? ", " : "").append(t.getString(R.string.fn_underclock));
        }
        if (e.sound != Sound.OFF) {
            sb.append(sb.length() > 0 ? ", " : "").append(t.getString(R.string.fn_sound));
        }
        return sb.length() > 0 ? t.getString(R.string.notice_title_on, sb) : t.getString(R.string.notice_title_off);
    }

    /** One-off notification (not ongoing) for when the app turns itself off at boot. */
    static void notifySafetyOff(Context c, String text) {
        try {
            NotificationManager g = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Context t = Lang.texts(c);
            NotificationChannel channel = new NotificationChannel(CHANNEL, t.getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            g.createNotificationChannel(channel);
            PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_brand)
                    .setContentTitle(t.getString(R.string.safety_title))
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            g.notify(2, n);
        } catch (Exception ex) {
            // Without the notification permission there is no way to tell the user.
        }
    }

    private Notification buildNotice(String line) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        int cut = line.indexOf('\n');
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_brand)
                .setContentTitle(cut < 0 ? line : line.substring(0, cut))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (cut >= 0) {
            b.setContentText(line.substring(cut + 1));
        }
        return b.build();
    }
}
