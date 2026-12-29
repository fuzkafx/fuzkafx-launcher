package com.fuzkafx.launcher;

import android.app.Activity;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Pictures of the home screen in looks that are not set (the themes), and of one icon in every style
 * and shape. They are the home screen's own views over the same wallpaper: what the picture shows is
 * what one gets. The views are put together on the main thread, a few milliseconds at a time (work();
 * the look is one for the whole process and is changed for that moment), and what they draw is painted
 * by the graphics chip on a thread of its own.
 */
final class Mini {
    /** The screen the pictures are of: its size and the bars at its edges. */
    static final class Screen {
        final int w, h, l, t, r, b;

        Screen(int w, int h, int l, int t, int r, int b) {
            this.w = w;
            this.h = h;
            this.l = l;
            this.t = t;
            this.r = r;
            this.b = b;
        }
    }

    /** The home screen as it was last laid out, upright. */
    static Screen seen;

    static Screen screen(Activity a) {
        if (seen != null) return seen;
        WindowMetrics m = a.getWindowManager().getMaximumWindowMetrics();
        android.graphics.Insets i = m.getWindowInsets().getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        Rect s = m.getBounds();
        if (s.isEmpty()) {
            android.util.DisplayMetrics d = a.getResources().getDisplayMetrics();
            s = new Rect(0, 0, d.widthPixels, d.heightPixels);
        }
        return new Screen(Math.min(s.width(), s.height()), Math.max(s.width(), s.height()), 0, Math.max(i.top, i.left), 0, i.bottom);
    }

    /** What is behind the icons in a picture. */
    static final class Wall {
        final Bitmap sharp, frost;
        final WallpaperColors colors;
        /** Dark words read well on it. */
        final boolean light;

        Wall(Bitmap sharp, Bitmap frost, WallpaperColors colors, boolean light) {
            this.sharp = sharp;
            this.frost = frost;
            this.colors = colors;
            this.light = light;
        }

        /** The wallpaper that is set: the launcher's copy of it, or only its colours. */
        static Wall now(Context c) {
            WallpaperColors wc = null;
            try {
                wc = WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            } catch (RuntimeException ignored) {
            }
            WallLayer live = WallLayer.current;
            boolean there = live != null && live.sharp() != null && live.frost() != null;
            return new Wall(there ? live.sharp() : null, there ? live.frost() : null, wc,
                    Look.darkText(wc) || WallLayer.ownIsLight(c));
        }

        /** One of the launcher's drawn wallpapers (Walls). Not for the main thread. */
        static Wall drawn(int index, int w, int h) {
            Bitmap b = Walls.render(index, w, h, false);
            WallpaperColors wc = WallpaperColors.fromBitmap(b);
            return new Wall(b, WallLayer.blurred(b, 6, 2), wc, Look.darkText(wc) || WallLayer.isLight(b));
        }

        private float[] lively;

        /**
         * The liveliest spot of the wallpaper on this screen, as a share of its width and height: where
         * the colours differ most within an icon's size. Glass shows there what it does.
         */
        float[] lively() {
            if (lively != null || frost == null) return lively != null ? lively : new float[]{0.4f, 0.35f};
            int w = frost.getWidth(), h = frost.getHeight(), n = Math.max(4, w / 5), step = Math.max(1, n / 6);
            int[] px = new int[w * h];
            frost.getPixels(px, 0, w, 0, 0, w, h);
            float best = -1f;
            lively = new float[]{0.4f, 0.35f};
            for (int y = h / 10; y + n < h * 3 / 4; y += n / 2) {
                for (int x = w / 8; x + n < w * 7 / 8; x += n / 2) {
                    float sum = 0f, square = 0f;
                    int k = 0;
                    for (int j = 0; j < n; j += step) for (int i = 0; i < n; i += step) {
                        float v = Look.luminance(px[(y + j) * w + x + i]);
                        sum += v;
                        square += v * v;
                        k++;
                    }
                    float spread = square / k - sum / k * (sum / k);
                    if (spread <= best) continue;
                    best = spread;
                    lively[0] = (x + n / 2f) / w;
                    lively[1] = (y + n / 2f) / h;
                }
            }
            return lively;
        }

        /** Colours for a page without the picture: from light to dark across it. */
        int[] tones(Context c) {
            if (colors == null) {
                return new int[]{c.getColor(android.R.color.system_accent1_300), c.getColor(android.R.color.system_accent2_700),
                        c.getColor(android.R.color.system_neutral1_900)};
            }
            int a = colors.getPrimaryColor().toArgb();
            int b = colors.getSecondaryColor() != null ? colors.getSecondaryColor().toArgb() : a;
            return new int[]{a, b, colors.getTertiaryColor() != null ? colors.getTertiaryColor().toArgb() : b};
        }
    }

    private final Context c;
    private final Apps apps;
    private final Screen scr;
    private final List<Item> items;
    /** Other apps' widgets as they look right now. */
    private final Map<Integer, Bitmap> widgets = new HashMap<>();

    /** apps: a list with icons of its own (Apps.like), never the launcher's. */
    Mini(Context c, Apps apps, Screen scr) {
        this.c = c;
        this.apps = apps;
        this.scr = scr;
        items = new Store(c).load();
    }

    // ---------------------------------------------------------------- the whole screen

    /** The first screen with the dock in the look `sets` makes of the present one, px wide. */
    void desk(Map<String, Object> sets, Wall wall, boolean ownPalette, int px, Consumer<Bitmap> to) {
        final Job j = new Job(sets, wall, ownPalette, px, Math.round(px * scr.h / (float) scr.w), px / (float) scr.w, to);
        final CellLayout[] on = new CellLayout[2];
        final DeskSize[] z = new DeskSize[1];
        j.parts.add((s, root) -> {
            root.addView(new Back(c, wall, scr, pages(s) > 1 ? -0.5f : 0f, 0, 0), new FrameLayout.LayoutParams(scr.w, scr.h));
            z[0] = new DeskSize(c, s, s.cols(), s.rows(), s.dockCols(), scr.w - scr.l - scr.r, scr.h - scr.t - scr.b);
            on[0] = new CellLayout(c, s.cols(), s.rows(), z[0].padH, z[0].padV);
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(z[0].pageW, z[0].pageH);
            pl.leftMargin = scr.l;
            pl.topMargin = scr.t + z[0].top;
            root.addView(on[0], pl);
            on[1] = new CellLayout(c, s.dockCols(), 1, U.dp(c, 8), U.dp(c, 8));
            if (s.dockStyle() == 0) on[1].setBackground(GlassBg.plate(c, U.dp(c, s.dockRadius()), s.dockGlass() / 40f));
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(z[0].dockW, z[0].dockH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            dl.bottomMargin = scr.b + z[0].dockGap;
            if (s.dockStyle() != 2) root.addView(on[1], dl);
            PageDots dots = new PageDots(c);
            dots.setStyle(s.pageIndicator());
            dots.set(pages(s), 0f);
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, z[0].dotsH, Gravity.BOTTOM);
            tl.bottomMargin = scr.b + z[0].dotsGap;
            root.addView(dots, tl);
        });
        for (Item it : items) {
            boolean inDock = it.page == Item.DOCK;
            if (!inDock && it.page != 0) continue;
            j.parts.add((s, root) -> {
                CellLayout to1 = on[inDock ? 1 : 0];
                if (inDock ? it.x >= to1.cols : it.x + it.w > to1.cols || it.y + it.h > to1.rows) return;
                View v = view(it, s, inDock ? z[0].dockIcon : z[0].icon, inDock ? s.dockLabels() : s.labels());
                if (v != null) to1.addView(v, inDock ? new CellLayout.LP(it.x, 0, 1, 1) : new CellLayout.LP(it.x, it.y, it.w, it.h));
            });
        }
        jobs.add(j);
    }

    private int pages(Store s) {
        int last = 0;
        for (Item it : items) last = Math.max(last, it.page);
        return last + 1 + s.extraPages();
    }

    private View view(Item it, Store s, int px, boolean label) {
        switch (it.type) {
            case Item.APP: {
                Apps.Entry e = apps.get(it.comp);
                return e == null ? null : U.iconView(c, apps.icon(e), e.label, px, label);
            }
            case Item.FOLDER: {
                if (it.w == 1 && it.h == 1) return folderTile(c, it, apps, px, label);
                BigFolder f = new BigFolder(c, it, apps, Look.bigLabel && label, new BigFolder.Host() {
                    @Override public void launch(Apps.Entry e, View from) {}
                    @Override public void open(Item folder, View from) {}
                });
                f.setCells(it.w, it.h, px, label);
                return f;
            }
            case Item.BUILTIN: {
                if (BuiltinView.STACK.equals(it.comp)) {
                    StackView v = new StackView(c, it, it.color == 0, x -> {});
                    for (BuiltinView b : v.pages) b.still();
                    return v;
                }
                BuiltinView v = new BuiltinView(c, it.comp, it.color == 0, true);
                v.setOpts(it.opts);
                v.still();
                return v;
            }
            case Item.WIDGET: {
                if (!widgets.containsKey(it.widgetId)) widgets.put(it.widgetId, HomeRoot.widgetPicture(it.widgetId));
                Bitmap b = widgets.get(it.widgetId);
                ImageView v = new ImageView(c);
                if (b != null) v.setImageBitmap(b);
                else v.setBackground(new GlassBg(c, 0f, U.dp(c, 28), 0f, false));   // the launcher is not running: its place
                // its glass is made here anew, over the wallpaper of this picture
                if (b != null && HomeRoot.widgetOnGlass(it.widgetId)) v.setBackground(new GlassBg(c, 0f, U.dp(c, WidgetBox.RADIUS), 0f, false));
                v.setScaleType(ImageView.ScaleType.FIT_XY);
                return v;
            }
            default:
                return null;
        }
    }

    /** A folder of one cell, as on the pages and in the dock. Null when none of its apps is left. */
    static TextView folderTile(Context c, Item it, Apps apps, int px, boolean label) {
        Drawable d = folderIcon(c, it, apps);
        return d == null ? null : U.iconView(c, d, it.title, px, label);
    }

    /** Its picture alone. */
    static Drawable folderIcon(Context c, Item it, Apps apps) {
        List<Drawable> minis = new ArrayList<>();
        List<String> pkgs = new ArrayList<>();
        for (String k : it.kids) {
            Apps.Entry e = apps.get(k);
            if (e == null) continue;
            minis.add(apps.mini(e));
            pkgs.add(e.pkgKey);
        }
        return minis.isEmpty() ? null : new FolderIcon(c, minis, pkgs, it.color, it.shape);
    }

    // ---------------------------------------------------------------- one icon

    /** What the i-th tile of a choice sets. */
    interface Sets {
        Map<String, Object> of(int i);
    }

    /** Tiles that show the real thing in each of the looks to choose from; the pictures are drawn one at a time. */
    static final class Tiles {
        static final int ICON = 0, FOLDER = 1, CLOCK = 2;
        private final List<Kit.Tile> tiles;
        private final Sets sets;
        private final int what;
        private int done;

        Tiles(List<Kit.Tile> tiles, Sets sets, int what) {
            this.tiles = tiles;
            this.sets = sets;
            this.what = what;
        }

        private int other = -1;
        private BooleanSupplier otherNow;
        private Runnable otherPic;

        /** One of the tiles shows something else as long as this is so. */
        Tiles except(int i, BooleanSupplier now, Runnable draw) {
            other = i;
            otherNow = now;
            otherPic = draw;
            return this;
        }

        /** The look has changed: every picture is drawn anew. */
        void again() { done = 0; }

        /** Draws the next picture; false when all of them are there. */
        boolean next(Mini m, Wall w) {
            if (done >= tiles.size()) return false;
            if (done == other && otherNow.getAsBoolean()) {
                done++;
                otherPic.run();
                return true;
            }
            Kit.Pic to = tiles.get(done).pic;
            Map<String, Object> s = sets.of(done++);
            if (what == ICON) m.icon(s, w, m.sample(), to.size(), to::show);
            else if (what == FOLDER) m.folder(s, w, to.size(), to::show);
            else m.clock(s, w, to.size(), to::show);
            return true;
        }
    }

    /**
     * The tiles of the icon styles. An icon pack takes a while to read: until it is the style that is on,
     * its own icon stands for it, and a shop where there is none.
     */
    static Tiles styles(final Kit k, final Store store, final List<Kit.Tile> tiles) {
        return new Tiles(tiles, Styles::style, Tiles.ICON).except(Styles.PACK, () -> store.iconStyle() != 4, () -> {
            Map<String, String> there = IconPacks.installed(k.c);
            String pkg = there.containsKey(store.iconPack()) ? store.iconPack() : there.isEmpty() ? null : there.keySet().iterator().next();
            Kit.Pic to = tiles.get(Styles.PACK).pic;
            Drawable d = null;
            try {
                if (pkg != null) d = k.c.getPackageManager().getApplicationIcon(pkg);
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {   // removed this very moment
            }
            to.show(new InsetDrawable(d != null ? d : k.icon(R.drawable.ui_store, k.rp.t1, 24), Math.round(to.size() * (d != null ? 0.14f : 0.25f))));
        });
    }

    private Apps.Entry shown;

    /** The app the styles are shown on: one with a logo, best of all from the first screen. */
    Apps.Entry sample() {
        if (shown == null || apps.get(shown.key) != shown) shown = pick();
        return shown;
    }

    private Apps.Entry pick() {
        List<Apps.Entry> some = new ArrayList<>();
        for (Item it : items) if (it.type == Item.APP && it.page <= 0 && apps.get(it.comp) != null) some.add(apps.get(it.comp));
        some.addAll(apps.visible());
        for (Apps.Entry e : some) if (apps.hasLogo(e) && !e.second) return e;
        return some.isEmpty() ? null : some.get(0);
    }

    /** The icon of an app with a bit of the wallpaper around it, a square of px. */
    void icon(Map<String, Object> sets, Wall wall, Apps.Entry e, int px, Consumer<Bitmap> to) {
        if (e != null) tile(sets, wall, px, U.dp(c, 56), 0.76f, to, () -> U.iconView(c, apps.icon(e), "", U.dp(c, 56), false));
    }

    /** A folder's tile. */
    void folder(Map<String, Object> sets, Wall wall, int px, Consumer<Bitmap> to) {
        Item f = new Item(Item.FOLDER);
        for (Apps.Entry e : apps.visible()) if (f.kids.size() < 9 && apps.hasLogo(e)) f.kids.add(e.key);
        for (Apps.Entry e : apps.visible()) if (f.kids.size() < 9 && !f.kids.contains(e.key)) f.kids.add(e.key);
        if (!f.kids.isEmpty()) tile(sets, wall, px, U.dp(c, 60), 0.8f, to, () -> folderTile(c, f, apps, U.dp(c, 60), false));
    }

    /** The clock widget. */
    void clock(Map<String, Object> sets, Wall wall, int px, Consumer<Bitmap> to) {
        tile(sets, wall, px, U.dp(c, 130), 0.9f, to, () -> {
            FrameLayout box = new FrameLayout(c);
            int in = U.dp(c, 7);
            box.setPadding(in, in, in, in);
            box.addView(new BuiltinView(c, BuiltinView.CLOCK, true, true));
            return box;
        });
    }

    /** What `thing` makes, `size` px large on the home screen and `part` of the picture's width. */
    private void tile(Map<String, Object> sets, Wall wall, int px, int size, float part, Consumer<Bitmap> to, Supplier<View> thing) {
        final int side = Math.round(size / part);
        final Job j = new Job(sets, wall, false, px, px, px / (float) side, to);
        j.parts.add((s, root) -> {
            float[] at = wall.lively();
            root.addView(new Back(c, wall, scr, pages(s) > 1 ? -0.5f : 0f, side / 2f - at[0] * scr.w, side / 2f - at[1] * scr.h),
                    new FrameLayout.LayoutParams(side, side));
            root.addView(thing.get(), new FrameLayout.LayoutParams(side, side));
        });
        jobs.add(j);
    }

    // ---------------------------------------------------------------- drawing

    private interface Part {
        void add(Store s, FrameLayout root);
    }

    /** A picture that was asked for: what its scene is put together from, one after another. */
    private final class Job {
        final Store s;
        final Wall wall;
        final int w, h;
        final float scale;
        final Consumer<Bitmap> to;
        final ArrayDeque<Part> parts = new ArrayDeque<>();
        final FrameLayout root = new FrameLayout(c);

        Job(Map<String, Object> sets, Wall wall, boolean ownPalette, int w, int h, float scale, Consumer<Bitmap> to) {
            this.wall = wall;
            this.w = w;
            this.h = h;
            this.scale = scale;
            this.to = to;
            Map<String, Object> all = new HashMap<>(sets == null ? Collections.emptyMap() : sets);
            s = new Store(c, all);
            if (ownPalette && s.colorSource() == 0 && wall.colors != null) {
                // the palette is the wallpaper's, and this wallpaper is not the one that is set
                all.put("colorSource", 1);
                all.put("seedColor", wall.colors.getPrimaryColor().toArgb());
            }
        }
    }

    private static final ExecutorService PAINTER = Executors.newSingleThreadExecutor(r -> new Thread(r, "pictures"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();

    /** The pictures asked for and not begun or half done are not wanted any more. */
    void forget() { jobs.clear(); }

    /** Goes on with the pictures asked for until this time (uptime) has come; false: there was nothing to do. */
    boolean work(long until) {
        final Job j = jobs.peek();
        if (j == null) return false;
        float lx = Look.lightX, ly = Look.lightY;
        boolean dark = Look.dark();
        View list = GlassBg.slidingList, home = GlassBg.slidingHome;
        try {
            Look.lightX = Look.lightY = 0f;
            GlassBg.slidingList = GlassBg.slidingHome = null;
            Look.update(c, j.s, j.wall.light);
            apps.recolor();
            while (!j.parts.isEmpty()) {
                j.parts.poll().add(j.s, j.root);
                if (SystemClock.uptimeMillis() >= until) return true;
            }
            jobs.remove();
            final Picture p = record(j);
            PAINTER.execute(() -> {
                final Bitmap b = paint(p);
                if (b != null) MAIN.post(() -> j.to.accept(b));
            });
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("fuzkafx", "picture: " + e);
            jobs.remove(j);
        } finally {
            GlassBg.studio = null;
            GlassBg.slidingList = list;
            GlassBg.slidingHome = home;
            Look.update(c, new Store(c), dark);
            Look.lightX = lx;
            Look.lightY = ly;
            apps.recolor();
        }
        return true;
    }

    private static Picture record(Job j) {
        int W = Math.round(j.w / j.scale), H = Math.round(j.h / j.scale);
        j.root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        j.root.layout(0, 0, W, H);
        words(j.root);
        Picture p = new Picture();
        Canvas cv = p.beginRecording(j.w, j.h);
        cv.scale(j.scale, j.scale);
        GlassBg.studio = j.wall.sharp == null ? null : (GlassBg.Backdrop) j.root.getChildAt(0);
        j.root.draw(cv);
        p.endRecording();
        return p;
    }

    private static Bitmap paint(Picture p) {
        try {
            Bitmap b = Bitmap.createBitmap(p);   // by the graphics chip
            if (b != null) return b;
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w("fuzkafx", "picture: " + e);
        }
        try {
            return Bitmap.createBitmap(p, p.getWidth(), p.getHeight(), Bitmap.Config.ARGB_8888);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    /** One line of text centres itself right before a window draws it: these views never see a window. */
    private static void words(View v) {
        if (v instanceof TextView) ((TextView) v).onPreDraw();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) words(((ViewGroup) v).getChildAt(i));
    }

    /** The wallpaper the way the home screen places it, moved by (dx, dy). */
    private static final class Back extends View implements GlassBg.Backdrop {
        private final Wall wall;
        private final Matrix m = new Matrix(), fm = new Matrix();
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

        Back(Context c, Wall wall, Screen scr, float page, float dx, float dy) {
            super(c);
            this.wall = wall;
            if (wall.sharp == null) {
                p.setShader(new LinearGradient(dx, dy, dx + scr.w, dy + scr.h, wall.tones(c), null, Shader.TileMode.CLAMP));
                return;
            }
            float[] at = new float[4];
            WallLayer.spot(wall.sharp.getWidth(), wall.sharp.getHeight(), scr.w, scr.h, page, 0f, 0f, 0f, at);
            m.setScale(at[2] / wall.sharp.getWidth(), at[3] / wall.sharp.getHeight());
            m.postTranslate(at[0] + dx, at[1] + dy);
            fm.setScale(at[2] / wall.frost.getWidth(), at[3] / wall.frost.getHeight());
            fm.postTranslate(at[0] + dx, at[1] + dy);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (wall.sharp == null) c.drawPaint(p);
            else c.drawBitmap(wall.sharp, m, p);
            if ((shade() >>> 24) != 0) c.drawColor(shade());
        }

        @Override public Bitmap frostBitmap() { return wall.frost; }
        @Override public Matrix frostMatrix() { return fm; }
        @Override public Bitmap sharpBitmap() { return wall.sharp; }
        @Override public Matrix sharpMatrix() { return m; }
        @Override public View view() { return this; }
        @Override public int shade() { return WallLayer.homeShade(); }
    }
}
