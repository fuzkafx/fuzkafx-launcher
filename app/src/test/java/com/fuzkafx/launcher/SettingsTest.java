package com.fuzkafx.launcher;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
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
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

/** Every page of the settings, the dialogs, and the edge panel. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SettingsTest {
    private static final String[] PAGES = {null, "icons", "colors", "themes", "fonts", "home", "layout", "dock", "drawer",
            "folders", "gestures", "access", "lock", "shine", "blur", "dev"};

    @Before
    public void phone() {
        Fakes.phone();
    }

    private static ActivityController<SettingsActivity> open(String page) {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), SettingsActivity.class);
        if (page != null) i.putExtra("section", page);
        ActivityController<SettingsActivity> a = Robolectric.buildActivity(SettingsActivity.class, i).setup();
        Fakes.idle(400);
        return a;
    }

    private static void draw(SettingsActivity a) {
        View v = a.getWindow().getDecorView();
        v.draw(new Canvas(Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888)));
    }

    private static <T> T field(Object o, String name) {
        return ReflectionHelpers.getField(o, name);
    }

    private static void clickable(View v, List<View> out) {
        if (v.hasOnClickListeners() || v instanceof Slider) out.add(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) clickable(((ViewGroup) v).getChildAt(i), out);
    }

    private static TextView named(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = named(((ViewGroup) v).getChildAt(i), text);
                if (t != null) return t;
            }
        }
        return null;
    }

    /** Taps the row with this title. */
    private static void tapRow(SettingsActivity a, String title) {
        View v = named(field(a, "list"), title);
        Assert.assertNotNull("no row «" + title + "»", v);
        while (!v.hasOnClickListeners()) v = (View) v.getParent();
        v.performClick();
        Fakes.idle(300);
    }

    /** Every row of every page is tapped once: nothing may crash, and the page is still there after it. */
    @Test
    public void everyRowOfEveryPageCanBeTapped() {
        int taps = 0;
        for (String page : PAGES) {
            ActivityController<SettingsActivity> c = open(page);
            draw(c.get());
            List<View> all = new ArrayList<>();
            clickable(field(c.get(), "list"), all);
            Assert.assertFalse("nothing on the page " + page, all.isEmpty());
            for (int i = 0; i < all.size(); i++) {
                List<View> now = new ArrayList<>();
                clickable(field(c.get(), "list"), now);
                if (i >= now.size()) break;
                View v = now.get(i);
                if (v instanceof Slider) v.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null);
                else v.performClick();
                Fakes.idle(100);
                taps++;
                Dialog d = ShadowDialog.getLatestDialog();
                if (d != null && d.isShowing()) d.dismiss();
                if (c.get().isFinishing()) c = open(page);
                ReflectionHelpers.setField(c.get(), "switching", false);
                if (page == null || !page.equals(field(c.get(), "section"))) {
                    ReflectionHelpers.setField(c.get(), "section", page);
                    ReflectionHelpers.callInstanceMethod(c.get(), "build");
                }
            }
            Fakes.idle(200);
            draw(c.get());
            c.pause().stop().destroy();
        }
        Assert.assertTrue("tapped only " + taps, taps > 120);
    }

    @Test
    public void turningTheScreenKeepsThePlace() {
        ActivityController<SettingsActivity> c = open("gestures");
        ScrollView s = field(c.get(), "scroll");
        s.scrollTo(0, 900);
        Fakes.idle(100);
        Bundle kept = new Bundle();
        c.saveInstanceState(kept);
        c.pause().stop().destroy();
        // the phone starts the screen again with the intent it was opened with at first
        c = Robolectric.buildActivity(SettingsActivity.class, new Intent().putExtra("section", "icons"))
                .create(kept).start().restoreInstanceState(kept).resume().visible();
        Fakes.idle(400);
        Assert.assertEquals("gestures", field(c.get(), "section"));
        Assert.assertEquals(900, ((ScrollView) field(c.get(), "scroll")).getScrollY());
        // a page opened from there starts at its top
        ReflectionHelpers.callInstanceMethod(c.get(), "open", ReflectionHelpers.ClassParameter.from(String.class, "icons"));
        Fakes.idle(1000);
        Assert.assertEquals("icons", field(c.get(), "section"));
        Assert.assertEquals(0, ((ScrollView) field(c.get(), "scroll")).getScrollY());
    }

    @Test
    public void backReturnsToWhereOneCameFrom() {
        SettingsActivity a = open(null).get();
        ScrollView s = field(a, "scroll");
        s.scrollTo(0, 300);
        Fakes.idle(100);
        int was = s.getScrollY();
        Assert.assertTrue("the first page does not scroll", was > 100);
        tapRow(a, "Жесты и эффекты");
        Fakes.idle(700);
        Assert.assertEquals("gestures", field(a, "section"));
        Assert.assertEquals(0, s.getScrollY());
        s.scrollTo(0, 1200);
        tapRow(a, "Точная настройка");
        Fakes.idle(700);
        Assert.assertEquals("blur", field(a, "section"));
        a.onBackPressed();
        Fakes.idle(700);
        Assert.assertEquals("gestures", field(a, "section"));
        Assert.assertEquals(1200, s.getScrollY());
        a.onBackPressed();
        Fakes.idle(700);
        Assert.assertNull(field(a, "section"));
        Assert.assertEquals(was, s.getScrollY());
        Assert.assertEquals("the search field did not come back", 1f, ((View) field(a, "find")).getAlpha(), 0f);
        a.onBackPressed();
        Assert.assertTrue(a.isFinishing());
    }

    @Test
    public void phoneWithoutAFilePickerIsToldSo() {
        ActivityController<SettingsActivity> c = open("access");
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        tapRow(c.get(), "Сохранить в файл");
        Assert.assertTrue(ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast().contains("выбора файлов"));
        tapRow(c.get(), "Восстановить из файла");
        Assert.assertFalse(c.get().isFinishing());
    }

    /** With the phone's largest text every row of a dialog is as tall as its words. */
    @Test
    public void dialogRowsGrowWithTheText() {
        RuntimeEnvironment.setFontScale(2f);
        ActivityController<SettingsActivity> c = open(null);
        OneDialog d = new OneDialog(c.get(), "Погода").rows(new String[]{"#Вид",
                "Обновлять при заряде\nНиже этого уровня погода сама не загружается: 20%", "Фаренгейты: да", "Готово"}, i -> { });
        d.buttons("Назад", "Готово", null, false).show();
        Fakes.idle(600);
        View root = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        for (String t : new String[]{"Ниже этого уровня погода сама не загружается", "Обновлять при заряде", "Фаренгейты"}) {
            TextView v = named(root, t);
            Assert.assertNotNull(t, v);
            View row = (View) v.getParent().getParent();
            int[] a = new int[2], b = new int[2];
            v.getLocationInWindow(a);
            row.getLocationInWindow(b);
            Assert.assertTrue("«" + t + "» is cut", a[1] >= b[1] && a[1] + v.getHeight() <= b[1] + row.getHeight());
            Assert.assertTrue(v.getHeight() >= v.getLayout().getHeight());
        }
        // a long list still leaves the buttons on the screen
        String[] many = new String[40];
        for (int i = 0; i < many.length; i++) many[i] = "Строка " + i;
        new OneDialog(c.get(), "Длинный список").choices(many, 3, i -> { }).buttons("Отмена", null, null, false).show();
        Fakes.idle(600);
        root = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        TextView no = named(root, "Отмена");
        int[] at = new int[2];
        no.getLocationInWindow(at);
        Assert.assertTrue("the button is off the screen", at[1] + no.getHeight() <= root.getHeight() && no.getHeight() > 0);
    }

    // ---------------------------------------------------------------- the edge panel

    private EdgeService edge() {
        ShadowSettings.setCanDrawOverlays(true);
        new Store(RuntimeEnvironment.getApplication()).setEdgePanel(true);
        EdgeService s = Robolectric.buildService(EdgeService.class).create().get();
        Fakes.idle(100);
        return s;
    }

    private static View pull(EdgeService s) {
        View handle = field(s, "handle");
        Fakes.touch(handle, MotionEvent.ACTION_DOWN, 20, 100);
        for (int i = 1; i <= 5; i++) {
            Fakes.idle(16);
            Fakes.touch(handle, MotionEvent.ACTION_MOVE, 20 - i * 30, 100);
        }
        Fakes.touch(handle, MotionEvent.ACTION_UP, -130, 100);
        Fakes.idle(800);
        View root = field(s, "panelRoot");
        Assert.assertNotNull("a swipe from the handle did not open the panel", root);
        return root;
    }

    private static void closed(EdgeService s, View root, String how) {
        Fakes.idle(800);
        Assert.assertNull(how + " did not close the panel", field(s, "panelRoot"));
        Assert.assertFalse("it stayed on the screen", root.isAttachedToWindow());
    }

    @Test
    public void edgePanelClosesLikeEverythingElse() {
        Robolectric.buildActivity(Launcher.class).setup();
        Fakes.idle(800);
        Apps known = Apps.live;
        Assert.assertNotNull(known);
        EdgeService s = edge();
        View root = pull(s);
        root.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        root.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        closed(s, root, "Back");
        root = pull(s);
        s.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
        closed(s, root, "Home");
        root = pull(s);
        EdgeService.close();
        closed(s, root, "coming home");
        root = pull(s);
        float w = root.getWidth(), y = root.getHeight() / 2f;
        Fakes.swipe(root, w - 200, y, w - 20, y, 100);
        closed(s, root, "a swipe to its edge");
        root = pull(s);
        Fakes.tap(root, 100, y);
        closed(s, root, "a tap beside it");
        s.onDestroy();
        Assert.assertNull(ReflectionHelpers.getStaticField(EdgeService.class, "running"));
    }

    // ---------------------------------------------------------------- 6.0: the list, its search, the themes

    private static List<String> found(SettingsActivity a, String words) {
        android.widget.EditText q = field(a, "query");
        q.setText(words);
        Fakes.idle(200);
        List<String> out = new ArrayList<>();
        texts(field(a, "found"), out);
        return out;
    }

    private static void texts(View v, List<String> out) {
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    @Test
    public void searchFindsSettingsByAnyWordAndLeadsToThem() {
        SettingsActivity a = open(null).get();
        Assert.assertEquals("Параллакс", found(a, "параллакс").get(0));
        Assert.assertTrue(found(a, "затемнение обоев").contains("Обои на столе"));
        Assert.assertTrue("a synonym", found(a, "бэкап").contains("Сохранить в файл"));
        Assert.assertTrue("a value", found(a, "гироскоп").contains("Параллакс"));
        Assert.assertTrue("another keyboard", found(a, "gfhfkkfrc").contains("Параллакс"));
        Assert.assertTrue("a theme", found(a, "неон").contains("Тема «Неон»"));
        Assert.assertTrue("something done elsewhere", found(a, "переименовать").contains("Переименовать приложение"));
        Assert.assertTrue(found(a, "ъъъъ").contains("Ничего не нашлось"));
        found(a, "глубина");
        View row = named(field(a, "found"), "Глубина значков");
        while (!row.hasOnClickListeners()) row = (View) row.getParent();
        row.performClick();
        Fakes.idle(1500);
        Assert.assertEquals("gestures", field(a, "section"));
        Assert.assertEquals("the search is still open", 0, ((android.widget.EditText) field(a, "query")).length());
        View there = named(field(a, "list"), "Глубина значков");
        int[] at = new int[2];
        there.getLocationInWindow(at);
        Assert.assertTrue("the row is not in sight: " + at[1], at[1] > 150 && at[1] < 2200);
        // everything the search names is really there
        a = open(null).get();
        List<Pages.Hit> all = ReflectionHelpers.callInstanceMethod(a, "index");
        Assert.assertTrue("only " + all.size(), all.size() > 90);
        for (String page : PAGES) {
            if (page == null) continue;
            SettingsActivity p = open(page).get();
            for (Pages.Hit h : all) {
                if (!page.equals(h.page) || h.hint != null || h.title.startsWith("Тема «")) continue;
                Assert.assertNotNull("«" + h.title + "» is not on its page " + page, ((Pages) field(p, "pages")).find(h.title));
            }
        }
    }

    @Test
    public void aMenuOpensAtTheRowAndBackClosesOnlyIt() {
        SettingsActivity a = open("home").get();
        Store s = new Store(a);
        tapRow(a, "Сетка");
        PickMenu m = field(a, "menu");
        Assert.assertNotNull(m);
        a.onBackPressed();
        Fakes.idle(300);
        Assert.assertNull("the menu is still there", m.getParent());
        Assert.assertEquals("Back left the page", "home", field(a, "section"));
        tapRow(a, "Сетка");
        m = field(a, "menu");
        View row = named(m, "4 × 5");
        while (!row.hasOnClickListeners()) row = (View) row.getParent();
        row.performClick();
        Fakes.idle(400);
        Assert.assertEquals(4, s.cols());
        Assert.assertEquals(5, s.rows());
        Assert.assertNotNull("the row does not show the new value", named(field(a, "list"), "4 × 5"));
        a.onBackPressed();
        Fakes.idle(700);
        Assert.assertNull(field(a, "section"));
    }

    @Test
    public void rowsWithoutSenseFoldAway() {
        SettingsActivity a = open("dock").get();
        Pages p = field(a, "pages");
        Assert.assertNotNull(p.find("Высота"));
        Kit.Segments s = (Kit.Segments) named(field(a, "list"), "Спрятан").getParent();
        ((ViewGroup) s).getChildAt(2).performClick();
        Fakes.idle(600);
        Assert.assertEquals(2, new Store(a).dockStyle());
        for (String t : new String[]{"Высота", "Значков", "Скругление дока"}) Assert.assertNull(t, p.find(t));
        ((ViewGroup) s).getChildAt(0).performClick();
        Fakes.idle(600);
        Assert.assertNotNull(p.find("Скругление дока"));
    }

    @Test
    public void aThemeIsPutOnAndOnesOwnLookComesBack() {
        Store s = new Store(RuntimeEnvironment.getApplication());
        s.setShape(2);
        s.setIconPct(117);
        s.setFont(3);
        java.util.Map<String, Object> own = s.keep(Styles.KEYS);
        SettingsActivity a = open("themes").get();
        List<Styles.Theme> cards = field(a, "cards");
        Assert.assertNull("one's own look has to be the first card", cards.get(0));
        Assert.assertNotNull(named(field(a, "list"), "Свой вид"));
        Pager c = field(a, "carousel");
        for (int i = 1; i < cards.size(); i++) {
            c.snapToPage(i, true);
            Fakes.idle(500);
            Assert.assertNotNull(cards.get(i).name, named(field(a, "list"), cards.get(i).name));
            named(field(a, "list"), "Поставить").performClick();
            Fakes.idle(200);
            Assert.assertEquals(cards.get(i).name + " is not on", i - 1, Styles.theme(s));
            Assert.assertNotNull(named(field(a, "list"), "Стоит сейчас"));
        }
        // the button leads one step back, the first card to one's own look
        named(field(a, "list"), "Вернуть прежний").performClick();
        Fakes.idle(600);
        Assert.assertEquals(cards.size() - 3, Styles.theme(s));
        a = open("themes").get();   // another day
        cards = field(a, "cards");
        Assert.assertNull(cards.get(0));
        ((Pager) field(a, "carousel")).snapToPage(0, true);
        Fakes.idle(700);
        named(field(a, "list"), "Поставить").performClick();
        Fakes.idle(300);
        Assert.assertEquals(own, s.keep(Styles.KEYS));
    }

    /** The wallpaper of a theme replaces one's own only when that can be brought back, or after a question. */
    @Test
    public void aThemesWallpaperGoesAndOnesOwnComesBack() throws Exception {
        SettingsActivity a = open("themes").get();
        View walls = named(a.getWindow().getDecorView(), "Обои темы");
        walls.performClick();
        Fakes.idle(300);
        ((Pager) field(a, "carousel")).snapToPage(2, true);
        Fakes.idle(700);
        named(field(a, "list"), "Поставить").performClick();
        Dialog d = ShadowDialog.getLatestDialog();
        Assert.assertTrue("a wallpaper nobody can bring back is replaced without a question", d != null && d.isShowing());
        d.dismiss();
        Assert.assertFalse(WallLayer.themed(a));
        // the launcher runs and has read the wallpaper: it can be put aside
        Launcher l = Robolectric.buildActivity(Launcher.class).setup().get();
        Fakes.idle(300);
        d = ShadowDialog.getLatestDialog();
        if (d != null && d.isShowing()) d.dismiss();
        Bitmap own = Bitmap.createBitmap(108, 234, Bitmap.Config.ARGB_8888);
        own.eraseColor(0xFF20A040);
        ReflectionHelpers.setField(l.home.wall, "sharp", own);
        named(field(a, "list"), "Поставить").performClick();
        until(() -> WallLayer.themed(a));
        Assert.assertEquals(2, Styles.theme(new Store(a)));
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        Bitmap set = android.graphics.BitmapFactory.decodeFile(WallLayer.ownCopy(a).getPath(), o);
        Assert.assertTrue("the theme's wallpaper is not there: " + set.getWidth(), set.getWidth() > 500);
        // another theme on top: one's own wallpaper stays the one from before both
        ((Pager) field(a, "carousel")).snapToPage(3, true);
        Fakes.idle(700);
        ReflectionHelpers.setField(l.home.wall, "sharp", set);
        named(field(a, "list"), "Поставить").performClick();
        until(() -> Styles.theme(new Store(a)) == 3 && !java.util.Arrays.asList(threads()).contains("theme-wallpaper"));
        Assert.assertTrue(WallLayer.bringBack(a));
        Bitmap back = android.graphics.BitmapFactory.decodeFile(WallLayer.ownCopy(a).getPath(), o);
        Assert.assertEquals(108, back.getWidth());
        Assert.assertFalse(WallLayer.themed(a));
        Assert.assertFalse("it can be brought back only once", WallLayer.bringBack(a));
    }

    /** "Из галереи" opened the files window; a phone without the photo window goes on to the next one. */
    @Test
    public void picturesComeFromTheGallery() {
        SettingsActivity a = open(null).get();
        Assert.assertTrue(U.pickPicture(a, 15));
        Assert.assertEquals(android.provider.MediaStore.ACTION_PICK_IMAGES,
                Shadows.shadowOf(a).getNextStartedActivityForResult().intent.getAction());
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        Assert.assertFalse(U.pickPicture(a, 15));
    }

    private static String[] threads() {
        Thread[] all = new Thread[Thread.activeCount() + 20];
        int n = Thread.enumerate(all);
        String[] names = new String[n];
        for (int i = 0; i < n; i++) names[i] = all[i].getName();
        return names;
    }

    private static void until(java.util.function.BooleanSupplier b) throws InterruptedException {
        for (int i = 0; i < 1500 && !b.getAsBoolean(); i++) {
            Thread.sleep(10);
            Fakes.idle();
        }
        Assert.assertTrue("it never happened", b.getAsBoolean());
    }
}
