package com.z.applock;

import android.graphics.drawable.Drawable;

/** One launchable app shown in the main list. */
public class AppInfo {
    public final String pkg;
    public String label;
    public Drawable icon;
    public boolean locked;

    public AppInfo(String pkg) {
        this.pkg = pkg;
    }
}
