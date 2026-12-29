package com.fuzkafx.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The whole home screen: pages, dock, app drawer, folders, widgets and
 * drag and drop. Layout lives in `items` and is saved by Store.
 */
final class HomeRoot extends FrameLayout implements DrawerView.Host {
    static final int MAX_PAGES = 15;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    final Launcher L;
    final Store store;
    final Apps apps;
    final List<Item> items;
    final DrawerView drawer;
    final WallLayer wall;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int slop;
    private final int longPressMs;

    private final FrameLayout content;
    private final Pager pager;
    private final LinearLayout row;
    private final PageDots dots;
    private CellLayout dock;
    private int dockCols;
    private GlassMenu menu;
    private Item resizing;
    private ResizeFrame frame;
    private int handle = -1;
    private RectF dragAnchor;
    private TextView hotZone;
    private float tiltX, tiltY;
    private final LinearLayout dragBar;
    private final TextView zRemove, zInfo, zDelete;
    private final ImageView dragIcon;
    private final View dropHint;
    private FolderPopup folder;
    /** The wallpaper and the home screen together (blurred as one). */
    private BlurScene scene;

    private final Map<Integer, AppWidgetHostView> widgetViews = new HashMap<>();
    private int cols, rows, pageCount = 2;
    private int insetL, insetT, insetR, insetB;
    private int pagerW, pagerH, iconPx, dockIconPx;
    private DeskSize size;
    private String lastSig = "";

    // touch
    private float downX, downY;
    private boolean tracking, drawerDragging;
    private float drawerP, drawerStartP;
    private VelocityTracker vt;
    private ValueAnimator drawerAnim;
    private final Runnable longPress = new Runnable() {
        @Override public void run() { onLongPress(downX, downY); }
    };
    /** Long press on empty space waits a little longer than on an icon before edit mode. */
    private final Runnable editPress = new Runnable() {
        @Override public void run() {
            if (!tracking || dragging || drawerP > 0f || folder != null || menu != null) return;
            tracking = false;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            enterEdit();
        }
    };
    /** 0 undecided, 1 horizontal (pages), 2 vertical: once a swipe picks an axis the other gestures are off. */
    private int axis;

    private void cancelPress() {
        handler.removeCallbacks(longPress);
        handler.removeCallbacks(editPress);
    }

    // drag and drop
    private boolean dragging, dragMoved, dragAttached, dragFromDrawer;
    private Item dragItem;
    private Item dragFolder;          // folder the dragged app is being taken out of
    private View dragSrc;
    private float dragStartX, dragStartY;
    private int edgeDir;
    private final Runnable edgeRun = new Runnable() {
        @Override public void run() {
            if (!dragging || edgeDir == 0) return;
            pager.snapToPage(pager.currentPage() + edgeDir, true);
            handler.postDelayed(this, 750);
        }
    };

    private static final class Drop {
        boolean valid;
        int page, x, y;
        Item mergeWith;
        RectF rect;
    }

    HomeRoot(Launcher l) {
        super(l);
        L = l;
        live = new java.lang.ref.WeakReference<>(this);
        store = l.store;
        apps = l.apps;
        Context c = l;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        longPressMs = ViewConfiguration.getLongPressTimeout();
        cols = store.cols();
        rows = store.rows();
        items = store.load();
        setClipChildren(false);

        wall = new WallLayer(c);

        // the open folder's icons show the wallpaper too: redrawn whenever it moves

        wall.afterDraw = () -> { if (folder != null) folder.repaint(); };
        // a moving wallpaper: each frame is new behind every tile
        wall.onFrame = () -> { if (drawerP <= 0f) repaintGlass(); };
        // the wallpaper and the home screen in one layer: behind a folder or a menu they are
        // blurred together, one blur per frame instead of one for each
        scene = new BlurScene(c);
        scene.setClipChildren(false);
        scene.addView(wall, new LayoutParams(MATCH, MATCH));

        content = new FrameLayout(c);
        content.setClipChildren(false);
        scene.addView(content, new LayoutParams(MATCH, MATCH));
        addView(scene, new LayoutParams(MATCH, MATCH));

        pager = new Pager(c);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        pager.addView(row, new FrameLayout.LayoutParams(WRAP, MATCH));
        pager.setOnScroll(new Runnable() {
            @Override public void run() { updateDots(); }
        });
        content.addView(pager, new FrameLayout.LayoutParams(MATCH, MATCH));
        pager.setCameraDistance(getResources().getDisplayMetrics().density * 6000);

        dots = new PageDots(c);
        content.addView(dots, new FrameLayout.LayoutParams(MATCH, dp(16), Gravity.BOTTOM));

        dockCols = store.dockCols();
        dock = newDock();
        content.addView(dock, new FrameLayout.LayoutParams(MATCH, dp(88), Gravity.BOTTOM));

        drawer = new DrawerView(c, apps, store, this);
        drawer.setVisibility(GONE);
        addView(drawer, new LayoutParams(MATCH, MATCH));

        dragBar = new LinearLayout(c);
        dragBar.setOrientation(LinearLayout.HORIZONTAL);
        dragBar.setVisibility(GONE);
        dragBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        zRemove = zone("Убрать", R.drawable.ui_remove);
        zInfo = zone("О приложении", R.drawable.ui_info);
        zDelete = zone("Удалить", R.drawable.ui_trash);
        styleDragBar();
        addView(dragBar, new LayoutParams(MATCH, dp(56), Gravity.TOP));

        dropHint = new View(c);
        GradientDrawable hg = new GradientDrawable();
        hg.setCornerRadius(dp(22));
        hg.setColor(0x1AFFFFFF);
        hg.setStroke(Math.max(1, dp(1)), 0x80FFFFFF);
        dropHint.setBackground(hg);
        dropHint.setVisibility(GONE);
        addView(dropHint, new LayoutParams(1, 1));

        dragIcon = new ImageView(c);
        dragIcon.setVisibility(GONE);
        follower = new Motion.Follower(dragIcon);
        addView(dragIcon, new LayoutParams(1, 1));
    }

    private TextView zone(String text, int icon) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setContentDescription(text);
        t.setTag(icon);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dragBar.addView(t, new LinearLayout.LayoutParams(0, MATCH, 1f));
        return t;
    }

    /** Glass bar with three drop zones, like the search field; the zone under the finger lights up. */
    private void styleDragBar() {
        dragBar.setBackground(new GlassBg(getContext(), 0f, dp(24), 0f, false));
        dragBar.setElevation(0f);
        for (TextView z : new TextView[]{zRemove, zInfo, zDelete}) styleZone(z, false);
    }

    private void styleZone(TextView z, boolean hot) {
        Ramp rp = Ramp.wall(getContext());
        boolean del = z == zDelete;
        int fg = hot ? (del ? rp.negative : rp.t1) : rp.t2;
        z.setTextColor(fg);
        Drawable ic = getContext().getDrawable((Integer) z.getTag()).mutate();
        ic.setTint(fg);
        int px = dp(18);
        ic.setBounds(0, 0, px, px);
        // the icon in the text itself, so icon and words are centred together (a compound drawable
        // stays at the left edge of the zone while the words sit in the middle)
        String words = String.valueOf(z.getContentDescription());
        android.text.SpannableString t = new android.text.SpannableString("\u00A0\u00A0" + words);
        t.setSpan(new android.text.style.ImageSpan(ic, android.text.style.DynamicDrawableSpan.ALIGN_CENTER),
                0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        z.setText(t);
        if (hot) {
            GradientDrawable hb = new GradientDrawable();
            hb.setCornerRadius(dp(20));
            hb.setColor(del ? U.alpha(rp.negative, 0x33) : (rp.dark ? 0x26FFFFFF : 0x40FFFFFF));
            z.setBackground(hb);
        } else {
            z.setBackground(null);
        }
    }

    private int dp(float v) { return U.dp(getContext(), v); }

    // ------------------------------------------------------------------ layout

    void setInsets(int l, int t, int r, int b) {
        insetL = l;
        insetT = t;
        insetR = r;
        insetB = b;
        content.setPadding(l, t, r, b);
        drawer.setInsets(l, t, r, b);
        LayoutParams bl = (LayoutParams) dragBar.getLayoutParams();
        bl.topMargin = t + dp(8);
        bl.leftMargin = l + dp(16);
        bl.rightMargin = r + dp(16);
        dragBar.setLayoutParams(bl);
        if (perfView != null) {
            // the frame counter below the status bar and the camera cutout, also after a turn
            LayoutParams pl = (LayoutParams) perfView.getLayoutParams();
            pl.topMargin = t + dp(2);
            perfView.setLayoutParams(pl);
        }
        post(this::relayout);
        post(this::placeLook);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        post(this::relayout);
        post(this::placeLook);
    }

    private void relayout() {
        if (!measureDesk()) return;
        String sig = signature();
        if (!sig.equals(lastSig)) {
            lastSig = sig;
            bindAll();
        }
    }

    /** What the views on the pages were last made for. */
    private String signature() {
        return getWidth() + "x" + getHeight() + "|" + insetL + "," + insetT + "," + insetR + "," + insetB + "|" + cols + "x" + rows
                + "|" + store.iconPct() + "" + store.labels();
    }

    /** The dock, the page indicator and the pages take their places. False while the screen has no size yet. */
    private boolean measureDesk() {
        int W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return false;
        DeskSize z = size = new DeskSize(getContext(), store, cols, rows, dockCols, W - insetL - insetR, H - insetT - insetB);
        dock.setVisibility(store.dockStyle() == 2 || editAmt > 0.98f ? INVISIBLE : VISIBLE);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(z.dockW, z.dockH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dl.bottomMargin = z.dockGap;
        dock.setLayoutParams(dl);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(MATCH, z.dotsH, Gravity.BOTTOM);
        tl.bottomMargin = z.dotsGap;
        dots.setLayoutParams(tl);
        pagerW = z.pageW;
        pagerH = z.pageH;
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(MATCH, MATCH);
        pl.topMargin = z.top;
        pl.bottomMargin = z.below;
        pager.setLayoutParams(pl);
        pager.setPageWidth(pagerW);
        iconPx = z.icon;
        dockIconPx = z.dockIcon;
        if (H > W) Mini.seen = new Mini.Screen(W, H, insetL, insetT, insetR, insetB);
        return true;
    }

    /** The home screen that is running, for pictures of its widgets. */
    private static java.lang.ref.WeakReference<HomeRoot> live = new java.lang.ref.WeakReference<>(null);

    /** Another app's widget as it looks now, null when it is not on screen or cannot be drawn into a picture. */
    static Bitmap widgetPicture(int id) {
        HomeRoot h = live.get();
        AppWidgetHostView v = h == null ? null : h.widgetViews.get(id);
        if (v == null || v.getWidth() <= 0 || v.getHeight() <= 0) return null;
        try {
            Bitmap b = Bitmap.createBitmap(v.getWidth() / 2 + 1, v.getHeight() / 2 + 1, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(b.getWidth() / (float) v.getWidth(), b.getHeight() / (float) v.getHeight());
            WidgetBox.bare = widgetOnGlass(id);
            v.draw(c);
            return b;
        } catch (RuntimeException | OutOfMemoryError e) {   // a widget with pictures kept in the graphics chip
            return null;
        } finally {
            WidgetBox.bare = false;
        }
    }

    /** Another app's widget lies on one sheet of the launcher's glass as large as itself. */
    static boolean widgetOnGlass(int id) {
        HomeRoot h = live.get();
        AppWidgetHostView v = h == null ? null : h.widgetViews.get(id);
        return v instanceof WidgetBox && ((WidgetBox) v).onSheet();
    }

    /** Settings changed: re-read grid and sizes and rebuild everything. */
    void applySettings() {
        endResize();
        closeMenu();
        remakeDesk();
        styleDragBar();
        drawer.reskin();
        store.save(items);
    }

    /** The dock and everything on the pages made anew from the settings. */
    private void remakeDesk() {
        stale.clear();
        cols = store.cols();
        rows = store.rows();
        int idx = content.indexOfChild(dock);
        content.removeView(dock);
        dockCols = store.dockCols();
        dock = newDock();
        content.addView(dock, idx, new FrameLayout.LayoutParams(MATCH, dp(88), Gravity.BOTTOM));
        lastSig = "";
        relayout();
    }

    private CellLayout newDock() {
        CellLayout d = new CellLayout(getContext(), dockCols, 1, dp(8), dp(8));
        dressDock(d);
        return d;
    }

    /** The dock's plate; its glass has a density of its own, independent of the icons. */
    private void dressDock(CellLayout d) {
        if (store.dockStyle() != 0) d.setBackground(null);
        else if (d.getBackground() instanceof GlassBg) ((GlassBg) d.getBackground()).restyle(dp(store.dockRadius()), store.dockGlass() / 40f);
        else d.setBackground(GlassBg.plate(getContext(), dp(store.dockRadius()), store.dockGlass() / 40f));
    }

    /** Notification dots changed: repaint every icon. */
    void invalidateIcons() {
        for (int i = 0; i < dock.getChildCount(); i++) dock.getChildAt(i).invalidate();
        for (int p = 0; p < row.getChildCount(); p++) {
            ViewGroup g = (ViewGroup) row.getChildAt(p);
            for (int i = 0; i < g.getChildCount(); i++) {
                View v = g.getChildAt(i);
                v.invalidate();
                if (v instanceof BigFolder) ((BigFolder) v).repaint();   // its icons are views of their own
                else if (v instanceof StackView) for (BuiltinView b : ((StackView) v).pages) b.invalidate();
            }
        }
        drawer.invalidateIcons();
    }

    /** Glass moved over the wallpaper (scroll, tilt, zoom): redraw the tiles so they show what is under them now. */
    void repaintGlass() {
        dock.invalidate();
        for (int i = 0; i < dock.getChildCount(); i++) dock.getChildAt(i).invalidate();
        // only the pages on screen (their neighbours too while the pages are zoomed out): the others
        // are repainted when they scroll in, and redrawing all of them cost every tilt frame
        float pos = pager.position();
        int margin = editAmt > 0f || dragShrink > 0f ? 1 : 0;
        int first = Math.max(0, (int) Math.floor(pos) - margin);
        int last = Math.min(row.getChildCount() - 1, (int) Math.ceil(pos) + margin);
        for (int p = first; p <= last; p++) {
            ViewGroup g = (ViewGroup) row.getChildAt(p);
            for (int i = 0; i < g.getChildCount(); i++) {
                View v = g.getChildAt(i);
                if (v instanceof TextView || v instanceof BuiltinView) v.invalidate();
                else if (v instanceof StackView) {
                    v.invalidate();
                    for (BuiltinView b : ((StackView) v).pages) b.invalidate();
                }
                else if (v instanceof BigFolder) ((BigFolder) v).repaint();
                else if (v instanceof WidgetBox) ((WidgetBox) v).repaint();
            }
        }
        drawer.repaintGlass();
        if (folder != null) folder.repaint();
        if (editBar != null && editBar.getVisibility() == VISIBLE) {
            for (int i = 0; i < editBar.getChildCount(); i++) {
                View col = editBar.getChildAt(i);
                if (col instanceof ViewGroup) ((ViewGroup) col).getChildAt(0).invalidate();
            }
        }
    }

    private CellLayout pageAt(int p) {
        return p >= 0 && p < row.getChildCount() ? (CellLayout) row.getChildAt(p) : null;
    }

    private final Runnable tellWall = this::tellWallpaper;

    private void tellWallpaper() {
        L.wallpaperScroll(pager.position(), pageCount);
    }

    /** The pages moved: dots, wallpaper, page effect and glass follow. */
    private void updateDots() {
        float pos = pager.position();
        dots.set(pageCount, pos);
        removeCallbacks(tellWall);
        // the launcher's own copy covers the system's wallpaper, which then only needs to know where
        // the pages have stopped: it was a call to another process on every frame
        if (wall.active()) postDelayed(tellWall, 200);
        else tellWallpaper();
        boolean was = wall.dirty();
        wall.setPage(pos, pageCount);
        applyPageEffect();
        // the tiles move over the wallpaper while the pages scroll, even when it stands still
        if (wall.active() || was) repaintGlass();
    }

    private int lastEffect;

    /** Page turn effect: every page is posed from how far it is from the centre of the screen. */
    private void applyPageEffect() {
        int fx = Look.pageEffect;
        if (fx == 0 && lastEffect == 0) return;
        lastEffect = fx;
        float pos = pager.position();
        float w = pagerW;
        for (int i = 0; i < row.getChildCount(); i++) {
            View pg = row.getChildAt(i);
            float o = U.clamp(i - pos, -1f, 1f);   // -1 one page to the left, 0 centred, 1 to the right
            float a = Math.abs(o);
            float tx = 0f, sc = 1f, al = 1f, ry = 0f;
            float px = w / 2f;
            switch (fx) {
                case 1:   // cube: pages are faces that turn around their shared edge
                    px = o < 0 ? w : 0f;
                    ry = 60f * o;
                    al = 1f - 0.4f * a;
                    break;
                case 2:   // stack: the next page waits underneath and grows as the top one leaves
                    if (o > 0) {
                        tx = -o * w;
                        sc = 1f - 0.14f * o;
                        al = 1f - o;
                    }
                    break;
                case 3:   // fade: pages dissolve into each other in place
                    tx = -o * w;
                    al = 1f - a;
                    break;
                case 4:   // carousel: pages shrink and turn away a little
                    sc = 1f - 0.16f * a;
                    ry = -18f * o;
                    al = 1f - 0.5f * a;
                    break;
                default:
            }
            if (a >= 0.999f) {
                // fully off screen: back to its own place, or an invisible page would sit
                // on top of the current one and swallow its touches
                tx = 0f;
                sc = 1f;
                al = 1f;
                ry = 0f;
            }
            pg.setPivotX(px);
            pg.setPivotY(pagerH / 2f);
            pg.setTranslationX(tx);
            pg.setScaleX(sc);
            pg.setScaleY(sc);
            pg.setRotationY(ry);
            pg.setAlpha(al);
        }
    }

    private float rawTiltX, rawTiltY;
    private boolean tiltHeld;
    private float holdX, holdY;
    private final Runnable tiltEase = this::applyTilt;

    /** Phone tilt: icons shift against it (they sit closest), the dock half as much, light follows. */
    void onTilt(float x, float y) {
        rawTiltX = x;
        rawTiltY = y;
        applyTilt();
    }

    /** The tilt is switched off: everything eases back to its place. */
    void level() {
        tiltHeld = true;
        onTilt(0f, 0f);
    }

    /** Tilt fades out smoothly while the app list, a folder or a drag takes over. */
    private void applyTilt() {
        // the app list does not switch the parallax off any more: the wallpaper keeps its tilt
        // there, so nothing jumps to the middle and back while the list opens and closes
        // between the two screens everything is one moving picture: the tilt waits until it arrives
        // (the wallpaper kept leaning under glass that was already drawn, and it snapped at the end)
        if (drawerP > 0f && drawerP < 1f) {
            tiltHeld = true;
            return;
        }
        float gate = (1f - folderAmt) * (1f - dragShrink);
        float x = rawTiltX * gate, y = rawTiltY * gate;
        if (tiltHeld) {
            // arrived: the tilt that built up meanwhile is not applied at once (the wallpaper
            // jerked), it is let in over the next quarter of a second
            tiltHeld = false;
            holdX = tiltX - x;
            holdY = tiltY - y;
        }
        if (holdX != 0f || holdY != 0f) {
            holdX *= 0.86f;
            holdY *= 0.86f;
            if (Math.abs(holdX) < 0.001f && Math.abs(holdY) < 0.001f) holdX = holdY = 0f;
            else {
                removeCallbacks(tiltEase);
                postOnAnimation(tiltEase);
            }
            x += holdX;
            y += holdY;
        }
        if (Math.abs(x - tiltX) < 0.0005f && Math.abs(y - tiltY) < 0.0005f) return;
        Look.lightX = x;
        Look.lightY = y;
        tiltX = x;
        tiltY = y;
        float P = Look.parallax;
        float far = dp(20) * P;
        pager.setTranslationX(-x * far);
        pager.setTranslationY(-y * far);
        pager.setRotationY(x * 5f * P);
        pager.setRotationX(-y * 5f * P);
        dots.setTranslationX(-x * far * 0.45f);
        dock.setTranslationX(-x * far * 0.45f);
        dock.setTranslationY(-y * far * 0.45f);
        wall.setTilt(x * P / 0.6f, y * P / 0.6f);
        // while the app list slides in or out the home screen is one cached layer: redrawing every
        // glass tile on each frame there is what made the transition stutter
        if (drawerP > 0f && drawerP < 1f) return;
        if (folderAmt > 0f || menuAmt > 0f) {
            // under an open folder, menu or dialog the home screen (or the app list) is blurred: its
            // glass is not redrawn on every frame there (it is once the blur is gone); the folder's own is
            if (folder != null) folder.repaint();
        } else if (drawerP >= 1f) drawer.repaintGlass();
        else repaintGlass();
    }

    /** Rebuild every page and the dock from the model. */
    void bindAll() {
        if (pagerW <= 0 || pagerH <= 0) return;
        long t0 = Perf.now();
        bindAllNow();
        Perf.job("Пересборка рабочего стола", Perf.since(t0));
    }

    private void bindAllNow() {
        int cur = pager.currentPage();
        sanitize();
        normalizePages();
        if (learned) {
            learned = false;
            post(() -> store.save(items));   // widgets now carry their provider into copies
        }
        for (AppWidgetHostView v : widgetViews.values()) {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        }
        row.removeAllViews();
        dock.removeAllViews();
        for (int p = 0; p < pageCount; p++) {
            CellLayout pg = new CellLayout(getContext(), cols, rows, size.padH, size.padV);
            pg.setCameraDistance(getResources().getDisplayMetrics().density * 8000);
            row.addView(pg, new LinearLayout.LayoutParams(pagerW, pagerH));
        }
        sizeDrawer();
        dots.setStyle(store.pageIndicator());

        Set<Integer> usedWidgets = new HashSet<>();
        // views of items that did not change are taken over instead of made again (moving one icon
        // made every icon, folder and widget anew: a rebuild took up to 170 ms)
        String stamp = iconPx + "|" + dockIconPx + "|" + store.labels() + "|" + store.dockLabels() + "|" + store.rev()
                + "|" + apps.version + "|" + editing;
        java.util.IdentityHashMap<Item, Object[]> next = new java.util.IdentityHashMap<>();
        for (Item it : new ArrayList<>(items)) {
            String sg = stamp + "|" + signature(it);
            Object[] old = built.get(it);
            View v;
            if (old != null && sg.equals(old[0]) && it.type != Item.WIDGET) {
                v = (View) old[1];
                if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
                v.animate().cancel();
                v.setAlpha(1f);
                v.setScaleX(1f);
                v.setScaleY(1f);
                v.setTranslationX(0f);
                v.setTranslationY(0f);
                v.setRotation(0f);
                v.resetPivot();
                v.setVisibility(VISIBLE);
                if (v.getForeground() instanceof CheckMark) v.setForeground(null);
                markSelectable(v, it);
            } else {
                v = makeView(it);
            }
            if (v == null) continue;
            next.put(it, new Object[]{sg, v});
            if (it.type == Item.WIDGET) usedWidgets.add(it.widgetId);
            if (it.page == Item.DOCK) {
                dock.addView(v, new CellLayout.LP(it.x, 0, 1, 1));
            } else {
                CellLayout cl = pageAt(it.page);
                if (cl != null) cl.addView(v, new CellLayout.LP(it.x, it.y, it.w, it.h));
            }
        }
        widgetViews.keySet().retainAll(usedWidgets);
        for (AppWidgetHostView w : widgetViews.values()) if (w instanceof WidgetBox) ((WidgetBox) w).paint();
        built.clear();
        built.putAll(next);
        if (editing) {
            addPageControls();
            for (int p = 0; p < row.getChildCount(); p++) row.getChildAt(p).setBackground(pageOutline());
        }
        final int page = Math.min(cur, pageCount - 1);
        pager.post(new Runnable() {
            @Override public void run() {
                pager.snapToPage(page, false);
                updateDots();
            }
        });
    }

    private void sizeDrawer() {
        drawer.setIconPx(Math.round(dp(54) * Math.min(store.iconPct() / 100f, 1.15f)),
                store.drawerCols() == 0 ? cols : store.drawerCols());
    }

    /** Views from the last rebuild, with what they were made from. */
    private final java.util.IdentityHashMap<Item, Object[]> built = new java.util.IdentityHashMap<>();

    /** Everything a view is made from, except where it stands. */
    private static String signature(Item it) {
        return it.type + "|" + (it.page == Item.DOCK) + "|" + it.w + "x" + it.h + "|" + it.comp + "|" + it.title + "|"
                + it.color + "|" + it.shape + "|" + it.kids + "|" + it.opts;
    }

    /** What another app's widget stands on: WidgetBox.ITS_OWN, -1 glass like the icons', or how dense the glass is. */
    private int widgetPlate(Item it) {
        return it.opts.optInt("plate", store.widgetGlass() ? -1 : WidgetBox.ITS_OWN);
    }

    private void choosePlate(final Item it) {
        final int[] plates = {WidgetBox.ITS_OWN, -1, 0, 20, 40, 60, 80, 100};
        String[] n = new String[plates.length];
        int sel = 0, now = widgetPlate(it);
        for (int i = 0; i < plates.length; i++) {
            n[i] = i == 0 ? "Как у приложения" : i == 1 ? "Стекло, как у значков" : plates[i] == 0 ? "Стекло, 0%: только кромка" : "Стекло, " + plates[i] + "%";
            if (plates[i] == now) sel = i;
        }
        new OneDialog(L, "Подложка виджета").choices(n, sel, w -> {
            putOpt(it.opts, "plate", plates[w]);
            commit();
        }).buttons("Отмена", null, null, false).show();
    }

    private View makeView(final Item it) {
        boolean inDock = it.page == Item.DOCK;
        int px = inDock ? dockIconPx : iconPx;
        // the dock has its own switch: its labels do not depend on the ones on the pages
        boolean label = inDock ? store.dockLabels() : store.labels();
        switch (it.type) {
            case Item.APP: {
                final Apps.Entry e = apps.get(it.comp);
                if (e == null) return null;
                TextView v = U.iconView(getContext(), apps.icon(e), e.label, px, label);
                v.setTag(it);
                U.pressable(v);
                v.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View x) {
                        if (selecting) toggleSelect(it, x);
                        else L.launch(e, x);
                    }
                });
                markSelectable(v, it);
                return v;
            }
            case Item.FOLDER: {
                if ((it.w > 1 || it.h > 1) && !inDock) {
                    // large folder (One UI 9): apps open right from it
                    BigFolder bf = new BigFolder(getContext(), it, apps, Look.bigLabel && label, new BigFolder.Host() {
                        @Override public void launch(Apps.Entry e, View from) {
                            if (selecting) toggleSelect(it, viewFor(it));
                            else L.launch(e, from);
                        }

                        @Override public void open(Item f, View from) {
                            if (selecting) toggleSelect(it, viewFor(it));
                            else openFolder(f, from);
                        }
                    });
                    bf.setTag(it);
                    // the plate covers exactly the icons it stands in for, not the whole cells
                    bf.setCells(it.w, it.h, px, label);
                    markSelectable(bf, it);
                    return bf;
                }
                TextView v = Mini.folderTile(getContext(), it, apps, px, label);
                if (v == null) return null;
                v.setTag(it);
                U.pressable(v);
                v.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View x) {
                        if (selecting) toggleSelect(it, x);
                        else openFolder(it, x);
                    }
                });
                markSelectable(v, it);
                return v;
            }
            case Item.BUILTIN: {
                if (BuiltinView.STACK.equals(it.comp)) {
                    StackView sv = new StackView(getContext(), it, it.color == 0, this::builtinTap);
                    sv.setTag(it);
                    return sv;
                }
                final BuiltinView bv = new BuiltinView(getContext(), it.comp, it.color == 0, true);
                bv.setOpts(it.opts);
                bv.setTag(it);
                U.pressable(bv);
                bv.setOnClickListener(x -> builtinTap(bv));
                return bv;
            }
            case Item.WIDGET: {
                AppWidgetHostView hv = widgetViews.get(it.widgetId);
                if (hv == null) {
                    AppWidgetProviderInfo info = L.awm.getAppWidgetInfo(it.widgetId);
                    if (info == null) return null;
                    hv = L.host.createView(L, it.widgetId, info);
                    widgetViews.put(it.widgetId, hv);
                }
                if (hv.getParent() instanceof ViewGroup) ((ViewGroup) hv.getParent()).removeView(hv);
                hv.setTag(it);
                if (hv instanceof WidgetBox) ((WidgetBox) hv).stand(widgetPlate(it));
                return hv;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ model

    /** sanitize() learned which app a widget belongs to, or an app's new name: worth saving. */
    private boolean learned;

    /** A widget from a copy, bound again under a new id: back to the place it had. */
    void restoreWidget(Item it, int id) {
        it.widgetId = id;
        for (Item o : items) {
            if (o != it && o.page == it.page && o.overlaps(it.x, it.y, it.w, it.h)) {
                if (!placeAnywhere(it, Math.max(0, it.page))) {
                    L.host.deleteAppWidgetId(id);
                    return;
                }
                break;
            }
        }
        if (it.id == 0) it.id = store.nextId();
        items.add(it);
        commit();
    }

    /** Drops apps that were uninstalled, folds single-app folders, keeps everything inside the grid. */
    private void sanitize() {
        boolean appsKnown = !apps.all().isEmpty();
        List<Item> add = new ArrayList<>();
        Iterator<Item> itr = items.iterator();
        while (itr.hasNext()) {
            Item it = itr.next();
            if (it.type == Item.APP) {
                if (appsKnown && apps.get(it.comp) == null) {
                    String now = apps.moved(it.comp);
                    if (now == null) {
                        itr.remove();
                    } else {
                        it.comp = now;
                        learned = true;
                    }
                }
            } else if (it.type == Item.FOLDER) {
                if (appsKnown) {
                    java.util.ListIterator<String> k = it.kids.listIterator();
                    while (k.hasNext()) {
                        String key = k.next();
                        if (apps.get(key) != null) continue;
                        String now = apps.moved(key);
                        if (now == null || it.kids.contains(now)) {
                            k.remove();
                        } else {
                            k.set(now);
                            learned = true;
                        }
                    }
                }
                if (it.kids.isEmpty()) {
                    itr.remove();
                } else if (it.kids.size() == 1) {
                    Item a = new Item(Item.APP);
                    a.id = store.nextId();
                    a.comp = it.kids.get(0);
                    a.page = it.page;
                    a.x = it.x;
                    a.y = it.y;
                    add.add(a);
                    itr.remove();
                }
            } else if (it.type == Item.WIDGET) {
                AppWidgetProviderInfo info = L.awm.getAppWidgetInfo(it.widgetId);
                if (info == null) {
                    L.host.deleteAppWidgetId(it.widgetId);
                    itr.remove();
                    // from a copy (another install): the widget is bound again in the same place
                    if (it.comp != null && !it.comp.isEmpty()) L.rebindLater(it);
                } else if (!info.provider.flattenToString().equals(it.comp)) {
                    it.comp = info.provider.flattenToString();
                    learned = true;
                }
            }
        }
        items.addAll(add);
        List<Item> lost = new ArrayList<>();
        for (Item it : items) {
            boolean out = it.page == Item.DOCK
                    ? it.x >= dockCols || it.isWidget() || it.w > 1 || it.h > 1
                    : it.page < 0 || it.page >= MAX_PAGES || it.x + it.w > cols || it.y + it.h > rows;
            if (out) lost.add(it);
        }
        for (Item it : lost) {
            it.w = Math.min(it.w, cols);
            it.h = Math.min(it.h, rows);
            it.page = -2;
        }
        for (Item it : lost) if (!placeAnywhere(it, 0)) items.remove(it);
    }

    /** Remove empty pages in the middle and keep exactly one empty page at the end. */
    private void normalizePages() {
        TreeSet<Integer> used = new TreeSet<>();
        for (Item it : items) if (it.page >= 0) used.add(it.page);
        Map<Integer, Integer> map = new HashMap<>();
        int n = 0;
        for (int p : used) map.put(p, n++);
        for (Item it : items) if (it.page >= 0) it.page = map.get(it.page);
        // an added screen that now holds something is an ordinary one: without this a new empty
        // screen appeared after every icon put on an added screen
        if (usedPagesSeen >= 0 && n > usedPagesSeen && store.extraPages() > 0) {
            store.setExtraPages(Math.max(0, store.extraPages() - (n - usedPagesSeen)));
        }
        usedPagesSeen = n;
        // no automatic empty screen at the end any more: only the ones the user added
        pageCount = Math.min(MAX_PAGES, Math.max(1, n) + store.extraPages());
    }

    /** Screens in use at the last count, -1 before the first (and after a restore). */
    private int usedPagesSeen = -1;

    private boolean free(int page, int x, int y, int w, int h, Item ignore) {
        if (x < 0 || y < 0 || x + w > cols || y + h > rows) return false;
        for (Item o : items) if (o != ignore && o.page == page && o.overlaps(x, y, w, h)) return false;
        return true;
    }

    /** First free spot from `startPage` on (wrapping around). */
    private boolean placeAnywhere(Item it, int startPage) {
        for (int i = 0; i < MAX_PAGES; i++) {
            int p = (startPage + i) % MAX_PAGES;
            for (int y = 0; y <= rows - it.h; y++) {
                for (int x = 0; x <= cols - it.w; x++) {
                    if (free(p, x, y, it.w, it.h, it)) {
                        it.page = p;
                        it.x = x;
                        it.y = y;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void removeItem(Item it) {
        items.remove(it);
        if (it.type == Item.WIDGET) {
            L.host.deleteAppWidgetId(it.widgetId);
            widgetViews.remove(it.widgetId);
        }
    }

    /** Model changed: redraw and save. */
    void commit() {
        bindAll();
        store.save(items);
    }

    /** First start: common apps in the dock, installed apps on the first two pages. */
    void seedDefaults() {
        items.clear();
        PackageManager pm = getContext().getPackageManager();
        Intent[] dockIntents = {
                new Intent(Intent.ACTION_DIAL),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
                new Intent(Settings.ACTION_SETTINGS),
        };
        Set<String> used = new HashSet<>();
        int slot = 0;
        for (Intent in : dockIntents) {
            Apps.Entry e = entryFor(pm, in);
            if (e == null || used.contains(e.key)) continue;
            Item it = new Item(Item.APP);
            it.id = store.nextId();
            it.comp = e.key;
            it.page = Item.DOCK;
            it.x = slot++;
            items.add(it);
            used.add(e.key);
        }
        for (Apps.Entry e : apps.all()) {
            if (used.contains(e.key)) continue;
            if (e.second || (e.system && !apps.hasLogo(e))) continue;
            Item it = new Item(Item.APP);
            it.comp = e.key;
            if (!placeAnywhere(it, 0) || it.page >= 2) break;
            it.id = store.nextId();
            items.add(it);
            used.add(e.key);
        }
        store.save(items);
    }

    private Apps.Entry entryFor(PackageManager pm, Intent in) {
        try {
            ResolveInfo ri = pm.resolveActivity(in, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri == null || ri.activityInfo == null) return null;
            String pkg = ri.activityInfo.packageName;
            if ("android".equals(pkg)) return null;
            for (Apps.Entry e : apps.all()) if (!e.second && e.cn.getPackageName().equals(pkg)) return e;
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    /** A backup was restored into the store: take its layout. */
    void reloadLayout() {
        for (AppWidgetHostView v : widgetViews.values()) {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        }
        widgetViews.clear();
        items.clear();
        items.addAll(store.load());
        usedPagesSeen = -1;
        lastSig = "";
        applySettings();
    }

    void resetLayout() {
        for (Item it : items) if (it.type == Item.WIDGET) L.host.deleteAppWidgetId(it.widgetId);
        widgetViews.clear();
        seedDefaults();
        commit();
    }

    void addToHome(Apps.Entry e) {
        Item it = new Item(Item.APP);
        it.comp = e.key;
        if (!placeAnywhere(it, pager.currentPage())) {
            toast("Нет свободного места");
            return;
        }
        it.id = store.nextId();
        items.add(it);
        commit();
        final int p = it.page;
        pager.postDelayed(new Runnable() {
            @Override public void run() { pager.snapToPage(p, true); }
        }, 50);
    }

    /** A new app was installed (pkg is its Apps.Entry.pkgKey): its icon(s) go on the home screen once. */
    void addNewPackage(String pkg) {
        for (Apps.Entry e : apps.visible()) {
            if (!e.pkgKey.equals(pkg)) continue;
            boolean present = false;
            for (Item it : items) {
                if ((it.type == Item.APP && e.key.equals(it.comp)) || (it.type == Item.FOLDER && it.kids.contains(e.key))) {
                    present = true;
                    break;
                }
            }
            if (present) continue;
            Item it = new Item(Item.APP);
            it.comp = e.key;
            addToHomeQuiet(it);
        }
    }

    /** A widget was bound (and configured): put it on the current page, or the next one with room. */
    void addWidget(int id, AppWidgetProviderInfo info) {
        float cw = Math.max(1f, (pagerW - 2f * dp(8)) / cols);   // the pages' own side padding
        float ch = Math.max(1f, (pagerH - 2f * dp(4)) / rows);
        Item it = new Item(Item.WIDGET);
        it.widgetId = id;
        it.w = WidgetBox.cells(info.targetCellWidth, info.minResizeWidth, info.minWidth, cw, cols);
        it.h = WidgetBox.cells(info.targetCellHeight, info.minResizeHeight, info.minHeight, ch, rows);
        if (!placeAnywhere(it, pager.currentPage())) {
            L.host.deleteAppWidgetId(id);
            toast("Нет места для виджета");
            return;
        }
        it.id = store.nextId();
        items.add(it);
        commit();
        final int p = it.page;
        pager.postDelayed(new Runnable() {
            @Override public void run() { pager.snapToPage(p, true); }
        }, 50);
    }

    /** A tap on one of the launcher's widgets (also a page of a stack). */
    private void builtinTap(BuiltinView bv) {
        if (selecting) return;
        if (bv.tap()) return;
        Intent in = bv.intent();
        if (in == null) {
            drawer.searchOnce = true;
            animateDrawer(true);
            return;
        }
        try {
            L.startActivity(in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            toast("Нет приложения для этого");
        }
    }

    // ------------------------------------------------------------------ widget settings

    private static final String[] INKS = {"Авто", "Белый", "Тёмный"};

    /** The settings of one of the launcher's widgets: a list, each line opens its choice. */
    void showWidgetSettings(final Item it) {
        if (BuiltinView.CLOCK.equals(it.comp)) {
            showClock(it, it.opts, true);
            return;
        }
        final List<String> labels = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        final Runnable again = () -> showWidgetSettings(it);
        if (BuiltinView.STACK.equals(it.comp)) {
            final List<String> in = StackView.kinds(it);
            StringBuilder sb = new StringBuilder();
            for (String k : in) sb.append(sb.length() == 0 ? "" : ", ").append(BuiltinView.title(k));
            labels.add("#Стопка");
            acts.add(null);
            labels.add("Виджеты: " + sb);
            acts.add(() -> {
                final String[] all = BuiltinView.STACKABLE;
                String[] names = new String[all.length];
                final boolean[] on = new boolean[all.length];
                for (int i = 0; i < all.length; i++) {
                    names[i] = BuiltinView.title(all[i]);
                    on[i] = in.contains(all[i]);
                }
                new OneDialog(L, "Что листать в стопке").multi(names, on).buttons("Отмена", "Готово", () -> {
                    org.json.JSONArray a = new org.json.JSONArray();
                    // keep the order they had, new ones at the end
                    for (String k : in) for (int i = 0; i < all.length; i++) if (all[i].equals(k) && on[i]) a.put(k);
                    for (int i = 0; i < all.length; i++) if (on[i] && !in.contains(all[i])) a.put(all[i]);
                    if (a.length() == 0) {
                        toast("В стопке должен быть хотя бы один виджет");
                    } else {
                        putOpt(it.opts, "kinds", a);
                        putOpt(it.opts, "page", 0);
                        commit();
                    }
                    again.run();
                }, false).show();
            });
            final boolean smart = it.opts.optBoolean("smart", true);
            labels.add("Показывать плеер, когда играет музыка: " + (smart ? "да" : "нет"));
            acts.add(() -> {
                putOpt(it.opts, "smart", !smart);
                commit();
                again.run();
            });
            final boolean auto = it.opts.optBoolean("auto", false);
            labels.add("Листать самой\nКаждые 9 секунд: " + (auto ? "да" : "нет"));
            acts.add(() -> {
                putOpt(it.opts, "auto", !auto);
                commit();
                again.run();
            });
            labels.add("#Виджеты внутри");
            acts.add(null);
            for (final String k : in) {
                labels.add(BuiltinView.title(k) + ": настроить");
                acts.add(() -> {
                    org.json.JSONObject o = it.opts.optJSONObject("o_" + k);
                    if (o == null) {
                        o = new org.json.JSONObject();
                        putOpt(it.opts, "o_" + k, o);
                    }
                    kindSettings(it, k, o, BuiltinView.title(k), again);
                });
            }
            labels.add("Разобрать стопку на виджеты");
            acts.add(() -> splitStack(it));
        } else {
            kindRows(it, it.comp, it.opts, labels, acts, again);
        }
        labels.add("#Плашка");
        acts.add(null);
        final int[] plates = {-1, 0, 20, 40, 60, 80, 100};
        final int pl = it.opts.optInt("plate", -1);
        labels.add("Плотность: " + (pl < 0 ? "как у значков" : pl + "%"));
        acts.add(() -> {
            String[] n = new String[plates.length];
            int sel = 0;
            for (int i = 0; i < plates.length; i++) {
                n[i] = plates[i] < 0 ? "Как у значков" : plates[i] == 0 ? "0% — только кромка" : plates[i] + "%";
                if (plates[i] == pl) sel = i;
            }
            new OneDialog(L, "Плотность плашки").choices(n, sel, w -> {
                putOpt(it.opts, "plate", plates[w]);
                commit();
                again.run();
            }).buttons("Отмена", null, null, false).show();
        });
        labels.add("Стеклянный фон: " + (it.color == 0 ? "да" : "нет"));
        acts.add(() -> {
            it.color = it.color == 0 ? 1 : 0;
            commit();
            again.run();
        });
        new OneDialog(L, BuiltinView.title(it.comp)).rows(labels.toArray(new String[0]),
                i -> acts.get(i).run()).buttons(null, "Готово", null, false).show();
    }

    /** The clock's own sheet: `it` itself, or a page of a stack (o: its settings there). */
    private void showClock(final Item it, final org.json.JSONObject o, final boolean alone) {
        closeMenu();
        closeSheet();
        RectF at = cellRect(it);
        final BuiltinView[] live = {null};
        CellLayout pg = pageAt(it.page);
        for (int i = 0; pg != null && alone && i < pg.getChildCount(); i++) {
            if (pg.getChildAt(i).getTag() == it && pg.getChildAt(i) instanceof BuiltinView) live[0] = (BuiltinView) pg.getChildAt(i);
        }
        sheet = new ClockSheet(getContext(), o, at == null || at.height() <= 0 ? 2f : at.width() / at.height(), getHeight(), insetB, new ClockSheet.Host() {
            @Override public void changed(boolean done) {
                if (live[0] != null) {
                    live[0].setOpts(o);
                    if (done) store.save(items);
                } else if (done) {
                    commit();
                }
            }

            @Override public void stretch() {
                closeSheet();
                startResize(it);
                toast("Тяните за нижний край: цифры вытянутся");
            }

            @Override public Boolean plate() { return alone ? it.color == 0 : null; }

            @Override public void setPlate(boolean on) {
                it.color = on ? 0 : 1;
                commit();
                CellLayout p = pageAt(it.page);
                for (int i = 0; p != null && i < p.getChildCount(); i++) {
                    if (p.getChildAt(i).getTag() == it && p.getChildAt(i) instanceof BuiltinView) live[0] = (BuiltinView) p.getChildAt(i);
                }
            }

            @Override public void colour(int start, java.util.function.IntConsumer pick) {
                final ColorPicker cp = new ColorPicker(getContext(), start, Ramp.system(getContext()));
                new OneDialog(L, "Цвет часов").content(cp).buttons("Отмена", "Готово", () -> pick.accept(cp.color()), false).show();
            }
        }, this::closeSheet);
        addView(sheet, new LayoutParams(MATCH, MATCH));
        sheet.show();
    }

    private void kindSettings(final Item it, String kind, org.json.JSONObject o, String title, final Runnable back) {
        if (BuiltinView.CLOCK.equals(kind)) {
            showClock(it, o, false);
            return;
        }
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        kindRows(it, kind, o, labels, acts, () -> kindSettings(it, kind, o, title, back));
        new OneDialog(L, title).rows(labels.toArray(new String[0]), i -> acts.get(i).run())
                .buttons("Назад", "Готово", null, false).onNegative(back).show();
    }

    /** The settings lines of one kind of widget, writing into `o`. */
    private void kindRows(final Item it, String kind, final org.json.JSONObject o, List<String> labels,
                          List<Runnable> acts, final Runnable again) {
        switch (kind) {
            case BuiltinView.MUSIC: {
                final String app = o.optString("app", "");
                labels.add("#Плеер");
                acts.add(null);
                labels.add("Открывать: " + (app.isEmpty() ? "тот, что играл" : appName(app)));
                acts.add(() -> pickPlayer(o, again));
                final boolean auto = o.optBoolean("autoplay", true);
                labels.add("Сразу включать музыку\nПо нажатию на виджет: " + (auto ? "да" : "нет"));
                acts.add(() -> {
                    putOpt(o, "autoplay", !auto);
                    commit();
                    again.run();
                });
                break;
            }
            case BuiltinView.WEATHER: {
                String city = store.weatherCity();
                labels.add("#Место");
                acts.add(null);
                labels.add("Город\nПусто — там, где телефон: " + (city.isEmpty() ? "по геолокации" : city));
                acts.add(() -> L.askWeatherCity(false, again));
                String country = store.weatherCountry();
                labels.add("Страна\nЕсли городов с таким названием несколько: " + (country.isEmpty() ? "любая" : country));
                acts.add(() -> L.askWeatherCity(true, again));
                final int[] hrs = {1, 3, 6, 12, 24};
                final int hour = store.weatherHours();
                labels.add("#Автообновление");
                acts.add(null);
                labels.add("Как часто\nКнопка на виджете обновляет всегда: " + "раз в " + hour + " ч");
                acts.add(() -> {
                    String[] names = new String[hrs.length];
                    int at = 1;
                    for (int i = 0; i < hrs.length; i++) {
                        names[i] = "Раз в " + hrs[i] + " ч";
                        if (hrs[i] == hour) at = i;
                    }
                    new OneDialog(L, "Как часто обновлять погоду").choices(names, at, w -> {
                        store.setWeatherHours(hrs[w]);
                        again.run();
                    }).show();
                });
                final int[] lvl = {0, 10, 20, 30, 50};
                final int minB = store.weatherMinBattery();
                labels.add("Заряд батареи\nНиже — само не обновляется: " + (minB == 0 ? "любой" : "от " + minB + "%"));
                acts.add(() -> {
                    String[] names = new String[lvl.length];
                    int at = 2;
                    for (int i = 0; i < lvl.length; i++) {
                        names[i] = lvl[i] == 0 ? "При любом заряде" : "От " + lvl[i] + "%";
                        if (lvl[i] == minB) at = i;
                    }
                    new OneDialog(L, "Заряд для обновления погоды").choices(names, at, w -> {
                        store.setWeatherMinBattery(lvl[w]);
                        again.run();
                    }).show();
                });
                final boolean f = o.optBoolean("fahrenheit", false);
                labels.add("#Показ");
                acts.add(null);
                final int site = U.clamp(store.weatherSite(), 0, Weather.SITES.length - 1);
                labels.add("Сайт прогноза\nОткрывается по нажатию на виджет: " + Weather.SITES[site]);
                acts.add(() -> new OneDialog(L, "Сайт прогноза").choices(Weather.SITES, site, w -> {
                    store.setWeatherSite(w);
                    again.run();
                }).buttons("Отмена", null, null, false).show());
                labels.add("Градусы: " + (f ? "°F" : "°C"));
                acts.add(() -> {
                    putOpt(o, "fahrenheit", !f);
                    commit();
                    again.run();
                });
                final boolean place = o.optBoolean("place", true);
                labels.add("Название города: " + (place ? "да" : "нет"));
                acts.add(() -> {
                    putOpt(o, "place", !place);
                    commit();
                    again.run();
                });
                break;
            }
            case BuiltinView.CLOCK: {
                final String[] styles = {"Как в настройках", "Крупные цифры", "Две строки", "Стрелки"};
                int cur = o.optInt("style", -1) + 1;
                labels.add("#Часы");
                acts.add(null);
                labels.add("Вид: " + styles[U.clamp(cur, 0, 3)]);
                acts.add(() -> new OneDialog(L, "Вид часов").choices(styles, U.clamp(o.optInt("style", -1) + 1, 0, 3), w -> {
                    putOpt(o, "style", w - 1);
                    commit();
                    again.run();
                }).buttons("Отмена", null, null, false).show());
                break;
            }
            default:
        }
        final int[] sizes = {70, 85, 100, 115, 130, 150};
        final int tp = o.optInt("textPct", 100);
        labels.add("#Текст");
        acts.add(null);
        labels.add("Размер: " + tp + "%");
        acts.add(() -> {
            String[] n = new String[sizes.length];
            int sel = 2;
            for (int i = 0; i < sizes.length; i++) {
                n[i] = sizes[i] + "%";
                if (sizes[i] == tp) sel = i;
            }
            new OneDialog(L, "Размер текста").choices(n, sel, w -> {
                putOpt(o, "textPct", sizes[w]);
                commit();
                again.run();
            }).buttons("Отмена", null, null, false).show();
        });
        final int ink = U.clamp(o.optInt("ink", 0), 0, 2);
        labels.add("Цвет: " + INKS[ink]);
        acts.add(() -> new OneDialog(L, "Цвет текста").choices(INKS, ink, w -> {
            putOpt(o, "ink", w);
            commit();
            again.run();
        }).buttons("Отмена", null, null, false).show());
    }

    private static boolean stackable(Item it) {
        if (BuiltinView.STACK.equals(it.comp)) return true;
        for (String k : BuiltinView.STACKABLE) if (k.equals(it.comp)) return true;
        return false;
    }

    /** Widget dropped on a widget: the one below becomes a stack holding both (or takes it in). */
    private void mergeIntoStack(Item moving, Item target, boolean attached) {
        List<String> kinds = BuiltinView.STACK.equals(target.comp) ? StackView.kinds(target) : new ArrayList<>();
        org.json.JSONObject opts = BuiltinView.STACK.equals(target.comp) ? target.opts : new org.json.JSONObject();
        if (!BuiltinView.STACK.equals(target.comp)) {
            kinds.add(target.comp);
            putOpt(opts, "o_" + target.comp, target.opts);
        }
        List<String> add = BuiltinView.STACK.equals(moving.comp) ? StackView.kinds(moving) : new ArrayList<>();
        if (!BuiltinView.STACK.equals(moving.comp)) add.add(moving.comp);
        for (String k : add) {
            if (kinds.contains(k)) continue;
            kinds.add(k);
            org.json.JSONObject o = BuiltinView.STACK.equals(moving.comp) ? moving.opts.optJSONObject("o_" + k) : moving.opts;
            if (o != null) putOpt(opts, "o_" + k, o);
        }
        putOpt(opts, "kinds", new org.json.JSONArray(kinds));
        putOpt(opts, "page", kinds.size() - 1);   // shows the one just added
        target.comp = BuiltinView.STACK;
        target.opts = opts;
        if (target.h < 2 && free(target.page, target.x, target.y, target.w, 2, target)) target.h = 2;
        if (attached) items.remove(moving);
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    /** Takes a stack apart: each of its widgets on its own, the first where the stack was. */
    private void splitStack(Item st) {
        List<String> kinds = StackView.kinds(st);
        int page = Math.max(0, st.page);
        items.remove(st);
        boolean first = true;
        List<String> left = new ArrayList<>();
        for (String k : kinds) {
            Item w = new Item(Item.BUILTIN);
            w.comp = k;
            int[] sp = BuiltinView.span(k, cols);
            w.w = U.clamp(sp[0], 1, cols);
            w.h = U.clamp(sp[1], 1, rows);
            org.json.JSONObject o = st.opts.optJSONObject("o_" + k);
            if (o != null) w.opts = o;
            w.color = st.color;
            boolean placed = false;
            if (first && free(page, st.x, st.y, w.w, w.h, w)) {
                w.page = page;
                w.x = st.x;
                w.y = st.y;
                placed = true;
            }
            if (!placed) placed = placeAnywhere(w, page);
            if (placed) {
                w.id = store.nextId();
                items.add(w);
            } else {
                left.add(BuiltinView.title(k));
            }
            first = false;
        }
        commit();
        if (!left.isEmpty()) toast("Не поместились: " + android.text.TextUtils.join(", ", left));
    }

    private static void putOpt(org.json.JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (org.json.JSONException ignored) {
        }
    }

    private String appName(String pkg) {
        try {
            android.content.pm.PackageManager pm = getContext().getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    /** Players first (apps that play media), then every app. */
    private void pickPlayer(final org.json.JSONObject o, final Runnable again) {
        android.content.pm.PackageManager pm = getContext().getPackageManager();
        final List<String> pkgs = new ArrayList<>();
        try {
            for (android.content.pm.ResolveInfo r : pm.queryIntentServices(
                    new Intent("android.media.browse.MediaBrowserService"), 0)) {
                if (!pkgs.contains(r.serviceInfo.packageName)) pkgs.add(r.serviceInfo.packageName);
            }
            for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC), 0)) {
                if (!pkgs.contains(r.activityInfo.packageName)) pkgs.add(r.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
        }
        List<String> keep = new ArrayList<>();
        for (String p : pkgs) if (pm.getLaunchIntentForPackage(p) != null) keep.add(p);
        final List<String> list = keep;
        java.util.Collections.sort(list, (a, b) -> appName(a).compareToIgnoreCase(appName(b)));
        final List<String> names = new ArrayList<>();
        names.add("Тот плеер, что играл последним");
        for (String p : list) names.add(appName(p));
        names.add("Другое приложение…");
        new OneDialog(L, "Что открывать по нажатию").choices(names.toArray(new String[0]), -1, w -> {
            if (w == 0) {
                putOpt(o, "app", "");
            } else if (w == names.size() - 1) {
                final List<Apps.Entry> all = new ArrayList<>(apps.visible());
                all.removeIf(e -> e.second);   // the player is opened by its package: the phone's own copy
                String[] an = new String[all.size()];
                for (int i = 0; i < an.length; i++) an[i] = all.get(i).label.toString();
                new OneDialog(L, "Приложение").choices(an, -1, k -> {
                    putOpt(o, "app", all.get(k).cn.getPackageName());
                    commit();
                    again.run();
                }).buttons("Отмена", null, null, false).show();
                return;
            } else {
                putOpt(o, "app", list.get(w - 1));
            }
            commit();
            again.run();
        }).buttons("Отмена", null, null, false).show();
    }

    /** One of the launcher's own widgets: on the current page, or the next one with room. */
    void addBuiltin(String kind) {
        int[] sp = BuiltinView.span(kind, cols);
        Item it = new Item(Item.BUILTIN);
        it.comp = kind;
        it.w = U.clamp(sp[0], 1, cols);
        it.h = U.clamp(sp[1], 1, rows);
        if (!placeAnywhere(it, pager.currentPage())) {
            toast("Нет места для виджета");
            return;
        }
        it.id = store.nextId();
        items.add(it);
        commit();
        final int p = it.page;
        pager.postDelayed(() -> pager.snapToPage(p, true), 50);
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            if (vt != null) vt.recycle();
            vt = VelocityTracker.obtain();
        }
        if (vt != null) vt.addMovement(e);
        if (dragging) {
            onDragTouch(e);
            return true;
        }
        // a sheet (widgets, wallpapers) is on top: its touches are its own, no home screen gestures
        if (sheet != null) return false;
        if (look != null) {
            // beside the panel a finger only turns the pages and moves the home screen: nothing opens
            if (a == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                onLook = rectOf(look).contains(downX, downY);
            }
            return !onLook;
        }
        if (armedTouch(e)) return true;
        if (drawerArmTouch(e)) {
            // after taking the gesture over, the rest of it comes to onTouchEvent
            return true;
        }
        if (drawerDragging || edgePull || swallow) {
            if (swallow && (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)) swallow = false;
            return true;
        }
        if (menu != null) return false;
        if (resizing != null) {
            if (a == MotionEvent.ACTION_DOWN) {
                handle = handleAt(e.getX(), e.getY());
                if (handle >= 0) return true;
                endResize();
            } else if (handle >= 0) {
                return true;
            }
        }
        if (editing) {
            if (a == MotionEvent.ACTION_DOWN) {
                editTap = (editBar == null || !rectOf(editBar).contains(e.getX(), e.getY())) && !onControl(e.getX(), e.getY());
            } else if (a == MotionEvent.ACTION_MOVE
                    && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                editTap = false;
            } else if (a == MotionEvent.ACTION_UP && editTap && !dragging) {
                cancelPress();
                exitEdit();
                return true;
            }
        }
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                tracking = true;
                axis = 0;
                downIcon = drawerP == 0f && folder == null && !editing && !selecting ? hit(downX, downY) : null;
                cancelPress();
                if (drawerP == 0f) handler.postDelayed(longPress, longPressMs);
                break;
            case MotionEvent.ACTION_MOVE:
                if (checkSwipe(e)) return true;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelPress();
                tracking = false;
                break;
        }
        return false;
    }

    /**
     * Sees every event before anyone else, even after the pages take the swipe over
     * (they disallow interception): a finger that moved or lifted never fires a long press.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        Perf.lastTouch = android.os.SystemClock.uptimeMillis();
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_MOVE && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
            cancelPress();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL
                || a == MotionEvent.ACTION_POINTER_DOWN) {
            cancelPress();
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallow) {
        if (disallow && !dragging) {
            // a child (the pages, the app list) took the gesture: nothing else may fire
            cancelPress();
            tracking = false;
            if (axis == 0) axis = 1;
        }
        super.requestDisallowInterceptTouchEvent(disallow);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vt != null && e.getActionMasked() != MotionEvent.ACTION_DOWN) vt.addMovement(e);
        if (look != null) {
            lookTouch(e);
            return true;
        }
        if (resizing != null && handle >= 0) {
            onResizeTouch(e);
            return true;
        }
        if (dragging) {
            onDragTouch(e);
            return true;
        }
        if (drawerDragging) {
            onDrawerTouch(e);
            return true;
        }
        if (edgePull) {
            onEdgePull(e);
            return true;
        }
        if (drawerArmTouch(e)) return true;
        if (armedTouch(e)) return true;
        if (swallow) {
            int ac = e.getActionMasked();
            if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) swallow = false;
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                checkSwipe(e);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelPress();
                tracking = false;
                break;
        }
        return true;   // keep the stream so swipes and long-press work on empty space too
    }

    private boolean edgePull;
    private ValueAnimator edgeBack;
    /** The rest of this touch belongs to nobody (a quick action already ran). */
    private boolean swallow;
    private View downIcon;

    /** Over-pull past the first or last screen: rubber band, then a spring back. */
    private void onEdgePull(MotionEvent e) {
        float dx = e.getX() - downX;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float lim = getWidth() * 0.12f;
                float t = lim * (float) Math.tanh(dx / (lim * 2.2f));
                content.setTranslationX(t);
                repaintGlass();   // the glass moves over the wallpaper: it must show the new spot
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                edgePull = false;
                // spring back frame by frame with the glass redrawn each frame: an animate() call left the
                // glass showing the old spot until the end, then it jumped
                edgeBack = Motion.spring(content.getTranslationX(), 0f, 0f, Motion.PAGES, 0.5f);
                edgeBack.addUpdateListener(a -> {
                    content.setTranslationX((float) a.getAnimatedValue());
                    repaintGlass();
                });
                edgeBack.start();
                if (e.getActionMasked() == MotionEvent.ACTION_UP && dx > dp(90) && pager.currentPage() == 0
                        && store.discover()) {
                    L.openDiscover();   // a pull to the right past the first screen: the feed
                }
                break;
        }
    }

    private boolean checkSwipe(MotionEvent e) {
        float dx = e.getX() - downX;
        float dy = e.getY() - downY;
        if (Math.abs(dx) > slop || Math.abs(dy) > slop) cancelPress();
        if (axis == 0 && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
            axis = 1;   // the pages took this swipe: no app list, no shade until the finger lifts
            tracking = false;
            if (!pager.canScrollHorizontally(dx < 0 ? 1 : -1) && folder == null && drawerP == 0f) {
                // nowhere to scroll (the first, last or only screen): the swipe is ours, it stretches
                // the screen a little and springs back; an icon under the finger never opens
                cancelPress();
                if (edgeBack != null) edgeBack.cancel();   // still springing back from the last pull
                edgePull = true;
                return true;
            }
        }
        if (!tracking || folder != null || editing) return false;
        if (Math.abs(dy) > slop * 1.5f && Math.abs(dy) > Math.abs(dx) * 1.2f) {
            axis = 2;
            if (drawerP == 0f && dy < 0 && downIcon != null && downIcon.getTag() instanceof Item
                    && ((Item) downIcon.getTag()).type == Item.APP && store.iconSwipe()) {
                // swipe up on an app icon: its quick action instead of the app list
                Apps.Entry qe = apps.get(((Item) downIcon.getTag()).comp);
                if (qe != null) {
                    tracking = false;
                    edgePull = false;
                    swallow = true;
                    final View iv = downIcon;
                    iv.animate().translationY(-dp(14)).setInterpolator(Motion.EASE).setDuration(Motion.fast())
                            .withEndAction(() -> iv.animate().translationY(0f).setInterpolator(Motion.EASE)
                                    .setDuration(Motion.medium()).start()).start();
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                    L.quickAction(qe, iv);
                    return true;
                }
            }
            if (drawerP == 0f && dy < 0 && store.homeOnly()) {
                // no app list in this layout: a swipe up searches
                tracking = false;   // the keyboard follows the "open the keyboard" setting
                animateDrawer(true);
                return true;
            }
            if (drawerP == 0f && dy < 0) {
                beginDrawerDrag();
                return true;
            }
            // the list is still sliding: a swipe either way takes it over at once, no waiting
            if (drawerP > 0f && drawerP < 1f) {
                beginDrawerDrag();
                return true;
            }
            if (drawerP == 1f && dy > 0 && drawer.atTop()) {
                beginDrawerDrag();
                return true;
            }
            if (drawerP == 0f && dy > 0) {
                tracking = false;
                int act = store.swipeDown();
                if (act == 0) L.expandNotifications();
                else if (act == 1) {
                    animateDrawer(true);
                }
            }
        }
        return false;
    }

    private void onLongPress(float x, float y) {
        if (dragging || drawerDragging || drawerP > 0f) return;
        if (selecting) {
            View v = hit(x, y);
            if (v != null && v.getTag() instanceof Item) {
                Item it = (Item) v.getTag();
                if (it.type == Item.WIDGET || it.type == Item.BUILTIN || store.lockLayout()) {
                    toggleSelect(it, v);
                    return;
                }
                // hold one of them: all the selected icons gather under the finger and move together
                if (!selected.contains(it)) {
                    selected.add(it);
                    updateSelCount();
                }
                startGroupDrag(it, v, x, y);
            }
            return;
        }
        if (folder != null) {
            View v = folder.kidAt(x, y);
            if (v != null) startKidDrag(v, x, y);
            return;
        }
        // the icon the finger came down on wins, even if the page has moved under it since
        View v = downIcon != null ? downIcon : hit(x, y);
        if (v instanceof TextView && v.getTag() instanceof Item) {
            // only the icon picture itself (and a finger's width around it) counts as the icon:
            // holding in the gaps between icons opens edit mode, like One UI
            RectF ir = iconRect(v);
            ir.inset(-dp(6), -dp(6));
            if (!ir.contains(x, y)) v = null;
        }
        if (v == null) {
            // only truly empty space leads to edit mode, and only if the finger stays put a bit longer
            handler.postDelayed(editPress, Math.max(0, 600 - longPressMs));
            return;
        }
        if (!(v.getTag() instanceof Item)) return;
        // One UI: holding an icon opens its menu right away and the home screen stays as it is;
        // the drag (and the bar on top) only starts once the finger moves on
        tracking = false;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        dragAnchor = rectOf(v);
        showMenu((Item) v.getTag(), true, false, null);
        if (folder == null && drawerP == 0f) liftMenu(v);
        if (!store.lockLayout()) {
            armed = v;
            armedX = x;
            armedY = y;
            v.animate().scaleX(1.06f).scaleY(1.06f).setInterpolator(Motion.EASE).setDuration(Motion.fast()).start();
        } else {
            swallow = true;   // nothing to drag, but lifting the finger must not open the app under the menu
        }
    }

    /** An icon held with its menu open: moving the finger turns it into a drag. */
    private View armed;
    private float armedX, armedY;

    private void disarm() {
        if (armed == null) return;
        armed.animate().scaleX(1f).scaleY(1f).setInterpolator(Motion.EASE).setDuration(Motion.fast()).start();
        armed = null;
    }

    /**
     * The rest of the press after the menu opened is ours: the icon gets a cancel (so lifting the
     * finger never opens the app) and a move past the slop turns into a drag.
     */
    private boolean armedTouch(MotionEvent e) {
        if (armed == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                disarm();   // a stale hold must never swallow a new touch
                return false;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getX() - armedX, e.getY() - armedY) > slop * 2f) {
                    View v = armed;
                    Item it = (Item) v.getTag();
                    armed = null;
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                    closeMenu();
                    startDrag(it, true, false, v, armedX, armedY);
                    dragMoved = true;
                    onDragTouch(e);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                disarm();   // released in place: the menu stays open
                return true;
        }
        return true;
    }

    /**
     * The icon or widget under (x, y), found by grid cell, not by the views' rectangles:
     * pressed icons are scaled down and pages lean with the tilt, so their rectangles
     * miss the edges and the label. The point is mapped into the grid exactly, through
     * every scale, rotation and scroll on the way.
     */
    private View hit(float x, float y) {
        View d = cellHit(dock, x, y);
        if (d != null) return d;
        CellLayout cl = pageAt(pager.currentPage());
        return cl == null ? null : cellHit(cl, x, y);
    }

    private View cellHit(CellLayout cl, float x, float y) {
        float[] p = toLocal(cl, x, y);
        if (p == null) return null;
        float cw = cl.cellW(), ch = cl.cellH();
        if (cw <= 0 || ch <= 0) return null;
        if (p[0] < 0 || p[1] < 0 || p[0] > cl.getWidth() || p[1] > cl.getHeight()) return null;
        int cx = (int) Math.floor((p[0] - cl.padH) / cw);
        int cy = (int) Math.floor((p[1] - cl.padV) / ch);
        if (cx < 0 || cy < 0 || cx >= cl.cols || cy >= cl.rows) return null;
        return cl.viewAt(cx, cy, null);
    }

    /** (x, y) in this view mapped into target's own coordinates, through all transforms; null if not a descendant. */
    float[] toLocal(View target, float x, float y) {
        java.util.ArrayList<View> chain = new java.util.ArrayList<>();
        View v = target;
        while (v != this) {
            chain.add(0, v);
            if (!(v.getParent() instanceof View)) return null;
            v = (View) v.getParent();
        }
        float[] pt = {x, y};
        android.graphics.Matrix inv = new android.graphics.Matrix();
        View parent = this;
        for (View c : chain) {
            pt[0] += parent.getScrollX() - c.getLeft();
            pt[1] += parent.getScrollY() - c.getTop();
            if (!c.getMatrix().isIdentity() && c.getMatrix().invert(inv)) inv.mapPoints(pt);
            parent = c;
        }
        return pt;
    }

    RectF rectOf(View v) {
        int[] a = new int[2];
        int[] me = new int[2];
        v.getLocationInWindow(a);
        getLocationInWindow(me);
        float l = a[0] - me[0];
        float t = a[1] - me[1];
        float k = scaleOf(v);
        return new RectF(l, t, l + v.getWidth() * v.getScaleX() * k, t + v.getHeight() * v.getScaleY() * k);
    }

    /** Combined scale of a view's ancestors up to this one (the workspace shrinks while dragging). */
    private float scaleOf(View v) {
        float k = 1f;
        android.view.ViewParent p = v.getParent();
        while (p instanceof View && p != this) {
            k *= ((View) p).getScaleX();
            p = p.getParent();
        }
        return k;
    }

    // ------------------------------------------------------------------ drawer

    private void beginDrawerDrag() {
        cancelPress();
        endSelect();
        if (drawerAnim != null) drawerAnim.cancel();
        drawerDragging = true;
        drawerStartP = drawerP;
        listLayers(true);
    }

    /**
     * While the app list moves, it and the home screen are drawn once into a picture each and only
     * moved, scaled and faded: under the finger too, not only in the flight after it.
     */
    private void listLayers(boolean on) {
        int type = on ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
        content.setLayerType(type, null);
        drawer.setLayerType(type, null);
    }

    private void onDrawerTouch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                // follows the finger like a sheet; past the ends it resists instead of stopping dead
                float raw = drawerStartP + (downY - e.getY()) / (getHeight() * 0.45f);
                float over = raw > 1f ? raw - 1f : raw < 0f ? raw : 0f;
                setDrawerProgress(U.clamp(raw - over + over * 0.12f, -0.04f, 1.04f));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                drawerDragging = false;
                tracking = false;
                float vy = 0f;
                if (vt != null) {
                    vt.computeCurrentVelocity(1000);
                    vy = vt.getYVelocity();
                }
                boolean open = Math.abs(vy) > dp(400) ? vy < 0 : drawerP > 0.5f;
                animateDrawer(open, vy);
                break;
            }
        }
    }

    private void setDrawerProgress(float p) {
        float was = drawerP;
        drawerP = p;
        perfState();
        float q = U.clamp(p, 0f, 1f);
        // on the way between the two screens glass is drawn as at the end it is heading for
        boolean sliding = p > 0f && p < 1f;
        GlassBg.slidingList = sliding ? drawer : null;
        GlassBg.slidingHome = sliding ? content : null;
        GlassBg.homeGrow = 1f / (1f - 0.08f * q);
        drawer.setVisibility(p > 0f ? VISIBLE : GONE);
        drawer.setAlpha(Math.min(1f, q * 1.6f));
        // setting off: the list's glass is drawn once for where it is going, and kept until it is there
        if (was <= 0f && sliding) drawer.repaintGlass();
        // and the home screen's when the list starts to leave (the phone was tilted meanwhile)
        if (was >= 1f && sliding) {
            applyContentScale();
            repaintGlass();
        }   // solid early, so the icons never look washed out mid-way
        drawer.setTranslationY((1f - p) * getHeight() * 0.14f);
        applyContentAlpha();
        applyContentScale();
        wall.setZoom(q);
        updateBlur();
        applyTilt();
    }

    /** The home screen fades under the app list, a folder and while it comes back from an app: all at once. */
    private void applyContentAlpha() {
        content.setAlpha((1f - U.clamp(drawerP, 0f, 1f)) * (1f - Look.folderDim * folderAmt) * (1f - 0.6f * returnAmt));
    }

    /** Wallpaper blur follows whichever is more open, the app list or a folder. */
    private void updateBlur() {
        float b = Math.max(drawerP, folderAmt);
        // the shade over the wallpaper follows the dimming sliders (0% = none at all)
        float listK = Math.min(1.6f, Look.listDim * 2.5f), homeK = Math.min(1.6f, Look.folderDim * 2f);
        float k = drawerP >= folderAmt ? listK : homeK;
        // behind a folder, a menu or a dialog the wallpaper follows "Размытие за папкой и меню"
        float over = Look.folderBlur > 0f ? Math.max(folderAmt, menuAmt) : 0f;
        wall.listBlur = Look.listBlur ? 1f : 0f;
        wall.homeBlur = over;
        wall.listDimK = listK;
        wall.homeDimK = homeK;
        if (k != wall.dimK) {
            wall.dimK = k;
            wall.invalidate();
        }
        wall.setBlur(Math.max(Look.listBlur ? drawerP : 0f, over));
        L.setBlur(b);
    }

    /** While dragging, the workspace shrinks toward the dock to make room for the drop bar on top. */
    private float dragShrink;
    private ValueAnimator shrinkAnim;

    /** How big the workspace is: under the list, while something is dragged, in edit mode, coming back from an app. */
    private static float contentScale(float list, float shrink, float edit, float back) {
        return (1f - 0.08f * list) * (1f - 0.12f * shrink) * (1f - 0.2f * edit) * (1f - 0.08f * back);
    }

    private void applyContentScale() {
        float s = contentScale(U.clamp(drawerP, 0f, 1f), dragShrink, editAmt, returnAmt);
        content.setPivotX(content.getWidth() / 2f);
        float bottom = content.getHeight() - insetB;
        content.setPivotY(bottom + (content.getHeight() * 0.36f - bottom) * editAmt);
        content.setScaleX(s);
        content.setScaleY(s);
        // the app list covers the glass while it moves: no need to refresh it then
        if (wall.active() && drawerP == 0f) repaintGlass();
    }

    private float returnAmt;
    private ValueAnimator returnAnim;

    /** Back from an app: the home screen settles in from a little smaller, like One UI. */
    void playReturn() {
        if (drawerP > 0f || folder != null || editing || look != null) return;
        if (returnAnim != null) returnAnim.cancel();
        returnAnim = ValueAnimator.ofFloat(1f, 0f);
        returnAnim.setDuration(U.ms(320));
        returnAnim.setInterpolator(Motion.EASE);
        returnAnim.addUpdateListener(a -> {
            returnAmt = (float) a.getAnimatedValue();
            perfState();
            applyContentScale();
            applyContentAlpha();
        });
        returnAnim.start();
    }

    private void animateShrink(boolean in) {
        if (shrinkAnim != null) shrinkAnim.cancel();
        shrinkAnim = ValueAnimator.ofFloat(dragShrink, in ? 1f : 0f);
        shrinkAnim.setDuration(U.ms(220));
        shrinkAnim.setInterpolator(Motion.EASE);
        shrinkAnim.addUpdateListener(a -> {
            dragShrink = (float) a.getAnimatedValue();
            perfState();
            applyContentScale();
            applyTilt();
        });
        shrinkAnim.start();
    }

    void animateDrawer(final boolean open) {
        animateDrawer(open, 0f);
    }

    /** Settles the app list; a flick carries its speed into the motion, so it never feels cut off. */
    void animateDrawer(final boolean open, float velocityY) {
        if (open) endSelect();   // selection belongs to the home screen: the app list never shows its bar
        if (drawerAnim != null) drawerAnim.cancel();
        // the way of the finger that takes the list from shut to open
        drawerAnim = Motion.spring(drawerP, open ? 1f : 0f, -velocityY / (getHeight() * 0.45f), Motion.LIST, 0.003f);
        drawerAnim.addUpdateListener(a -> setDrawerProgress((float) a.getAnimatedValue()));
        listLayers(true);
        drawerAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (cancelled) return;   // the finger or another animation goes on from here
                listLayers(false);
                if (open) {
                    drawer.repaintGlass();
                    drawer.onOpened();
                } else {
                    repaintGlass();
                    drawer.reset();
                }
            }
        });
        if (velocityY == 0f) drawerAnim.start();
        else Motion.go(drawerAnim);
    }

    void refreshApps() {
        drawer.refresh();
        if (!ensureAllAppsOnHome()) commit();
    }

    /** An app was hidden: off the pages, out of the dock and out of folders. */
    void removeApp(String key) {
        boolean changed = false;
        Iterator<Item> itr = items.iterator();
        while (itr.hasNext()) {
            Item it = itr.next();
            if (it.type == Item.APP && key.equals(it.comp)) {
                itr.remove();
                changed = true;
            } else if (it.type == Item.FOLDER && it.kids.remove(key)) {
                changed = true;
            }
        }
        if (changed) commit();
    }

    /**
     * "Home screen only": every visible app that is not on a page, in the dock or in a folder
     * gets a place after the last used page. True when something was added (and committed).
     */
    boolean ensureAllAppsOnHome() {
        if (!store.homeOnly() || apps.all().isEmpty()) return false;
        Set<String> present = new HashSet<>();
        int last = 0;
        for (Item it : items) {
            // by the names the apps have now: an item gets its new one only later, in sanitize()
            if (it.type == Item.APP) present.add(apps.now(it.comp));
            if (it.type == Item.FOLDER) for (String k : it.kids) present.add(apps.now(k));
            if (it.page > last) last = it.page;
        }
        boolean added = false;
        for (Apps.Entry e : apps.visible()) {
            if (present.contains(e.key)) continue;
            Item it = new Item(Item.APP);
            it.comp = e.key;
            if (!placeAnywhere(it, last)) break;   // every page is full
            it.id = store.nextId();
            items.add(it);
            last = Math.max(last, it.page);
            added = true;
        }
        if (added) commit();
        return added;
    }

    @Override
    public void onLaunch(Apps.Entry e, View v) {
        L.launch(e, v);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (drawerAnim != null) drawerAnim.cancel();
                setDrawerProgress(0f);
                listLayers(false);   // the cancelled animation never reached its end
                drawer.reset();
            }
        }, 500);
    }

    @Override
    public void onOpenSettings() {
        L.showSettings();
    }

    @Override
    public void onWebSearch(String query) {
        L.webSearch(query);
    }

    @Override
    public void onLongPress(Apps.Entry e, View v, float rawX, float rawY) {
        int[] me = new int[2];
        getLocationOnScreen(me);
        Item it = new Item(Item.APP);
        it.comp = e.key;
        // like on the home screen: the menu opens right in the app list, the list stays; only
        // moving the finger takes the app out to the home screen
        dragAnchor = rectOf(v);
        drawer.hideKeyboard();   // the menu would open half behind it
        showMenu(it, false, true, null);
        if (drawerP == 1f) liftMenu(v);
        drawerArmItem = it;
        drawerArmView = v;
        drawerArmX = rawX - me[0];
        drawerArmY = rawY - me[1];
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private Item drawerArmItem;
    private View drawerArmView;
    private float drawerArmX, drawerArmY;

    private boolean drawerArmTouch(MotionEvent e) {
        if (drawerArmItem == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // a new touch: the long press is over (its UP may have gone to the list, not to us).
                // Holding on to it here swallowed every later touch: the menu would not close and
                // nothing on screen reacted any more.
                drawerArmItem = null;
                drawerArmView = null;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getX() - drawerArmX, e.getY() - drawerArmY) > slop * 2f) {
                    Item it = drawerArmItem;
                    View v = drawerArmView;
                    drawerArmItem = null;
                    drawerArmView = null;
                    closeMenu();
                    startDrag(it, false, true, v, drawerArmX, drawerArmY);
                    dragMoved = true;
                    onDragTouch(e);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drawerArmItem = null;   // released in place: the menu stays open
                drawerArmView = null;
                return true;
        }
        return true;
    }

    /** "Найти на экране": closes the list, goes to the page and makes the icon (or its folder) pulse. */
    void revealApp(String comp) {
        Item found = null, inFolder = null;
        for (Item o : items) {
            if (o.type == Item.APP && comp.equals(o.comp)) found = o;
            else if (o.type == Item.FOLDER && o.kids.contains(comp) && inFolder == null) inFolder = o;
        }
        final Item target = found != null ? found : inFolder;
        if (target == null) {
            toast("Этого приложения нет на главном экране");
            return;
        }
        endSelect();
        if (drawerP > 0f) animateDrawer(false);
        closeFolder();
        if (target.page >= 0) pager.snapToPage(target.page, true);
        postDelayed(() -> {
            View v = viewFor(target);
            if (v == null) return;
            v.animate().cancel();
            v.setScaleX(1f);
            v.setScaleY(1f);
            android.animation.ObjectAnimator sx = android.animation.ObjectAnimator.ofFloat(v, View.SCALE_X, 1f, 1.18f, 1f, 1.12f, 1f);
            android.animation.ObjectAnimator sy = android.animation.ObjectAnimator.ofFloat(v, View.SCALE_Y, 1f, 1.18f, 1f, 1.12f, 1f);
            android.animation.AnimatorSet set = new android.animation.AnimatorSet();
            set.playTogether(sx, sy);
            set.setDuration(U.ms(900));
            set.setInterpolator(Motion.EASE);
            set.start();
            performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            if (found_inFolder(target, comp)) toast("Оно в папке «" + target.title + "»");
        }, U.ms(380));
    }

    private static boolean found_inFolder(Item t, String comp) {
        return t.type == Item.FOLDER && t.kids.contains(comp);
    }

    // ------------------------------------------------------------------ folders

    void openFolder(Item f, View from) {
        closeFolder();
        endResize();
        exitEdit();
        folder = new FolderPopup(this, f, getWidth() - insetL - insetR, getHeight() - insetT - insetB);
        addView(folder, indexOfChild(dragBar), new LayoutParams(MATCH, MATCH));
        folderFrom = from != null ? rectOf(from) : new RectF(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f, getHeight() / 2f);
        folder.show(folderFrom.centerX(), folderFrom.centerY());
        animateFolder(true);
        openFolderId = f.id;
    }

    private RectF folderFrom;
    private float folderAmt;
    private ValueAnimator folderAnim;

    /** Home screen behind an open folder: blurred (our own window, works everywhere) and dimmed. */
    private void animateFolder(boolean in) {
        if (folderAnim != null) folderAnim.cancel();
        folderAnim = ValueAnimator.ofFloat(folderAmt, in ? 1f : 0f);
        folderAnim.setDuration(U.ms(in ? 260 : 200));
        folderAnim.setInterpolator(Motion.EASE);
        folderAnim.addUpdateListener(a -> setFolderAmt((float) a.getAnimatedValue()));
        folderAnim.start();
    }

    private void setFolderAmt(float v) {
        boolean cleared = v == 0f && folderAmt > 0f;
        folderAmt = v;
        if (cleared && menuAmt == 0f) post(this::repaintGlass);   // sharp again: glass as it is now
        perfState();
        applyContentBlur();
        applyContentAlpha();
        updateBlur();
        applyTilt();
    }

    private long openFolderId = -1;

    /** How far the menu's blur has come in, 0..1. */
    private float menuAmt;
    private ValueAnimator menuAnim;
    /** The held icon, drawn sharp above the blurred home screen while its menu is open. */
    private View lift, liftSource;

    /** What the measurements file the next frames under. */
    private void perfState() {
        Perf.state = (drawerP > 0f && drawerP < 1f) || drawerP < 0f || drawerP > 1f ? Perf.DRAWER
                : (folderAmt > 0f && folderAmt < 1f) || (menuAmt > 0f && menuAmt < 1f) ? Perf.FOLDER
                : (returnAmt > 0f && returnAmt < 1f) || (editAmt > 0f && editAmt < 1f)
                        || (dragShrink > 0f && dragShrink < 1f) ? Perf.TOUCH : Perf.IDLE;
    }

    private android.widget.TextView perfView;
    private final Runnable perfTick = new Runnable() {
        @Override public void run() {
            if (perfView == null) return;
            long[] w = Perf.window();
            perfView.setText(w[0] + " к/с · пропущено " + w[1]);
            postDelayed(this, 1000);
        }
    };

    /** The frame counter in the top corner (developer section); it adds one frame a second itself. */
    void perfOverlay(boolean show) {
        if (show == (perfView != null)) return;
        if (!show) {
            removeCallbacks(perfTick);
            removeView(perfView);
            perfView = null;
            return;
        }
        perfView = new android.widget.TextView(getContext());
        perfView.setTextColor(0xFFFFFFFF);
        perfView.setTextSize(11);
        perfView.setBackgroundColor(0x99000000);
        perfView.setPadding(dp(8), dp(3), dp(8), dp(3));
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        lp.topMargin = insetT + dp(2);
        addView(perfView, lp);
        Perf.window();   // drain what was counted while it was hidden
        postDelayed(perfTick, 1000);
    }

    private int backdrops;

    /** A dialog over the home screen opened (true) or closed: the home screen blurs behind it. */
    void backdrop(boolean on) {
        backdrops = Math.max(0, backdrops + (on ? 1 : -1));
        if (lift == null) animateMenuBlur(backdrops > 0 || menu != null);
    }

    /** What is behind an open folder, a menu or a dialog: blurred, by "Размытие за папкой и меню". */
    private void applyContentBlur() {
        float r = Math.max(folderAmt, menuAmt) * dp(22) * Look.folderBlur;
        if (r < 0.5f) r = 0f;
        boolean onHome = drawerP == 0f;
        // at home the wallpaper and the icons get the very same blur, in one pass over both; the app
        // list lies over a wallpaper that is blurred already
        scene.blur(onHome ? r : 0f);
        drawer.blur(onHome ? 0f : r);
        wall.setViewBlur(onHome && r > 0f);
        updateBlur();   // the wallpaper blurs with the icons, not only the icons
    }

    private void animateMenuBlur(boolean in) {
        if (menuAnim != null) menuAnim.cancel();
        menuAnim = ValueAnimator.ofFloat(menuAmt, in ? 1f : 0f);
        menuAnim.setDuration(U.ms(in ? 220 : 160));
        menuAnim.setInterpolator(Motion.EASE);
        menuAnim.addUpdateListener(a -> {
            float was = menuAmt;
            menuAmt = (float) a.getAnimatedValue();
            if (menuAmt == 0f && was > 0f && folderAmt == 0f) post(this::repaintGlass);
            perfState();
            applyContentBlur();
            if (lift != null) {
                float s = 1f + 0.08f * menuAmt;
                lift.setScaleX(s);
                lift.setScaleY(s);
            }
        });
        menuAnim.start();
    }

    /** The menu of an icon has opened: everything behind it blurs, the icon itself stays sharp. */
    private void liftMenu(View v) {
        if (menu == null) return;
        liftIcon(v);
        animateMenuBlur(true);
    }

    /** The held icon as a picture above the blur, a little larger, so it stands out. */
    private void liftIcon(View v) {
        dropLift();
        if (v == null || v.getWidth() == 0 || v.getHeight() == 0) return;
        final android.graphics.Bitmap bm;
        try {
            bm = android.graphics.Bitmap.createBitmap(v.getWidth(), v.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            Canvas bc = new Canvas(bm);
            // a centred one-line TextView keeps a scroll of ~half a million px that its parent
            // normally takes off before drawing it: without this the snapshot came out empty
            bc.translate(-v.getScrollX(), -v.getScrollY());
            v.draw(bc);
        } catch (RuntimeException | OutOfMemoryError e) {
            return;
        }
        RectF r = rectOf(v);
        View pic = new View(getContext()) {
            @Override
            protected void onDraw(Canvas c) {
                c.save();
                c.scale(getWidth() / (float) bm.getWidth(), getHeight() / (float) bm.getHeight());
                c.drawBitmap(bm, 0, 0, null);
                c.restore();
            }
        };
        LayoutParams lp = new LayoutParams(Math.round(r.width()), Math.round(r.height()));
        pic.setTranslationX(r.left);
        pic.setTranslationY(r.top);
        addView(pic, lp);
        if (menu != null) menu.bringToFront();
        lift = pic;
        liftSource = v;
        v.setAlpha(0f);
    }

    private void dropLift() {
        if (liftSource != null) liftSource.setAlpha(1f);
        if (lift != null) removeView(lift);
        lift = null;
        liftSource = null;
    }

    /** Pick which apps are in the folder, like One UI's "+" in a folder. */
    void editFolderApps(final Item f) {
        final List<Apps.Entry> all = apps.visible();
        String[] names = new String[all.size()];
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = all.get(i).label.toString();
            checked[i] = f.kids.contains(all.get(i).key);
        }
        new OneDialog(L, "Приложения в папке «" + f.title + "»")
                .multi(names, checked)
                .buttons("Отмена", "Готово", () -> {
                    List<String> keep = new ArrayList<>();
                    for (String k : f.kids) {
                        int i = indexOfKey(all, k);
                        if (i < 0 || checked[i]) keep.add(k);
                    }
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i] && !keep.contains(all.get(i).key)) keep.add(all.get(i).key);
                    }
                    f.kids.clear();
                    f.kids.addAll(keep);
                    boolean wasOpen = folder != null;
                    closeFolder();
                    // "home screen only": an app taken out of the folder goes back onto a page,
                    // or it would be nowhere at all
                    if (!ensureAllAppsOnHome()) commit();
                    if (wasOpen && items.contains(f) && f.kids.size() > 1) openFolder(f, null);
                }, false)
                .show();
    }

    private static int indexOfKey(List<Apps.Entry> all, String key) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).key.equals(key)) return i;
        return -1;
    }

    void closeFolder() {
        if (folder == null) return;
        final FolderPopup f = folder;
        folder = null;
        openFolderId = -1;
        RectF to = folderFrom;
        f.hide(to == null ? getWidth() / 2f : to.centerX(), to == null ? getHeight() / 2f : to.centerY(),
                () -> removeView(f));
        animateFolder(false);
    }

    /** One UI style folder colours: glass, or a tint from a small palette. */
    static final int[] FOLDER_COLORS = {0, 0xFF5B6CF0, 0xFF3FA7F5, 0xFF2EB88A, 0xFFF2B33D, 0xFFF0703A, 0xFFE5484D, 0xFFB167E0};
    static final String[] FOLDER_COLOR_NAMES = {"Стекло", "Синий", "Голубой", "Зелёный", "Жёлтый", "Оранжевый",
            "Красный", "Фиолетовый"};

    void pickFolderColor(final Item f) {
        int cur = 0;
        for (int i = 0; i < FOLDER_COLORS.length; i++) if (FOLDER_COLORS[i] == f.color) cur = i;
        new OneDialog(L, "Цвет папки")
                .choices(FOLDER_COLOR_NAMES, cur, w -> {
                    f.color = FOLDER_COLORS[w];
                    boolean wasOpen = folder != null && folder.folder == f;
                    if (wasOpen) closeFolder();
                    commit();
                    if (wasOpen) openFolder(f, null);
                })
                .buttons("Отмена", null, null, false)
                .show();
    }

    /** One UI 9: a folder is a small tile or a 2 x 2 one with its apps on it. */
    void resizeFolder(Item f, boolean big) {
        if (f.page == Item.DOCK) return;
        if (big) {
            if (!free(f.page, f.x, f.y, 2, 2, f)) {
                CellLayout cl = pageAt(f.page);
                int[] p = cl == null ? null : cl.nearestFree(f.x, f.y, 2, 2, viewFor(f));
                if (p == null) {
                    toast("На экране нет места 2 × 2 для большой папки");
                    return;
                }
                f.x = p[0];
                f.y = p[1];
            }
            f.w = 2;
            f.h = 2;
        } else {
            f.w = 1;
            f.h = 1;
        }
        commit();
        View v = viewFor(f);
        if (v != null) {
            v.setScaleX(0.9f);
            v.setScaleY(0.9f);
            v.setAlpha(0.4f);
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
        }
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    void renameFolder(final Item f) {
        final OneDialog d = new OneDialog(L, "Название папки");
        d.input(f.title, "Папка")
                .buttons("Отмена", "Готово", () -> {
                    String t = d.inputText();
                    f.title = t.isEmpty() ? "Папка" : t;
                    boolean wasOpen = folder != null;
                    closeFolder();
                    commit();
                    if (wasOpen) openFolder(f, null);
                }, false)
                .show();
    }

    private void ungroup(Item f) {
        int page = Math.max(0, f.page);
        items.remove(f);
        List<String> left = new ArrayList<>();
        for (String k : f.kids) {
            Item a = new Item(Item.APP);
            a.comp = k;
            if (placeAnywhere(a, page)) {
                a.id = store.nextId();
                items.add(a);
            } else {
                left.add(k);
            }
        }
        if (!left.isEmpty()) {
            // no room for all of them: the rest stays in the folder instead of disappearing
            f.kids.clear();
            f.kids.addAll(left);
            items.add(f);
            toast("Не хватило места: часть приложений осталась в папке");
        }
        commit();
    }

    private void startKidDrag(View v, float x, float y) {
        Item f = folder.folder;
        Item it = new Item(Item.APP);
        it.comp = (String) v.getTag();
        startDrag(it, false, false, v, x, y);
        dragFolder = f;
        // inside the panel the drag only reorders; the home screen comes into play once the finger leaves it
        kidView = v;
        v.setVisibility(INVISIBLE);
        dragBar.setVisibility(GONE);
        animateShrink(false);
    }

    /** The folder icon being moved inside its open folder, or null. */
    private View kidView;

    private void leaveFolderWithKid() {
        kidView = null;
        closeFolder();
        dragBar.setVisibility(VISIBLE);
        dragBar.bringToFront();
        dropHint.bringToFront();
        dragIcon.bringToFront();
        animateShrink(true);
    }

    private void finishKidReorder(boolean cancel) {
        final View kid = kidView;
        Item it = dragItem;
        Item f = dragFolder;
        boolean moved = dragMoved;
        kidView = null;
        dragging = false;
        dragItem = null;
        dragSrc = null;
        dragFolder = null;
        kid.setVisibility(VISIBLE);
        if (!moved && !cancel) {
            follower.stop();
            dragIcon.setVisibility(GONE);
            dragIcon.setImageDrawable(null);
            // the folder stays open under the menu: the menu belongs to an icon that is in sight
            // (closing it first left the menu hanging over nothing)
            showMenu(it, false, false, f);
            // the drag added an empty screen for dropping onto; nothing was dropped
            if (row.getChildCount() > pageCount) bindAll();
            return;
        }
        // land on the icon's new place in the folder
        follower.stop();
        RectF r = iconRect(kid);
        LayoutParams lp = (LayoutParams) dragIcon.getLayoutParams();
        revealSettled();
        dragIcon.animate().cancel();
        kid.setAlpha(0f);
        settledHidden = kid;
        float ks = r.width() / Math.max(1, dragInner);
        dragIcon.animate().rotation(0f).translationX(r.centerX() - lp.width / 2f).translationY(r.centerY() - lp.height / 2f)
                .scaleX(ks).scaleY(ks).setInterpolator(Motion.EASE).setDuration(Motion.medium())
                .withEndAction(() -> {
                    kid.setAlpha(1f);
                    if (settledHidden == kid) settledHidden = null;
                    dragIcon.setVisibility(GONE);
                    dragIcon.setImageDrawable(null);
                }).start();
        commit();
    }

    // ------------------------------------------------------------------ drag and drop

    private void startDrag(Item it, boolean attached, boolean fromDrawer, View src, float x, float y) {
        cancelPress();
        tracking = false;
        dragging = true;
        dragMoved = false;
        dragItem = it;
        dragAttached = attached;
        dragFromDrawer = fromDrawer;
        dragFolder = null;
        dragSrc = attached ? src : null;
        dragStartX = x;
        dragStartY = y;
        dragAnchor = rectOf(src);
        closeMenu();
        endResize();

        // lift: just the icon (no label) with a soft shadow, starting exactly where it sat
        RectF from = src instanceof TextView ? iconRect(src) : rectOf(src);
        Bitmap bmp = liftBitmap(src);
        revealSettled();
        dragIcon.animate().cancel();
        dragIcon.setImageBitmap(bmp);
        dragIcon.setLayoutParams(new LayoutParams(bmp.getWidth(), bmp.getHeight()));
        float k0 = from.width() / Math.max(1, dragInner);
        dragIcon.setScaleX(k0);
        dragIcon.setScaleY(k0);
        dragIcon.setAlpha(1f);
        dragIcon.setVisibility(VISIBLE);
        // the finger keeps holding the same point of the icon
        grabX = x - from.centerX();
        grabY = y - from.centerY();
        follower.reset(from.centerX() - bmp.getWidth() / 2f, from.centerY() - bmp.getHeight() / 2f);
        follower.target(x - grabX - bmp.getWidth() / 2f, y - grabY - bmp.getHeight() / 2f);
        float lift = k0 * 1.12f;
        dragIcon.animate().scaleX(lift).scaleY(lift).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
        liftScale = lift;
        if (attached) src.setVisibility(INVISIBLE);

        boolean app = it.type == Item.APP;
        // home screen only: an app taken off the pages would be lost, so no "remove" for apps and folders
        boolean keep = store.homeOnly() && (it.type == Item.APP || it.type == Item.FOLDER);
        zRemove.setVisibility(fromDrawer || keep ? GONE : VISIBLE);
        zInfo.setVisibility(app ? VISIBLE : GONE);
        zDelete.setVisibility(app ? VISIBLE : GONE);
        dragBar.setVisibility(VISIBLE);
        dragBar.bringToFront();
        dropHint.bringToFront();
        dragIcon.bringToFront();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (fromDrawer) animateDrawer(false);
        if (!editing && row.getChildCount() == pageCount) appendPage();   // a new screen to drop onto
        animateShrink(true);
    }

    private final Motion.Follower follower;
    private float grabX, grabY, liftScale = 1.12f;
    /** Size of the icon inside the drag bitmap (the rest is room for the shadow). */
    private int dragInner = 1;

    /** The icon alone, with a soft shadow under it; widgets as they are. */
    private Bitmap liftBitmap(View v) {
        Drawable dr = v instanceof TextView ? ((TextView) v).getCompoundDrawables()[1] : null;
        if (dr == null) {
            Bitmap b = snapshot(v);
            dragInner = b.getWidth();
            return b;
        }
        android.graphics.Rect old = new android.graphics.Rect(dr.getBounds());
        int size = old.width();
        int pad = Math.round(size * 0.22f);
        Bitmap b = Bitmap.createBitmap(size + 2 * pad, size + 2 * pad, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        android.graphics.Paint sh = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        sh.setColor(0x59000000);
        sh.setMaskFilter(new android.graphics.BlurMaskFilter(size * 0.12f, android.graphics.BlurMaskFilter.Blur.NORMAL));
        float rad = size * Look.radius;
        c.drawRoundRect(pad + size * 0.06f, pad + size * 0.12f, pad + size * 0.94f, pad + size * 1.04f, rad, rad, sh);
        c.save();
        c.translate(pad - old.left, pad - old.top);
        dr.draw(c);
        c.restore();
        dragInner = size;
        return b;
    }

    private static Bitmap snapshot(View v) {
        int w = Math.max(1, v.getWidth());
        int h = Math.max(1, v.getHeight());
        try {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            return b;
        } catch (RuntimeException soft) {
            // a system widget holding hardware bitmaps cannot be drawn in software (it throws):
            // record it and let the GPU make the picture
            try {
                android.graphics.Picture pic = new android.graphics.Picture();
                v.draw(pic.beginRecording(w, h));
                pic.endRecording();
                return Bitmap.createBitmap(pic);
            } catch (RuntimeException hard) {
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                new Canvas(b).drawColor(0x33FFFFFF);
                return b;
            }
        }
    }

    private void onDragTouch(MotionEvent e) {
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                if (Math.hypot(x - dragStartX, y - dragStartY) > slop) dragMoved = true;
                lastDragX = x;
                lastDragY = y;
                LayoutParams lp = (LayoutParams) dragIcon.getLayoutParams();
                follower.target(x - grabX - lp.width / 2f, y - grabY - lp.height / 2f);
                if (kidView != null) {
                    if (folder == null || !folder.panelRect().contains(x, y)) leaveFolderWithKid();
                    else folder.reorder(kidView, x, y);
                    break;
                }
                TextView z = zoneAt(x, y);
                if (z != hotZone) {
                    if (hotZone != null) styleZone(hotZone, false);
                    if (z != null) {
                        styleZone(z, true);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                    hotZone = z;
                }
                Drop d = z == null ? resolveDrop(x, y) : null;
                updateMergeHover(d);
                updateReflow(z == null ? reflowCell(x, y) : null);
                updateHint(d);
                updateEdge(x, y);
                break;
            }
            case MotionEvent.ACTION_UP:
                finishDrag(x, y, false);
                break;
            case MotionEvent.ACTION_CANCEL:
                finishDrag(x, y, true);
                break;
        }
    }

    private TextView zoneAt(float x, float y) {
        if (dragBar.getVisibility() != VISIBLE) return null;
        RectF br = rectOf(dragBar);
        if (!br.contains(x, y)) return null;
        for (TextView t : new TextView[]{zRemove, zInfo, zDelete}) {
            if (t.getVisibility() != VISIBLE) continue;
            RectF r = rectOf(t);
            if (x >= r.left && x < r.right) return t;
        }
        return null;
    }

    private void updateEdge(float x, float y) {
        int dir = 0;
        if (y < rectOf(dock).top - dp(16)) {
            if (x < dp(28)) dir = -1;
            else if (x > getWidth() - dp(28)) dir = 1;
        }
        if (dir != edgeDir) {
            handler.removeCallbacks(edgeRun);
            edgeDir = dir;
            if (dir != 0) handler.postDelayed(edgeRun, 500);
        }
    }

    // ------------------------------------------------------------------ reflow: icons make room

    /** Items moved aside during this drag, with the cell each came from. */
    private final Map<Item, int[]> pushed = new HashMap<>();
    /** The cell {page, x, y} the current pushes freed. */
    private int[] pushAt;
    private int[] pendingCell;
    private boolean pendingRevert;
    private final Runnable reflowRun = new Runnable() {
        @Override public void run() {
            if (!dragging) return;
            if (pendingRevert) revertPushes();
            else if (pendingCell != null) applyPush(pendingCell);
            pendingCell = null;
            pendingRevert = false;
            // the free cell changed: move the drop outline once the icons are laid out
            post(() -> {
                if (dragging && hotZone == null) updateHint(resolveDrop(lastDragX, lastDragY));
            });
        }
    };

    /**
     * Grid cell under the finger for a 1x1 drag: {page, x, y, state} where state is
     * 0 free, 1 occupied near its edge (make room), 2 over an icon's centre (folder).
     */
    private int[] reflowCell(float x, float y) {
        Item it = dragItem;
        if (it == null || it.isWidget() || it.w != 1 || it.h != 1) return null;
        if (y >= rectOf(dock).top - dp(16)) return null;
        int page = pager.currentPage();
        CellLayout cl = pageAt(page);
        if (cl == null) return null;
        RectF pr = rectOf(cl);
        float k = scaleOf(cl);
        float cw = cl.cellW() * k, ch = cl.cellH() * k;
        if (cw <= 0 || ch <= 0) return null;
        float gx = (x - pr.left - cl.padH * k) / cw, gy = (y - pr.top - cl.padV * k) / ch;
        int fx = (int) Math.floor(gx), fy = (int) Math.floor(gy);
        if (fx < 0 || fy < 0 || fx >= cols || fy >= rows) return null;
        View occ = cl.viewAt(fx, fy, dragAttached ? dragSrc : null);
        if (occ == null) return new int[]{page, fx, fy, 0};
        Item oi = occ.getTag() instanceof Item ? (Item) occ.getTag() : null;
        if (oi == null || oi.isWidget() || oi.w != 1 || oi.h != 1) return null;
        float ox = gx - fx, oy = gy - fy;
        boolean centre = ox > 0.15f && ox < 0.85f && oy > 0.1f && oy < 0.9f;
        return new int[]{page, fx, fy, centre && it.type == Item.APP ? 2 : 1};
    }

    private static boolean sameCell(int[] a, int[] b) {
        return a != null && b != null && a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
    }

    /** Waits a moment on a cell before moving anything, so passing over icons does not shuffle them. */
    private void updateReflow(int[] cell) {
        boolean revert = false;
        int[] push = null;
        if (cell == null) {
            revert = pushAt != null;
        } else if (sameCell(cell, pushAt) || cell[3] == 2) {
            // over the freed cell, or about to make a folder: leave things as they are
        } else if (cell[3] == 1) {
            push = cell;
        } else {
            revert = pushAt != null;
        }
        if (push != null && sameCell(push, pendingCell)) return;
        if (push == null && revert == pendingRevert && pendingCell == null) return;
        handler.removeCallbacks(reflowRun);
        pendingCell = push;
        pendingRevert = revert;
        if (push != null || revert) handler.postDelayed(reflowRun, push != null ? 180 : 260);
    }

    /** Free cell c by sliding the icons between it and the nearest empty cell one step along. */
    private void applyPush(int[] c) {
        revertPushes();
        CellLayout cl = pageAt(c[0]);
        if (cl == null) return;
        View ignore = dragAttached ? dragSrc : null;
        int t = c[2] * cols + c[1];
        int n = cols * rows;
        int hole = -1;
        for (int k = 1; k < n && hole < 0; k++) {
            for (int sgn = -1; sgn <= 1 && hole < 0; sgn += 2) {
                int i = t + sgn * k;
                if (i < 0 || i >= n) continue;
                if (cl.viewAt(i % cols, i / cols, ignore) == null) hole = i;
            }
        }
        if (hole < 0) return;   // page full
        int step = hole < t ? -1 : 1;
        // walk from the hole toward the target, pulling each movable icon into the hole
        int free = hole;
        for (int i = hole - step; step < 0 ? i <= t : i >= t; i -= step) {
            View v = cl.viewAt(i % cols, i / cols, ignore);
            if (v == null) {
                free = i;
                continue;
            }
            Item oi = v.getTag() instanceof Item ? (Item) v.getTag() : null;
            if (oi == null || oi.isWidget() || oi.w != 1 || oi.h != 1) continue;   // jump over widgets
            if (!pushed.containsKey(oi)) pushed.put(oi, new int[]{oi.x, oi.y});
            oi.x = free % cols;
            oi.y = free / cols;
            CellLayout.LP nl = new CellLayout.LP(oi.x, oi.y, 1, 1);
            nl.delay = U.ms(Math.abs(t - i) * 22L);   // the icon next to the finger moves first, a wave runs on
            v.setLayoutParams(nl);
            free = i;
        }
        pushAt = new int[]{c[0], c[1], c[2]};
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Put every pushed icon back where it was (it slides back). */
    private void revertPushes() {
        for (Map.Entry<Item, int[]> en : pushed.entrySet()) {
            Item oi = en.getKey();
            oi.x = en.getValue()[0];
            oi.y = en.getValue()[1];
            View v = viewFor(oi);
            if (v != null) v.setLayoutParams(new CellLayout.LP(oi.x, oi.y, 1, 1));
        }
        pushed.clear();
        pushAt = null;
    }

    // ------------------------------------------------------------------ folder hover

    private View hoverMerge;

    /** Over an icon's centre: it grows and a folder plate fades in behind it, the dragged icon shrinks. */
    private void updateMergeHover(Drop d) {
        View target = d != null && d.valid && d.mergeWith != null ? viewFor(d.mergeWith) : null;
        if (target == hoverMerge) return;
        android.view.animation.Interpolator ease = Motion.EASE;
        if (hoverMerge != null) hoverMerge.animate().scaleX(1f).scaleY(1f).setInterpolator(ease).setDuration(U.ms(160)).start();
        hoverMerge = target;
        if (target != null) {
            target.animate().scaleX(0.86f).scaleY(0.86f).setInterpolator(ease).setDuration(Motion.medium()).start();
            dragIcon.animate().scaleX(liftScale * 0.82f).scaleY(liftScale * 0.82f).setInterpolator(ease).setDuration(Motion.medium()).start();
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        } else {
            dragIcon.animate().scaleX(liftScale).scaleY(liftScale).setInterpolator(ease).setDuration(Motion.medium()).start();
        }
    }

    /** Where the icon picture sits inside an icon view, in this view's coordinates. */
    private RectF iconRect(View v) {
        RectF r = rectOf(v);
        if (!(v instanceof TextView)) return r;
        Drawable dr = ((TextView) v).getCompoundDrawables()[1];
        if (dr == null) return r;
        float k = scaleOf(v);
        float size = dr.getBounds().height() * k;
        float top = r.top + v.getPaddingTop() * k;
        return new RectF(r.centerX() - size / 2f, top, r.centerX() + size / 2f, top + size);
    }


    /** Glass tile that grows behind an icon when another one hovers over it: the folder-to-be. */
    private View folderPlate;
    private View plateFor;

    private void showPlate(View mv) {
        if (folderPlate == null) {
            folderPlate = new View(getContext());
            addView(folderPlate, indexOfChild(dragIcon), new LayoutParams(1, 1));
        }
        RectF ir = iconRect(mv);
        float grow = ir.width() * 0.16f;
        int size = Math.round(ir.width() + 2 * grow);
        LayoutParams lp = (LayoutParams) folderPlate.getLayoutParams();
        if (lp.width != size) {
            folderPlate.setLayoutParams(new LayoutParams(size, size));
            folderPlate.setBackground(new GlassBg(getContext(), Look.radius, 0f, 0f, true));
        }
        folderPlate.setTranslationX(ir.left - grow);
        folderPlate.setTranslationY(ir.top - grow);
        if (plateFor != mv || folderPlate.getVisibility() != VISIBLE) {
            plateFor = mv;
            folderPlate.animate().cancel();
            folderPlate.setVisibility(VISIBLE);
            folderPlate.setAlpha(0f);
            folderPlate.setScaleX(0.7f);
            folderPlate.setScaleY(0.7f);
            folderPlate.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
        }
    }

    private void hidePlate(boolean intoFolder) {
        if (folderPlate == null || folderPlate.getVisibility() != VISIBLE) return;
        plateFor = null;
        final View p = folderPlate;
        p.animate().cancel();
        p.animate().alpha(0f).scaleX(intoFolder ? 0.86f : 0.7f).scaleY(intoFolder ? 0.86f : 0.7f)
                .setInterpolator(Motion.EASE).setDuration(intoFolder ? Motion.slow() : Motion.fast())
                .withEndAction(() -> p.setVisibility(GONE)).start();
    }

    private void updateHint(Drop d) {
        View mv = d != null && d.valid && d.mergeWith != null ? viewFor(d.mergeWith) : null;
        if (mv != null) {
            dropHint.setVisibility(GONE);
            showPlate(mv);
            return;
        }
        hidePlate(false);
        if (d == null || !d.valid || d.rect == null) {
            dropHint.setVisibility(GONE);
            return;
        }
        int pad = dp(3);
        LayoutParams lp = new LayoutParams(Math.round(d.rect.width()) - 2 * pad, Math.round(d.rect.height()) - 2 * pad);
        dropHint.setLayoutParams(lp);
        dropHint.setTranslationX(d.rect.left + pad);
        dropHint.setTranslationY(d.rect.top + pad);
        if (dropHint.getVisibility() != VISIBLE) {
            dropHint.setVisibility(VISIBLE);
            dropHint.setAlpha(0f);
            dropHint.animate().alpha(1f).setDuration(Motion.fast()).start();
        }
    }

    private Drop resolveDrop(float x, float y) {
        Item it = dragItem;
        Drop d = new Drop();
        View ignore = dragAttached ? dragSrc : null;
        RectF dr = rectOf(dock);
        if (y >= dr.top - dp(16)) {
            if (it.isWidget() || it.w > 1 || it.h > 1) return d;   // widgets and large folders do not fit the dock
            float dk = scaleOf(dock);
            float sw = (dr.width() - 2f * dock.padH * dk) / dockCols;
            int slot = U.clamp((int) ((x - dr.left - dock.padH * dk) / sw), 0, dockCols - 1);
            View occ = dock.viewAt(slot, 0, ignore);
            if (occ != null) {
                Item oi = (Item) occ.getTag();
                if (it.type == Item.APP && oi != null && !oi.isWidget()) {
                    d.valid = true;
                    d.mergeWith = oi;
                    d.rect = rectOf(occ);
                    return d;
                }
                int[] f = dock.nearestFree(slot, 0, 1, 1, ignore);
                if (f == null) return d;
                slot = f[0];
            }
            d.valid = true;
            d.page = Item.DOCK;
            d.x = slot;
            d.y = 0;
            float l = dr.left + dock.padH * dk + slot * sw;
            d.rect = new RectF(l, dr.top, l + sw, dr.bottom);
            return d;
        }
        int page = pager.currentPage();
        CellLayout cl = pageAt(page);
        if (cl == null) return d;
        RectF pr = rectOf(cl);
        float k = scaleOf(cl);
        float cw = cl.cellW() * k;
        float ch = cl.cellH() * k;
        if (cw <= 0 || ch <= 0) return d;
        float padH = cl.padH * k;
        float padV = cl.padV * k;
        float gx = (x - pr.left - padH) / cw;
        float gy = (y - pr.top - padV) / ch;
        int w = Math.min(it.w, cols);
        int h = Math.min(it.h, rows);
        if (it.type == Item.BUILTIN && stackable(it)) {
            int fx = (int) Math.floor(gx);
            int fy = (int) Math.floor(gy);
            View occ = fx >= 0 && fx < cols && fy >= 0 && fy < rows ? cl.viewAt(fx, fy, ignore) : null;
            if (occ != null && occ.getTag() instanceof Item && occ.getTag() != it) {
                Item oi = (Item) occ.getTag();
                if (oi.type == Item.BUILTIN && stackable(oi)) {
                    d.valid = true;
                    d.mergeWith = oi;
                    d.rect = rectOf(occ);
                    return d;
                }
            }
        }
        if (it.type == Item.APP) {
            int fx = (int) Math.floor(gx);
            int fy = (int) Math.floor(gy);
            View occ = fx >= 0 && fx < cols && fy >= 0 && fy < rows ? cl.viewAt(fx, fy, ignore) : null;
            if (occ != null && occ.getTag() instanceof Item) {
                Item oi = (Item) occ.getTag();
                float ox = gx - fx;
                float oy = gy - fy;
                if (!oi.isWidget() && ox > 0.15f && ox < 0.85f && oy > 0.1f && oy < 0.9f) {
                    d.valid = true;
                    d.mergeWith = oi;
                    d.rect = rectOf(occ);
                    return d;
                }
            }
        }
        int cx = U.clamp((int) Math.floor(gx - w / 2f + 0.5f), 0, cols - w);
        int cy = U.clamp((int) Math.floor(gy - h / 2f + 0.5f), 0, rows - h);
        if (!cl.isFree(cx, cy, w, h, ignore)) {
            int[] f = cl.nearestFree(cx, cy, w, h, ignore);
            if (f == null) return d;
            cx = f[0];
            cy = f[1];
        }
        d.valid = true;
        d.page = page;
        d.x = cx;
        d.y = cy;
        float l = pr.left + padH + cx * cw;
        float t = pr.top + padV + cy * ch;
        d.rect = new RectF(l, t, l + w * cw, t + h * ch);
        return d;
    }

    private void finishDrag(float x, float y, boolean cancel) {
        if (kidView != null) {
            finishKidReorder(cancel);
            return;
        }
        handler.removeCallbacks(edgeRun);
        edgeDir = 0;
        TextView zone = cancel ? null : zoneAt(x, y);
        Drop d = cancel || zone != null || !dragMoved ? null : resolveDrop(x, y);
        Item it = dragItem;
        boolean attached = dragAttached;
        boolean fromDrawer = dragFromDrawer;
        boolean moved = dragMoved;
        Item fromFolder = dragFolder;
        View src = dragSrc;

        dragging = false;
        dragItem = null;
        dragSrc = null;
        dragFolder = null;
        settleTo = it;
        handler.removeCallbacks(reflowRun);
        pendingCell = null;
        pendingRevert = false;
        boolean toCell = d != null && d.valid && d.mergeWith == null && d.page != Item.DOCK && zone == null;
        if (toCell && pushAt != null && (pushAt[0] != d.page || pushAt[1] != d.x || pushAt[2] != d.y)) toCell = false;
        if (!toCell) revertPushes();
        pushed.clear();
        pushAt = null;
        if (hoverMerge != null) {
            hoverMerge.animate().cancel();
            hoverMerge.setScaleX(1f);
            hoverMerge.setScaleY(1f);
            hoverMerge = null;
        }
        mergedInto = d != null && d.valid && d.mergeWith != null && zone == null;
        hidePlate(mergedInto);
        animateShrink(false);
        dragBar.setVisibility(GONE);
        if (hotZone != null) styleZone(hotZone, false);
        hotZone = null;
        dropHint.setVisibility(GONE);
        if (attached && src != null) src.setVisibility(VISIBLE);
        try {
            // a held group that never moved: no menu, everything goes back
            if (groupRest == null || moved) dropModel(it, d, zone, cancel, attached, fromDrawer, moved, fromFolder);
            if (groupRest != null) finishGroup(it, d, zone, cancel || !moved);
        } finally {
            if (!editing && row.getChildCount() > pageCount) bindAll();   // the spare screen was not used
            settleLater(zone != null || (!moved && !cancel) ? null : settleTo);
        }
    }

    private Item settleTo;
    private float lastDragX, lastDragY;
    private boolean mergedInto;

    private void dropModel(Item it, Drop d, TextView zone, boolean cancel, boolean attached, boolean fromDrawer,
                           boolean moved, Item fromFolder) {
        if (cancel) return;
        if (!moved) {
            showMenu(it, attached, fromDrawer, fromFolder);
            return;
        }
        if (zone == zRemove) {
            if (attached) removeItem(it);
            else if (fromFolder != null) fromFolder.kids.remove(it.comp);
            commit();
            return;
        }
        if (zone == zInfo || zone == zDelete) {
            Apps.Entry e = it.type == Item.APP ? apps.get(it.comp) : null;
            if (e != null) {
                if (zone == zInfo) L.openInfo(e);
                else L.uninstall(e);
            }
            return;
        }
        if (d == null || !d.valid) {
            if (fromDrawer) addToHomeQuiet(it);
            return;
        }
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if (fromFolder != null) fromFolder.kids.remove(it.comp);
        if (d.mergeWith != null && d.mergeWith != it && it.type == Item.BUILTIN) {
            mergeIntoStack(it, d.mergeWith, attached);
            settleTo = d.mergeWith;
            commit();
            toast("Стопка: листайте вбок");
            return;
        }
        if (d.mergeWith != null && d.mergeWith != it) {
            Item occ = d.mergeWith;
            if (attached) items.remove(it);
            settleTo = occ;
            if (occ.type == Item.FOLDER) {
                if (!occ.kids.contains(it.comp)) occ.kids.add(it.comp);
            } else {
                Item f = new Item(Item.FOLDER);
                f.id = store.nextId();
                f.page = occ.page;
                f.x = occ.x;
                f.y = occ.y;
                f.kids.add(occ.comp);
                if (!occ.comp.equals(it.comp)) f.kids.add(it.comp);
                items.remove(occ);
                items.add(f);
                settleTo = f;
            }
        } else if (d.mergeWith == null) {
            it.page = d.page;
            it.x = d.x;
            it.y = d.y;
            if (!attached) {
                it.id = store.nextId();
                items.add(it);
            }
        }
        commit();
    }

    /** After the drop is laid out, fly the dragged icon into its new place (or fade it away). */
    private void settleLater(final Item target) {
        getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                settle(target == null ? null : viewFor(target));
                return true;
            }
        });
    }

    private View viewFor(Item it) {
        for (int i = 0; i < dock.getChildCount(); i++) if (dock.getChildAt(i).getTag() == it) return dock.getChildAt(i);
        for (int p = 0; p < row.getChildCount(); p++) {
            ViewGroup g = (ViewGroup) row.getChildAt(p);
            for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i).getTag() == it) return g.getChildAt(i);
        }
        return null;
    }

    private void settle(final View target) {
        follower.stop();
        revealSettled();
        dragIcon.animate().cancel();
        final Runnable gone = () -> {
            dragIcon.setVisibility(GONE);
            dragIcon.setImageDrawable(null);
            dragIcon.setAlpha(1f);
        };
        LayoutParams lp = (LayoutParams) dragIcon.getLayoutParams();
        if (target == null || lp.width <= 1 || pageAt(pager.currentPage()) == null) {
            dragIcon.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(U.ms(140)).withEndAction(gone).start();
            return;
        }
        RectF r = target instanceof TextView ? iconRect(target) : rectOf(target);
        // the workspace is still growing back from the drag shrink: aim for where it ends
        float sc = content.getScaleX();
        float sf = contentScale(0f, 0f, editAmt, 0f);
        float px = content.getLeft() + content.getPivotX(), py = content.getTop() + content.getPivotY();
        float k = sc == 0f ? 1f : sf / sc;
        float cx = px + (r.centerX() - px) * k, cy = py + (r.centerY() - py) * k;
        float scale = r.width() * k / Math.max(1, dragInner);
        if (mergedInto) {
            // the folder takes the icon in: the icon shrinks into its second slot while
            // the folder tile breathes (grows a touch and settles)
            target.setAlpha(1f);
            target.setScaleX(0.94f);
            target.setScaleY(0.94f);
            target.animate().scaleX(1f).scaleY(1f).setStartDelay(Motion.fast())
                    .setInterpolator(Motion.BREATH).setDuration(Motion.slow()).start();
            float slot = r.width() * k * 0.33f / Math.max(1, dragInner);
            float sx = cx + r.width() * k * 0.165f, sy = cy - r.width() * k * 0.165f;
            dragIcon.animate().rotation(0f)
                    .translationX(sx - lp.width / 2f).translationY(sy - lp.height / 2f)
                    .scaleX(slot).scaleY(slot).alpha(0f)
                    .setInterpolator(Motion.EASE).setDuration(Motion.medium())
                    .withEndAction(gone).start();
            return;
        }
        target.setAlpha(0f);
        settledHidden = target;
        dragIcon.animate().rotation(0f)
                .translationX(cx - lp.width / 2f).translationY(cy - lp.height / 2f)
                .scaleX(scale).scaleY(scale).alpha(1f)
                .setInterpolator(Motion.EASE).setDuration(Motion.medium())
                .withEndAction(() -> {
                    target.setAlpha(1f);
                    if (settledHidden == target) settledHidden = null;
                    gone.run();
                }).start();
    }

    /** The icon kept invisible while the dragged copy flies into its place. */
    private View settledHidden;

    /**
     * Shows that icon again: a new drag cancels the flight, and a cancelled animation skips its
     * end action, so the icon stayed invisible (an empty cell) until the next rebuild.
     */
    private void revealSettled() {
        if (settledHidden != null) settledHidden.setAlpha(1f);
        settledHidden = null;
    }

    private void addToHomeQuiet(Item it) {
        if (placeAnywhere(it, pager.currentPage())) {
            it.id = store.nextId();
            items.add(it);
            commit();
        }
    }

    // ------------------------------------------------------------------ menus

    private void wrapCloseFolder(List<GlassMenu.Row> list) {
        for (int i = 0; i < list.size(); i++) {
            final GlassMenu.Row r = list.get(i);
            list.set(i, new GlassMenu.Row(r.icon, r.iconRes, r.text, () -> {
                closeFolder();
                r.run.run();
            }, r.danger));
        }
    }

    private void showMenu(final Item it, boolean attached, boolean fromDrawer, final Item fromFolder) {
        List<GlassMenu.Row> rows = new ArrayList<>();
        List<GlassMenu.Row> actions = new ArrayList<>();
        CharSequence title;
        Drawable head = null;
        if (it.type == Item.APP) {
            final Apps.Entry e = apps.get(it.comp);
            if (e == null) return;
            title = e.label;
            head = apps.icon(e);
            ((GlassBg) head).frost = false;
            rows.addAll(L.shortcutRows(e));
            if (attached && !store.lockLayout()) {
                rows.add(new GlassMenu.Row(R.drawable.ui_add_home, "Выбрать несколько", () -> beginSelect(it)));
            }
            rows.add(new GlassMenu.Row(R.drawable.ui_rename, "Переименовать", () -> L.renameApp(e)));
            if (store.iconSwipe()) {
                rows.add(new GlassMenu.Row(R.drawable.ui_resize, "Свайп вверх по значку…", () -> L.chooseQuickAction(e)));
            }
            rows.add(new GlassMenu.Row(R.drawable.ui_wallpaper, "Сменить значок", () -> L.changeIcon(e)));
            actions.add(new GlassMenu.Row(R.drawable.ui_info, "Сведения", () -> L.openInfo(e)));
            if (fromDrawer) {
                boolean onHome = false;
                for (Item o : items) {
                    if ((o.type == Item.APP && e.key.equals(o.comp)) || (o.type == Item.FOLDER && o.kids.contains(e.key))) {
                        onHome = true;
                    }
                }
                if (onHome) rows.add(0, new GlassMenu.Row(R.drawable.ui_search, "Найти на главном экране",
                        () -> revealApp(e.key)));
                actions.add(new GlassMenu.Row(R.drawable.ui_add_home, "На экран", () -> addToHome(e)));
                actions.add(new GlassMenu.Row(R.drawable.ui_hide, "Скрыть", () -> L.hideApp(e)));
            } else if (attached && !store.lockLayout() && !store.homeOnly()) {
                actions.add(new GlassMenu.Row(R.drawable.ui_remove, "Убрать", () -> { removeItem(it); commit(); }));
            } else if (attached && store.homeOnly()) {
                // home screen only: hiding is the way to take an app off the pages
                actions.add(new GlassMenu.Row(R.drawable.ui_hide, "Скрыть", () -> {
                    removeItem(it);
                    commit();
                    L.hideApp(e);
                }));
            } else if (fromFolder != null) {
                actions.add(new GlassMenu.Row(R.drawable.ui_ungroup, "Из папки", () -> {
                    // a place first, only then out of the folder: with every screen full the app
                    // was taken out and put nowhere
                    if (!placeAnywhere(it, pager.currentPage())) {
                        toast("Нет места на экранах");
                        return;
                    }
                    fromFolder.kids.remove(it.comp);
                    it.id = store.nextId();
                    items.add(it);
                    commit();
                }));
            }
            actions.add(GlassMenu.Row.danger(R.drawable.ui_trash, "Удалить", () -> L.uninstall(e)));
        } else if (it.type == Item.FOLDER) {
            title = it.title;
            actions.add(new GlassMenu.Row(R.drawable.ui_rename, "Название", () -> renameFolder(it)));
            actions.add(new GlassMenu.Row(R.drawable.ui_plus, "Добавить", () -> editFolderApps(it)));
            actions.add(new GlassMenu.Row(R.drawable.ui_wallpaper, "Цвет", () -> pickFolderColor(it)));
            if (!store.lockLayout() && it.page != Item.DOCK) {
                final boolean big = it.w > 1 || it.h > 1;
                // "Изменить": handles around the folder, pull them to any size (square, strip, column)
                actions.add(new GlassMenu.Row(R.drawable.ui_resize, "Изменить", () -> {
                    if (!big) resizeFolder(it, true);
                    if (it.w > 1 || it.h > 1) startResize(it);
                }));
                if (big) {
                    actions.add(new GlassMenu.Row(R.drawable.ui_remove, "Уменьшить", () -> resizeFolder(it, false)));
                }
            }
            if (!store.lockLayout()) {
                actions.add(new GlassMenu.Row(R.drawable.ui_ungroup, "Разобрать", () -> ungroup(it)));
            }
        } else {
            title = it.type == Item.BUILTIN ? BuiltinView.title(it.comp) : "Виджет";
            if (it.type == Item.BUILTIN && !BuiltinView.SEARCH.equals(it.comp)) {
                actions.add(new GlassMenu.Row(R.drawable.ui_settings, "Настроить", () -> showWidgetSettings(it)));
            } else if (it.type == Item.BUILTIN) {
                actions.add(new GlassMenu.Row(R.drawable.ui_wallpaper, it.color == 0 ? "Без фона" : "На стекле", () -> {
                    it.color = it.color == 0 ? 1 : 0;
                    commit();
                }));
            } else {
                actions.add(new GlassMenu.Row(R.drawable.ui_wallpaper, "Подложка", () -> choosePlate(it)));
            }
            if (!store.lockLayout()) {
                actions.add(new GlassMenu.Row(R.drawable.ui_resize, "Размер", () -> startResize(it)));
                actions.add(new GlassMenu.Row(R.drawable.ui_remove, "Убрать", () -> { removeItem(it); commit(); }));
            }
        }
        if (fromFolder != null) {
            // a choice in the menu of an icon inside an open folder closes the folder first
            wrapCloseFolder(rows);
            wrapCloseFolder(actions);
        }
        RectF anchor = dragAnchor != null ? dragAnchor : new RectF(downX, downY, downX, downY);
        closeMenu();
        menu = new GlassMenu(getContext(), head, title, rows, actions, anchor, getWidth(), getHeight(), insetT, insetB,
                this::closeMenu);
        addView(menu, new LayoutParams(MATCH, MATCH));
    }

    // ------------------------------------------------------------------ edit mode

    private boolean editing;
    private float editAmt;
    private ValueAnimator editAnim;
    private LinearLayout editBar;
    private boolean editTap;

    /** One UI style: the pages zoom out with outlines, shortcuts to wallpaper, widgets and settings below. */
    void enterEdit() {
        if (editing) return;
        editing = true;
        closeMenu();
        if (editBar == null) buildEditBar();
        editBar.setVisibility(VISIBLE);
        editBar.bringToFront();
        bindAll();   // adds the screen buttons and the "+" screen
        for (int p = 0; p < row.getChildCount(); p++) row.getChildAt(p).setBackground(pageOutline());
        animateEdit(true);
    }

    void exitEdit() {
        if (!editing) return;
        editing = false;
        if (row.getChildCount() > pageCount || hasControls()) bindAll();   // drop the "add screen" page and buttons
        for (int p = 0; p < row.getChildCount(); p++) row.getChildAt(p).setBackground(null);
        animateEdit(false);
    }

    // ------------------------------------------------------------------ the look, changed in sight ("Вид стола")

    /** What a setting touches: the glass and the shapes, the palette, the sizes, the icons themselves, the places in the dock. */
    static final int GLASS = 1, COLOUR = 2, SIZE = 4, ICONS = 8, PLACES = 16;

    private DeskPanel look;
    /** The touch began on the panel. */
    private boolean onLook;
    /** How far the home screen has moved up behind the panel, and how far it may; in pixels. */
    private float lookShift, lookMost;
    private int lookHeight;
    private ValueAnimator lookAnim, lookSlide;
    /** Where everything stood when the panel opened: a dock with fewer places and more again gets its icons back. */
    private final Map<Item, int[]> lookPlaces = new java.util.IdentityHashMap<>();
    private int lookExtra, lookUsed;

    boolean lookOpen() { return look != null; }

    /** Opens the panel that changes the look of the home screen while it is in sight. */
    void openLook(String tab) {
        if (look != null) {
            look.show(tab);
            lookTab(tab);
            return;
        }
        if (dragging || size == null && !measureDesk()) return;
        closeMenu();
        if (selecting) endSelect();
        exitEdit();
        closeSheet();
        endResize();
        closeFolder();
        if (drawerP > 0f) animateDrawer(false);
        lookPlaces.clear();
        for (Item it : items) lookPlaces.put(it, new int[]{it.page, it.x, it.y, it.w, it.h});
        lookExtra = store.extraPages();
        lookUsed = usedPagesSeen;
        look = new DeskPanel(this, tab);
        scene.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);   // only to look at now
        addView(look);
        placeLook();
        slideLook(lookHeight + insetB + dp(20), 0f, 0f, null);
        moveDesk(lookGoal(tab), 0f);
    }

    /** The panel goes: with everything as it is now, or back to how it was before. */
    void closeLook(boolean keep) { closeLook(keep, 0f); }

    private void closeLook(boolean keep, float speed) {
        if (look == null) return;
        final DeskPanel p = look;
        look = null;
        p.closing = true;
        scene.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (demoFrom >= 0) {
            removeCallbacks(demoBack);
            demoBack.run();
        }
        dropVeil();
        if (p.changed()) {
            if (!keep) {
                p.takeBack();
                dress(COLOUR | ICONS | SIZE | GLASS | (store.dockCols() != dockCols ? PLACES : 0));
                L.parallaxChanged();
            }
            dressFar();
            lookDone();
        }
        // on the next turn: what was just done took its time, and the movement would begin with a jump
        post(() -> {
            slideLook(p, p.getTranslationY(), p.getHeight() + insetB + dp(20), speed, () -> removeView(p));
            moveDesk(0f, 0f);
        });
    }

    /** What is not in sight while the panel is open takes the look over at the end; and the layout is saved. */
    private void lookDone() {
        styleDragBar();
        drawer.reskin();
        sizeDrawer();
        if (editBar != null) {
            removeView(editBar);   // made anew, with glass as it is now, when it is needed
            editBar = null;
        }
        store.save(items);
        L.lookChanged();
    }

    /** Everything back where it stood when the panel opened; what came since then keeps its place if that is free. */
    private void placesBack() {
        for (Item it : items) {
            int[] p = lookPlaces.get(it);
            if (p == null) continue;
            it.page = p[0];
            it.x = p[1];
            it.y = p[2];
            it.w = p[3];
            it.h = p[4];
        }
        for (Item it : items) {
            if (lookPlaces.containsKey(it)) continue;
            for (Item o : items) if (o != it && o.page == it.page && o.overlaps(it.x, it.y, it.w, it.h)) it.page = -2;   // finds another one
        }
        if (store.extraPages() != lookExtra) store.setExtraPages(lookExtra);
        usedPagesSeen = lookUsed;
    }

    private void placeLook() {
        if (look == null || getWidth() <= 0) return;
        lookHeight = look.place(getWidth(), getHeight(), insetL, insetT, insetR, insetB);
        float goal = lookGoal(look.shown());
        if (lookAnim == null || !lookAnim.isRunning()) moveDesk(goal, 0f);
    }

    /** The upper edge of the panel in its place. */
    private float lookTop() { return getHeight() - insetB - dp(8) - lookHeight; }

    /** Another tab: the home screen moves so that what it changes is in sight. */
    void lookTab(String tab) {
        if (look != null) moveDesk(lookGoal(tab), 0f);
    }

    /** How far up the home screen goes for a tab: the dock over the panel, or as many icons as there is room for. */
    private float lookGoal(String tab) {
        lookMost = 0f;
        if (size == null || DeskPanel.side(getWidth(), getHeight())) return 0f;
        float room = lookTop() - dp(10);
        lookMost = Math.max(0f, getHeight() - insetB - Math.max(size.dockGap, dp(4)) - room);
        if (DeskPanel.DOCK.equals(tab)) return lookMost;
        CellLayout pg = pageAt(pager.currentPage());
        if (pg == null) return 0f;
        float ch = (pagerH - 2f * size.padV) / rows, first = insetT + size.top + size.padV;
        float best = 0f, most = -1f;
        for (int r = 0; r <= rows; r++) {
            // the r-th row right under the status bar; the last one: the dock in sight
            float s = r == rows ? lookMost : Math.min(lookMost, r * ch);
            float seen = 0f;
            for (Item it : items) {
                if (it.page != pager.currentPage()) continue;
                float top = first + it.y * ch - s, bottom = top + it.h * ch;
                if (top < insetT - dp(4) || bottom > room) continue;
                seen += it.isWidget() ? it.type == Item.WIDGET ? 0.2f : 1f : 1f + 0.5f * (it.w * it.h - 1);
            }
            if (r == rows) seen -= 0.1f;
            if (seen > most + 0.01f) {
                most = seen;
                best = s;
            }
        }
        return best;
    }

    private void deskAt(float shift) {
        lookShift = shift;
        content.setTranslationY(-shift);
        repaintGlass();   // it moves over the wallpaper
    }

    private void moveDesk(float to, float speed) {
        if (lookAnim != null) lookAnim.cancel();
        if (Math.abs(to - lookShift) < 0.5f) {
            if (to != lookShift) deskAt(to);
            return;
        }
        lookAnim = Motion.spring(lookShift, to, speed, Motion.LIST, 0.5f);
        lookAnim.addUpdateListener(a -> deskAt((float) a.getAnimatedValue()));
        if (speed == 0f) lookAnim.start();
        else Motion.go(lookAnim);
    }

    /** The card or the home screen behind it is on the move. */
    boolean lookMoves() {
        return lookAnim != null && lookAnim.isRunning() || lookSlide != null && lookSlide.isRunning() || pager.moving();
    }

    private void slideLook(float from, float to, float speed, Runnable then) { slideLook(look, from, to, speed, then); }

    private void slideLook(final DeskPanel p, float from, float to, float speed, final Runnable then) {
        if (lookSlide != null) lookSlide.cancel();
        final boolean side = DeskPanel.side(getWidth(), getHeight());
        lookSlide = Motion.spring(from, to, speed, Motion.LIST, 0.5f);
        p.setTranslationY(from);
        lookSlide.addUpdateListener(a -> {
            p.setTranslationY((float) a.getAnimatedValue());
            p.invalidate();   // its glass shows what is behind it right now
        });
        lookSlide.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                // a card on its way out goes in any case: another one may have been opened meanwhile
                if (then != null && (!cancelled || p.closing)) then.run();
            }
        });
        if (speed == 0f) lookSlide.start();
        else Motion.go(lookSlide);
    }

    /** The finger holds the card: whatever moves stops. */
    void lookStop() {
        if (lookSlide != null) lookSlide.cancel();
    }

    /** The card this far below its place, under the finger; the home screen comes back as it goes. */
    void lookDown(float y) {
        if (look == null) return;
        look.setTranslationY(y);
        look.invalidate();
    }

    void lookLet(boolean away, float speed) {
        if (look == null) return;
        if (away) closeLook(true, Math.max(0f, speed));
        else slideLook(look.getTranslationY(), 0f, speed, null);
    }

    private int lookAxis;
    private float lookFrom;

    /** A finger beside the panel: sideways it turns the pages, up and down it moves the home screen, a tap closes the panel. */
    private void lookTouch(MotionEvent e) {
        float dx = e.getX() - downX, dy = e.getY() - downY;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lookAxis = 0;
                if (lookAnim != null) lookAnim.cancel();
                lookFrom = lookShift;
                removeCallbacks(demoBack);
                demoFrom = -1;
                dropVeil();
                dressFar();   // the next page may come into sight
                pager.drive(e);
                break;
            case MotionEvent.ACTION_MOVE:
                if (lookAxis == 0 && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) lookAxis = 1;
                else if (lookAxis == 0 && Math.abs(dy) > slop && lookMost > 0f) {
                    lookAxis = 2;
                    lookFrom += dy > 0 ? slop : -slop;   // it sets off from where it is, without a jump
                } else if (lookAxis == 0 && Math.hypot(dx, dy) > slop * 2) lookAxis = 3;
                if (lookAxis == 1) pager.drive(e);
                else if (lookAxis == 2) {
                    float want = lookFrom - dy, in = U.clamp(want, 0f, lookMost);
                    deskAt(in + (want - in) * 0.25f);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (lookAxis == 1) {
                    pager.drive(e);
                    break;
                }
                MotionEvent off = MotionEvent.obtain(e);
                off.setAction(MotionEvent.ACTION_CANCEL);
                pager.drive(off);
                off.recycle();
                if (lookAxis == 2) {
                    float v = 0f;
                    if (up && vt != null) {
                        vt.computeCurrentVelocity(1000);
                        v = -vt.getYVelocity();
                    }
                    moveDesk(U.clamp(lookShift + v * 0.18f, 0f, lookMost), v);
                } else if (lookAxis == 0 && up) {
                    closeLook(true);
                }
                break;
            }
            default:   // a second finger: the pages know about it, the home screen stays where it is
                if (lookAxis == 1) {
                    pager.drive(e);
                } else {
                    if (lookAxis == 2) moveDesk(U.clamp(lookShift, 0f, lookMost), 0f);
                    lookAxis = 3;
                }
        }
    }

    /** A page effect was chosen: the pages turn there and back to show it. */
    void turnDemo() {
        Look.values(store);
        updateDots();
        removeCallbacks(demoBack);
        if (pageCount < 2) return;
        if (demoFrom < 0) demoFrom = pager.currentPage();
        pager.snapToPage(demoFrom + 1 < pageCount ? demoFrom + 1 : demoFrom - 1, true);
        postDelayed(demoBack, U.ms(620));
    }

    private int demoFrom = -1;
    private final Runnable demoBack = new Runnable() {
        @Override public void run() {
            pager.snapToPage(demoFrom, true);
            demoFrom = -1;
        }
    };

    // the changes themselves

    private int tuned;
    private boolean tuning;
    private final Runnable tuneRun = () -> {
        tuning = false;
        int what = tuned;
        tuned = 0;
        dress(what);
    };
    /** Pages out of sight that have not taken over the last changes yet, with what those were. */
    private final Map<View, Integer> stale = new java.util.IdentityHashMap<>();
    private final Runnable farRun = this::dressFar;

    /** A setting is changing under the finger: the home screen follows, once per frame. */
    void tune(int what) {
        tuned |= what;
        if (tuning) return;
        tuning = true;
        postOnAnimation(tuneRun);
    }

    /** A setting was chosen: the old look melts into the new one. */
    void tuneSoftly(int what) { blend(() -> dress(what)); }

    private void dress(int what) {
        if ((what & COLOUR) != 0) Look.update(getContext(), store);
        else Look.values(store);
        if ((what & (COLOUR | ICONS)) != 0) apps.recolor();
        if ((what & PLACES) != 0) {
            placesBack();
            remakeDesk();
            return;
        }
        if ((what & SIZE) != 0 && measureDesk()) {
            lastSig = signature();
            for (int p = 0; p < row.getChildCount(); p++) {
                View pg = row.getChildAt(p);
                pg.getLayoutParams().width = pagerW;
                pg.getLayoutParams().height = pagerH;
                pg.requestLayout();
            }
        }
        if (look != null && (what & SIZE) != 0 && DeskPanel.DOCK.equals(look.shown()) && (lookAnim == null || !lookAnim.isRunning())) {
            deskAt(lookGoal(DeskPanel.DOCK));   // the dock stays right over the panel
        }
        dressDock(dock);
        for (int i = 0; i < dock.getChildCount(); i++) dress(dock.getChildAt(i), what);
        int at = pager.currentPage();
        for (int p = 0; p < row.getChildCount(); p++) {
            View pg = row.getChildAt(p);
            Integer owed = stale.remove(pg);
            int all = owed == null ? what : what | owed;
            if (p == at || pager.moving() && Math.abs(p - at) <= 1) dressPage((ViewGroup) pg, all);
            else stale.put(pg, all);
        }
        removeCallbacks(farRun);
        if (!stale.isEmpty()) postDelayed(farRun, 240);
        dots.invalidate();
        wall.invalidate();
        repaintGlass();
        if (look != null) look.invalidate();
    }

    private void dressFar() {
        removeCallbacks(farRun);
        for (Map.Entry<View, Integer> e : stale.entrySet()) dressPage((ViewGroup) e.getKey(), e.getValue());
        stale.clear();
    }

    private void dressPage(ViewGroup pg, int what) {
        for (int i = 0; i < pg.getChildCount(); i++) dress(pg.getChildAt(i), what);
    }

    /** One icon, folder or widget takes the look over as it is now, without being made anew. */
    private void dress(View v, int what) {
        if (!(v.getTag() instanceof Item)) return;
        Item it = (Item) v.getTag();
        boolean inDock = it.page == Item.DOCK;
        if (v instanceof BigFolder) {
            if ((what & SIZE) != 0) ((BigFolder) v).setCells(it.w, it.h, iconPx, store.labels());
            ((BigFolder) v).restyle((what & ICONS) != 0);
        } else if (v instanceof WidgetBox) {
            ((WidgetBox) v).paint();
            ((WidgetBox) v).restyle();
        } else if (v instanceof StackView || v instanceof BuiltinView) {
            if (v.getBackground() instanceof GlassBg) ((GlassBg) v.getBackground()).restyle();
            v.invalidate();
            if (v instanceof StackView) for (BuiltinView b : ((StackView) v).pages) b.invalidate();
        } else if (v instanceof TextView) {
            TextView t = (TextView) v;
            Drawable d = t.getCompoundDrawables()[1];
            Apps.Entry e = it.type == Item.APP ? apps.get(it.comp) : null;
            if ((what & ICONS) != 0) {
                Drawable now = e != null ? apps.icon(e) : it.type == Item.FOLDER ? Mini.folderIcon(getContext(), it, apps) : null;
                if (now != null) d = now;
            } else if (d instanceof GlassBg) {
                ((GlassBg) d).restyle();
            }
            if ((what & (ICONS | SIZE)) != 0) {
                U.bindIcon(t, d, e != null ? e.label : it.title, inDock ? dockIconPx : iconPx, inDock ? store.dockLabels() : store.labels());
            }
            t.invalidate();
        }
    }

    // the old look melting away

    private ImageView veil;

    /** The screen as it is stays on top for a moment while `change` runs under it, then fades. */
    private void blend(final Runnable change) {
        final boolean[] ran = {false};
        final Runnable plain = () -> {
            if (ran[0]) return;
            ran[0] = true;
            change.run();
        };
        // what is in sight beside the panel
        boolean side = DeskPanel.side(getWidth(), getHeight());
        int w = side && look != null ? look.getLeft() : getWidth(), h = side || look == null ? getHeight() : Math.round(lookTop());
        if (w <= 0 || h <= 0 || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) {
            plain.run();
            return;
        }
        try {
            final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int[] at = new int[2];
            getLocationInWindow(at);
            android.view.PixelCopy.request(L.getWindow(), new android.graphics.Rect(at[0], at[1], at[0] + w, at[1] + h), b, res -> {
                if (ran[0]) return;
                if (res == android.view.PixelCopy.SUCCESS && look != null) showVeil(b);
                plain.run();
                fadeVeil();
            }, handler);
            handler.postDelayed(plain, 70);   // the graphics chip is busy: rather a hard cut than a late one
        } catch (RuntimeException | OutOfMemoryError e) {
            plain.run();
        }
    }

    private void showVeil(Bitmap b) {
        dropVeil();
        veil = new ImageView(getContext());
        veil.setImageBitmap(b);
        veil.setScaleType(ImageView.ScaleType.FIT_XY);
        veil.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // under the panel, over everything else
        addView(veil, indexOfChild(look), new LayoutParams(b.getWidth(), b.getHeight(), Gravity.TOP | Gravity.LEFT));
    }

    private void fadeVeil() {
        final ImageView v = veil;
        if (v == null) return;
        v.animate().alpha(0f).setDuration(U.ms(200)).setInterpolator(new android.view.animation.LinearInterpolator()).withEndAction(() -> {
            if (veil == v) dropVeil();
        }).start();
    }

    private void dropVeil() {
        if (veil == null) return;
        veil.animate().cancel();
        removeView(veil);
        veil = null;
    }

    /** The wallpaper has changed: the small pictures of the panel stand on it too. */
    void lookWall() {
        if (look != null) look.newWall();
    }

    // ------------------------------------------------------------------ several icons at once

    private boolean selecting;
    private final java.util.LinkedHashSet<Item> selected = new java.util.LinkedHashSet<>();
    private LinearLayout selBar;
    private TextView selCount;

    private void markSelectable(View v, Item it) {
        if (!selecting) return;
        CheckMark m = new CheckMark(v);
        m.on = selected.contains(it);
        v.setForeground(m);
        v.setAlpha(m.on ? 1f : 0.72f);
    }

    /** The other selected items while a group is dragged (they ride along under the finger). */
    private List<Item> groupRest;

    private void startGroupDrag(Item it, View v, float x, float y) {
        groupRest = new ArrayList<>();
        for (Item o : selected) {
            if (o != it && o.type != Item.WIDGET && o.type != Item.BUILTIN) groupRest.add(o);
        }
        if (groupRest.isEmpty()) groupRest = null;
        startDrag(it, true, false, v, x, y);
        if (groupRest == null) return;
        // the others fly into the finger and disappear under the dragged icon
        float k = 0;
        for (Item o : groupRest) {
            final View ov = viewFor(o);
            if (ov == null) continue;
            RectF r = rectOf(ov);
            ov.animate().cancel();
            ov.animate().translationX(ov.getTranslationX() + x - r.centerX())
                    .translationY(ov.getTranslationY() + y - r.centerY()).scaleX(0.4f).scaleY(0.4f).alpha(0f)
                    .setStartDelay(Math.round(k * 18)).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
            k++;
        }
        dragIcon.setForeground(new CountBadge(groupRest.size() + 1, dp(13)));
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    /** "N" in a circle at the top right of the dragged icon: how many are moving together. */
    private static final class CountBadge extends Drawable {
        private final String text;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float r;

        CountBadge(int n, float r) {
            text = String.valueOf(n);
            this.r = r;
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(r * 1.15f);
            p.setFakeBoldText(true);
        }

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.right - r * 1.6f, cy = b.top + r * 1.6f;
            p.setColor(Look.accent(Look.labelLight ? 300 : 600));
            c.drawCircle(cx, cy, r, p);
            p.setColor(0xFFFFFFFF);
            c.drawText(text, cx, cy - (p.descent() + p.ascent()) / 2f, p);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** After a group drop: the others take the free places next to where the first one landed. */
    private void finishGroup(Item lead, Drop d, TextView zone, boolean cancel) {
        List<Item> rest = groupRest;
        groupRest = null;
        dragIcon.setForeground(null);
        if (rest == null) return;
        if (!cancel && zone == zRemove) {
            for (Item o : rest) removeItem(o);
        } else if (!cancel && d != null && d.valid && d.mergeWith != null) {
            Item target = null;
            // the folder now standing where the icon it was dropped on stood (a merge drop carries no
            // page and cell of its own: page 0, cell 0 was searched, and the rest were lost)
            Item m = d.mergeWith;
            for (Item o : items) if (o.type == Item.FOLDER && o.page == m.page && o.x == m.x && o.y == m.y) target = o;
            if (target == null) target = d.mergeWith.type == Item.FOLDER ? d.mergeWith : null;
            if (target != null) {
                for (Item o : rest) {
                    if (o.type == Item.APP) {
                        if (!target.kids.contains(o.comp)) target.kids.add(o.comp);
                        items.remove(o);
                    } else if (o.type == Item.FOLDER && o != target) {
                        for (String k : o.kids) if (!target.kids.contains(k)) target.kids.add(k);
                        items.remove(o);
                    }
                }
            }
        } else if (!cancel && d != null && d.valid && d.page != Item.DOCK) {
            for (Item o : rest) {
                int[] best = null;
                long bestD = Long.MAX_VALUE;
                for (int yy = 0; yy <= rows - o.h; yy++) {
                    for (int xx = 0; xx <= cols - o.w; xx++) {
                        if (!free(d.page, xx, yy, o.w, o.h, o)) continue;
                        // reading order after the drop point first, like a row of icons laid down
                        long order = (long) (yy - lead.y) * cols + (xx - lead.x);
                        long dist = order >= 0 ? order : 1000 + (-order);
                        if (dist < bestD) {
                            bestD = dist;
                            best = new int[]{xx, yy};
                        }
                    }
                }
                if (best == null) {
                    toast("На экране не хватило места для всех");
                    break;
                }
                o.page = d.page;
                o.x = best[0];
                o.y = best[1];
            }
        }
        endSelect();
        commit();
    }

    /** Selection mode: a tap ticks icons, the bar on top acts on all of them. */
    void beginSelect(Item first) {
        closeMenu();
        exitEdit();
        selecting = true;
        selected.clear();
        if (first != null && first.type != Item.WIDGET && first.type != Item.BUILTIN) selected.add(first);
        if (selBar == null) buildSelBar();
        selBar.setVisibility(VISIBLE);
        selBar.bringToFront();
        selBar.setAlpha(0f);
        selBar.setTranslationY(dp(16));
        dock.animate().alpha(0f).setDuration(Motion.fast()).start();
        selBar.animate().alpha(1f).translationY(0f).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
        bindAll();
        updateSelCount();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    void endSelect() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        if (selBar != null) {
            final View b = selBar;
            dock.animate().alpha(1f).setDuration(Motion.medium()).start();
            b.animate().alpha(0f).translationY(dp(16)).setInterpolator(Motion.EASE_IN).setDuration(Motion.fast())
                    .withEndAction(() -> b.setVisibility(GONE)).start();
        }
        bindAll();
    }

    private void toggleSelect(Item it, View v) {
        if (v == null || it.type == Item.WIDGET || it.type == Item.BUILTIN) return;
        if (!selected.remove(it)) selected.add(it);
        if (v.getForeground() instanceof CheckMark) {
            ((CheckMark) v.getForeground()).on = selected.contains(it);
            v.getForeground().invalidateSelf();
            v.invalidate();
        }
        v.setAlpha(selected.contains(it) ? 1f : 0.72f);
        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(Motion.fast() / 2).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setInterpolator(Motion.EASE).setDuration(Motion.fast()).start()).start();
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        updateSelCount();
    }

    private void updateSelCount() {
        if (selCount != null) selCount.setText(selected.isEmpty() ? "Выберите значки" : "Выбрано: " + selected.size());
    }

    private void buildSelBar() {
        Context c = getContext();
        Ramp rp = Ramp.system(c);
        selBar = new LinearLayout(c);
        selBar.setOrientation(LinearLayout.VERTICAL);
        selBar.setBackground(Surface.panel(c, rp, Surface.MENU));
        Surface.lift(selBar);
        selBar.setPadding(dp(8), dp(12), dp(8), dp(4));
        selBar.setClickable(true);   // touches between its buttons must not reach the hidden dock
        selCount = new TextView(c);
        selCount.setTextColor(rp.t1);
        selCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        selCount.setPadding(dp(12), 0, dp(12), dp(4));
        selBar.addView(selCount);
        LinearLayout actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(selAction(rp, R.drawable.ui_plus, "В папку", this::selToFolder), weight());
        actions.addView(selAction(rp, R.drawable.ui_wallpaper, "На экран…", this::selToPage), weight());
        actions.addView(selAction(rp, R.drawable.ui_remove, "Убрать", this::selRemove), weight());
        actions.addView(selAction(rp, R.drawable.ui_back, "Готово", this::endSelect), weight());
        selBar.addView(actions);
        LayoutParams lp = new LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        lp.bottomMargin = insetB + dp(8);
        lp.leftMargin = lp.rightMargin = dp(12);
        addView(selBar, lp);
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, WRAP, 1f);
    }

    private TextView selAction(Ramp rp, int icon, String label, final Runnable run) {
        TextView t = new TextView(getContext());
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(rp.t1);
        t.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        Drawable ic = getContext().getDrawable(icon).mutate();
        ic.setTint(rp.t1);
        ic.setBounds(0, 0, dp(22), dp(22));
        t.setCompoundDrawables(null, ic, null, null);
        t.setCompoundDrawablePadding(dp(4));
        t.setPadding(0, dp(8), 0, dp(8));
        U.pressable(t);
        t.setOnClickListener(v -> run.run());
        return t;
    }

    private void selRemove() {
        if (selected.isEmpty()) return;
        if (store.homeOnly()) {
            toast("В режиме «Только главный экран» приложения нельзя убрать с экрана — только скрыть или удалить");
            return;
        }
        for (Item it : selected) removeItem(it);
        endSelect();
        commit();
    }

    /** All the selected apps (and the apps of selected folders) into one folder, where the first one was. */
    private void selToFolder() {
        if (selected.size() < 2) {
            toast("Выберите хотя бы два значка");
            return;
        }
        Item first = selected.iterator().next();
        Item f = first.type == Item.FOLDER ? first : new Item(Item.FOLDER);
        if (f != first) {
            f.id = store.nextId();
            f.page = first.page;
            f.x = first.x;
            f.y = first.y;
        }
        for (Item it : selected) {
            if (it == f) continue;
            if (it.type == Item.APP && !f.kids.contains(it.comp)) f.kids.add(it.comp);
            if (it.type == Item.FOLDER) for (String k : it.kids) if (!f.kids.contains(k)) f.kids.add(k);
            items.remove(it);
        }
        if (f != first) items.add(f);
        endSelect();
        commit();
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    private void selToPage() {
        if (selected.isEmpty()) return;
        String[] names = new String[Math.min(MAX_PAGES, pageCount + 1)];
        for (int i = 0; i < names.length; i++) names[i] = i < pageCount ? "Экран " + (i + 1) : "Новый экран";
        new OneDialog(L, "Перенести на")
                .choices(names, -1, w -> {
                    pageCount = Math.max(pageCount, w + 1);
                    int moved = 0;
                    for (Item it : selected) {
                        if (it.page == w) {
                            moved++;
                            continue;
                        }
                        int op = it.page, ox = it.x, oy = it.y;
                        it.page = -2;
                        if (placeAnywhere(it, w) && it.page == w) moved++;
                        else {
                            it.page = op;
                            it.x = ox;
                            it.y = oy;
                        }
                    }
                    if (moved < selected.size()) toast("На экране не хватило места для всех");
                    Item lead = selected.isEmpty() ? null : selected.iterator().next();
                    endSelect();
                    commit();
                    // the page as it is after the move: emptied screens before it close up
                    final int target = lead != null && items.contains(lead) && lead.page >= 0 ? lead.page : w;
                    pager.post(() -> pager.snapToPage(target, true));
                })
                .buttons("Отмена", null, null, false)
                .show();
    }

    /** An empty page at the end: a place to drop onto (drag) or to add a screen (edit mode). */
    private CellLayout appendPage() {
        if (row.getChildCount() >= MAX_PAGES) return null;
        CellLayout pg = new CellLayout(getContext(), cols, rows, dp(8), dp(4));
        pg.setCameraDistance(getResources().getDisplayMetrics().density * 8000);
        row.addView(pg, new LinearLayout.LayoutParams(pagerW, pagerH));
        if (editing) pg.setBackground(pageOutline());
        dots.set(row.getChildCount(), pager.position());
        return pg;
    }

    /** Is (x, y) on one of the edit-mode screen buttons? */
    private boolean onControl(float x, float y) {
        CellLayout pg = pageAt(pager.currentPage());
        if (pg == null) return false;
        for (int i = 0; i < pg.getChildCount(); i++) {
            View c = pg.getChildAt(i);
            if (CellLayout.control(c) && c instanceof ViewGroup && ((ViewGroup) c).getChildCount() > 0
                    && rectOf(((ViewGroup) c).getChildAt(0)).contains(x, y)) return true;
        }
        return false;
    }

    private boolean hasControls() {
        for (int p = 0; p < row.getChildCount(); p++) {
            ViewGroup g = (ViewGroup) row.getChildAt(p);
            for (int i = 0; i < g.getChildCount(); i++) if (CellLayout.control(g.getChildAt(i))) return true;
        }
        return false;
    }

    /** Edit mode: a trash button on every empty screen, a "+" screen at the end to add one. */
    private void addPageControls() {
        for (int p = 0; p < row.getChildCount(); p++) {
            CellLayout pg = (CellLayout) row.getChildAt(p);
            boolean empty = true;
            for (int i = 0; i < pg.getChildCount(); i++) if (!CellLayout.control(pg.getChildAt(i))) empty = false;
            if (empty && pageCount > 1) {
                final int page = p;
                pg.addView(pageButton(R.drawable.ui_trash, "Удалить экран", () -> removePage(page)),
                        new CellLayout.LP(0, 0, cols, rows));
            }
        }
        CellLayout add = appendPage();
        if (add != null) {
            add.addView(pageButton(R.drawable.ui_plus, "Добавить экран", this::addPage),
                    new CellLayout.LP(0, 0, cols, rows));
        }
    }

    private View pageButton(int icon, String label, final Runnable run) {
        FrameLayout box = new FrameLayout(getContext());
        box.setTag("ctl");
        View b = editButton(icon, label, run);
        box.addView(b, new FrameLayout.LayoutParams(dp(132), WRAP, Gravity.CENTER));
        return box;
    }

    private void addPage() {
        store.setExtraPages(store.extraPages() + 1);
        final int target = pageCount;   // the new screen is where the "+" page was
        bindAll();
        pager.post(() -> pager.snapToPage(target, true));
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    private void removePage(int page) {
        // only empty screens have the button: removing one is just one screen fewer at the end
        if (store.extraPages() > 0) store.setExtraPages(store.extraPages() - 1);
        final int stay = Math.max(0, Math.min(page, pageCount - 2));
        bindAll();
        pager.post(() -> pager.snapToPage(stay, true));
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    private GradientDrawable pageOutline() {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(28));
        g.setColor(0x14FFFFFF);
        g.setStroke(dp(1), 0x66FFFFFF);
        return g;
    }

    private void animateEdit(final boolean in) {
        if (editAnim != null) editAnim.cancel();
        editAnim = ValueAnimator.ofFloat(editAmt, in ? 1f : 0f);
        editAnim.setDuration(U.ms(260));
        editAnim.setInterpolator(Motion.EASE);
        editAnim.addUpdateListener(a -> {
            editAmt = (float) a.getAnimatedValue();
            perfState();
            applyContentScale();
            dock.setAlpha(1f - editAmt);
            dock.setVisibility(editAmt > 0.98f || store.dockStyle() == 2 ? INVISIBLE : VISIBLE);
            setBackgroundColor(U.alpha(0, Math.round(0x59 * editAmt)));
            if (editBar != null) {
                editBar.setAlpha(editAmt);
                editBar.setTranslationY((1f - editAmt) * dp(24));
            }
        });
        editAnim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (!in && editBar != null) editBar.setVisibility(GONE);
            }
        });
        editAnim.start();
    }

    private void buildEditBar() {
        Context c = getContext();
        editBar = new LinearLayout(c);
        editBar.setOrientation(LinearLayout.HORIZONTAL);
        editBar.setGravity(Gravity.CENTER);
        editBar.setVisibility(GONE);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        editBar.setPadding(dp(12), 0, dp(12), 0);
        editBar.addView(editButton(R.drawable.ui_brush, "Вид", () -> openLook(DeskPanel.STYLE)), bl);
        editBar.addView(editButton(R.drawable.ui_wallpaper, "Обои", () -> {
            exitEdit();
            showWallSheet();
        }), new LinearLayout.LayoutParams(bl));
        editBar.addView(editButton(R.drawable.ui_widgets, "Виджеты", () -> {
            exitEdit();
            L.pickWidget();
        }), new LinearLayout.LayoutParams(bl));
        editBar.addView(editButton(R.drawable.ui_settings, "Настройки", () -> {
            exitEdit();
            L.showSettings();
        }), new LinearLayout.LayoutParams(bl));
        LayoutParams lp = new LayoutParams(MATCH, dp(104), Gravity.BOTTOM);
        lp.bottomMargin = insetB + dp(16);
        addView(editBar, lp);
    }

    private View editButton(int icon, String label, final Runnable run) {
        Context c = getContext();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView circle = new ImageView(c);
        Drawable ic = c.getDrawable(icon).mutate();
        ic.setTint(0xFFFFFFFF);
        circle.setImageDrawable(ic);
        circle.setScaleType(ImageView.ScaleType.CENTER);
        circle.setBackground(new GlassBg(c, 0f, dp(28), 0f, false));
        col.addView(circle, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setShadowLayer(dp(2), 0, dp(1), 0x99000000);
        t.setPadding(0, dp(8), 0, 0);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setMaxLines(2);
        col.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        U.pressable(col);
        col.setOnClickListener(v -> run.run());
        col.setClickable(true);
        return col;
    }

    private void showGlassMenu(CharSequence title, List<GlassMenu.Row> rows, RectF anchor) {
        closeMenu();
        menu = new GlassMenu(getContext(), null, title, rows, null, anchor, getWidth(), getHeight(), insetT, insetB,
                this::closeMenu);
        addView(menu, new LayoutParams(MATCH, MATCH));
    }

    private Sheet sheet;

    void showWidgetSheet(List<AppWidgetProviderInfo> list, List<String> titles, WidgetSheet.Pick pick) {
        closeMenu();
        closeSheet();
        sheet = new WidgetSheet(getContext(), list, titles, insetB, getHeight() - insetT, pick, this::addBuiltin, cols,
                this::closeSheet);
        addView(sheet, new LayoutParams(MATCH, MATCH));
        sheet.show();
    }

    /** The launcher's own wallpapers; a tap asks where to put one. */
    void showWallSheet() {
        closeMenu();
        closeSheet();
        sheet = new WallSheet(getContext(), insetB, idx -> {
            closeSheet();
            new OneDialog(L, "Обои «" + Walls.NAMES[idx] + "»")
                    .choices(new String[]{"Главный экран", "Экран блокировки", "Оба экрана"}, -1,
                            where -> L.applyWall(idx, where))
                    .buttons("Отмена", null, null, false)
                    .show();
        }, L::pickWallpaper, L::pickLiveWallpaper, this::closeSheet);
        addView(sheet, new LayoutParams(MATCH, MATCH));
        sheet.show();
    }

    void closeSheet() {
        if (sheet == null) return;
        final Sheet s = sheet;
        sheet = null;
        s.hide(() -> removeView(s));
    }

    void closeMenu() {
        disarm();
        if (menu == null) return;
        final GlassMenu m = menu;
        menu = null;
        if (lift != null || menuAmt > 0f) {
            dropLift();
            animateMenuBlur(false);
        }
        m.hide(() -> removeView(m));
    }

    // ------------------------------------------------------------------ widget resize

    /** Frame with four handles around a widget: drag a handle to change its size. */
    private static final class ResizeFrame extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        ResizeFrame(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = U.dp(getContext(), 8);
            float w = getWidth();
            float h = getHeight();
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(U.dp(getContext(), 2));
            p.setColor(0xFFFFFFFF);
            c.drawRoundRect(r, r, w - r, h - r, r * 2, r * 2, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            float[] pts = {r, h / 2, w / 2, r, w - r, h / 2, w / 2, h - r};
            for (int i = 0; i < 8; i += 2) {
                p.setColor(0x66000000);
                c.drawCircle(pts[i], pts[i + 1], r, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(pts[i], pts[i + 1], r * 0.8f, p);
            }
        }
    }

    void startResize(Item it) {
        endResize();
        if (pageAt(it.page) == null) return;
        resizing = it;
        frame = new ResizeFrame(getContext());
        addView(frame, new LayoutParams(1, 1));
        layoutFrame();
    }

    void endResize() {
        if (resizing == null) return;
        boolean folder = resizing.type == Item.FOLDER;
        removeView(frame);
        frame = null;
        resizing = null;
        handle = -1;
        if (folder) commit();   // a folder pulled down to one cell becomes a small folder again
        else store.save(items);
    }

    /** The item being resized still exists on a page that still exists (a rebuild may have dropped it). */
    private boolean resizeValid() {
        return resizing != null && items.contains(resizing) && pageAt(resizing.page) != null;
    }

    private RectF cellRect(Item it) {
        CellLayout cl = pageAt(it.page);
        if (cl == null) return new RectF();
        RectF pr = rectOf(cl);
        float cw = cl.cellW();
        float ch = cl.cellH();
        float l = pr.left + cl.padH + it.x * cw;
        float t = pr.top + cl.padV + it.y * ch;
        return new RectF(l, t, l + it.w * cw, t + it.h * ch);
    }

    private void layoutFrame() {
        if (!resizeValid()) {
            post(this::endResize);
            return;
        }
        RectF r = cellRect(resizing);
        frame.setLayoutParams(new LayoutParams(Math.round(r.width()), Math.round(r.height())));
        frame.setTranslationX(r.left);
        frame.setTranslationY(r.top);
    }

    private int handleAt(float x, float y) {
        if (!resizeValid()) {
            post(this::endResize);
            return -1;
        }
        RectF r = cellRect(resizing);
        float[] pts = {r.left, r.centerY(), r.centerX(), r.top, r.right, r.centerY(), r.centerX(), r.bottom};
        float reach = dp(32);
        for (int i = 0; i < 4; i++) {
            if (Math.hypot(x - pts[i * 2], y - pts[i * 2 + 1]) < reach) return i;
        }
        return -1;
    }

    private void onResizeTouch(MotionEvent e) {
        Item it = resizing;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            handle = -1;
            store.save(items);
            return;
        }
        if (a != MotionEvent.ACTION_MOVE) return;
        if (!resizeValid()) {
            post(this::endResize);
            return;
        }
        CellLayout cl = pageAt(it.page);
        RectF pr = rectOf(cl);
        int gx = Math.round((e.getX() - pr.left - cl.padH) / cl.cellW());
        int gy = Math.round((e.getY() - pr.top - cl.padV) / cl.cellH());
        int nx = it.x, ny = it.y, nw = it.w, nh = it.h;
        switch (handle) {
            case 0: nx = U.clamp(gx, 0, it.x + it.w - 1); nw = it.x + it.w - nx; break;
            case 1: ny = U.clamp(gy, 0, it.y + it.h - 1); nh = it.y + it.h - ny; break;
            case 2: nw = U.clamp(gx, it.x + 1, cols) - it.x; break;
            default: nh = U.clamp(gy, it.y + 1, rows) - it.y; break;
        }
        if ((nx != it.x || ny != it.y || nw != it.w || nh != it.h) && free(it.page, nx, ny, nw, nh, it)) {
            it.x = nx;
            it.y = ny;
            it.w = nw;
            it.h = nh;
            View v = viewFor(it);
            if (v != null) {
                if (v instanceof BigFolder) ((BigFolder) v).setCells(nw, nh, iconPx, store.labels());
                v.setLayoutParams(new CellLayout.LP(nx, ny, nw, nh));
            }
            layoutFrame();
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    // ------------------------------------------------------------------ navigation

    /** Back: close whatever is open, otherwise go to the first page. */
    void onBack() {
        if (dragging) return;
        if (look != null) {
            closeLook(true);
        } else if (selecting) {
            endSelect();
        } else if (menu != null) {
            closeMenu();
        } else if (editing) {
            exitEdit();
        } else if (sheet != null) {
            closeSheet();
        } else if (resizing != null) {
            endResize();
        } else if (folder != null) {
            closeFolder();
        } else if (drawerP > 0f) {
            animateDrawer(false);
        } else {
            pager.snapToPage(0, true);
        }
    }

    /** Home button pressed while the launcher is in front. */
    void goHome() {
        if (dragging) return;
        boolean wasOpen = folder != null || drawerP > 0f || menu != null || resizing != null || sheet != null || editing
                || selecting || look != null;
        closeLook(true);
        closeMenu();
        if (selecting) endSelect();   // "Домой" leaves picking several icons too
        exitEdit();
        closeSheet();
        endResize();
        closeFolder();
        if (drawerP > 0f) animateDrawer(false);
        if (!wasOpen) pager.snapToPage(0, true);
    }
}
