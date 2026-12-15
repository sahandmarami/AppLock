package com.z.applock;

import android.content.Context;
import android.content.Intent;

import java.util.Locale;

/** Shared "should this app be locked right now / launch the lock screen" logic. */
public final class LockController {

    private static long lastLaunchAt = 0L;
    private static long lastGuardAt = 0L;
    private static long guardPassedAt = 0L;

    private LockController() {}

    public static boolean shouldLock(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (pkg.equals(c.getPackageName())) return false;
        if (LockActivity.showing) return false;
        if (pkg.equals(LockStore.sessionUnlocked)) return false;
        if (System.currentTimeMillis() < LockStore.unlockedUntil(c, pkg)) return false;
        return LockStore.isLocked(c, pkg);
    }

    public static boolean launchLock(Context c, String pkg) {
        if (!shouldLock(c, pkg)) return false;
        long now = System.currentTimeMillis();
        if (now - lastLaunchAt < 800L) return false;
        lastLaunchAt = now;
        if (LockStore.consumeFirstFree(c, pkg)) {
            // First entry right after locking: let the owner in without the PIN.
            LockStore.sessionUnlocked = pkg;
            return false;
        }
        LockStore.sessionUnlocked = null;
        Intent i = new Intent(c, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        i.putExtra(LockActivity.EXTRA_PKG, pkg);
        try {
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Leaving an app / locking the screen re-arms the lock. */
    public static void onSessionEvent() {
        LockStore.sessionUnlocked = null;
    }

    /** True when the foreground window is an app-uninstaller dialog. */
    public static boolean isUninstallWindow(String pkg, String cls) {
        String cl = cls == null ? "" : cls.toLowerCase(Locale.ROOT);
        return cl.contains("uninstall");
    }

    /** Cover the uninstaller with the PIN screen: without the PIN (or backup) no uninstall. */
    public static void launchGuard(Context c) {
        long now = System.currentTimeMillis();
        if (LockActivity.showing || now - guardPassedAt < 10_000L) return;
        if (now - lastGuardAt < 1500L) return;
        lastGuardAt = now;
        Intent i = new Intent(c, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        i.putExtra(LockActivity.EXTRA_PKG, c.getPackageName());
        i.putExtra(LockActivity.EXTRA_GUARD, true);
        try {
            c.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /** Called after the guard PIN is verified: a short grace to tap "Uninstall". */
    public static void onGuardPassed() {
        guardPassedAt = System.currentTimeMillis();
    }
}
