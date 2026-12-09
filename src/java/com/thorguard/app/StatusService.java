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

/**
 * Silent ongoing notification that says what is on and which apps are protected right now. Anyone
 * can pull down the notification panel and check. While it lives it also listens for the console
 * shutting down, to remove Thor Guard's settings before the reboot. It only runs while something is
 * on: with everything off it stops itself.
 */
public class StatusService extends Service {
    private static final String CHANNEL = "status";
    private static final int ID = 1;

    private final Handler h = new Handler(Looper.getMainLooper());
    private String last = "";
    private int ticks;
    private int offTicks;
    private Context texts;
    private String textsLanguage;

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
            String body = body(e);
            String key = title(e) + "\n" + body;
            if (!key.equals(last)) {
                last = key;
                manager().notify(ID, buildNotice(e, body));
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
        String body = body(e);
        last = title(e) + "\n" + body;
        startForeground(ID, buildNotice(e, body));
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
        }
        return texts;
    }

    private NotificationManager manager() {
        return (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private String title(Engine.State e) {
        Context t = texts();
        StringBuilder sb = new StringBuilder();
        if (e.memory) {
            sb.append(t.getString(R.string.fn_memory));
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

    private String body(Engine.State e) {
        Context t = texts();
        StringBuilder sb = new StringBuilder();
        sb.append(t.getString(e.memory ? R.string.notice_memory_on : R.string.notice_memory_off));
        sb.append('\n');
        if (!e.retention) {
            sb.append(t.getString(R.string.notice_retention_off));
        } else if (e.protectedApps.isEmpty()) {
            sb.append(t.getString(R.string.notice_retention_none));
        } else {
            sb.append(t.getString(R.string.notice_retention_apps, Engine.appNames(this, e.protectedApps)));
        }
        sb.append('\n');
        sb.append(e.underclock ? t.getString(R.string.notice_underclock_on, Engine.ghz(t, e.ucCaps))
                : t.getString(R.string.notice_underclock_off));
        sb.append('\n');
        if (e.sound == Sound.ACTIVE) {
            sb.append(t.getString(R.string.notice_sound_on, Sound.profileLabel(t)));
        } else if (e.sound == Sound.PAUSED) {
            sb.append(t.getString(R.string.notice_sound_paused));
        } else {
            sb.append(t.getString(R.string.notice_sound_off));
        }
        return sb.toString();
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

    private Notification buildNotice(Engine.State e, String body) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        String firstLine = body.contains("\n") ? body.substring(0, body.indexOf('\n')) : body;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_brand)
                .setContentTitle(title(e))
                .setContentText(firstLine)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }
}
