package com.fuzkafx.launcher;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Keeps the last crash in a file, so it can be sent from the settings instead of being lost, and
 * gets the launcher out of a row of crashes: a phone must not be left without its home screen.
 */
final class Crash {
    private Crash() {}

    private static boolean installed;

    static void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                pw.println("thread " + t.getName());
                e.printStackTrace(pw);
                pw.flush();
                write(app, System.currentTimeMillis(), sw.toString());
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private static void write(Context c, long at, String what) throws java.io.IOException {
        String ver = "";
        try {
            ver = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        String head = "fuzkafx launcher " + ver + ", Android " + android.os.Build.VERSION.RELEASE + ", "
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n" + new java.util.Date(at) + "\n";
        try (FileOutputStream fo = new FileOutputStream(new File(c.getFilesDir(), "crash.txt"))) {
            fo.write((head + what).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** A start counts as good after this long. */
    private static final long GOOD_START = 20_000;

    /**
     * Called before anything is drawn. When the launcher fell three times within a few minutes, each
     * time right after its start, the effects that lean on the graphics driver go off: the glass is
     * then worked out the old way, it looks the same.
     */
    static void guard(Context c, Store s) {
        final SharedPreferences sp = c.getSharedPreferences("crash", Context.MODE_PRIVATE);
        boolean cutShort = sp.getBoolean("starting", false);
        sp.edit().putBoolean("starting", true).apply();
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> sp.edit().putBoolean("starting", false).apply(), GOOD_START);
        if (!cutShort) return;
        try {
            int falls = 0;
            long now = System.currentTimeMillis();
            for (ApplicationExitInfo x : c.getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(null, 0, 6)) {
                int r = x.getReason();
                if (r != ApplicationExitInfo.REASON_CRASH && r != ApplicationExitInfo.REASON_CRASH_NATIVE) continue;
                if (now - x.getTimestamp() > 5 * 60_000L) continue;
                if (++falls == 1 && r == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                    // a fall inside the graphics driver never reaches the handler above
                    write(c, x.getTimestamp(), "native crash: " + x.getDescription() + ", status " + x.getStatus());
                }
            }
            if (falls < 3 || (!s.gpuGlass() && !s.halfBlur())) return;
            s.setGpuGlass(false);
            s.setHalfBlur(false);
            s.setSafeMode(true);
        } catch (Exception e) {
            android.util.Log.w("fuzkafx", "crash guard: " + e);
        }
    }

    static String last(Context c) {
        File f = new File(c.getFilesDir(), "crash.txt");
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            return Backup.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    static void share(Context c) {
        String s = last(c);
        if (s == null) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "fuzkafx launcher: отчёт о сбое")
                .putExtra(Intent.EXTRA_TEXT, s.length() > 60000 ? s.substring(0, 60000) : s);   // stays under the binder limit
        try {
            c.startActivity(Intent.createChooser(send, "Отправить отчёт"));
        } catch (RuntimeException e) {
            return;
        }
        // sent: the row goes away (it stayed for ever with an old, already fixed crash)
        new File(c.getFilesDir(), "crash.txt").delete();
    }
}
