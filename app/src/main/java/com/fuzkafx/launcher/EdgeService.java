package com.fuzkafx.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Edge panel over every app: a thin handle on a screen edge (hold it to carry it up, down or to the
 * other side); a swipe from it slides in a glass column with the dock apps and the most used ones.
 * Behind the panel the screen is blurred by the system where the phone supports cross-window blur,
 * dimmed otherwise. A tap beside it, a swipe back to its edge, Back and Home close it.
 */
public final class EdgeService extends Service {
    private static final String CHANNEL = "edge";
    /** The service while its handle is on the screen. */
    private static EdgeService running;
    private WindowManager wm;
    private View handle;
    private FrameLayout panelRoot;

    /** The home screen came up: an open panel does not stay over it. */
    static void close() {
        if (running != null) running.closePanel(true);
    }

    /** Start or stop the panel to match the setting; asks for the overlay permission first. */
    static void sync(Context c) {
        sync(c, false);
    }

    /**
     * ask: open the permission page when it is missing (only when the user just switched the panel
     * on). Without it, a refused permission opened that page by itself after every restart.
     */
    static void sync(Context c, boolean ask) {
        Store s = new Store(c);
        Intent i = new Intent(c, EdgeService.class);
        if (!s.edgePanel()) {
            c.stopService(i);
            return;
        }
        if (!Settings.canDrawOverlays(c)) {
            if (!ask) return;
            try {
                c.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
            }
            return;
        }
        if (running != null) return;   // already there: the home screen asks each time it comes back
        try {
            c.startForegroundService(i);
        } catch (RuntimeException e) {
            android.util.Log.w("fuzkafx", "edge panel: " + e);
        }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Боковая панель", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Боковая панель включена")
                .setContentText("Свайп от полоски у края экрана. Зажмите её, чтобы перенести")
                .setOngoing(true)
                .build();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(7, n);
        }
        wm = getSystemService(WindowManager.class);
        // started again by the system after the permission was taken away: adding the window would
        // throw and take the whole launcher down with it, again and again
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        addHandle();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (!new Store(this).edgePanel() || !Settings.canDrawOverlays(this)) stopSelf();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (running == this) running = null;
        closePanel(false);
        if (handle != null) {
            try {
                wm.removeView(handle);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private int dp(float v) {
        return U.dp(this, v);
    }

    private WindowManager.LayoutParams hlp;
    private boolean left;
    private android.animation.ValueAnimator settle;

    private android.graphics.Rect screen() {
        return wm.getCurrentWindowMetrics().getBounds();
    }

    private int edgeX(boolean onLeft) {
        return onLeft ? 0 : screen().width() - dp(18);
    }

    private int clampY(int y) {
        android.graphics.Rect r = screen();
        return U.clamp(y, dp(48), Math.max(dp(48), r.height() - dp(140) - dp(48)));
    }

    /** The bar hugs its edge: thin while resting, wider and brighter while it is being carried. */
    private void dressHandle(boolean held) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(4));
        g.setColor(held ? 0xB3FFFFFF : 0x40FFFFFF);
        int far = dp(held ? 7 : 10), near = dp(2);
        handle.setBackground(new android.graphics.drawable.InsetDrawable(g, left ? near : far, 0, left ? far : near, 0));
    }

    private void moveHandle(int x, int y) {
        hlp.x = x;
        hlp.y = y;
        try {
            wm.updateViewLayout(handle, hlp);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (handle == null) return;
        // the screen turned: back to the same edge at the same height
        handle.post(() -> moveHandle(edgeX(left), clampY(new Store(this).edgeY() * screen().height() / 1000)));
    }

    private void addHandle() {
        final Store store = new Store(this);
        left = store.edgeLeft();
        handle = new View(this);
        dressHandle(false);
        hlp = new WindowManager.LayoutParams(dp(18), dp(140),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        hlp.gravity = Gravity.TOP | Gravity.LEFT;
        hlp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        hlp.x = edgeX(left);
        hlp.y = clampY(store.edgeY() * screen().height() / 1000);
        handle.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0;
            int sx, sy;
            boolean carry, moved;
            final Runnable hold = () -> {
                // held in place: the handle comes off the edge and follows the finger
                carry = true;
                handle.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                dressHandle(true);
                handle.animate().scaleX(1.25f).scaleY(1.08f).setDuration(Motion.fast()).start();
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                float dx = e.getRawX() - x0, dy = e.getRawY() - y0;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (settle != null) settle.cancel();
                        x0 = e.getRawX();
                        y0 = e.getRawY();
                        sx = hlp.x;
                        sy = hlp.y;
                        carry = moved = false;
                        v.postDelayed(hold, 320);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (carry) {
                            android.graphics.Rect r = screen();
                            moveHandle(U.clamp(sx + Math.round(dx), 0, r.width() - dp(18)), clampY(sy + Math.round(dy)));
                            return true;
                        }
                        if (Math.hypot(dx, dy) > dp(8)) {
                            moved = true;
                            v.removeCallbacks(hold);
                        }
                        // a swipe away from the edge opens the panel
                        if ((left ? dx : -dx) > dp(20) && panelRoot == null) openPanel();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.removeCallbacks(hold);
                        if (carry) {
                            carry = false;
                            drop();
                        } else if (!moved && e.getActionMasked() == MotionEvent.ACTION_UP && panelRoot == null) {
                            openPanel();
                        }
                        return true;
                }
                return false;
            }
        });
        // a swipe that starts on the handle is the panel's, not the system's "back"
        handle.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.setSystemGestureExclusionRects(
                java.util.Collections.singletonList(new android.graphics.Rect(0, 0, r - l, b - t))));
        try {
            wm.addView(handle, hlp);
            running = this;
        } catch (RuntimeException e) {
            handle = null;
            stopSelf();
        }
    }

    /** Let go: the handle glides to the nearer edge and remembers the place. */
    private void drop() {
        android.graphics.Rect r = screen();
        left = hlp.x + dp(9) < r.width() / 2;
        final int from = hlp.x, to = edgeX(left), y = hlp.y;
        new Store(this).setEdgePlace(left, Math.round(y * 1000f / Math.max(1, r.height())));
        handle.animate().scaleX(1f).scaleY(1f).setDuration(Motion.medium()).start();
        settle = android.animation.ValueAnimator.ofInt(from, to);
        settle.setDuration(Motion.slow());
        settle.setInterpolator(new android.view.animation.OvershootInterpolator(1.2f));
        settle.addUpdateListener(a -> moveHandle((int) a.getAnimatedValue(), y));
        settle.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                dressHandle(false);
            }
        });
        settle.start();
    }

    /** Dock apps first, then the most used, without repeats; up to ten. */
    private List<Apps.Entry> favourites(Apps apps, Store store) {
        List<Apps.Entry> out = new ArrayList<>();
        for (Item it : store.load()) {
            if (it.type == Item.APP && it.page == Item.DOCK) {
                Apps.Entry e = apps.get(it.comp);
                if (e != null && !out.contains(e)) out.add(e);
            }
        }
        List<Apps.Entry> all = new ArrayList<>(apps.visible());
        final Map<String, ?> use = store.usageAll();
        java.util.Collections.sort(all, (a, b) -> count(use, b.key) - count(use, a.key));
        for (Apps.Entry e : all) {
            if (out.size() >= 10) break;
            if (!out.contains(e) && count(use, e.key) > 0) out.add(e);
        }
        return out;
    }

    private static int count(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Integer ? (Integer) v : 0;
    }

    /** Everything on the panel's window: closes it with Back and with a swipe towards its edge. */
    private final class Root extends FrameLayout {
        private float x0, y0;

        Root(Context c) {
            super(c);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) closePanel(true);
            return true;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                x0 = e.getX();
                y0 = e.getY();
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = left ? x0 - e.getX() : e.getX() - x0;
                if (dx > dp(20) && dx > Math.abs(e.getY() - y0)) {
                    closePanel(true);
                    return true;
                }
            }
            return false;
        }
    }

    /** Home and the list of recent apps: the system asks everything that floats over apps to go. */
    private final BroadcastReceiver away = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            closePanel(true);
        }
    };

    private void openPanel() {
        final Store store = new Store(this);
        Look.update(this, store);
        // the launcher's own list while it is alive: reading every app again held the panel up
        final Apps apps = Apps.live != null ? Apps.live : new Apps(this);
        Ramp rp = Ramp.system(this);
        boolean blur = wm.isCrossWindowBlurEnabled();

        panelRoot = new Root(this);
        panelRoot.setBackgroundColor(blur ? 0x26000000 : 0x66000000);
        panelRoot.setOnClickListener(v -> closePanel(true));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, dp(16), 0, dp(16));
        GradientDrawable bg = Surface.panel(this, rp, Surface.SHEET);
        if (blur) bg.setColor(U.alpha(Surface.fill(rp), 0xA6));
        col.setBackground(bg);
        col.setClickable(true);
        TextView title = new TextView(this);
        title.setText("Избранное");
        title.setTextColor(rp.t2);
        title.setTextSize(13);
        title.setPadding(0, 0, 0, dp(8));
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(false);
        col.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setGravity(Gravity.CENTER_HORIZONTAL);
        sv.addView(items);
        int px = dp(52);
        for (final Apps.Entry e : favourites(apps, store)) {
            Drawable ic = apps.icon(e);
            ((GlassBg) ic).frost = false;
            TextView t = U.iconView(this, ic, e.label, px, true);
            t.setTextColor(rp.t1);
            t.setShadowLayer(0, 0, 0, 0);
            t.setTextSize(11);
            U.pressable(t);
            t.setOnClickListener(v -> {
                try {
                    android.graphics.Rect r = new android.graphics.Rect();
                    v.getGlobalVisibleRect(r);
                    apps.la.startMainActivity(e.cn, e.user, r, null);
                    store.bumpUsage(e.key);
                } catch (RuntimeException ignored) {
                }
                closePanel(false);
            });
            items.addView(t, new LinearLayout.LayoutParams(dp(84), px + dp(32)));
            // the icons arrive one after another, each sliding in from the panel's edge
            int n = items.getChildCount() - 1;
            t.setAlpha(0f);
            t.setScaleX(0.7f);
            t.setScaleY(0.7f);
            t.setTranslationX(dp(left ? -28 : 28));
            t.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).setStartDelay(70 + n * 28L)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                    .setDuration(Motion.slow()).start();
        }
        col.addView(sv);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT,
                (left ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL);
        cl.leftMargin = cl.rightMargin = dp(10);
        panelRoot.addView(col, cl);

        // it takes the keys (Back closes it) but leaves the keyboard to the app under it
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        if (blur) {
            lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            lp.setBlurBehindRadius(dp(30));
        }
        // the shade covers the whole screen, the status and navigation bars too (it used to stop at
        // them and left lighter strips); the panel itself stays between the bars
        lp.setFitInsetsTypes(0);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        panelRoot.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(0, b.top + dp(8), 0, b.bottom + dp(8));
            return in;
        });
        try {
            wm.addView(panelRoot, lp);
        } catch (RuntimeException e) {
            panelRoot = null;
            return;
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(away, f, RECEIVER_EXPORTED);
        else registerReceiver(away, f);
        col.setTranslationX(dp(left ? -120 : 120));
        col.setTag(left);
        col.setScaleX(0.9f);
        col.setScaleY(0.9f);
        col.setAlpha(0f);
        handle.animate().alpha(0f).setDuration(Motion.fast()).start();   // the panel grows out of it
        panelRoot.setAlpha(0f);
        panelRoot.animate().alpha(1f).setDuration(Motion.medium()).start();
        col.animate().translationX(0f).alpha(1f).scaleX(1f).scaleY(1f)
                .setInterpolator(new android.view.animation.OvershootInterpolator(0.9f)).setDuration(Motion.slow()).start();
    }

    private void closePanel(boolean animate) {
        final FrameLayout root = panelRoot;
        if (root == null) return;
        panelRoot = null;
        unregisterReceiver(away);
        if (handle != null) handle.animate().alpha(1f).setDuration(Motion.medium()).start();
        Runnable gone = () -> {
            try {
                wm.removeView(root);
            } catch (RuntimeException ignored) {
            }
        };
        if (!animate) {
            gone.run();
            return;
        }
        View col = root.getChildAt(0);
        col.animate().translationX(dp(Boolean.TRUE.equals(col.getTag()) ? -120 : 120)).scaleX(0.9f).scaleY(0.9f)
                .alpha(0f).setInterpolator(Motion.EASE_IN).setDuration(Motion.medium()).start();
        root.animate().alpha(0f).setDuration(Motion.medium()).withEndAction(gone).start();
    }
}
