package com.fuzkafx.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * The icon menu must never cover the icon it belongs to (wherever the icon is, however long the
 * menu), and pictures of the menu and of an open folder's glass over a wallpaper.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PanelTest {
    private static List<GlassMenu.Row> rows(int n) {
        List<GlassMenu.Row> r = new ArrayList<>();
        for (int i = 0; i < n; i++) r.add(new GlassMenu.Row(R.drawable.ui_info, "Строка " + i, () -> {}));
        return r;
    }

    private static List<GlassMenu.Row> actions() {
        List<GlassMenu.Row> a = new ArrayList<>();
        a.add(new GlassMenu.Row(R.drawable.ui_info, "Сведения", () -> {}));
        a.add(new GlassMenu.Row(R.drawable.ui_hide, "Скрыть", () -> {}));
        a.add(GlassMenu.Row.danger(R.drawable.ui_trash, "Удалить", () -> {}));
        return a;
    }

    @Test
    public void menuNeverCoversItsIcon() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        int W = 1080, H = 2340, insetT = 120, insetB = 60, icon = 170;
        int checked = 0;
        for (int n = 0; n <= 9; n += 3) {
            for (int y = insetT + 40; y < H - insetB - icon - 40; y += 160) {
                RectF anchor = new RectF(400, y, 400 + icon, y + icon);
                GlassMenu m = new GlassMenu(a, null, "Instagram", rows(n), actions(), anchor, W, H, insetT, insetB, () -> {});
                RectF panel = new RectF(0, m.placedTop, W, m.placedTop + m.placedH);
                Assert.assertFalse("menu with " + n + " rows covers the icon at y=" + y + ": menu " + panel.top + ".."
                        + panel.bottom, RectF.intersects(panel, anchor));
                Assert.assertTrue("menu goes off screen at y=" + y, panel.top >= insetT && panel.bottom <= H - insetB);
                checked++;
            }
        }
        System.out.println("menu placements checked: " + checked);
    }

    private static Bitmap wallpaper(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF2B2B30);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeWidth(18f);
        p.setColor(0xFF111114);
        for (int i = 0; i < 9; i++) c.drawLine(-200 + i * 160, h, 300 + i * 190, 0, p);
        p.setColor(0xFFC9B8C4);
        for (int i = 0; i < 60; i++) c.drawCircle((i * 137) % w, (i * 331) % h, 30, p);
        return b;
    }

    @Test
    public void pictures() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Store store = new Store(a);
        Look.update(a, store);
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        int W = root.getWidth(), H = root.getHeight();
        WallLayer wall = new WallLayer(a);
        Bitmap wp = wallpaper(W, H);
        Field f = WallLayer.class.getDeclaredField("sharp");
        f.setAccessible(true);
        f.set(wall, wp);
        wall.frost = WallLayer.blurred(wp, 6, 2);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        Ramp rp = Ramp.system(a);
        View folder = new View(a);
        GlassPanel g = new GlassPanel(a, rp, Surface.FOLDER, 0);
        g.clear = true;
        folder.setBackground(g);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(W - 140, H / 2);
        fl.leftMargin = 70;
        fl.topMargin = 140;
        root.addView(folder, fl);
        RectF anchor = new RectF(W / 2f - 85, H * 0.72f, W / 2f + 85, H * 0.72f + 170);
        GlassMenu m = new GlassMenu(a, null, "WhatsApp", rows(6), actions(), anchor, W, H, 100, 50, () -> {});
        root.addView(m, new FrameLayout.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        m.getChildAt(0).animate().cancel();
        m.getChildAt(0).setAlpha(1f);
        m.getChildAt(0).setScaleX(1f);
        m.getChildAt(0).setScaleY(1f);
        m.getChildAt(0).setTranslationY(0f);
        ShadowLooper.idleMainLooper();
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(out));
        Paint p = new Paint();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(0xFFFF4040);
        new Canvas(out).drawRect(anchor, p);   // where the held icon is
        File dir = new File(System.getProperty("shots", "build/shots"));
        dir.mkdirs();
        Bitmap small = Bitmap.createScaledBitmap(out, W / 2, H / 2, true);
        try (FileOutputStream fo = new FileOutputStream(new File(dir, "panels.png"))) {
            small.compress(Bitmap.CompressFormat.PNG, 100, fo);
        }
        Golden.check("panels", small);
    }

    /**
     * The glass of a panel that is moved and scaled (a folder growing out of its tile, a dialog
     * sliding in) must show the wallpaper that is right behind each point of it.
     */
    @Test
    public void glassShowsWhatIsBehindAMovingPanel() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Look.update(a, new Store(a));
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        int W = root.getWidth(), H = root.getHeight();
        Bitmap wp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas wc = new Canvas(wp);
        Paint p = new Paint();
        p.setColor(0xFFE02020);
        wc.drawRect(0, 0, W / 2f, H, p);
        p.setColor(0xFF2040E0);
        wc.drawRect(W / 2f, 0, W, H, p);
        WallLayer wall = new WallLayer(a);
        Field f = WallLayer.class.getDeclaredField("sharp");
        f.setAccessible(true);
        f.set(wall, wp);
        wall.frost = WallLayer.blurred(wp, 6, 2);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        View panel = new View(a);
        GlassPanel g = new GlassPanel(a, Ramp.system(a), 24, 0);
        g.clear = true;
        panel.setBackground(g);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(W / 2, H / 2);
        lp.leftMargin = 0;
        lp.topMargin = H / 4;
        root.addView(panel, lp);
        ShadowLooper.idleMainLooper();
        // moved right by a third of the screen and shrunk, as in the middle of an animation
        panel.setPivotX(0);
        panel.setPivotY(0);
        panel.setTranslationX(W / 3f);
        panel.setScaleX(0.8f);
        panel.setScaleY(0.8f);
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(out));
        int y = H / 4 + (int) (H / 2 * 0.8f * 0.75f);
        int left = out.getPixel(W / 2 - W / 12, y), right = out.getPixel(W / 2 + W / 12, y);
        System.out.println(String.format("panel glass left of the edge #%08X, right #%08X", left, right));
        Assert.assertTrue("left of the edge the glass must show red", ((left >> 16) & 0xFF) > (left & 0xFF));
        Assert.assertTrue("right of the edge the glass must show blue", (right & 0xFF) > ((right >> 16) & 0xFF));
    }

    /**
     * Behind a folder the wallpaper is blurred as a whole by a render effect, like the icons: it
     * must then draw the picture itself, not fade it into a copy (which left it unevenly blurred),
     * and never draw nothing (the system wallpaper would show through).
     */
    @Test
    public void wallpaperUnderAFolderIsThePictureItself() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Look.update(a, new Store(a));
        Look.blur = 1f;
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        int W = root.getWidth(), H = root.getHeight();
        Bitmap wp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas wc = new Canvas(wp);
        Paint p = new Paint();
        for (int y = 0; y < H; y += 60) for (int x = 0; x < W; x += 60) {
            p.setColor(((x + y) / 60) % 2 == 0 ? 0xFF000000 : 0xFFFFFFFF);
            wc.drawRect(x, y, x + 60, y + 60, p);
        }
        WallLayer wall = new WallLayer(a);
        Field f = WallLayer.class.getDeclaredField("sharp");
        f.setAccessible(true);
        f.set(wall, wp);
        Field sf = WallLayer.class.getDeclaredField("soft");
        sf.setAccessible(true);
        sf.set(wall, WallLayer.blurred(wp, 6, 3));
        wall.frost = WallLayer.blurred(wp, 6, 2);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        wall.setBlur(1f);
        wall.setViewBlur(true);
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        out.eraseColor(0xFF00FF00);   // what would show through if nothing were drawn
        wall.draw(new Canvas(out));
        int contrast = 0;
        for (int x = 0; x < W; x += 7) {
            int c = out.getPixel(x, H / 2);
            Assert.assertTrue("wallpaper not drawn (green shows through) at x=" + x, ((c >> 8) & 0xFF) < 250
                    || ((c >> 16) & 0xFF) > 5);
            int lum = (c >> 8) & 0xFF;
            if (lum < 40 || lum > 215) contrast++;
        }
        System.out.println("sharp pixels across the middle: " + contrast);
        Assert.assertTrue("the picture under the render effect must be the sharp one", contrast > W / 7 / 2);
    }
}
