package com.fuzkafx.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.SearchManager;
import android.app.WallpaperManager;
import android.app.role.RoleManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public final class Launcher extends Activity {
    private static final int HOST_ID = 1024;
    /** Extra: open the panel "Вид стола" (its value: the tab). */
    static final String LOOK = "look";
    /** The versionCode whose news (tellNews) were written last: shown once after an update from an older one. */
    private static final int WHATS_NEW = 102;
    private static final int REQ_BIND = 1, REQ_CONFIG = 2, REQ_ROLE = 3, REQ_ICON = 4, REQ_WALL = 5, REQ_REBIND = 6;
    /** Widgets from a restored copy, waiting to be bound again (one system dialog at a time). */
    private final java.util.ArrayDeque<Item> rebind = new java.util.ArrayDeque<>();
    private Item rebinding;
    private int rebindId = -1;
    private long roleAskedAt;
    private int windowBlur = -1;
    /** One instance: a new method reference each time never matched the one posted before. */
    private final Runnable nextRebindRun = this::nextRebind;

    void rebindLater(Item it) {
        rebind.add(it);
        handler.removeCallbacks(nextRebindRun);
        handler.post(nextRebindRun);
    }

    private void nextRebind() {
        if (rebinding != null) return;
        while (!rebind.isEmpty()) {
            Item it = rebind.poll();
            android.content.ComponentName cn = android.content.ComponentName.unflattenFromString(it.comp);
            // the app with this widget is not installed: the system's question would only flash by
            if (cn == null || !widgetExists(cn)) continue;
            int id = host.allocateAppWidgetId();
            try {
                if (awm.bindAppWidgetIdIfAllowed(id, cn)) {
                    home.restoreWidget(it, id);
                    continue;
                }
            } catch (RuntimeException e) {
                host.deleteAppWidgetId(id);
                continue;
            }
            rebinding = it;
            rebindId = id;
            try {
                startActivityForResult(new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, cn), REQ_REBIND);
            } catch (RuntimeException e) {
                host.deleteAppWidgetId(id);
                rebinding = null;
                continue;
            }
            return;
        }
    }

    private boolean widgetExists(android.content.ComponentName cn) {
        try {
            for (AppWidgetProviderInfo i : awm.getInstalledProvidersForPackage(cn.getPackageName(), null)) {
                if (cn.equals(i.provider)) return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    /** The app whose icon picture is being chosen (kept while the gallery is open). */
    private String iconFor;

    Store store;
    Apps apps;
    HomeRoot home;
    AppWidgetHost host;
    AppWidgetManager awm;
    private boolean blurSupported;
    private Tilt tilt;
    private int pendingWidget = -1;
    private int appliedRev;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Freshly installed packages to put on the home screen (One UI's "add new apps"). */
    private final Set<String> newPackages = new java.util.HashSet<>();
    private final Runnable reloadApps = new Runnable() {
        @Override public void run() {
            apps.load(store);
            appliedRev = store.rev();
            home.refreshApps();
            for (String p : newPackages) home.addNewPackage(p);
            newPackages.clear();
        }
    };
    private final WallpaperManager.OnColorsChangedListener wallListener = (colors, which) -> {
        if ((which & WallpaperManager.FLAG_SYSTEM) != 0) {
            refreshLook();
            reloadWall();
        }
    };
    private boolean wallRead, returning;
    /** Another screen was in front since the last resume (the launcher was stopped). */
    private boolean leftHome;
    private long pausedUptime;

    /** This window's own: another launcher window that closes later must not switch it off. */
    private final Runnable dotsChanged = () -> home.invalidateIcons();

    private final LauncherApps.Callback appsCallback = new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String p, UserHandle u) {
            apps.evict(p);
            newPackages.remove(p + Apps.suffix(Launcher.this, u));
            scheduleReload();
        }
        @Override public void onPackageAdded(String p, UserHandle u) {
            apps.evict(p);   // a reinstall or an update arrives as "added" too
            scheduleReload();
            // with the profile: a second copy of a messenger is put out as well, not the first one again
            if (store.addNewApps()) newPackages.add(p + Apps.suffix(Launcher.this, u));
        }
        @Override public void onPackageChanged(String p, UserHandle u) {
            apps.evict(p);
            scheduleReload();
        }
        @Override public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { scheduleReload(); }
        @Override public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { scheduleReload(); }
    };

    private void scheduleReload() {
        handler.removeCallbacks(reloadApps);
        handler.postDelayed(reloadApps, 300);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Crash.install(this);
        Backup.watch(this);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);

        store = new Store(this);
        Crash.guard(this, store);
        Perf.created();
        Perf.prime(store.perfOn() || store.perfOverlay());
        Look.update(this, store);
        apps = new Apps(this);
        Apps.live = apps;
        appliedRev = store.rev();
        awm = AppWidgetManager.getInstance(this);
        host = new WidgetBox.Host(this, HOST_ID);
        WindowManager wm = getSystemService(WindowManager.class);
        blurSupported = wm != null && wm.isCrossWindowBlurEnabled();

        // fresh install with an automatic copy from before: start from it instead of defaults
        if (!store.seeded() && Backup.hasAuto()) {
            String json = Backup.readAuto();
            if (json != null && Backup.restore(this, json)) {
                store.clearReload();
                store.setOfferedRestore();
                // the copy is the user's own settings: the one-time upgrade steps are not for it
                store.setSeenVersion(WHATS_NEW);
                Look.update(this, store);
                apps.load(store);
            }
        }
        migrate();
        final long tHome = Perf.now();
        home = new HomeRoot(this);
        Perf.job("Создание рабочего стола", Perf.since(tHome));
        home.setOnApplyWindowInsetsListener((v, ins) -> {
            Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            home.setInsets(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(home);
        Perf.attach(this);
        restorePending(state);
        Perf.setOn(store.perfOn() || store.perfOverlay());
        final android.view.View decor = getWindow().getDecorView();
        decor.getViewTreeObserver().addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener() {
            boolean done;
            @Override public void onDraw() {
                if (done) return;
                done = true;
                Perf.firstFrame();
                decor.post(() -> decor.getViewTreeObserver().removeOnDrawListener(this));
            }
        });
        if (!store.seeded()) {
            home.seedDefaults();
            store.setSeeded(true);
            // a fresh install has nothing to upgrade: the steps below changed the defaults of every
            // new install (glass "Линза" instead of "Прозрачное", swipe on icons off)
            store.setSeenVersion(WHATS_NEW);
            Toast.makeText(this, "Свайп вверх — все приложения. Долгое нажатие — меню и перенос.",
                    Toast.LENGTH_LONG).show();
        }
        apps.la.registerCallback(appsCallback, handler);
        try {
            WallpaperManager.getInstance(this).addOnColorsChangedListener(wallListener, handler);
        } catch (RuntimeException ignored) {
        }
        NotifService.onChange = dotsChanged;
        tilt = new Tilt(this, (x, y) -> home.onTilt(x, y));
        handler.postDelayed(() -> LockWidgets.update(this), 1500);
        EdgeService.sync(this);
        updateBars();
        if (state == null) takeLook(getIntent());
    }

    @Override
    protected void onStart() {
        super.onStart();
        Perf.started(this, true);
        try {
            host.startListening();
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        Perf.started(this, false);
        home.perfOverlay(false);   // the counter's tick does not run behind other apps
        leftHome = true;
        try {
            host.stopListening();
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Perf.setOn(store.perfOn() || store.perfOverlay());
        home.perfOverlay(store.perfOverlay());
        EdgeService.sync(this);   // the overlay permission may have just been given in its settings
        if (store.resetRequested()) {
            store.setResetRequested(false);
            home.resetLayout();
        }
        if (store.reloadRequested()) {
            store.clearReload();
            migrate();
            home.reloadLayout();
        }
        leftHome = false;
        Weather.tick(this);
        if (store.rev() != appliedRev) refreshLook();
        setRequestedOrientation(store.landscape() ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        offerRestore();
        if (WallLayer.canRead() != wallRead
                || ((wallRead || WallLayer.ownCurrent(this)) && !home.wall.active())) reloadWall();
        updateBars();
        if (returning) {
            returning = false;
            // the system's own close animation plays; the home screen only settles in under it
            home.playReturn();
        }
        if (parallaxOn()) tilt.start();
        else tilt.stop();
        if (wantLook != null) {
            openWantedLook();
            return;   // questions and news wait for the next time
        }
        if (store.safeMode()) {
            store.setSafeMode(false);
            tellSafeMode();
        } else if (!store.askedHome()) {
            store.setAskedHome(true);
            requestHomeRole();
        } else if (store.seenVersion() < WHATS_NEW && (store.askedWall() || WallLayer.canRead())) {
            if (store.seenVersion() < 37) {
                // 3.1: a swipe up always opens the app list (quick actions stay in the icon's menu),
                // and the keyboard waits for a tap on the search field
                store.setIconSwipe(false);
                store.setAutoKeyboard(false);
            }
            if (store.seenVersion() < 21) {
                // 2.1: clear liquid glass replaces the colour-washed frost for everyone once
                store.setGlassMode(2);   // clear glass (0 means "Линза" since 2.3.4)
                store.setTint(1);
                store.setFrost(55);
                Look.update(this, store);
                home.applySettings();
            }
            store.setSeenVersion(WHATS_NEW);
            tellNews();
        } else if (!store.askedWall() && !WallLayer.canRead() && (store.parallax() || store.blur())) {
            store.setAskedWall(true);
            new OneDialog(this, "Двигать и размывать обои")
                    .message("Чтобы стекло значков размывало обои, а обои сдвигались при наклоне, "
                            + "лаунчеру нужно прочитать картинку обоев. Android даёт это только через "
                            + "«Доступ ко всем файлам». Файлы лаунчер не трогает, читает только обои.")
                    .buttons("Не сейчас", "Разрешить", () -> openWallAccess(this), false)
                    .show();
        }
    }

    /**
     * Settings saved by an older version, brought up to date once (the number travels with backups,
     * so an old copy restored later is brought up to date too).
     */
    private void migrate() {
        int v = store.dataVersion();
        if (v < 1 && store.glassMode() != 1) {
            // clear and lens glass ignored the density sliders; now they work there, and the values
            // left from before would suddenly put a milky body on everything
            store.setGlass(0);
            store.setDockGlass(0);
            store.setBigGlass(0);
        }
        if (v < 2 && store.seeded() && !store.iconSwipeKnown()) {
            // the swipe up on an icon was on unless switched off; new installs have it off now, and
            // whoever is used to it keeps it
            store.setIconSwipe(true);
        }
        if (v < 2) {
            store.setDataVersion(2);
            Look.update(this, store);
        }
    }

    private void tellNews() {
        new OneDialog(this, "fuzkafx launcher 6.4")
                .message("Часы, как на iPhone. Семь шрифтов, любая толщина, цвет или настоящее стекло. Цифры вытягиваются вместе с "
                        + "виджетом и не толстеют. Удерживайте часы, затем «Настроить».\n\n"
                        + "Экран блокировки. Свои обои с размытием и затемнением, видео и виджеты для LockStar: часы, дата, "
                        + "погода. Часы там настраиваются так же, как на столе. Настройки, раздел «Экран блокировки».\n\n"
                        + "Обои. Картинку или видео можно сразу поставить на главный экран, на блокировку или на оба.")
                .buttons("Закрыть", "Экран блокировки", () -> startActivity(new Intent(this, SettingsActivity.class).putExtra("section", "lock")), false)
                .show();
    }

    /** The launcher got itself out of a row of crashes (see Crash.guard): say what was switched off. */
    private void tellSafeMode() {
        OneDialog d = new OneDialog(this, "Лаунчер несколько раз закрылся")
                .message("Он падал сразу после запуска, поэтому отключены «Стекло на видеочипе» и «Размытие за "
                        + "папкой в половинном размере». Выглядит всё так же, только работает чуть медленнее. "
                        + "Вернуть можно в настройках: «Доступы и копия» → «Для разработчика».");
        if (Crash.last(this) == null) d.buttons("Закрыть", null, null, false);
        else d.buttons("Закрыть", "Отправить отчёт", () -> Crash.share(this), false);
        d.show();
    }

    /** After a reinstall the copy can only be read once access is back: offer it then, once. */
    private void offerRestore() {
        if (store.offeredRestore() || !Backup.hasAuto()) return;
        final String json = Backup.readAuto();
        long installed = 0;
        try {
            installed = getPackageManager().getPackageInfo(getPackageName(), 0).firstInstallTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        store.setOfferedRestore();
        if (json == null || Backup.savedAt(json) >= installed) return;   // our own copy
        new OneDialog(this, "Нашлась копия рабочего стола")
                .message("Вернуть значки, папки и настройки, которые были до переустановки?")
                .buttons("Нет", "Вернуть", () -> {
                    if (Backup.restore(this, json)) {
                        store.clearReload();
                        migrate();
                        home.reloadLayout();
                        refreshLook();
                    }
                }, false)
                .show();
    }

    private void reloadWall() {
        wallRead = WallLayer.canRead();
        home.wall.setLiveWhen(store.liveWhen());
        home.wall.onLoaded = () -> {
            home.drawer.reskin();
            home.lookWall();
        };
        home.wall.reload(Look.labelLight ? 0x66000000 : 0x4DFFFFFF);
        home.drawer.reskin();
    }

    static void openWallAccess(Context c) {
        try {
            c.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + c.getPackageName())));
        } catch (RuntimeException e) {
            try {
                c.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** The panel over the home screen has changed settings, and the home screen has them already. */
    void lookChanged() {
        appliedRev = store.rev();
        updateBars();
    }

    /** The parallax was switched on or off (by the panel over the home screen). */
    void parallaxChanged() {
        if (parallaxOn()) tilt.start();
        else {
            tilt.level();
            home.level();
        }
    }

    /** The settings (or a shortcut to them) ask for the panel over the home screen. */
    private void takeLook(Intent in) {
        final String tab = in == null ? null : in.getStringExtra(LOOK);
        if (tab == null) return;
        in.removeExtra(LOOK);
        wantLook = tab;
    }

    private String wantLook;

    private void openWantedLook() {
        if (wantLook == null) return;
        if (home.getWidth() <= 0) {   // the first moments of the window
            handler.postDelayed(this::openWantedLook, 60);
            return;
        }
        String tab = wantLook;
        wantLook = null;
        home.openLook(tab);
    }

    /** Settings, wallpaper or palette changed: recolor and rebuild. */
    private void refreshLook() {
        Look.update(this, store);
        // names, pictures and the hidden list come from the store too
        apps.load(store);
        apps.clearCache();
        appliedRev = store.rev();
        home.applySettings();
        for (String k : apps.hidden) home.removeApp(k);   // hidden in the settings: off the pages too
        home.ensureAllAppsOnHome();
        updateBars();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausedUptime = android.os.SystemClock.uptimeMillis();
        tilt.stop();   // the sensor only runs while the home screen is in front
    }

    /** Parallax follows the setting and the system "remove animations" switch. */
    private boolean parallaxOn() {
        float scale = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return store.parallax() && scale > 0f;
    }

    /** Pages scroll the wallpaper too, when the wallpaper is wider than the screen. */
    void wallpaperScroll(float pos, int count) {
        android.os.IBinder token = home.getWindowToken();
        if (token == null) return;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            // follows "Прокрутка обоев" (it followed the tilt switch by mistake)
            if (!store.wallScroll() || count < 2) {
                wm.setWallpaperOffsets(token, 0.5f, 0.5f);
                return;
            }
            wm.setWallpaperOffsetSteps(1f / (count - 1), 1f);
            wm.setWallpaperOffsets(token, U.clamp(pos / (count - 1), 0f, 1f), 0.5f);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Perf.detach(this);
        apps.la.unregisterCallback(appsCallback);
        if (Apps.live == apps) Apps.live = null;
        try {
            WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallListener);
        } catch (RuntimeException ignored) {
        }
        if (NotifService.onChange == dotsChanged) NotifService.onChange = null;
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeLook(intent);
        EdgeService.close();
        // Home pressed while already home: close what is open, then the first page. Coming back from
        // an app the system sends the same intent: then the pages stay where they were.
        // Android pauses a resumed activity right before it hands over a new intent, so "was in
        // front" cannot be a flag cleared in onPause (that made Home on the home screen do nothing).
        // Already home: never stopped, and paused only this instant.
        boolean alreadyHome = !leftHome && android.os.SystemClock.uptimeMillis() - pausedUptime < 600;
        if (Intent.ACTION_MAIN.equals(intent.getAction()) && alreadyHome) home.goHome();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        home.onBack();   // a launcher never closes itself
    }

    // ------------------------------------------------------------------ actions

    void launch(Apps.Entry e, View v) {
        Rect r = new Rect();
        v.getGlobalVisibleRect(r);
        // the window opens out of the icon picture itself, not the whole cell with its label
        int ix = 0, iy = 0, iw = v.getWidth(), ih = v.getHeight();
        if (v instanceof android.widget.TextView) {
            Drawable top = ((android.widget.TextView) v).getCompoundDrawables()[1];
            if (top != null) {
                iw = ih = top.getBounds().width();
                ix = (v.getWidth() - iw) / 2;
                iy = v.getPaddingTop();
            }
        }
        if (v.getWidth() > 0 && v.getHeight() > 0 && !r.isEmpty()) {
            float sx = r.width() / (float) v.getWidth(), sy = r.height() / (float) v.getHeight();
            r.set(Math.round(r.left + ix * sx), Math.round(r.top + iy * sy),
                    Math.round(r.left + (ix + iw) * sx), Math.round(r.top + (iy + ih) * sy));
        }
        // no animation of our own: the system's (One UI) opens the app out of the icon given by r,
        // and unlike a custom one it can be interrupted, so quick open-close-open gestures flow
        try {
            apps.la.startMainActivity(e.cn, e.user, r, null);
            store.bumpUsage(e.key);
            returning = true;
        } catch (RuntimeException ex) {
            toast("Не удалось открыть " + e.label);
        }
    }

    /** The app's quick actions, in the order the app ranks them. */
    List<ShortcutInfo> shortcuts(Apps.Entry e) {
        List<ShortcutInfo> out = new ArrayList<>();
        try {
            if (!apps.la.hasShortcutHostPermission()) return out;
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
            q.setPackage(e.cn.getPackageName());
            q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
            List<ShortcutInfo> list = apps.la.getShortcuts(q, e.user);
            if (list == null) return out;
            for (ShortcutInfo si : list) if (si.isEnabled()) out.add(si);
            Collections.sort(out, (a, b) -> a.isDeclaredInManifest() != b.isDeclaredInManifest()
                    ? (a.isDeclaredInManifest() ? -1 : 1) : a.getRank() - b.getRank());
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private static CharSequence label(ShortcutInfo si) {
        return si.getShortLabel() != null ? si.getShortLabel() : si.getLongLabel();
    }

    /** Swipe up on an icon: the chosen quick action, else the app's first one, else the app itself. */
    void quickAction(Apps.Entry e, View from) {
        String want = store.quickAction(e.key);
        List<ShortcutInfo> list = shortcuts(e);
        ShortcutInfo pick = null;
        if (want == null) {
            if (!list.isEmpty()) pick = list.get(0);
        } else if (!want.isEmpty()) {
            for (ShortcutInfo si : list) if (si.getId().equals(want)) pick = si;
        }
        if (pick == null) {
            launch(e, from);
            return;
        }
        try {
            Rect r = new Rect();
            from.getGlobalVisibleRect(r);
            apps.la.startShortcut(pick, r, ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(),
                    from.getHeight()).toBundle());
            store.bumpUsage(e.key);
        } catch (RuntimeException ex) {
            launch(e, from);
        }
    }

    /** Which quick action the swipe up runs for this app. */
    void chooseQuickAction(final Apps.Entry e) {
        final List<ShortcutInfo> list = shortcuts(e);
        String[] names = new String[list.size() + 1];
        names[0] = "Просто открыть приложение";
        String cur = store.quickAction(e.key);
        int sel = cur == null ? (list.isEmpty() ? 0 : 1) : 0;
        for (int i = 0; i < list.size(); i++) {
            CharSequence l = label(list.get(i));
            names[i + 1] = l == null ? list.get(i).getId() : l.toString();
            if (cur != null && cur.equals(list.get(i).getId())) sel = i + 1;
        }
        new OneDialog(this, "Свайп вверх по «" + e.label + "»")
                .choices(names, sel, w -> store.setQuickAction(e.key, w == 0 ? "" : list.get(w - 1).getId()))
                .buttons("Отмена", null, null, false)
                .show();
    }

    /** Quick actions an app publishes (needs to be the default launcher). */
    List<GlassMenu.Row> shortcutRows(Apps.Entry e) {
        List<GlassMenu.Row> rows = new ArrayList<>();
        int dpi = getResources().getDisplayMetrics().densityDpi;
        for (final ShortcutInfo si : shortcuts(e)) {
            if (rows.size() >= 4) break;
            CharSequence label = label(si);
            if (label == null) continue;
            Drawable ic = null;
            try {
                ic = apps.la.getShortcutIconDrawable(si, dpi);
            } catch (RuntimeException ignored) {
            }
            rows.add(new GlassMenu.Row(ic, label, () -> {
                try {
                    apps.la.startShortcut(si, null, null);
                    store.bumpUsage(e.key);
                } catch (RuntimeException ex) {
                    toast("Не удалось открыть");
                }
            }));
        }
        return rows;
    }

    /** Own icon for one app: a picture from the gallery, or back to the style's icon. */
    void changeIcon(final Apps.Entry e) {
        boolean has = store.customIcons().containsKey(e.key);
        String[] opts = has ? new String[]{"Картинка из галереи", "Вернуть обычный значок"}
                : new String[]{"Картинка из галереи"};
        new OneDialog(this, "Значок «" + e.label + "»")
                .choices(opts, -1, w -> {
                    if (w == 1) {
                        store.setCustomIcon(e.key, null);
                        iconsChanged();
                        return;
                    }
                    iconFor = e.key;
                    if (!U.pickPicture(this, REQ_ICON)) {
                        iconFor = null;
                        toast("Нет приложения для выбора картинки");
                    }
                })
                .buttons("Отмена", null, null, false)
                .show();
    }

    /** Square crop of the picture, 256 px, kept in the app's files. */
    private void saveIcon(final String key, final android.net.Uri uri) {
        new Thread(() -> {
            try {
                // sampled: a camera photo at full size does not fit in memory
                android.graphics.Bitmap src = U.decodeUpright(this, uri, 1024);
                int s = Math.min(src.getWidth(), src.getHeight());
                android.graphics.Bitmap sq = android.graphics.Bitmap.createBitmap(src, (src.getWidth() - s) / 2,
                        (src.getHeight() - s) / 2, s, s);
                android.graphics.Bitmap out = android.graphics.Bitmap.createScaledBitmap(sq, 256, 256, true);
                java.io.File dir = Backup.iconDir(this);
                if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("no folder");
                String name = Integer.toHexString(key.hashCode()) + "-" + System.currentTimeMillis() + ".png";
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new java.io.File(dir, name))) {
                    out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo);
                }
                handler.post(() -> {
                    store.setCustomIcon(key, name);
                    iconsChanged();
                });
            } catch (Throwable ex) {
                handler.post(() -> toast("Не получилось взять картинку"));
            }
        }, "icon").start();
    }

    private void iconsChanged() {
        appliedRev = store.rev();
        Look.update(this, store);
        apps.clearCache();
        home.applySettings();
    }

    /** Give an app the user's own name on the home screen and in the app list (empty: the real one). */
    void renameApp(final Apps.Entry e) {
        final OneDialog d = new OneDialog(this, "Имя значка");
        final String own = String.valueOf(e.info.getLabel());
        d.input(e.label.toString(), own)
                .buttons("Отмена", "Готово", () -> {
                    String t = d.inputText().trim();
                    store.setName(e.key, t.equals(own) ? "" : t);
                    apps.load(store);
                    appliedRev = store.rev();
                    home.refreshApps();
                }, false)
                .show();
    }

    void hideApp(Apps.Entry e) {
        Set<String> h = store.hidden();
        h.add(e.key);
        store.setHidden(h);
        apps.hidden = h;
        appliedRev = store.rev();
        home.removeApp(e.key);   // hidden from the pages and folders too, like One UI
        home.drawer.refresh();
        toast("Скрыто. Вернуть можно в настройках: «Главный экран» → «Скрытые приложения»");
    }

    /** Google Discover lives in the Google app; a third-party launcher can only open it there. */
    void openDiscover() {
        Intent in = getPackageManager().getLaunchIntentForPackage("com.google.android.googlequicksearchbox");
        if (in == null) {
            toast("Нужно приложение Google");
            return;
        }
        try {
            startActivity(in, android.app.ActivityOptions.makeCustomAnimation(this, android.R.anim.slide_in_left,
                    android.R.anim.fade_out).toBundle());
        } catch (RuntimeException ex) {
            toast("Не удалось открыть Google");
        }
    }

    void webSearch(String q) {
        if (q.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
            } catch (RuntimeException ignored) {
            }
        }
    }

    void openInfo(Apps.Entry e) {
        try {
            // the page of this very copy: the usual address opens the main profile's one
            if (e.second) apps.la.startAppDetailsActivity(e.cn, e.user, null, null);
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", e.cn.getPackageName(), null)));
        } catch (RuntimeException ignored) {
        }
    }

    void uninstall(Apps.Entry e) {
        try {
            Intent del = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", e.cn.getPackageName(), null));
            if (e.second) del.putExtra(Intent.EXTRA_USER, e.user);
            startActivity(del);
        } catch (RuntimeException ex) {
            toast("Это приложение нельзя удалить");
        }
    }

    void pickLiveWallpaper() {
        if (!U.pickFilm(this, REQ_WALL)) toast("Нет приложения для выбора видео");
    }

    void pickWallpaper() {
        if (!U.pickPicture(this, REQ_WALL)) toast("Нет приложения для выбора картинки");
    }

    /** Draw one of the launcher's wallpapers at the screen's size and set it. where: 0 home, 1 lock, 2 both. */
    void applyWall(final int idx, final int where) {
        final android.graphics.Rect b = getWindowManager().getMaximumWindowMetrics().getBounds();
        toast("Рисую обои…");
        new Thread(() -> {
            String msg = "Обои установлены";
            try {
                android.graphics.Bitmap bmp = Walls.render(idx, Math.min(b.width(), b.height()),
                        Math.max(b.width(), b.height()), true);
                if (where == 1) {
                    WallpaperManager.getInstance(getApplicationContext()).setBitmap(bmp, null, true,
                            WallpaperManager.FLAG_LOCK);
                } else {
                    WallLayer.adopt(this, bmp, where == 2);   // also the launcher's own copy, for the glass
                }
            } catch (Throwable t) {
                android.util.Log.w("fuzkafx", "set wallpaper: " + t);
                msg = "Не получилось установить обои";
            }
            final String m = msg;
            handler.post(() -> {
                toast(m);
                reloadWall();
            });
        }, "set-wallpaper").start();
    }

    /** The weather widget's city: typed by hand, or empty for the phone's location. */
    void askWeatherCity() {
        askWeatherCity(false, null);
    }

    void askWeatherCity(final boolean country, final Runnable after) {
        final OneDialog d = new OneDialog(this, country ? "Страна для погоды" : "Город для погоды");
        d.message(country ? "Нужна, если городов с таким названием несколько. Пусто — любая."
                        : "Погода всегда для этого города, геолокация не нужна. Пусто — по местоположению телефона.")
                .input(country ? store.weatherCountry() : store.weatherCity(), country ? "Например, Казахстан" : "Например, Степногорск")
                .buttons("Отмена", "Готово", () -> {
                    if (country) store.setWeatherCountry(d.inputText().trim());
                    else store.setWeatherCity(d.inputText().trim());
                    if (after != null) after.run();
                    Weather.now = null;
                    Weather.refresh(this, true);
                    home.repaintGlass();
                }, false)
                .show();
    }

    void showSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    /** Swipe down on the home screen opens the notification shade (needs EXPAND_STATUS_BAR). */
    void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Throwable ignored) {
        }
    }

    /** Blur the wallpaper behind the window, 0..1 (drawer opening). */
    void setBlur(float p) {
        if (!blurSupported) return;
        if (home.wall.active()) p = 0f;   // the launcher blurs its own copy of the wallpaper
        try {
            int r = store.blur() ? Math.round(p * U.dp(this, 40) * Look.blur) : 0;
            // only when it changes: it was set again on every frame of the app list's slide
            if (r != windowBlur) {
                windowBlur = r;
                getWindow().setBackgroundBlurRadius(r);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void updateBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(Look.labelLight ? 0 : mask, mask);
            if (store.hideStatusBar()) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.statusBars());
            } else {
                c.show(WindowInsets.Type.statusBars());
            }
        }
    }

    void requestHomeRole() {
        try {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (!rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    roleAskedAt = android.os.SystemClock.uptimeMillis();
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE);
                }
                return;
            }
        } catch (RuntimeException ignored) {
        }
        // skins without the role dialog (some HyperOS, OriginOS, EMUI builds): the settings screen itself
        Oem.openHomeSettings(this);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ widgets

    private boolean pickingWidget;

    void pickWidget() {
        if (pickingWidget) return;   // a second tap while the list is still being read
        pickingWidget = true;
        final PackageManager pm = getPackageManager();
        // a phone has a hundred widgets and each title is a question to the system: not on the
        // thread that draws, the home screen froze for a moment before the list came up
        new Thread(() -> {
            final List<AppWidgetProviderInfo> list = new ArrayList<>();
            // each title once (a sort asking the package manager in every comparison is slow)
            final java.util.Map<AppWidgetProviderInfo, String> names = new java.util.IdentityHashMap<>();
            try {
                for (AppWidgetProviderInfo i : awm.getInstalledProviders()) {
                    if (i.provider.getPackageName().equals(getPackageName())) continue;   // the same ones are here in real glass
                    if ((i.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0) continue;
                    names.put(i, title(pm, i));
                    list.add(i);
                }
            } catch (RuntimeException e) {
                // the ones read so far are offered, and the launcher's own are always there
                android.util.Log.w("fuzkafx", "widgets: " + e);
            }
            final Collator col = Collator.getInstance();
            Collections.sort(list, (a, b) -> col.compare(names.get(a), names.get(b)));
            final List<String> titles = new ArrayList<>();
            for (AppWidgetProviderInfo i : list) titles.add(names.get(i));
            handler.post(() -> {
                pickingWidget = false;
                if (!isDestroyed()) home.showWidgetSheet(list, titles, this::bindWidget);
            });
        }, "widget-list").start();
    }

    private static String title(PackageManager pm, AppWidgetProviderInfo i) {
        String app;
        try {
            app = pm.getApplicationLabel(pm.getApplicationInfo(i.provider.getPackageName(), 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            app = i.provider.getPackageName();
        }
        String w = i.loadLabel(pm);
        return w == null || w.equals(app) ? app : app + " — " + w;
    }

    private void bindWidget(AppWidgetProviderInfo info) {
        int id = host.allocateAppWidgetId();
        try {
            if (awm.bindAppWidgetIdIfAllowed(id, info.provider)) {
                configureOrAdd(id);
            } else {
                pendingWidget = id;
                Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
                i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
                startActivityForResult(i, REQ_BIND);
            }
        } catch (RuntimeException e) {
            // the widget's app was just removed or updated: no crash, no lost id
            pendingWidget = -1;
            host.deleteAppWidgetId(id);
            toast("Этот виджет сейчас недоступен");
        }
    }

    /** A widget waiting for the system's bind or set-up screen survives the activity being recreated. */
    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("pendingWidget", pendingWidget);
        out.putString("iconFor", iconFor);
        out.putInt("rebindId", rebindId);
        if (rebinding != null) {
            try {
                out.putString("rebinding", rebinding.toJson().toString());
            } catch (org.json.JSONException ignored) {
            }
        }
        org.json.JSONArray q = new org.json.JSONArray();
        for (Item it : rebind) {
            try {
                q.put(it.toJson());
            } catch (org.json.JSONException ignored) {
            }
        }
        out.putString("rebindQueue", q.toString());
    }

    private void restorePending(Bundle in) {
        if (in == null) return;
        pendingWidget = in.getInt("pendingWidget", -1);
        iconFor = in.getString("iconFor");
        rebindId = in.getInt("rebindId", -1);
        try {
            String r = in.getString("rebinding");
            if (r != null) rebinding = Item.fromJson(new org.json.JSONObject(r));
            org.json.JSONArray q = new org.json.JSONArray(in.getString("rebindQueue", "[]"));
            for (int i = 0; i < q.length(); i++) rebind.add(Item.fromJson(q.getJSONObject(i)));
        } catch (org.json.JSONException ignored) {
        }
        if (rebinding == null && !rebind.isEmpty()) handler.post(nextRebindRun);
    }

    private void configureOrAdd(int id) {
        AppWidgetProviderInfo info = awm.getAppWidgetInfo(id);
        if (info == null) {
            host.deleteAppWidgetId(id);
            return;
        }
        if (info.configure != null) {
            pendingWidget = id;
            try {
                host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null);
                return;
            } catch (RuntimeException ignored) {
                // fall through: add it without configuration
            }
        }
        home.addWidget(id, info);
    }

    /** requestPermissions codes: contacts for the search, location for the weather. */
    static final int ASK_CONTACTS = 22, ASK_PLACE = 21;

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (res.length == 0) return;   // the question was cut off
        if (req == ASK_CONTACTS) {
            boolean yes = res[0] == PackageManager.PERMISSION_GRANTED;
            store.setContactsRefused(!yes);
            if (!yes) toast("Включить потом: настройки лаунчера, «Доступы и копия»");
            home.drawer.refresh();
            return;
        }
        if (res[0] == PackageManager.PERMISSION_GRANTED) {
            home.applySettings();
            if (req == ASK_PLACE) Weather.refresh(this, true);
        } else if (req == ASK_PLACE && store.weatherCity().isEmpty()) {
            // refused: the weather works for a city typed by hand (the tap seemed to do nothing)
            askWeatherCity();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_WALL) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                final Uri got = data.getData();
                new OneDialog(this, WallLayer.isFilm(this, got) ? "Куда поставить видео" : "Куда поставить картинку")
                        .choices(new String[]{"Главный экран", "Экран блокировки", "Оба экрана"}, -1, where -> {
                            toast("Ставлю обои…");
                            WallLayer.adoptFrom(this, got, where, m -> {
                                toast(m);
                                reloadWall();
                            });
                        }).buttons("Отмена", null, null, false).show();
            }
            return;
        }
        if (req == REQ_ICON) {
            if (res == RESULT_OK && data != null && data.getData() != null && iconFor != null) saveIcon(iconFor, data.getData());
            iconFor = null;
            return;
        }
        if (req == REQ_ROLE) {
            // the dialog was suppressed by the system (cancelled at once): the settings screen instead
            RoleManager rm = getSystemService(RoleManager.class);
            boolean held = rm != null && rm.isRoleHeld(RoleManager.ROLE_HOME);
            if (!held && res == RESULT_CANCELED && android.os.SystemClock.uptimeMillis() - roleAskedAt < 600) {
                Oem.openHomeSettings(this);
            }
            return;
        }
        if (req == REQ_REBIND) {
            Item it = rebinding;
            int rid = rebindId;
            rebinding = null;
            rebindId = -1;
            if (it != null && res == RESULT_OK && awm.getAppWidgetInfo(rid) != null) home.restoreWidget(it, rid);
            else if (rid >= 0) host.deleteAppWidgetId(rid);
            handler.post(nextRebindRun);
            return;
        }
        int id = pendingWidget;
        if (req == REQ_BIND || req == REQ_CONFIG) {
            pendingWidget = -1;
            if (id < 0) return;
            if (res != RESULT_OK) {
                host.deleteAppWidgetId(id);
            } else if (req == REQ_BIND) {
                configureOrAdd(id);
            } else {
                AppWidgetProviderInfo info = awm.getAppWidgetInfo(id);
                if (info != null) home.addWidget(id, info);
                else host.deleteAppWidgetId(id);
            }
        }
    }
}
