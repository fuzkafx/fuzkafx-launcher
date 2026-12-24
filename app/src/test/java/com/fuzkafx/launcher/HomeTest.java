package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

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

/** The real launcher, started and used the way a person does: nothing may crash or get stuck. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeTest {
    private Launcher l;
    private HomeRoot h;
    private float W, H;

    @Before
    public void start() {
        Fakes.phone();
        l = Robolectric.buildActivity(Launcher.class).setup().get();
        h = l.home;
        Fakes.idle(1500);
        W = h.getWidth();
        H = h.getHeight();
    }

    private <T> T field(String name) {
        return ReflectionHelpers.getField(h, name);
    }

    private View viewOf(Item it) {
        return ReflectionHelpers.callInstanceMethod(h, "viewFor", ClassParameter.from(Item.class, it));
    }

    private Item firstOnPage() {
        for (Item it : h.items) if (it.type == Item.APP && it.page == 0) return it;
        throw new AssertionError("no app on the first page");
    }

    private float[] middle(Item it) {
        RectF r = h.rectOf(viewOf(it));
        return new float[]{r.centerX(), r.top + r.height() * 0.4f};
    }

    private void openList() {
        Fakes.swipe(h, W / 2f, H * 0.7f, W / 2f, H * 0.3f, 200);
    }

    @Test
    public void startsWithApps() {
        Assert.assertEquals(20, l.apps.all().size());
        Assert.assertFalse("nothing was put on the home screen", h.items.isEmpty());
        for (Item it : h.items) Assert.assertNotNull("no view for " + it.comp, viewOf(it));
    }

    @Test
    public void swipeUpOpensTheListAndBackClosesIt() {
        openList();
        Assert.assertEquals("the app list did not open", View.VISIBLE, h.drawer.getVisibility());
        Assert.assertEquals(1f, (float) field("drawerP"), 0f);
        h.onBack();
        Fakes.idle(1500);
        Assert.assertNotEquals("the app list did not close", View.VISIBLE, h.drawer.getVisibility());
        Assert.assertEquals(1f, ((View) field("content")).getAlpha(), 0f);
        Assert.assertEquals("the home screen stayed a picture", View.LAYER_TYPE_NONE, ((View) field("content")).getLayerType());
    }

    /** The list follows the finger, and let go slowly near where it started it goes back. */
    @Test
    public void listFollowsTheFinger() {
        Fakes.touch(h, MotionEvent.ACTION_DOWN, W / 2f, H * 0.7f);
        for (int i = 1; i <= 30; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W / 2f, H * 0.7f - i * H * 0.005f);
        }
        float p = field("drawerP");
        Assert.assertTrue("it does not follow the finger: " + p, p > 0.2f && p < 0.5f);
        for (int i = 0; i < 20; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W / 2f, H * 0.55f);
        }
        Fakes.touch(h, MotionEvent.ACTION_UP, W / 2f, H * 0.55f);
        Fakes.idle(1200);
        Assert.assertEquals(0f, (float) field("drawerP"), 0f);
        Assert.assertNotEquals(View.VISIBLE, h.drawer.getVisibility());
        Assert.assertEquals(View.LAYER_TYPE_NONE, h.drawer.getLayerType());
    }

    private void addPages(int n) {
        for (int i = 1; i <= n; i++) {
            Item it = new Item(Item.BUILTIN);
            it.comp = BuiltinView.CLOCK;
            it.id = l.store.nextId();
            it.page = i;
            it.w = 2;
            h.items.add(it);
        }
        h.commit();
        Fakes.idle(500);
    }

    @Test
    public void pagesTurnOneByOneAndTwoQuickSwipesTurnTwo() {
        addPages(4);
        Pager pager = field("pager");
        Fakes.swipe(h, W * 0.8f, H * 0.15f, W * 0.3f, H * 0.15f, 120);
        Assert.assertEquals(1, pager.currentPage());
        Assert.assertEquals("not at rest on a page", 1f, pager.position(), 0f);
        // the second flick comes while the first one is still settling
        for (int k = 0; k < 2; k++) {
            Fakes.touch(h, MotionEvent.ACTION_DOWN, W * 0.8f, H * 0.15f);
            for (int i = 1; i <= 5; i++) {
                Fakes.idle(16);
                Fakes.touch(h, MotionEvent.ACTION_MOVE, W * (0.8f - 0.06f * i), H * 0.15f);
            }
            Fakes.touch(h, MotionEvent.ACTION_UP, W * 0.5f, H * 0.15f);
            Fakes.idle(90);
        }
        Fakes.idle(1500);
        Assert.assertEquals("two quick swipes turn two pages", 3, pager.currentPage());
        Assert.assertEquals(3f, pager.position(), 0f);
        h.goHome();
        Fakes.idle(1500);
        Assert.assertEquals(0f, pager.position(), 0f);
    }

    @Test
    public void swipePastTheLastPageSpringsBack() {
        Fakes.touch(h, MotionEvent.ACTION_DOWN, W * 0.8f, H * 0.15f);
        for (int i = 1; i <= 10; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W * (0.8f - 0.05f * i), H * 0.15f);
        }
        View content = field("content");
        Assert.assertTrue("no rubber band", content.getTranslationX() < -5);
        Fakes.touch(h, MotionEvent.ACTION_UP, W * 0.3f, H * 0.15f);
        Fakes.idle(1200);
        Assert.assertEquals(0f, content.getTranslationX(), 0f);
    }

    /** Held in place an icon opens its menu; moved on, the menu goes and the icon travels to another cell. */
    @Test
    public void holdOpensTheMenuAndMovingDragsTheIcon() {
        Item it = firstOnPage();
        float[] c = middle(it);
        Fakes.hold(h, c[0], c[1]);
        Assert.assertNotNull("no menu", field("menu"));
        Assert.assertNotNull("the icon is not lifted above the blur", field("lift"));
        Assert.assertEquals(1f, (float) field("menuAmt"), 0f);
        int x = it.x, y = it.y;
        float tx = W * 0.5f, ty = H * 0.62f;
        for (int i = 1; i <= 20; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, c[0] + (tx - c[0]) * i / 20f, c[1] + (ty - c[1]) * i / 20f);
        }
        Assert.assertTrue("not dragging", (boolean) field("dragging"));
        Fakes.idle(400);
        Fakes.touch(h, MotionEvent.ACTION_UP, tx, ty);
        Fakes.idle(1500);
        Assert.assertFalse(field("dragging"));
        Assert.assertNull(field("menu"));
        Assert.assertTrue("it did not move", it.x != x || it.y != y);
        Assert.assertEquals("the icon stayed invisible", 1f, viewOf(it).getAlpha(), 0f);
        Assert.assertEquals(0f, (float) field("menuAmt"), 0f);
        Assert.assertEquals("the workspace stayed small", 1f, ((View) field("content")).getScaleX(), 0f);
    }

    /** The same menu inside the app list: the list blurs behind it and comes back whole. */
    @Test
    public void menuInTheAppList() {
        openList();
        ViewGroup grid = ReflectionHelpers.getField(h.drawer, "grid");
        Assert.assertTrue("the list is empty", grid.getChildCount() > 5);
        View cell = grid.getChildAt(4);
        RectF r = h.rectOf(cell);
        Fakes.hold(h, r.centerX(), r.top + r.height() * 0.4f);
        Assert.assertNotNull("no menu", field("menu"));
        Assert.assertEquals(1f, (float) field("menuAmt"), 0f);
        Assert.assertEquals("the held icon shows twice", 0f, cell.getAlpha(), 0f);
        Fakes.touch(h, MotionEvent.ACTION_UP, r.centerX(), r.top + r.height() * 0.4f);
        Fakes.idle(300);
        Assert.assertNotNull("the menu closed when the finger was lifted", field("menu"));
        h.onBack();
        Fakes.idle(600);
        Assert.assertNull(field("menu"));
        Assert.assertEquals(1f, cell.getAlpha(), 0f);
        Assert.assertEquals(0f, (float) field("menuAmt"), 0f);
        Assert.assertEquals("back closed the list too", 1f, (float) field("drawerP"), 0f);
    }

    /** One icon dropped on another makes a folder; it opens, closes and gives its apps back. */
    @Test
    public void folderFromTwoIcons() {
        Item a = null, b = null;
        for (Item it : h.items) {
            if (it.type != Item.APP || it.page != 0) continue;
            if (a == null) a = it;
            else if (b == null) b = it;
        }
        float[] from = middle(a);
        Fakes.hold(h, from[0], from[1]);
        Fakes.idle(16);
        Fakes.touch(h, MotionEvent.ACTION_MOVE, from[0], from[1] + 80);
        // the workspace shrinks a little for the drag: aim at where the other icon is now
        Fakes.idle(400);
        for (int i = 1; i <= 15; i++) {
            float[] to = middle(b);
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, from[0] + (to[0] - from[0]) * i / 15f, from[1] + 80 + (to[1] - from[1] - 80) * i / 15f);
        }
        Fakes.idle(300);
        float[] to = middle(b);
        Fakes.touch(h, MotionEvent.ACTION_UP, to[0], to[1]);
        Fakes.idle(1500);
        Item f = null;
        for (Item it : h.items) if (it.type == Item.FOLDER) f = it;
        Assert.assertNotNull("no folder", f);
        Assert.assertEquals(2, f.kids.size());
        float[] c = middle(f);
        Fakes.tap(h, c[0], c[1]);
        Assert.assertNotNull("the folder did not open", field("folder"));
        Assert.assertEquals(1f, (float) field("folderAmt"), 0f);
        h.onBack();
        Fakes.idle(800);
        Assert.assertNull(field("folder"));
        Assert.assertEquals(0f, (float) field("folderAmt"), 0f);
        Assert.assertEquals(1f, ((View) field("content")).getAlpha(), 0f);
    }

    @Test
    public void emptyPlaceHeldOpensEditModeAndATapLeavesIt() {
        Fakes.hold(h, W * 0.5f, H * 0.68f);
        Assert.assertTrue("no edit mode", (boolean) field("editing"));
        Fakes.touch(h, MotionEvent.ACTION_UP, W * 0.5f, H * 0.68f);
        Fakes.idle(600);
        Fakes.tap(h, W * 0.5f, H * 0.6f);
        Assert.assertFalse("edit mode stayed", (boolean) field("editing"));
        Fakes.idle(800);
        Assert.assertEquals(1f, ((View) field("content")).getScaleX(), 0f);
    }

    /** The springs: start at the finger's speed, never fly past, end exactly at the goal. */
    @Test
    public void springs() {
        float[][] cases = {{0, 1080, 0}, {300, 1080, 4000}, {300, 1080, 60000}, {300, 1080, -900}, {1080, 0, -2500}, {0.37f, 1, 3}};
        for (float[] k : cases) {
            float eps = Math.abs(k[1] - k[0]) / 2000f;
            ValueAnimator a = Motion.spring(k[0], k[1], k[2], Motion.PAGES, eps);
            float d = k[1] - k[0], prev = k[0];
            long T = a.getDuration();
            Assert.assertTrue("too long: " + T, T > 30 && T < 700);
            for (int t = 0; t <= T; t++) {
                a.setCurrentPlayTime(t);
                float x = (float) a.getAnimatedValue();
                Assert.assertTrue("past the goal at " + t + ": " + x, (k[1] - x) * Math.signum(d) >= -Math.abs(d) * 1e-4f);
                if (t == 4 && k[2] != 0 && Math.abs(k[2]) < 10000) {
                    float v = (x - k[0]) / 0.004f;
                    Assert.assertEquals("does not start at the finger's speed", k[2], v, Math.abs(k[2]) * 0.2f + Math.abs(d) * 0.9f);
                }
                prev = x;
            }
            Assert.assertEquals(k[1], prev, 0f);
        }
    }
}
