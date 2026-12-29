package com.fuzkafx.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** 6.3: the clock one makes for oneself, the widgets and the picture of the lock screen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ClockTest {
    private Launcher l;

    @Before
    public void start() {
        Fakes.phone();
        l = Robolectric.buildActivity(Launcher.class).setup().get();
        Fakes.idle(1200);
    }

    private static Bitmap drawn(Path p, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawPath(p, new Paint(Paint.ANTI_ALIAS_FLAG));
        return b;
    }

    /** How many opaque pixels lie on this column from `from` on, in one run. */
    private static int run(Bitmap b, int x, int from) {
        int y = from;
        while (y < b.getHeight() && Color.alpha(b.getPixel(x, y)) > 127) y++;
        return y - from;
    }

    @Test
    public void aStretchedFigureIsNoFatter() {
        for (int kind = 0; kind < 2; kind++) {
            int[] top = new int[2];
            for (int i = 0; i < 2; i++) {
                float tall = i == 0 ? 1f : 3f;
                Path p = new Path();
                Digits.into(p, '0', kind, 500, 0, 0, 200, tall, 0f);
                RectF r = new RectF();
                p.computeBounds(r, true);
                Assert.assertEquals("it fills its height", 200 * tall, r.height(), 1.5f);
                Assert.assertTrue(r.right <= Digits.width('0', 500) * 200 + 1);
                Bitmap b = drawn(p, 200, Math.round(200 * tall));
                top[i] = run(b, Math.round(r.centerX()), 1);
                Assert.assertEquals("a hole in the middle", 0, Color.alpha(b.getPixel(Math.round(r.centerX()), b.getHeight() / 2)));
            }
            Assert.assertEquals("the line on top is as thick as before", top[0], top[1], 1);
            Assert.assertEquals(Digits.line(500) * 200, top[0], 2f);
        }
        // eight and six keep their holes: a line that lies over itself must not fill them
        for (char c : new char[]{'6', '8', '9', '4'}) {
            Path p = new Path();
            Digits.into(p, c, Digits.ROUND, 400, 0, 0, 300, 1.8f, 0f);
            Bitmap b = drawn(p, 300, 540);
            int full = 0;
            for (int y = 0; y < 540; y += 3) for (int x = 0; x < 300; x += 3) if (Color.alpha(b.getPixel(x, y)) > 127) full++;
            Assert.assertTrue(c + " is a blot", full * 9 < 300 * 540 * 0.32f);
        }
    }

    @Test
    public void figuresReachOverTheWidgetsHeight() {
        float[] z = ClockFace.fit(2f, 400, 600, true, 1f, 1f);
        Assert.assertEquals(200f, z[0], 0.1f);
        Assert.assertEquals("all of the height", 600f, z[0] * z[1], 1f);
        z = ClockFace.fit(2f, 400, 100, true, 1f, 1f);
        Assert.assertEquals("a low widget: as large as fits, not stretched", 1f, z[1], 0f);
        Assert.assertEquals(100f, z[0], 0.1f);
        z = ClockFace.fit(2f, 400, 300, false, 2f, 1f);
        Assert.assertEquals(2f, z[1], 0f);
        Assert.assertTrue(z[0] * z[1] <= 300.1f);
    }

    @Test
    public void everyClockDrawsInEveryPlace() throws Exception {
        for (int face = 0; face < ClockFace.FACES.length; face++) {
            for (int mat = 0; mat < ClockFace.MATERIALS.length; mat++) {
                BuiltinView v = new BuiltinView(l, BuiltinView.CLOCK, mat % 2 == 0, true);
                v.setOpts(new JSONObject().put("style", face % 2).put("face", face).put("weight", 100 + mat * 160).put("fill", mat % 2 == 1)
                        .put("mat", mat).put("date", mat % 3).put("side", face % 3));
                for (int[] s : new int[][]{{1, 1}, {160, 90}, {1000, 200}, {300, 900}}) {
                    v.measure(View.MeasureSpec.makeMeasureSpec(s[0], View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(s[1], View.MeasureSpec.EXACTLY));
                    v.layout(0, 0, s[0], s[1]);
                    v.draw(new Canvas(Bitmap.createBitmap(s[0], s[1], Bitmap.Config.ARGB_8888)));
                }
            }
        }
    }

    @Test
    public void theSheetChangesTheClockAndKeepsIt() throws Exception {
        HomeRoot h = l.home;
        h.items.clear();
        Item it = new Item(Item.BUILTIN);
        it.comp = BuiltinView.CLOCK;
        it.id = l.store.nextId();
        it.w = 4;
        it.h = 2;
        h.items.add(it);
        h.commit();
        Fakes.idle(600);
        Assert.assertFalse("a clock nobody touched is the old one", ClockFace.own(it.opts));
        h.showWidgetSettings(it);
        Fakes.idle(900);
        View sheet = ReflectionHelpers.getField(h, "sheet");
        Assert.assertTrue(sheet instanceof ClockSheet);
        find(sheet, "Округлый").performClick();
        find(sheet, "Стекло").performClick();
        find(sheet, "Тянуть цифры по высоте виджета").performClick();
        Fakes.idle(300);
        Assert.assertEquals(1, it.opts.getInt("face"));
        Assert.assertEquals(ClockFace.GLASS, it.opts.getInt("mat"));
        Assert.assertTrue(it.opts.getBoolean("fill"));
        // it is in the store, not only on the screen
        Item kept = l.store.load().get(0);
        Assert.assertEquals(it.opts.toString(), kept.opts.toString());
        find(sheet, "Стеклянная плашка").performClick();
        Assert.assertEquals(1, it.color);
        find(sheet, "Растянуть на столе").performClick();
        Fakes.idle(900);
        Assert.assertNull(ReflectionHelpers.getField(h, "sheet"));
        Assert.assertNotNull(ReflectionHelpers.getField(h, "resizing"));
    }

    private static View find(View v, String d) {
        if (d.contentEquals(String.valueOf(v.getContentDescription())) && v.hasOnClickListeners()) return v;
        if (v instanceof android.widget.TextView && d.contentEquals(((android.widget.TextView) v).getText()) && v.hasOnClickListeners()) return v;
        if (v instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
                View r = find(((android.view.ViewGroup) v).getChildAt(i), d);
                if (r != null) return r;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- the lock screen

    @Test
    public void theLockClockIsTheSameOneAndFillsItsPlace() throws Exception {
        // a look kept by 6.3 (no word about stretching) stretches now
        l.store.setLockLook("{\"face\":0,\"weight\":400,\"mat\":1,\"date\":2}");
        JSONObject o = LockWidgets.look(l);
        Assert.assertTrue(o.getBoolean("fill"));
        for (int[] s : new int[][]{{200, 90}, {200, 300}}) {
            Bitmap b = LockWidgets.picture(l, o, s[0], s[1]);
            Assert.assertEquals(s[0] / (float) s[1], b.getWidth() / (float) b.getHeight(), 0.02f);
            int top = -1, low = -1;
            for (int y = 0; y < b.getHeight(); y++) {
                for (int x = 0; x < b.getWidth(); x += 2) {
                    if (Color.alpha(b.getPixel(x, y)) < 200) continue;
                    if (top < 0) top = y;
                    low = y;
                    break;
                }
            }
            Assert.assertTrue(s[1] + ": the figures reach over its height, " + top + ".." + low, low - top > b.getHeight() * 0.7f);
        }
        for (int mat = 0; mat < 6; mat++) {
            l.store.setLockLook(new JSONObject().put("face", mat).put("mat", mat).put("date", mat % 3).put("side", mat % 3).put("plate", mat > 2).toString());
            android.os.Bundle size = new android.os.Bundle();
            size.putInt("appWidgetMinWidth", 180);
            size.putInt("appWidgetMaxHeight", 260);
            FrameLayout f = new FrameLayout(l);
            android.widget.ImageView v = LockWidgets.clock(l, LockWidgets.look(l), size).apply(l, f).findViewById(R.id.face);
            Assert.assertNotNull(v.getDrawable());
            LockWidgets.day(l).apply(l, f);
            LockWidgets.weather(l).apply(l, f);
        }
    }

    @Test
    public void theLockClockHasTheSheetOfTheHomeScreensClock() throws Exception {
        android.content.Intent i = new android.content.Intent(l, SettingsActivity.class).putExtra("section", "lock");
        SettingsActivity a = Robolectric.buildActivity(SettingsActivity.class, i).setup().get();
        Fakes.idle(500);
        View list = ReflectionHelpers.getField(a, "list");
        View row = text(list, "Настроить часы");
        while (!row.hasOnClickListeners()) row = (View) row.getParent();
        row.performClick();
        Fakes.idle(900);
        View sheet = ReflectionHelpers.getField(a, "clockSheet");
        find(sheet, "С засечками").performClick();
        find(sheet, "Стекло").performClick();
        Assert.assertEquals(3, LockWidgets.look(a).getInt("face"));
        Assert.assertEquals(ClockFace.GLASS, LockWidgets.look(a).getInt("mat"));
        a.onBackPressed();
        Fakes.idle(900);
        Assert.assertNull("back closes only the sheet", ReflectionHelpers.getField(a, "clockSheet"));
        Assert.assertFalse(a.isFinishing());
    }

    private static View text(View v, String s) {
        if (v instanceof android.widget.TextView && s.contentEquals(((android.widget.TextView) v).getText())) return v;
        if (v instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
                View r = text(((android.view.ViewGroup) v).getChildAt(i), s);
                if (r != null) return r;
            }
        }
        return null;
    }

    @Test
    public void theLockPictureIsSoftenedTheSameAtAnySize() {
        Bitmap[] out = new Bitmap[2];
        for (int i = 0; i < 2; i++) {
            int w = i == 0 ? 300 : 1200;
            Bitmap b = Bitmap.createBitmap(w, w * 2, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            Paint p = new Paint();
            c.drawRect(w / 2f, 0, w, w * 2, p);
            out[i] = Bitmap.createScaledBitmap(LockWall.made(b, 60, 0), 100, 200, true);
            Assert.assertEquals(Color.WHITE, LockWall.made(b, 0, 0).getPixel(3, 3));
            Assert.assertEquals("half as bright", 128, Color.red(LockWall.made(b, 0, 50).getPixel(3, 3)), 2);
        }
        for (int x = 5; x < 95; x += 5) {
            Assert.assertEquals("at " + x, Color.red(out[0].getPixel(x, 100)), Color.red(out[1].getPixel(x, 100)), 14);
        }
        Assert.assertTrue("the edge is soft", Color.red(out[0].getPixel(47, 100)) < 235);
    }
}
