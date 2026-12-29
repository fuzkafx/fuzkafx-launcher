package com.fuzkafx.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The launcher's clock, date and weather as ordinary Android widgets: LockStar puts them on
 * Samsung's lock screen, Android 16 on its own. They are drawn by the phone, not by the launcher,
 * so their glass is only a picture of glass. All of them share one look (settings, "Экран блокировки").
 *
 * The clock is the same as on the home screen (ClockFace), as a picture: no font of a widget can
 * be stretched or given any thickness. A new picture is made each minute while the phone is awake,
 * and at once when it wakes up; asleep it costs nothing.
 */
public final class LockWidgets {
    private LockWidgets() {}

    private static final String TICK = "com.fuzkafx.home.TICK";

    public static final class Clock extends AppWidgetProvider {
        @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { tick(c, true); }

        @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { tick(c, true); }

        @Override public void onDisabled(Context c) { alarm(c).cancel(next(c)); }

        @Override public void onReceive(Context c, Intent i) {
            if (TICK.equals(i.getAction())) tick(c, false);
            else super.onReceive(c, i);
        }
    }

    public static final class Day extends AppWidgetProvider {
        @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { m.updateAppWidget(ids, day(c)); }
    }

    public static final class Forecast extends AppWidgetProvider {
        @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
            m.updateAppWidget(ids, weather(c));
            Weather.refresh(c.getApplicationContext());   // tells everyone when it has come
        }
    }

    /** The look or the weather changed. */
    static void update(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            tick(c, true);
            int[] b = ids(c, m, Day.class), w = ids(c, m, Forecast.class);
            if (b.length > 0) m.updateAppWidget(b, day(c));
            if (w.length > 0) m.updateAppWidget(w, weather(c));
        } catch (RuntimeException e) {
            android.util.Log.w("fuzkafx", "lock widgets: " + e);
        }
    }

    private static int[] ids(Context c, AppWidgetManager m, Class<?> k) {
        int[] i = m == null ? null : m.getAppWidgetIds(new ComponentName(c, k));
        return i == null ? new int[0] : i;
    }

    /** How the widgets look; the same words as in ClockFace. */
    static JSONObject look(Context c) {
        try {
            String s = new Store(c).lockLook();
            JSONObject o = s.isEmpty() ? new JSONObject().put("face", 1).put("weight", 400).put("mat", 1).put("date", 1) : new JSONObject(s);
            if (!o.has("style")) o.put("style", 0);
            if (!o.has("fill")) o.put("fill", true);
            return o;
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static int ink(Context c, JSONObject o) {
        Look.update(c, new Store(c));
        return ClockFace.color(o, 0xFFFFFFFF);
    }

    private static RemoteViews base(Context c, JSONObject o, int layout, Intent tap) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        v.setInt(android.R.id.background, "setBackgroundResource", o.optBoolean("plate", false) ? R.drawable.lock_plate : 0);
        if (tap != null) {
            v.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(c, layout,
                    tap.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        return v;
    }

    // ---------------------------------------------------------------- the clock

    private static AlarmManager alarm(Context c) { return c.getSystemService(AlarmManager.class); }

    private static PendingIntent next(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Clock.class).setAction(TICK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The minute the widgets show, and the listener for the phone waking up. */
    private static long shown = -1;
    private static boolean watching;

    /** The launcher runs: the minutes are turned right as the screen comes on. */
    static void watch(Context c) {
        final Context app = c.getApplicationContext();
        if (watching || ids(app, AppWidgetManager.getInstance(app), Clock.class).length == 0) return;
        watching = true;
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                boolean other = Intent.ACTION_TIME_CHANGED.equals(i.getAction()) || Intent.ACTION_TIMEZONE_CHANGED.equals(i.getAction());
                tick(app, other);
            }
        }, f);
    }

    /** Every clock shows this minute; anew: even if it does already. */
    private static void tick(Context c, boolean anew) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] all = ids(c, m, Clock.class);
            if (all.length == 0) return;
            watch(c);
            long now = System.currentTimeMillis(), minute = now / 60_000;
            // not a waking alarm: asleep it waits, and comes the moment the phone wakes
            AlarmManager a = alarm(c);
            long at = (minute + 1) * 60_000 + 20;
            if (android.os.Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExact(AlarmManager.RTC, at, next(c));
            else a.set(AlarmManager.RTC, at, next(c));
            if (minute == shown && !anew) return;
            shown = minute;
            JSONObject o = look(c);
            Look.update(c, new Store(c));
            for (int id : all) m.updateAppWidget(id, clock(c, o, m.getAppWidgetOptions(id)));
        } catch (RuntimeException e) {
            android.util.Log.w("fuzkafx", "lock clock: " + e);
        }
    }

    /** Pixels of the picture, at most: all the pictures of a widget have to fit into one message. */
    private static final float MOST = 1.1e6f;

    /** The clock of this look, w x h dp. */
    static Bitmap picture(Context c, JSONObject o, float w, float h) {
        float d = c.getResources().getDisplayMetrics().density;
        int pw = Math.max(8, Math.round(w * d)), ph = Math.max(8, Math.round(h * d));
        float k = Math.min(1f, (float) Math.sqrt(MOST / ((float) pw * ph)));
        BuiltinView v = new BuiltinView(c, BuiltinView.CLOCK, false, false);
        v.setOpts(o);
        v.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, pw, ph);
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(pw * k)), Math.max(1, Math.round(ph * k)), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.scale(b.getWidth() / (float) pw, b.getHeight() / (float) ph);
        v.draw(cv);
        return b;
    }

    /** What the widget looks like in a place of this size (options of its host; null or empty: not told). */
    static RemoteViews clock(Context c, JSONObject o, Bundle size) {
        // upright the place is as wide as the least width and as high as the most height
        float w = size == null ? 0 : size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), h = size == null ? 0 : size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
        if (w >= 20 && h >= 20) return one(c, o, w, h);
        // the host keeps the size to itself: several pictures, Android takes the one that fits
        java.util.Map<SizeF, RemoteViews> all = new java.util.HashMap<>();
        for (int i = 0; i < 6; i++) {
            float ph = new float[]{60, 100, 150, 210, 290, 380}[i];
            all.put(new SizeF(150, ph), one(c, o, 220, ph * 220 / 150f, 0.45f));
        }
        return new RemoteViews(all);
    }

    private static RemoteViews one(Context c, JSONObject o, float w, float h) { return one(c, o, w, h, 1f); }

    private static RemoteViews one(Context c, JSONObject o, float w, float h, float fine) {
        RemoteViews v = base(c, o, R.layout.lock_clock, new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS));
        int off = o.optBoolean("plate", false) ? 24 : 0;
        Bitmap b = picture(c, o, Math.max(20, w - off), Math.max(20, h - off));
        if (fine < 1f) b = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * fine)), Math.max(1, Math.round(b.getHeight() * fine)), true);
        v.setImageViewBitmap(R.id.face, b);
        int air = o.optBoolean("plate", false) ? U.dp(c, 12) : 0;
        v.setViewPadding(R.id.face, air, air, air, air);
        v.setContentDescription(android.R.id.background, android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date()));
        return v;
    }

    static RemoteViews day(Context c) {
        JSONObject o = look(c);
        int ink = ink(c, o);
        RemoteViews v = base(c, o, R.layout.lock_date, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR));
        for (int id : new int[]{R.id.weekday, R.id.day, R.id.month}) v.setTextColor(id, ink);
        return v;
    }

    static RemoteViews weather(Context c) {
        JSONObject o = look(c);
        int ink = ink(c, o);
        RemoteViews v = base(c, o, R.layout.lock_weather, new Intent(c, Launcher.class));
        Weather.recall(c.getApplicationContext());
        Weather.Now w = Weather.now;
        v.setTextViewText(R.id.temp, w == null ? "–" : Math.round(w.temp) + "°");
        v.setTextViewText(R.id.what, w == null ? "Погода" : w.what);
        v.setTextViewText(R.id.place, w == null ? "откройте лаунчер" : w.place);
        v.setViewVisibility(R.id.place, w == null || o.optBoolean("place", true) && !w.place.isEmpty() ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.temp, R.id.what, R.id.place}) v.setTextColor(id, ink);
        return v;
    }
}
