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
 * Watches window-state changes; when a locked app comes to the foreground and is not
 * (temporarily) unlocked, launches the lock screen on top of it.
 */
public class AppLockService extends AccessibilityService {

    private PackageManager pm;
    private final Set<String> launchableCache = new HashSet<>();
    private long lastLaunchAt = 0L;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a) || Intent.ACTION_USER_PRESENT.equals(a)) {
                // Leaving the app / waking the phone ends any session unlock.
                LockStore.sessionUnlocked = null;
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
        if (!isLaunchable(pkg)) return;

        if (LockStore.isLocked(this, pkg)) {
            if (pkg.equals(LockStore.sessionUnlocked)) return;
            if (System.currentTimeMillis() < LockStore.unlockedUntil(this, pkg)) return;
            if (LockActivity.showing) return;
            long now = System.currentTimeMillis();
            if (now - lastLaunchAt < 800L) return;
            lastLaunchAt = now;
            LockStore.sessionUnlocked = null;
            Intent i = new Intent(this, LockActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            i.putExtra(LockActivity.EXTRA_PKG, pkg);
            startActivity(i);
        } else if (LockStore.sessionUnlocked != null && !pkg.equals(LockStore.sessionUnlocked)) {
            // The user left the app that was unlocked for this session -> re-lock it.
            LockStore.sessionUnlocked = null;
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
