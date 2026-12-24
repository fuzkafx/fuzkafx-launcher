package com.fuzkafx.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.HashMap;
import java.util.Map;

/** "Вид стола": the panel that changes the home screen while it is in sight. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LookTest {
    private ActivityController<Launcher> con;
    private Launcher l;
    private HomeRoot home;
    private Store store;

    @Before
    public void start() {
        Fakes.phone();
        con = Robolectric.buildActivity(Launcher.class).setup();
        l = con.get();
        home = l.home;
        store = l.store;
        store.setSeenVersion(1000);
        store.setAskedWall(true);
        Fakes.idle(700);
        Dialog d = ShadowDialog.getLatestDialog();
        if (d != null && d.isShowing()) d.dismiss();
        store.setGrid(4, 6);
        store.setDockCols(4);
        home.items.clear();
        String[] a = {"com.whatsapp", "org.telegram.messenger", "com.instagram.android", "com.google.android.youtube",
                "com.vkontakte.android", "com.spotify.music", "com.android.chrome", "com.google.android.gm"};
        for (int i = 0; i < 8; i++) put(a[i], 0, i % 4, i / 4);
        for (int i = 0; i < 4; i++) put(new String[]{"com.example.phone", "com.example.sms", "com.example.camera", "com.example.clock"}[i], Item.DOCK, i, 0);
        put("com.example.notes", 1, 0, 0);
        Item f = new Item(Item.FOLDER);
        f.id = store.nextId();
        f.title = "Папка";
        f.page = 0;
        f.x = 0;
        f.y = 2;
        for (int i = 0; i < 4; i++) f.kids.add(Fakes.key(a[i]));
        home.items.add(f);
        ReflectionHelpers.callInstanceMethod(home, "applySettings");
        home.commit();
        Fakes.idle(600);
    }

    private void put(String pkg, int page, int x, int y) {
        Item it = new Item(Item.APP);
        it.comp = Fakes.key(pkg);
        it.id = store.nextId();
        it.page = page;
        it.x = x;
        it.y = y;
        home.items.add(it);
    }

    private <T> T field(String name) { return ReflectionHelpers.getField(home, name); }

    private DeskPanel panel() { return field("look"); }

    private Item item(String pkg) {
        for (Item it : home.items) if (Fakes.key(pkg).equals(it.comp)) return it;
        return null;
    }

    private View viewOf(String pkg) {
        return ReflectionHelpers.callInstanceMethod(home, "viewFor", ReflectionHelpers.ClassParameter.from(Item.class, item(pkg)));
    }

    private static View named(View v, String d) {
        if (v.isShown() && v.hasOnClickListeners() && (d.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())
                || v instanceof TextView && d.contentEquals(((TextView) v).getText()))) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View r = named(((ViewGroup) v).getChildAt(i), d);
            if (r != null) return r;
        }
        return null;
    }

    /** A finger on the thing with this name on the panel. */
    private void tap(String name) {
        View v = named(panel(), name);
        Assert.assertNotNull("nothing called «" + name + "» on the panel", v);
        RectF r = home.rectOf(v);
        Fakes.tap(home, r.centerX(), r.centerY());
    }

    private void open(String tab) {
        home.openLook(tab);
        Fakes.idle(900);
        Assert.assertTrue(home.lookOpen());
    }

    private Slider slider(String name) { return slider(panel(), name); }

    private static Slider slider(View v, String name) {
        if (v instanceof Slider && name.contentEquals(v.getContentDescription()) && v.isShown()) return (Slider) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            Slider r = slider(((ViewGroup) v).getChildAt(i), name);
            if (r != null) return r;
        }
        return null;
    }

    private void drag(String name, float from, float to) {
        Slider s = slider(name);
        Assert.assertNotNull("no slider «" + name + "»", s);
        RectF r = home.rectOf(s);
        Fakes.swipe(home, r.left + r.width() * from, r.centerY(), r.left + r.width() * to, r.centerY(), 200);
    }

    @Test
    public void editModeAndTheSettingsLeadToIt() {
        home.enterEdit();
        Fakes.idle(500);
        View look = ((ViewGroup) field("editBar")).getChildAt(0);
        RectF r = home.rectOf(look);
        Fakes.tap(home, r.centerX(), r.centerY());
        Assert.assertTrue("«Вид» did not open the panel", home.lookOpen());
        Assert.assertFalse("edit mode is still on", (boolean) field("editing"));
        home.closeLook(true);
        Fakes.idle(700);
        // the card at the top of the settings asks for it with an intent
        SettingsActivity s = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        Fakes.idle(300);
        View card = named(s.getWindow().getDecorView(), "Вид стола: настроить прямо на рабочем столе");
        Assert.assertNotNull(card);
        card.performClick();
        Intent i = Shadows.shadowOf((Activity) s).getNextStartedActivity();
        Assert.assertEquals(Launcher.class.getName(), i.getComponent().getClassName());
        con.pause().newIntent(i).resume();
        Fakes.idle(900);
        Assert.assertTrue("the settings did not open the panel", home.lookOpen());
        con.pause().resume();   // back from another app: not a second time
        home.closeLook(true);
        Fakes.idle(700);
        con.pause().resume();
        Fakes.idle(300);
        Assert.assertFalse("it opened again by itself", home.lookOpen());
    }

    @Test
    public void aStyleIsThereAtOnceAndTheViewsStay() {
        open(DeskPanel.STYLE);
        View icon = viewOf("com.whatsapp"), far = viewOf("com.example.notes");
        tap("Палитра");
        Assert.assertEquals(1, store.iconStyle());
        Assert.assertSame("the icon was made anew", icon, viewOf("com.whatsapp"));
        for (View v : new View[]{icon, far, viewOf("com.example.phone")}) {
            Drawable d = ((TextView) v).getCompoundDrawables()[1];
            Assert.assertEquals("an icon kept its old style", 1, (int) ReflectionHelpers.<Integer>getField(d, "style"));
        }
        Assert.assertEquals("the look of the whole launcher has to be the home screen's", 1, Look.iconStyle);
        tap("Матовое");
        Assert.assertEquals(0, store.iconStyle());
        Assert.assertEquals(1, store.glassMode());
        drag("Матовость", 0.9f, 0.3f);
        Assert.assertTrue("frost " + store.frost(), store.frost() > 15 && store.frost() < 45);
        Assert.assertEquals(store.frost() / 100f, Look.frost, 0.001f);
        home.closeLook(true);
        Fakes.idle(700);
        Assert.assertFalse(home.lookOpen());
        Assert.assertEquals("it stayed under the status bar", 0f, ((View) field("content")).getTranslationY(), 0f);
        Assert.assertEquals("the launcher would build everything again", store.rev(), (int) ReflectionHelpers.<Integer>getField(l, "appliedRev"));
        for (int i = 0; i < home.getChildCount(); i++) Assert.assertFalse("the card is still there", home.getChildAt(i) instanceof DeskPanel);
    }

    @Test
    public void cancelTakesEverythingBack() {
        Map<String, Object> was = store.keep(Styles.PANEL);
        Map<Item, String> places = places();
        open(DeskPanel.STYLE);
        tap("Палитра");
        tap("Цвет");
        tap("Розовый");
        Assert.assertEquals(1, store.colorSource());
        tap("Форма");
        tap("Круг");
        drag("Размер", 0.45f, 0.95f);
        Assert.assertTrue(store.iconPct() > 120);
        tap("Док");
        tap("Меньше: значков в доке");
        Assert.assertEquals(3, store.dockCols());
        tap("Эффекты");
        tap("Куб");
        drag("Параллакс", 0.6f, 0f);
        Assert.assertFalse(store.parallax());
        drag("Затемнение", 0.05f, 0.6f);
        Assert.assertTrue(store.homeDim() > 20);
        tap("Отмена");
        Fakes.idle(900);
        Assert.assertFalse(home.lookOpen());
        Assert.assertEquals(was, store.keep(Styles.PANEL));
        Assert.assertEquals(places, places());
        Assert.assertEquals(0, Look.pageEffect);
        Assert.assertEquals(0f, Look.homeDim, 0f);
        Assert.assertEquals("the saved layout is another one", store.load().size(), home.items.size());
        // and every icon is in its place on the screen
        for (Item it : home.items) Assert.assertNotNull(it.comp, ReflectionHelpers.callInstanceMethod(home, "viewFor", ReflectionHelpers.ClassParameter.from(Item.class, it)));
    }

    private Map<Item, String> places() {
        Map<Item, String> m = new HashMap<>();
        for (Item it : home.items) m.put(it, it.page + ":" + it.x + "," + it.y + " " + it.w + "x" + it.h);
        return m;
    }

    @Test
    public void aSmallerDockGivesItsIconsBack() {
        Map<Item, String> places = places();
        open(DeskPanel.DOCK);
        CellLayout dock = field("dock");
        RectF d = home.rectOf(dock), p = home.rectOf(panel());
        Assert.assertTrue("the dock is behind the panel: " + d + " " + p, d.bottom <= p.top && d.top > 0);
        tap("Меньше: значков в доке");
        Assert.assertEquals(3, ((CellLayout) field("dock")).cols);
        Assert.assertTrue("the fourth icon was lost", item("com.example.clock").page >= 0);
        tap("Больше: значков в доке");
        tap("Больше: значков в доке");
        Assert.assertEquals(5, ((CellLayout) field("dock")).cols);
        Assert.assertEquals(places, places());
        tap("Спрятан");
        Assert.assertEquals(View.INVISIBLE, ((View) field("dock")).getVisibility());
        tap("Стекло");
        Assert.assertEquals(View.VISIBLE, ((View) field("dock")).getVisibility());
        tap("Готово");
        Fakes.idle(700);
        Assert.assertFalse(home.lookOpen());
        Assert.assertEquals(5, store.dockCols());
        Assert.assertEquals(places, places());
    }

    @Test
    public void besideThePanelNothingOpens() {
        open(DeskPanel.STYLE);
        Pager pager = field("pager");
        Shadows.shadowOf((Activity) l).clearNextStartedActivities();
        Fakes.swipe(home, 900, 400, 200, 410, 160);
        Assert.assertEquals("a swipe beside the panel turns the page", 1, pager.currentPage());
        Assert.assertTrue(home.lookOpen());
        Fakes.swipe(home, 200, 400, 900, 410, 160);
        Assert.assertEquals(0, pager.currentPage());
        float was = field("lookShift");
        Fakes.swipe(home, 500, 900, 500, 500, 200);
        Assert.assertTrue("a finger did not move the home screen", (float) field("lookShift") > was);
        Assert.assertEquals("the app list came up", 0f, (float) field("drawerP"), 0f);
        Fakes.swipe(home, 500, 300, 500, 1100, 200);
        Assert.assertEquals("it went past its place", 0f, (float) field("lookShift"), 1f);
        // a tap on an icon only closes the panel
        RectF r = home.rectOf(viewOf("com.whatsapp"));
        Fakes.tap(home, r.centerX(), r.centerY() - 30);
        Assert.assertFalse(home.lookOpen());
        Assert.assertNull("an app was opened", Shadows.shadowOf((Activity) l).getNextStartedActivity());
    }

    @Test
    public void backHomeAndASwipeCloseItAndKeepTheChanges() {
        open(DeskPanel.SHAPE);
        tap("Квадрат");
        l.onBackPressed();
        Fakes.idle(700);
        Assert.assertFalse("Back", home.lookOpen());
        open(DeskPanel.SHAPE);
        home.goHome();
        Fakes.idle(700);
        Assert.assertFalse("Home", home.lookOpen());
        open(DeskPanel.SHAPE);
        RectF p = home.rectOf(panel());
        Fakes.swipe(home, p.centerX(), p.top + 60, p.centerX() + 10, p.top + 700, 150);
        Assert.assertFalse("a swipe down", home.lookOpen());
        open(DeskPanel.SHAPE);
        p = home.rectOf(panel());
        // a short pull that comes to rest: it goes back up
        Fakes.touch(home, MotionEvent.ACTION_DOWN, p.centerX(), p.top + 60);
        for (int i = 1; i <= 10; i++) {
            Fakes.idle(30);
            Fakes.touch(home, MotionEvent.ACTION_MOVE, p.centerX(), p.top + 60 + i * 12);
        }
        Fakes.idle(200);
        Fakes.touch(home, MotionEvent.ACTION_MOVE, p.centerX(), p.top + 181);
        Fakes.touch(home, MotionEvent.ACTION_UP, p.centerX(), p.top + 181);
        Fakes.idle(700);
        Assert.assertTrue("a short pull closed it", home.lookOpen());
        Assert.assertEquals(0f, panel().getTranslationY(), 0f);
        Assert.assertEquals(3, store.shape());
    }

    @Test
    public void openedAgainWhileItGoes() {
        for (int i = 0; i < 3; i++) {
            open(DeskPanel.EFFECTS);
            home.closeLook(true);
            Fakes.idle(40);
            home.openLook(DeskPanel.DOCK);
            Fakes.idle(60);
        }
        Fakes.idle(900);
        int cards = 0;
        for (int i = 0; i < home.getChildCount(); i++) if (home.getChildAt(i) instanceof DeskPanel) cards++;
        Assert.assertEquals("an old card stayed on the screen", 1, cards);
        // a page effect shows itself: there and back; a finger stops it where it is
        tap("Эффекты");
        Pager pager = field("pager");
        tap("Куб");
        Fakes.idle(1500);
        Assert.assertEquals(0, pager.currentPage());
        Fakes.swipe(home, 900, 400, 200, 410, 160);
        tap("Стопка");
        Fakes.idle(1500);
        Assert.assertEquals("the pages did not come back to where they were", 1, pager.currentPage());
        home.closeLook(true);
        Fakes.idle(900);
        Assert.assertEquals(1, pager.currentPage());
    }

    @Test
    public void itStandsAsideWhenThePhoneIsTurned() {
        store.setLandscape(true);
        open(DeskPanel.STYLE);
        RuntimeEnvironment.setQualifiers("+land");
        con.configurationChange(new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration()));
        con.visible();   // the window takes the new size
        Fakes.idle(900);
        Assert.assertTrue("the test did not turn the screen", home.getWidth() > home.getHeight());
        RectF p = home.rectOf(panel());
        Assert.assertTrue("the panel hides the home screen: " + p + " of " + home.getWidth(), p.left > home.getWidth() * 0.35f);
        Assert.assertTrue("it does not fit: " + p + " of " + home.getHeight(), p.top >= 0 && p.bottom <= home.getHeight());
        for (String tab : new String[]{"Цвет", "Форма", "Док", "Эффекты", "Стиль"}) tap(tab);
        tap("Линза");
        Assert.assertEquals(0, store.glassMode());
        tap("Готово");
        Fakes.idle(700);
        Assert.assertFalse(home.lookOpen());
    }

    @Test
    public void aColourOfOnesOwn() {
        open(DeskPanel.COLOUR);
        int was = store.colorSource();
        tap("Свой цвет");
        Dialog d = ShadowDialog.getLatestDialog();
        Assert.assertTrue(d.isShowing());
        ColorPicker cp = find(d.getWindow().getDecorView());
        ReflectionHelpers.<ColorPicker.Cb>getField(cp, "cb").color(0xFF11AA55);
        Fakes.idle(100);
        Assert.assertEquals("the home screen does not follow the wheel", 0xFF11AA55, store.seedColor());
        d.onBackPressed();
        Fakes.idle(500);
        Assert.assertEquals("Back has to leave the colour as it was", was, store.colorSource());
        Assert.assertTrue(home.lookOpen());
        tap("Свой цвет");
        d = ShadowDialog.getLatestDialog();
        named(d.getWindow().getDecorView(), "Готово").performClick();
        Fakes.idle(500);
        Assert.assertEquals(1, store.colorSource());
        tap("Готово");
    }

    @Test
    public void iconPacks() throws Exception {
        open(DeskPanel.STYLE);
        tap("Набор");
        Dialog d = ShadowDialog.getLatestDialog();
        Assert.assertTrue("nobody says that there is no pack", d != null && d.isShowing());
        d.dismiss();
        Fakes.idle(500);
        Assert.assertEquals(0, store.iconStyle());
        // the only pack there is does not have to be chosen from a list
        android.content.pm.ResolveInfo r = new android.content.pm.ResolveInfo();
        r.activityInfo = new android.content.pm.ActivityInfo();
        r.activityInfo.packageName = "com.example.pack";
        r.activityInfo.name = "com.example.pack.Main";
        r.activityInfo.applicationInfo = new android.content.pm.ApplicationInfo();
        r.activityInfo.applicationInfo.packageName = "com.example.pack";
        r.nonLocalizedLabel = "Мой набор";
        Shadows.shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).addResolveInfoForIntent(new Intent("org.adw.launcher.THEMES"), r);
        tap("Набор");
        for (int i = 0; i < 200 && store.iconStyle() != 4; i++) {   // it is read on another thread
            Thread.sleep(10);
            Fakes.idle(16);
        }
        Fakes.idle(600);
        Assert.assertEquals(4, store.iconStyle());
        Assert.assertEquals("com.example.pack", store.iconPack());
        Assert.assertNotNull("the panel does not name the pack", text(panel(), "Мой набор"));
        tap("Отмена");
        Fakes.idle(800);
        Assert.assertEquals(0, store.iconStyle());
    }

    private static View text(View v, String s) {
        if (v instanceof TextView && v.isShown() && s.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View r = text(((ViewGroup) v).getChildAt(i), s);
            if (r != null) return r;
        }
        return null;
    }

    private static ColorPicker find(View v) {
        if (v instanceof ColorPicker) return (ColorPicker) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            ColorPicker c = find(((ViewGroup) v).getChildAt(i));
            if (c != null) return c;
        }
        return null;
    }

    private interface Change {
        void on(Store s);
    }

    /** The panel changes the views in place; made anew with the same settings the home screen looks exactly the same. */
    @Test
    public void changedInPlaceItLooksAsMadeAnew() {
        Bitmap wall = Walls.render(8, 1080, 2340, false);
        ReflectionHelpers.setField(home.wall, "sharp", wall);
        home.wall.frost = WallLayer.blurred(wall, 6, 2);
        ReflectionHelpers.callInstanceMethod(home.wall, "place");
        Item big = new Item(Item.FOLDER);
        big.id = store.nextId();
        big.title = "Большая";
        big.page = 0;
        big.y = 3;
        big.w = big.h = 2;
        for (int i = 0; i < 12; i++) big.kids.add(home.apps.visible().get(i).key);
        home.items.add(big);
        Item clock = new Item(Item.BUILTIN);
        clock.id = store.nextId();
        clock.comp = BuiltinView.CLOCK;
        clock.page = 0;
        clock.x = 2;
        clock.y = 3;
        clock.w = 2;
        home.items.add(clock);
        home.commit();
        Fakes.idle(300);
        same("frosted, in the palette's colour", HomeRoot.ICONS | HomeRoot.GLASS, s -> s.putBack(Styles.style(2)));
        same("smoky", HomeRoot.ICONS | HomeRoot.GLASS, s -> s.putBack(Styles.style(3)));
        same("pink glass", HomeRoot.COLOUR | HomeRoot.GLASS, s -> Styles.pick(s, 0xFFE05C9E));
        same("round", HomeRoot.GLASS, s -> s.setShape(2));
        same("clear again", HomeRoot.ICONS | HomeRoot.GLASS, s -> s.putBack(Styles.style(0)));
        same("plates", HomeRoot.ICONS | HomeRoot.GLASS, s -> s.setIconStyle(1));
        same("light plates", HomeRoot.COLOUR | HomeRoot.GLASS, s -> s.setPlates(1));
        same("large icons", HomeRoot.SIZE, s -> s.setIconPct(125));
        same("a tall dock", HomeRoot.SIZE, s -> s.setDockHeight(112));
        same("no plate under the dock", HomeRoot.SIZE | HomeRoot.GLASS, s -> s.setDockStyle(1));
        same("no dock", HomeRoot.SIZE | HomeRoot.GLASS, s -> s.setDockStyle(2));
        same("the dock is back", HomeRoot.SIZE | HomeRoot.GLASS, s -> s.setDockStyle(0));
        same("five places in it", HomeRoot.PLACES, s -> s.setDockCols(5));
    }

    private void same(String what, int touches, Change c) {
        c.on(store);
        home.tune(touches);
        Fakes.idle(400);
        int[] place = pixels();
        ReflectionHelpers.callInstanceMethod(l, "refreshLook");
        Fakes.idle(300);
        int[] anew = pixels();
        int w = home.getWidth(), h = home.getHeight(), solid = 0;
        boolean[] d = new boolean[place.length];
        for (int i = 0; i < d.length; i++) if (place[i] != anew[i]) d[i] = far(place[i], anew[i]);
        // edges of logos drawn from a cached picture differ by a hair: only spots of some size count
        for (int y = 2; y < h - 2; y++) for (int x = 2; x < w - 2; x++) {
            int i = y * w + x;
            if (!d[i] || !d[i - 2] || !d[i + 2] || !d[i - 2 * w] || !d[i + 2 * w]) continue;
            boolean all = true;
            for (int v = -2; v <= 2 && all; v++) for (int u = -2; u <= 2 && all; u++) all = d[i + v * w + u];
            if (all) solid++;
        }
        Assert.assertTrue(what + ": " + solid + " pixels are others", solid < 20);
    }

    private static boolean far(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) > 2 || Math.abs((a >> 8 & 255) - (b >> 8 & 255)) > 2 || Math.abs((a & 255) - (b & 255)) > 2;
    }

    private int[] pixels() {
        Bitmap b = Bitmap.createBitmap(home.getWidth(), home.getHeight(), Bitmap.Config.ARGB_8888);
        home.draw(new Canvas(b));
        int[] p = new int[b.getWidth() * b.getHeight()];
        b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return p;
    }

    /** With the phone's largest text everything on the panel can still be read and reached. */
    @Test
    public void largeText() {
        RuntimeEnvironment.setFontScale(2f);
        open(DeskPanel.STYLE);
        RectF p = home.rectOf(panel());
        Assert.assertTrue("no home screen left to look at: " + p, p.top > home.getHeight() * 0.3f);
        for (String tab : new String[]{"Цвет", "Форма", "Док", "Эффекты", "Стиль"}) {
            tap(tab);
            for (View v : new View[]{named(panel(), "Отмена"), named(panel(), "Готово"), named(panel(), "Ещё")}) {
                RectF r = home.rectOf(v);
                Assert.assertTrue(tab + ": off the panel " + r, p.contains(r));
            }
        }
    }
}
