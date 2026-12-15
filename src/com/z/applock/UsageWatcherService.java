package com.z.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Alternative watcher that does NOT need the accessibility service:
 * a persistent foreground service polling UsageStatsManager for
 * foreground transitions, then launching the lock screen.
 * Requires "Usage access" + "Display over other apps" permissions.
 */
public class UsageWatcherService extends Service {

    public static volatile boolean running = false;
    private static final String CHANNEL_ID = "applock_watcher";
    private static final int NOTIF_ID = 1;

    private volatile boolean loopOn = false;
    private Thread worker;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            LockController.onSessionEvent();
        }
    };

    private boolean receiverRegistered = false;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                getString(R.string.notif_channel), NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenReceiver, f);
            receiverRegistered = true;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startAsForeground();
        running = true;
        if (worker == null || !worker.isAlive()) {
            loopOn = true;
            worker = new Thread(this::loop, "usage-watcher");
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
        }
        return START_STICKY;
    }

    private void startAsForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private Notification buildNotification() {
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setSmallIcon(R.drawable.ic_notif)
                .setOngoing(true)
                .build();
    }

    private void loop() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        while (loopOn) {
            try {
                long now = System.currentTimeMillis();
                UsageEvents events = usm.queryEvents(now - 3000L, now);
                UsageEvents.Event ev = new UsageEvents.Event();
                String fg = null, fgCls = null;
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev);
                    if (ev.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                        fg = ev.getPackageName();
                        CharSequence cn = ev.getClassName();
                        fgCls = cn == null ? null : cn.toString();
                    }
                }
                if (fg != null) {
                    if (LockController.isUninstallWindow(fg, fgCls)) {
                        // Someone opened an app-uninstaller: cover it with the PIN gate.
                        LockController.launchGuard(this);
                    } else if (!LockController.launchLock(this, fg)
                            && LockStore.sessionUnlocked != null
                            && !LockStore.sessionUnlocked.equals(fg)) {
                        LockController.onSessionEvent();
                    }
                }
                Thread.sleep(800L);
            } catch (InterruptedException e) {
                loopOn = false;
            } catch (Throwable ignored) {
                try {
                    Thread.sleep(1500L);
                } catch (InterruptedException e2) {
                    loopOn = false;
                }
            }
        }
    }

    @Override
    public void onDestroy() {
        loopOn = false;
        running = false;
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
