package com.z.applock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restarts the usage watcher right after the phone boots, so locked apps are
 * protected immediately without opening AppLock. (The accessibility service,
 * when enabled, is rebound by the system on its own.) Lock states themselves
 * live in persistent storage and survive a reboot.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        try {
            if (LockStore.lockedSet(context).isEmpty()) return;
            context.startForegroundService(new Intent(context, UsageWatcherService.class));
        } catch (Throwable ignored) {
        }
    }
}
