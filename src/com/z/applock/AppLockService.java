package com.z.applock;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Watcher path A: accessibility service. The system binds this service, so it is
 * exempt from background-activity-start limits. Only path B (UsageWatcherService)
 * is strictly needed; having both makes the lock more robust.
 */
public class AppLockService extends AccessibilityService {

    private PackageManager pm;
    private final Set<String> launchableCache = new HashSet<>();
    private boolean receiverRegistered = false;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a) || Intent.ACTION_USER_PRESENT.equals(a)) {
                LockController.onSessionEvent();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        pm = getPackageManager();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenReceiver, f);
            receiverRegistered = true;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cp = event.getPackageName();
        if (cp == null) return;
        String pkg = cp.toString();
        if (pkg.equals(getPackageName())) return;
        // Someone opened an app-uninstaller: cover it with the PIN gate.
        CharSequence cn = event.getClassName();
        if (LockController.isUninstallWindow(pkg, cn == null ? null : cn.toString())) {
            LockController.launchGuard(this);
            return;
        }
        if (!isLaunchable(pkg)) return;

        if (!LockController.launchLock(this, pkg)
                && LockStore.sessionUnlocked != null
                && !pkg.equals(LockStore.sessionUnlocked)) {
            // The user left the app that was unlocked for this session -> re-lock it.
            LockController.onSessionEvent();
        }
    }

    private boolean isLaunchable(String pkg) {
        if (launchableCache.contains(pkg)) return true;
        try {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                launchableCache.add(pkg);
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        return super.onUnbind(intent);
    }
}
