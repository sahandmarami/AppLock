package com.z.applock;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

/** In-app language switch: Persian (default) or English. */
public final class Lang {

    public static final String FA = "fa";
    public static final String EN = "en";

    private Lang() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("applock_prefs",
                Context.MODE_PRIVATE);
    }

    public static String get(Context c) {
        return p(c).getString("lang", FA);
    }

    public static boolean isEnglish(Context c) {
        return EN.equals(get(c));
    }

    /** Store the choice; on Android 13+ the system applies it immediately. */
    public static void set(Context c, String lang) {
        p(c).edit().putString("lang", lang).apply();
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                LocaleManager lm = c.getSystemService(LocaleManager.class);
                if (lm != null) {
                    lm.setApplicationLocales(LocaleList.forLanguageTags(lang));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Wraps the base context with the chosen locale (Android 12 and below path). */
    public static Context wrap(Context base) {
        try {
            String lang = get(base);
            Locale loc = EN.equals(lang) ? new Locale("en") : new Locale("fa");
            Locale.setDefault(loc);
            android.content.res.Configuration cfg = base.getResources().getConfiguration();
            android.content.res.Configuration out = new android.content.res.Configuration(cfg);
            out.setLocale(loc);
            out.setLayoutDirection(loc);
            return base.createConfigurationContext(out);
        } catch (Throwable t) {
            return base;
        }
    }
}
