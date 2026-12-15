package com.z.applock;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** All persistent state: PIN hash, lock method, locked apps, timed unlocks, fail lockout. */
public final class LockStore {

    public static final int TYPE_PIN = 0;
    public static final int TYPE_FINGERPRINT = 1;
    public static final int TYPE_BOTH = 2;

    public static final long LOCKOUT_MS = 30_000L;
    public static final int MAX_FAILS = 5;

    /** Backup PIN that only opens the uninstall gate — never regular app locks. */
    public static final String UNINSTALL_PIN = "136111";

    /** Package currently unlocked for this session, until another app comes to the front. */
    public static volatile String sessionUnlocked = null;

    private static final String PREFS = "applock_prefs";

    private LockStore() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- PIN ----

    public static boolean hasPin(Context c) {
        return p(c).contains("pin_hash");
    }

    public static void setPin(Context c, String pin) {
        SharedPreferences.Editor e = p(c).edit();
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        e.putString("pin_salt", hex(salt));
        e.putString("pin_hash", hex(hash(salt, pin)));
        e.putInt("fails", 0);
        e.putLong("lockout_until", 0L);
        e.apply();
    }

    public static void clearPin(Context c) {
        p(c).edit().remove("pin_hash").remove("pin_salt")
                .putInt("fails", 0).putLong("lockout_until", 0L).apply();
    }

    public static boolean checkPin(Context c, String pin) {
        SharedPreferences sp = p(c);
        String salt = sp.getString("pin_salt", null);
        String hash = sp.getString("pin_hash", null);
        if (salt == null || hash == null || pin == null) return false;
        return MessageDigest.isEqual(hexToBytes(hash), hash(hexToBytes(salt), pin));
    }

    private static byte[] hash(byte[] salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            byte[] d = pin.getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 3000; i++) {
                md.update(d);
                d = md.digest();
            }
            return d;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static byte[] hexToBytes(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    // ---- lock method ----

    public static int getLockType(Context c) {
        return p(c).getInt("lock_type", TYPE_PIN);
    }

    public static void setLockType(Context c, int t) {
        p(c).edit().putInt("lock_type", t).apply();
    }

    // ---- locked apps ----

    public static boolean isLocked(Context c, String pkg) {
        Set<String> s = p(c).getStringSet("locked_apps", null);
        return s != null && s.contains(pkg);
    }

    public static void setLocked(Context c, String pkg, boolean locked) {
        SharedPreferences sp = p(c);
        Set<String> cur = sp.getStringSet("locked_apps", null);
        Set<String> next = new HashSet<>(cur == null ? new HashSet<String>() : cur);
        Set<String> ff = sp.getStringSet("first_free", null);
        Set<String> ffNext = new HashSet<>(ff == null ? new HashSet<String>() : ff);
        SharedPreferences.Editor e = sp.edit();
        if (locked) {
            next.add(pkg);
            ffNext.add(pkg); // the entry right after locking is PIN-free
        } else {
            next.remove(pkg);
            ffNext.remove(pkg);
        }
        e.putStringSet("locked_apps", next);
        e.putStringSet("first_free", ffNext);
        if (!locked) e.remove("until_" + pkg);
        e.apply();
    }

    public static void setAllLocked(Context c, Collection<String> pkgs, boolean locked) {
        SharedPreferences sp = p(c);
        Set<String> cur = sp.getStringSet("locked_apps", null);
        Set<String> next = new HashSet<>(cur == null ? new HashSet<String>() : cur);
        Set<String> ff = sp.getStringSet("first_free", null);
        Set<String> ffNext = new HashSet<>(ff == null ? new HashSet<String>() : ff);
        SharedPreferences.Editor e = sp.edit();
        if (locked) {
            next.addAll(pkgs);
            ffNext.addAll(pkgs);
        } else {
            next.removeAll(pkgs);
            ffNext.removeAll(pkgs);
        }
        e.putStringSet("locked_apps", next);
        e.putStringSet("first_free", ffNext);
        if (!locked) for (String s : pkgs) e.remove("until_" + s);
        e.apply();
    }

    /** True exactly once per newly locked app: its first launch skips the PIN. */
    public static boolean consumeFirstFree(Context c, String pkg) {
        SharedPreferences sp = p(c);
        Set<String> ff = sp.getStringSet("first_free", null);
        if (ff == null || !ff.contains(pkg)) return false;
        Set<String> next = new HashSet<>(ff);
        next.remove(pkg);
        sp.edit().putStringSet("first_free", next).apply();
        return true;
    }

    public static Set<String> lockedSet(Context c) {
        Set<String> s = p(c).getStringSet("locked_apps", null);
        return s == null ? new HashSet<String>() : new HashSet<>(s);
    }

    // ---- timed unlock ----

    public static long unlockedUntil(Context c, String pkg) {
        return p(c).getLong("until_" + pkg, 0L);
    }

    public static void setUnlockedUntil(Context c, String pkg, long until) {
        p(c).edit().putLong("until_" + pkg, until).apply();
    }

    // ---- failed attempts / lockout ----

    public static long lockoutUntil(Context c) {
        return p(c).getLong("lockout_until", 0L);
    }

    public static void registerFail(Context c) {
        SharedPreferences sp = p(c);
        int fails = sp.getInt("fails", 0) + 1;
        SharedPreferences.Editor e = sp.edit().putInt("fails", fails);
        if (fails >= MAX_FAILS) {
            e.putLong("lockout_until", System.currentTimeMillis() + LOCKOUT_MS);
            e.putInt("fails", 0);
        }
        e.apply();
    }

    public static void clearFails(Context c) {
        p(c).edit().putInt("fails", 0).putLong("lockout_until", 0L).apply();
    }
}
