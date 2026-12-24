package com.fuzkafx.launcher;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.view.MotionEvent;
import android.view.View;

import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowLauncherApps;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** Installed apps and fingers for the tests that start the real launcher. */
final class Fakes {
    private Fakes() {}

    /** An installed app with one launchable activity ("pkg", ".Main"). */
    static void app(String pkg, String label) {
        app(pkg, pkg + ".Main", label, Process.myUserHandle());
    }

    static void app(String pkg, String cls, String label, UserHandle user) {
        Application c = RuntimeEnvironment.getApplication();
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = pkg;
        ai.uid = 10100;
        ai.nonLocalizedLabel = label;
        ActivityInfo a = new ActivityInfo();
        a.packageName = pkg;
        a.name = cls;
        a.nonLocalizedLabel = label;
        a.applicationInfo = ai;
        a.enabled = true;
        a.exported = true;
        if (user.equals(Process.myUserHandle())) {
            PackageInfo pi = new PackageInfo();
            pi.packageName = pkg;
            pi.applicationInfo = ai;
            pi.activities = new ActivityInfo[]{a};
            Shadows.shadowOf(c.getPackageManager()).installPackage(pi);
        }
        shadow(c).addActivity(user, info(c, a, user));
        shadow(c).setActivityEnabled(user, new ComponentName(pkg, cls));
        shadow(c).addEnabledPackage(user, pkg);
    }

    /** The app is gone (its launchable activities at least), the way an update that renames them leaves it. */
    static void gone(String pkg) {
        com.google.common.collect.Multimap<UserHandle, LauncherActivityInfo> all =
                ReflectionHelpers.getField(shadow(RuntimeEnvironment.getApplication()), "activityList");
        all.values().removeIf(i -> i.getComponentName().getPackageName().equals(pkg));
    }

    /** A second profile on the phone, the way Dual Messenger makes one. */
    static UserHandle profile(int id) {
        UserHandle u = ReflectionHelpers.callConstructor(UserHandle.class, ClassParameter.from(int.class, id));
        Application c = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowUserManager um = Shadows.shadowOf(c.getSystemService(android.os.UserManager.class));
        um.addProfile(0, 0, "me", 0);
        um.addProfile(0, id, "second", 0);
        um.setSerialNumberForUser(u, id);
        return u;
    }

    static ShadowLauncherApps shadow(Context c) {
        return Shadows.shadowOf((LauncherApps) c.getSystemService(Context.LAUNCHER_APPS_SERVICE));
    }

    private static LauncherActivityInfo info(Context c, ActivityInfo a, UserHandle user) {
        try {
            Class<?> in = Class.forName("android.content.pm.LauncherActivityInfoInternal");
            Class<?> inc = Class.forName("android.content.pm.IncrementalStatesInfo");
            Object internal = ReflectionHelpers.callConstructor(in, new ClassParameter(ActivityInfo.class, a),
                    new ClassParameter(inc, null), ClassParameter.from(UserHandle.class, user));
            return ReflectionHelpers.callConstructor(LauncherActivityInfo.class,
                    ClassParameter.from(Context.class, c), new ClassParameter(in, internal));
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A usual phone: twenty apps, some with a logo in the pack and some without. */
    static void phone() {
        // frames come with time, like on a phone (not all at once): an endless animation never ended otherwise
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(8));
        String[][] a = {{"com.whatsapp", "WhatsApp"}, {"org.telegram.messenger", "Telegram"},
                {"com.instagram.android", "Instagram"}, {"com.google.android.youtube", "YouTube"},
                {"com.vkontakte.android", "ВКонтакте"}, {"com.spotify.music", "Spotify"},
                {"com.android.chrome", "Chrome"}, {"com.google.android.gm", "Gmail"},
                {"com.google.android.apps.maps", "Карты"}, {"ru.sberbankmobile", "СберБанк"},
                {"com.example.notes", "Заметки"}, {"com.example.calc", "Калькулятор"},
                {"com.example.camera", "Камера"}, {"com.example.gallery", "Галерея"},
                {"com.example.phone", "Телефон"}, {"com.example.sms", "Сообщения"},
                {"com.example.clock", "Часы"}, {"com.example.files", "Мои файлы"},
                {"com.example.settings", "Настройки"}, {"com.example.music", "Музыка"}};
        for (String[] p : a) app(p[0], p[1]);
    }

    static String key(String pkg) {
        return new ComponentName(pkg, pkg + ".Main").flattenToString();
    }

    static void idle() {
        ShadowLooper.idleMainLooper();
    }

    /** Lets the time go by, a screen frame after another. */
    static void idle(long ms) {
        for (long t = 0; t < ms; t += 8) ShadowLooper.idleMainLooper(Math.min(8, ms - t), java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private static long down;

    static void touch(View root, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) down = now;
        MotionEvent e = MotionEvent.obtain(down, now, action, x, y, 0);
        root.dispatchTouchEvent(e);
        e.recycle();
        idle();
    }

    static void tap(View root, float x, float y) {
        touch(root, MotionEvent.ACTION_DOWN, x, y);
        idle(40);
        touch(root, MotionEvent.ACTION_UP, x, y);
        idle(700);
    }

    /** A finger moved from one point to another in ms, let go at the end while still moving. */
    static void swipe(View root, float x0, float y0, float x1, float y1, long ms) {
        touch(root, MotionEvent.ACTION_DOWN, x0, y0);
        int n = Math.max(2, (int) (ms / 16));
        for (int i = 1; i <= n; i++) {
            idle(16);
            float k = i / (float) n;
            touch(root, MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k);
        }
        touch(root, MotionEvent.ACTION_UP, x1, y1);
        idle(1200);
    }

    static void hold(View root, float x, float y) {
        touch(root, MotionEvent.ACTION_DOWN, x, y);
        idle(900);
    }
}
