package com.fuzkafx.launcher;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 6.1: the moving wallpaper around its player (the player itself needs a real decoder: tools/live-check.sh),
 * widgets of other apps, the rim and the icons of a large folder.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MovingTest {
    private Activity a;

    @Before
    public void start() {
        Fakes.phone();
        a = Robolectric.buildActivity(Activity.class).setup().get();
        Look.update(a, new Store(a));
    }

    private static Bitmap plain(int w, int h, int color) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        return b;
    }

    // ---------------------------------------------------------------- wallpaper

    @Test
    public void framesCoverTheScreenAndNoMore() {
        Assert.assertArrayEquals("a film as large as it is needed stays as it is", new int[]{720, 1280}, LiveWall.out(720, 1280, 1210, 2620));
        int[] big = LiveWall.out(2160, 3840, 1210, 2620);
        Assert.assertEquals("its proportions are kept", 2160 / 3840f, big[0] / (float) big[1], 0.005f);
        Assert.assertTrue("a 4K film is made smaller", big[0] * (long) big[1] <= 1.75e6);
        int[] wide = LiveWall.out(1920, 1080, 1210, 2620);
        Assert.assertEquals(1920 / 1080f, wide[0] / (float) wide[1], 0.005f);
    }

    @Test
    public void framesLieOverTheStillPictureAndNeverGoToAnOrdinaryCanvas() {
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root);
        WallLayer w = new WallLayer(a);
        ReflectionHelpers.setField(w, "sharp", plain(120, 260, 0xFF112233));
        w.frost = plain(20, 43, 0xFF112233);
        root.addView(w, new FrameLayout.LayoutParams(-1, -1));
        Fakes.idle(100);
        int[] told = {0};
        w.onFrame = () -> told[0]++;
        Bitmap f1 = plain(60, 130, 0xFFAA0000), s1 = plain(6, 13, 0xFFAA0000);
        frame(w, f1, s1);
        WallLayer.stills = false;
        Assert.assertSame(f1, w.sharpBitmap());
        Assert.assertSame(s1, w.frostBitmap());
        float[] live = {60, 130}, still = {120, 260};
        w.sharpMatrix().mapPoints(live);
        WallLayer.stills = true;   // glass drawn into a picture (a drag, a miniature)
        Assert.assertNotSame(f1, w.sharpBitmap());
        w.sharpMatrix().mapPoints(still);
        Assert.assertArrayEquals("the frame is laid over the same place", still, live, 0.5f);
        Bitmap out = plain(root.getWidth(), root.getHeight(), 0);
        w.draw(new Canvas(out));
        Assert.assertEquals(0xFF112233, out.getPixel(200, 300));
        WallLayer.stills = false;
        // a frame lives until the one after the next: the screen may still be drawing it
        frame(w, plain(60, 130, 1), plain(6, 13, 1));
        Assert.assertFalse(f1.isRecycled());
        frame(w, plain(60, 130, 2), plain(6, 13, 2));
        Assert.assertTrue(f1.isRecycled());
        Assert.assertEquals(3, told[0]);
        frame(w, null, null);
        Assert.assertEquals("without a film the still picture is back", 0xFF112233, w.sharpBitmap().getPixel(5, 5));
    }

    private static void frame(WallLayer w, Bitmap a, Bitmap b) {
        ReflectionHelpers.callInstanceMethod(w, "showFrame", ClassParameter.from(Bitmap.class, a), ClassParameter.from(Bitmap.class, b));
    }

    @Test
    public void aStillWallpaperTakesThePlaceOfTheFilm() throws Exception {
        WallLayer.adopt(a, plain(100, 200, 0xFF333333), false);
        Assert.assertFalse(WallLayer.liveSet(a));
        film(1);
        Assert.assertTrue(WallLayer.liveSet(a));
        // a theme brings its own wallpaper: the film is put aside and comes back with the user's one
        WallLayer.adoptTheme(a, plain(100, 200, 0xFF555555));
        Assert.assertFalse(WallLayer.liveSet(a));
        try (FileOutputStream o = new FileOutputStream(new File(a.getFilesDir(), "wallpaper-before.jpg"))) {
            plain(100, 200, 0xFF333333).compress(Bitmap.CompressFormat.JPEG, 90, o);
        }
        Assert.assertTrue(WallLayer.bringBack(a));
        Assert.assertTrue("the film is back", WallLayer.liveSet(a));
        WallLayer.adopt(a, plain(100, 200, 0xFF777777), false);
        Assert.assertFalse(WallLayer.liveSet(a));
        Assert.assertFalse("no hundreds of megabytes left behind", WallLayer.liveFile(a).exists());
    }

    private void film(int len) throws Exception {
        try (FileOutputStream o = new FileOutputStream(WallLayer.liveFile(a))) {
            o.write(new byte[len]);
        }
        android.content.SharedPreferences sp = a.getSharedPreferences("wall", 0);
        sp.edit().putInt("live", sp.getInt("id", -1)).commit();
    }

    @Test
    public void anOrdinaryPictureIsNotAFilm() throws Exception {
        File f = new File(a.getFilesDir(), "p.jpg");
        try (FileOutputStream o = new FileOutputStream(f)) {
            plain(10, 10, 0xFF333333).compress(Bitmap.CompressFormat.JPEG, 90, o);
        }
        Assert.assertFalse(WallLayer.adoptLive(a, Uri.fromFile(f)));
        Assert.assertFalse(new File(a.getFilesDir(), "wallpaper.live.tmp").exists());
    }

    // ---------------------------------------------------------------- widgets of other apps

    private WidgetBox box(int minW, int minH, int w, int h, View inside) {
        AppWidgetProviderInfo i = new AppWidgetProviderInfo();
        i.provider = new ComponentName(a, "W");
        i.minWidth = minW;
        i.minHeight = minH;
        ReflectionHelpers.setField(i, "providerInfo", a.getApplicationInfo() == null ? null : activity());
        WidgetBox b = new WidgetBox(a);
        b.setAppWidget(7, i);
        b.removeAllViews();
        b.addView(inside, new FrameLayout.LayoutParams(-1, -1));
        b.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        b.layout(0, 0, w, h);
        return b;
    }

    private android.content.pm.ActivityInfo activity() {
        android.content.pm.ActivityInfo ai = new android.content.pm.ActivityInfo();
        ai.applicationInfo = a.getApplicationInfo();
        ai.packageName = a.getPackageName();
        ai.name = "W";
        return ai;
    }

    @Test
    public void aWidgetFillsItsPlaceAndIsNeverCutOff() {
        View v = new View(a);
        WidgetBox b = box(300, 200, 600, 400, v);
        Assert.assertEquals("no air around it", 600, v.getWidth());
        Assert.assertEquals(1f, v.getScaleX(), 0f);

        v = new View(a);
        b = box(800, 200, 600, 400, v);
        Assert.assertEquals(600, b.getWidth());
        Assert.assertEquals("laid out in the room it needs", 800, v.getWidth(), 1);
        Assert.assertEquals("and drawn into its place", 600f, v.getWidth() * v.getScaleX(), 1f);
        Assert.assertEquals(400f, v.getHeight() * v.getScaleY(), 1f);
        // more room again: life size
        b.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        b.layout(0, 0, 900, 400);
        Assert.assertEquals(1f, v.getScaleX(), 0f);
        Assert.assertEquals(900, v.getWidth());
    }

    @Test
    public void onlyASquarePlateIsRounded() {
        View square = new View(a);
        square.setBackground(new ColorDrawable(Color.WHITE));
        Assert.assertTrue(box(100, 100, 600, 400, square).getClipToOutline());
        Assert.assertFalse("words on the wallpaper lose nothing", box(100, 100, 600, 400, new View(a)).getClipToOutline());
        View round = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(60);
        round.setBackground(g);
        round.setClipToOutline(true);
        Assert.assertFalse(box(100, 100, 600, 400, round).getClipToOutline());
    }

    private static GradientDrawable shape(int color, float rad) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(rad);
        return g;
    }

    @Test
    public void theGlassTakesThePlaceOfTheAppsPlate() {
        // a plate, one more right on it, a field on it that stays
        FrameLayout root = new FrameLayout(a), inner = new FrameLayout(a);
        root.setBackground(shape(0xFF223333, 60));
        inner.setBackground(new ColorDrawable(0xFF223333));
        View field = new View(a);
        field.setBackground(shape(0xFF556666, 60));
        root.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        inner.addView(field, new FrameLayout.LayoutParams(530, 160));
        WidgetBox b = box(100, 100, 600, 400, root);
        android.graphics.drawable.Drawable plate = root.getBackground();
        b.stand(-1);
        Assert.assertTrue(root.getBackground() instanceof WidgetBox.Glass);
        Assert.assertNull(inner.getBackground());
        Assert.assertFalse("a field is not a plate", field.getBackground() instanceof WidgetBox.Glass);
        Assert.assertNull(b.getBackground());
        Assert.assertTrue(b.onSheet());
        // an update of the widget brings its plate back: glass again
        root.setBackground(shape(0xFF112222, 60));
        b.requestLayout();
        b.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        b.layout(0, 0, 600, 400);
        Assert.assertTrue(root.getBackground() instanceof WidgetBox.Glass);
        Assert.assertNull(inner.getBackground());
        b.stand(WidgetBox.ITS_OWN);
        Assert.assertTrue("the app's own look is back", root.getBackground() instanceof GradientDrawable);
        Assert.assertTrue(inner.getBackground() instanceof ColorDrawable);
        Assert.assertNotSame(plate, root.getBackground());
    }

    @Test
    public void glassFitsABarWordsAndPictures() {
        // a search bar in the middle of a higher place: glass only under the bar, with its corners
        FrameLayout root = new FrameLayout(a);
        View bar = new View(a);
        bar.setBackground(shape(0xFF2B2A33, 40));
        root.addView(bar, new FrameLayout.LayoutParams(-1, 160, android.view.Gravity.CENTER));
        WidgetBox b = box(100, 100, 600, 400, root);
        b.stand(-1);
        Assert.assertTrue(bar.getBackground() instanceof WidgetBox.Glass);
        android.graphics.Outline o = new android.graphics.Outline();
        bar.getBackground().setBounds(0, 0, bar.getWidth(), bar.getHeight());
        bar.getBackground().getOutline(o);
        Assert.assertEquals(40f, o.getRadius(), 0.1f);
        Assert.assertNull(b.getBackground());
        Assert.assertFalse(b.onSheet());

        // words with no plate: a sheet under all of it
        b = box(100, 100, 600, 400, new View(a));
        b.stand(40);
        Assert.assertTrue(b.getBackground() instanceof WidgetBox.Glass);

        // a plate drawn as a picture keeps its size when the picture is gone
        root = new FrameLayout(a);
        android.widget.ImageView iv = new android.widget.ImageView(a);
        GradientDrawable g = shape(0xFFFFFFFF, 50);
        g.setSize(600, 400);
        iv.setImageDrawable(g);
        root.addView(iv, new FrameLayout.LayoutParams(-2, -2));
        android.widget.TextView t = new android.widget.TextView(a);
        t.setText("Words");
        t.setTextColor(0xFF111111);
        root.addView(t);
        b = box(100, 100, 600, 400, root);
        b.stand(-1);
        Assert.assertTrue(iv.getBackground() instanceof WidgetBox.Glass);
        b.requestLayout();
        b.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        b.layout(0, 0, 600, 400);
        Assert.assertEquals(600, iv.getWidth());
        Assert.assertEquals("dark words keep a light ground on a dark wallpaper", Look.labelLight ? 0xFFFFFFFF : 0,
                ((GlassBg) iv.getBackground()).tintOverride);

        // a photo from edge to edge is the widget itself
        iv = new android.widget.ImageView(a);
        iv.setImageBitmap(plain(60, 40, 0xFF00FF00));
        b = box(100, 100, 600, 400, iv);
        b.stand(-1);
        Assert.assertNull(b.getBackground());
        Assert.assertNull(iv.getBackground());
        Assert.assertNotNull(iv.getDrawable());
    }

    @Test
    public void aNewWidgetAsksForCellsItCanLiveIn() {
        Assert.assertEquals(2, WidgetBox.cells(2, 0, 500, 200, 4));
        Assert.assertEquals("two small cells of a fine grid are not enough", 3, WidgetBox.cells(2, 420, 420, 150, 7));
        Assert.assertEquals("without a number of cells: by its size", 3, WidgetBox.cells(0, 0, 500, 200, 4));
        Assert.assertEquals(4, WidgetBox.cells(9, 0, 0, 200, 4));
        Bundle o = WidgetBox.size(310.7f, 140.2f);
        Assert.assertEquals(310, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH));
        Assert.assertEquals(1, o.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES).size());
        Assert.assertEquals("a grey is as light as its colour", Look.luminance(0xFF3366CC), Look.luminance(WidgetBox.grey(0xFF3366CC, 1f)), 0.01f);
    }

    // ---------------------------------------------------------------- large folders

    /** How thick the rim is from the edge inwards at this spot, in points along the way (dx, dy). */
    private static float rim(Bitmap b, float x, float y, float dx, float dy) {
        float sum = 0f;
        for (int i = 0; i < 60; i++, x += dx / 4, y += dy / 4) {
            if (x >= 0 && y >= 0) sum += Color.alpha(b.getPixel((int) x, (int) y)) / 255f / 4f;
        }
        return sum;
    }

    @Test
    public void theRimOfAFolderIsAsThickOnItsCorners() {
        Look.shineStyle = 4;   // an even edge: what differs is the thickness alone
        Look.shine = 1f;
        Look.rimW = 1f;
        Look.tint = 1;
        Look.light = true;
        GlassBg g = GlassBg.plate(a, 84, 0f);
        g.frost = false;
        g.rimInside = true;
        g.setBounds(0, 0, 700, 700);
        Bitmap b = Bitmap.createBitmap(700, 700, Bitmap.Config.ARGB_8888);
        g.draw(new Canvas(b));
        float side = rim(b, 0, 350, 1, 0), top = rim(b, 350, 0, 0, 1);
        float d = (float) Math.sqrt(0.5), in = 84 * (1 - d) - 3;
        float corner = rim(b, in, in, d, d);
        System.out.println("rim: side " + side + ", top " + top + ", corner " + corner);
        Assert.assertTrue(side > 1f);
        Assert.assertEquals(side, top, 0.2f);
        Assert.assertEquals(side, corner, side * 0.2f);
    }

    @Test
    public void iconsInALargeFolderBendTheWallpaperOnlyWhenAskedTo() {
        Store s = new Store(a);
        Assert.assertFalse("as it was until now", s.bigLens());
        for (boolean on : new boolean[]{false, true}) {
            s.setBigLens(on);
            Look.update(a, s);
            Item f = new Item(Item.FOLDER);
            f.kids.add(Fakes.key("com.whatsapp"));
            f.kids.add(Fakes.key("org.telegram.messenger"));
            Apps apps = new Apps(a);
            BigFolder bf = new BigFolder(a, f, apps, false, new BigFolder.Host() {
                @Override public void launch(Apps.Entry e, View from) {}
                @Override public void open(Item folder, View from) {}
            });
            Object grid = ReflectionHelpers.getField(bf, "grid");
            GlassBg g = new GlassBg(a, 0.3f, 0f, 0.03f, true);
            ReflectionHelpers.callInstanceMethod(grid, "lens", ClassParameter.from(GlassBg.class, g));
            Assert.assertEquals(on, g.frost);
            Assert.assertEquals("the folder's own glass shows through them", on, g.under != null);
        }
        s.setBigLens(false);
    }
}
