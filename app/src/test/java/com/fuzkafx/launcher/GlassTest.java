package com.fuzkafx.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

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

/**
 * Not a pass/fail test: draws the real glass code (icons on pages over a wallpaper with curved
 * colour bands) into pictures, so one can see whether a tile shows what is behind it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassTest {
    private static Bitmap wallpaper(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF0B1A33);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] cols = {0xFF137A5C, 0xFF1F6C9C, 0xFF4B4BA8, 0xFF0A0F2A};
        for (int i = 0; i < 4; i++) {
            Path path = new Path();
            float y0 = h * (0.2f + 0.17f * i);
            path.moveTo(0, y0);
            for (int x = 0; x <= w; x += 8) {
                path.lineTo(x, y0 + (float) Math.sin(x / (float) w * 6.28f * 1.3f + i * 1.7f) * h * 0.07f);
            }
            path.lineTo(w, h);
            path.lineTo(0, h);
            path.close();
            p.setColor(cols[i]);
            c.drawPath(path, p);
        }
        // thin lines, like branches: they show how the glass bends what is behind it
        p.setColor(0x99FFFFFF);
        p.setStrokeWidth(3f);
        for (int x = -h; x < w; x += 90) c.drawLine(x, 0, x + h * 0.5f, h, p);
        return b;
    }

    private static void set(Object o, String f, Object v) throws Exception {
        Field fl = o.getClass().getDeclaredField(f);
        fl.setAccessible(true);
        fl.set(o, v);
    }

    @Test
    public void render() throws Exception {
        shot("lens", 0, 0f, false);
        shot("lens_tilt", 0, 0.7f, false);
        shot("frosted_labels", 1, 0f, true);
        shot("clear_flat", 2, 0f, false);
        shot("clear", 2, 0.8f, false);
        selection();
    }

    /** Selection marks and a 2 x 2 large folder lined up with the icons around it. */
    private void selection() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Store store = new Store(a);
        Look.update(a, store);
        Look.glassMode = 2;
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        int W = root.getWidth(), H = root.getHeight();
        WallLayer wall = new WallLayer(a);
        Bitmap wp = wallpaper(W, H);
        set(wall, "sharp", wp);
        wall.frost = WallLayer.blurred(wp, 6, 2);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        CellLayout cl = new CellLayout(a, 5, 6, 24, 12);
        int iconPx = 156;
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 5; x++) {
                if (x >= 1 && x <= 2 && y >= 2 && y <= 3) continue;
                GlassBg g = new GlassBg(a, 0.3f, 0f, 0.02f, true);
                g.shaped = true;
                TextView t = U.iconView(a, g, "app", iconPx, false);
                CheckMark m = new CheckMark(t);
                m.on = (x + y) % 3 == 0;
                t.setForeground(m);
                t.setAlpha(m.on ? 1f : 0.72f);
                cl.addView(t, new CellLayout.LP(x, y, 1, 1));
            }
        }
        Item f = new Item(Item.FOLDER);
        BigFolder bf = new BigFolder(a, f, new Apps(a), false, new BigFolder.Host() {
            @Override public void launch(Apps.Entry e, android.view.View from) {}
            @Override public void open(Item folder, android.view.View from) {}
        });
        bf.setCells(2, 2, iconPx, false);
        cl.addView(bf, new CellLayout.LP(1, 2, 2, 2));
        root.addView(cl, new FrameLayout.LayoutParams(-1, H - 400));
        ShadowLooper.idleMainLooper();
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(out));
        File dir = new File(System.getProperty("shots", "build/shots"));
        dir.mkdirs();
        Bitmap small = Bitmap.createScaledBitmap(out, W / 2, H / 2, true);
        try (FileOutputStream fo = new FileOutputStream(new File(dir, "select.png"))) {
            small.compress(Bitmap.CompressFormat.PNG, 100, fo);
        }
        Golden.check("select", small);
    }

    private void shot(String name, int mode, float tilt, boolean labels) throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Store store = new Store(a);
        Look.update(a, store);
        Look.glassMode = mode;
        Look.frost = 0.7f;
        Look.lightX = tilt;
        Look.lightY = tilt;
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        ShadowLooper.idleMainLooper();
        int W = root.getWidth(), H = root.getHeight();
        System.out.println("shot " + name + " root " + W + "x" + H);
        WallLayer wall = new WallLayer(a);
        Bitmap wp = wallpaper(W, H);
        set(wall, "sharp", wp);
        wall.frost = WallLayer.blurred(wp, 6, 2);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        Pager pager = new Pager(a);
        LinearLayout row = new LinearLayout(a);
        pager.addView(row);
        pager.setPageWidth(W);
        int ph = H - 400;
        TextView probe = null;
        for (int p = 0; p < 4; p++) {
            CellLayout cl = new CellLayout(a, 5, 6, 24, 12);
            for (int y = 0; y < 6; y++) {
                for (int x = 0; x < 5; x++) {
                    GlassBg g = new GlassBg(a, 0.3f, 0f, 0.02f, true);
                    g.shaped = true;
                    TextView t = U.iconView(a, g, "app", 156, labels);
                    cl.addView(t, new CellLayout.LP(x, y, 1, 1));
                    if (p == 2 && x == 2 && y == 2) probe = t;
                }
            }
            row.addView(cl, new LinearLayout.LayoutParams(W, ph));
        }
        root.addView(pager, new FrameLayout.LayoutParams(-1, ph));
        ShadowLooper.idleMainLooper();
        pager.scrollTo(2 * W, 0);
        wall.setPage(2, 4);
        wall.setTilt(tilt, tilt);
        pager.setCameraDistance(a.getResources().getDisplayMetrics().density * 6000);
        pager.setRotationY(tilt * 5f);
        pager.setRotationX(-tilt * 5f);
        pager.setTranslationX(-tilt * 60);
        ShadowLooper.idleMainLooper();
        System.out.println("  attached=" + wall.isAttachedToWindow() + " backdrops=" + GlassBg.BACKDROPS.size()
                + " pagerScroll=" + pager.getScrollX() + " iconScrollX=" + probe.getScrollX());
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(out));
        File dir = new File(System.getProperty("shots", "build/shots"));
        dir.mkdirs();
        Bitmap small = Bitmap.createScaledBitmap(out, W / 2, H / 2, true);
        try (FileOutputStream f = new FileOutputStream(new File(dir, name + ".png"))) {
            small.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
        Golden.check(name, small);
    }
}
