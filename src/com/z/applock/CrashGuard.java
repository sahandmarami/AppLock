package com.z.applock;

import android.content.Context;
import android.content.Intent;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.FileWriter;

/**
 * Catches every uncaught exception: writes the stack trace to files/crash.txt,
 * opens CrashActivity so the user can SEE the real error instead of a bare
 * "app keeps stopping" dialog, then exits cleanly.
 */
public final class CrashGuard {

    private static final int MAX_TRACE = 4000;

    private CrashGuard() {}

    public static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            String trace = stackTrace(error);
            try {
                File f = new File(app.getFilesDir(), "crash.txt");
                try (FileWriter w = new FileWriter(f, false)) {
                    w.write(trace);
                }
            } catch (Throwable ignored) {
            }
            try {
                Intent i = new Intent(app, CrashActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                i.putExtra("trace", trace.length() > MAX_TRACE
                        ? trace.substring(0, MAX_TRACE) : trace);
                app.startActivity(i);
            } catch (Throwable ignored) {
            }
            try {
                android.os.Process.killProcess(android.os.Process.myPid());
            } catch (Throwable ignored) {
            }
            System.exit(10);
        });
    }

    private static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
