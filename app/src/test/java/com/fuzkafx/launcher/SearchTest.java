package com.fuzkafx.launcher;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.provider.ContactsContract;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

/** The search field: sums, money, numbers to call, people, settings and apps. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SearchTest {
    private static String calc(String q) {
        Search.Result r = Search.calc(q);
        return r == null ? null : r.title.replace('\u00A0', ' ').replace('\u202F', ' ');
    }

    @Test
    public void sums() {
        String[][] t = {{"2+2", "= 4"}, {"200+10%", "= 220"}, {"200 - 10%", "= 180"}, {"200*10%", "= 20"}, {"10% от 500", "= 50"},
                {"15% of 200", "= 30"}, {"100+20%+5", "= 125"}, {"(100+50)*2", "= 300"}, {"2^10", "= 1 024"}, {"5х3", "= 15"}, {"5 x 3", "= 15"},
                {"1 000+5", "= 1 005"}, {"1 000 000 / 4", "= 250 000"}, {"2,5+1", "= 3,5"}, {"10/4", "= 2,5"}, {"-5+3", "= -2"},
                {"7:2", "= 3,5"}, {"100-(10+5%)", "= 89,5"}, {"0,1+0,2", "= 0,3"}};
        for (String[] p : t) Assert.assertEquals("«" + p[0] + "»", p[1], calc(p[0]));
        for (String q : new String[]{"50%", "5", "телефон", "2+", "1/0", "8", "2 3", "-5"}) Assert.assertNull("«" + q + "»", calc(q));
    }

    private static Context withRates() {
        Context c = RuntimeEnvironment.getApplication();
        c.getSharedPreferences("rates", 0).edit().putLong("at", System.currentTimeMillis())
                .putString("json", "{\"rates\":{\"USD\":1,\"KZT\":500,\"RUB\":100,\"EUR\":0.5,\"UZS\":12000}}").apply();
        return c;
    }

    @Test
    public void money() {
        Context c = withRates();
        String[][] t = {{"100 usd в тенге", "= 50 000 KZT"}, {"$100 в рублях", "= 10 000 RUB"}, {"$ 5 в тг", "= 2 500 KZT"},
                {"10 евро в долларах", "= 20 USD"}, {"100 долларов в рубли", "= 10 000 RUB"}, {"1 000 тенге в usd", "= 2 USD"},
                {"100 €", "= 20 000 RUB"}, {"500 рублей", "= 5 USD"}, {"2 бакса в сумах", "= 24 000 UZS"}};
        for (String[] p : t) {
            Search.Result r = Search.currency(c, p[0]);
            Assert.assertNotNull("«" + p[0] + "»", r);
            Assert.assertEquals("«" + p[0] + "»", p[1], r.title.replace('\u00A0', ' ').replace('\u202F', ' '));
        }
        for (String q : new String[]{"телеграм", "2+2", "5 яблок", "100", "3 рыбы"}) Assert.assertNull("«" + q + "»", Search.currency(c, q));
    }

    @Test
    public void numbersToCall() {
        String[][] t = {{"+77011234567", "+77011234567"}, {"8 701 123-45-67", "87011234567"}, {"8 (701) 123 45 67", "87011234567"},
                {"112", "112"}, {"123-45-67", "1234567"}, {"87011234567", "87011234567"}};
        for (String[] p : t) {
            Search.Result r = Search.phone(p[0]);
            Assert.assertNotNull("«" + p[0] + "»", r);
            Assert.assertEquals(Intent.ACTION_DIAL, r.intent.getAction());
            Assert.assertEquals(p[1], r.intent.getData().getSchemeSpecificPart());
        }
        for (String q : new String[]{"12", "2025-1990", "2+2", "100", "телефон", "1000*5", "+", "200-10%"}) {
            Assert.assertNull("«" + q + "»", Search.phone(q));
        }
        // a phone number is not worked out as a sum
        for (Search.Result r : Search.find(RuntimeEnvironment.getApplication(), "8-701-123-45-67")) Assert.assertNotEquals(Search.ANSWER, r.kind);
    }

    @Test
    public void phoneSettings() {
        Assert.assertEquals("Wi-Fi", Search.settings("вайфай").get(0).title);
        Assert.assertEquals("Настройки лаунчера", Search.settings("лаунчер").get(0).sub);
        boolean hit = false;
        for (Search.Result r : Search.find(RuntimeEnvironment.getApplication(), "dfqafq")) hit |= r.title.equals("Wi-Fi");
        Assert.assertTrue("not found in the other layout", hit);
    }

    /** Three people, found by the beginning of a word of their name or by number, as the phone does it. */
    public static class People extends ContentProvider {
        static int asked;

        @Override public boolean onCreate() { return true; }

        @Override
        public Cursor query(Uri uri, String[] cols, String sel, String[] args, String order) {
            asked++;
            String q = uri.getLastPathSegment().toLowerCase();
            MatrixCursor c = new MatrixCursor(cols);
            String[][] all = {{"1", "Иван Петров", "+7 701 111-22-33"}, {"2", "Ивета", "+7 702 000-00-00"}, {"3", "Мама", "+7 705 555-55-55"}};
            for (String[] p : all) {
                if ((" " + p[1].toLowerCase()).contains(" " + q)) c.addRow(new Object[]{p[0], p[1], p[2], null});
            }
            return c;
        }

        @Override public String getType(Uri uri) { return null; }
        @Override public Uri insert(Uri uri, ContentValues v) { return null; }
        @Override public int delete(Uri uri, String s, String[] a) { return 0; }
        @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    }

    private static void texts(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    private static List<String> texts(View v) {
        List<String> out = new ArrayList<>();
        texts(v, out);
        return out;
    }

    private static void settle() throws InterruptedException {
        Fakes.idle(200);
        Thread.sleep(150);   // the thread that reads the contacts
        Fakes.idle(50);
    }

    @Test
    public void typingInTheList() throws Exception {
        Fakes.phone();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CONTACTS);
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, new People());
        withRates();
        Launcher l = Robolectric.buildActivity(Launcher.class).setup().get();
        Fakes.idle(1500);
        HomeRoot h = l.home;
        Fakes.swipe(h, h.getWidth() / 2f, h.getHeight() * 0.7f, h.getWidth() / 2f, h.getHeight() * 0.3f, 200);
        DrawerView d = h.drawer;
        EditText field = ReflectionHelpers.getField(d, "search");
        View found = ReflectionHelpers.getField(d, "found"), quick = ReflectionHelpers.getField(d, "quick");
        View grid = ReflectionHelpers.getField(d, "grid"), body = ReflectionHelpers.getField(d, "body");
        View rest = ReflectionHelpers.getField(d, "rest"), empty = ReflectionHelpers.getField(d, "empty");
        int whole = body.getHeight();

        field.setText("телеграм");
        settle();
        List<Apps.Entry> shown = ReflectionHelpers.getField(d, "shown");
        Assert.assertEquals("Telegram", shown.get(0).label.toString());
        Assert.assertTrue("the apps still take the whole height", body.getHeight() < whole / 2);
        Assert.assertTrue("the web row is not under the apps", rest.getTop() >= body.getBottom());

        // people come later and do not move the apps
        field.setText("ив");
        Fakes.idle(16);
        int top = body.getTop();
        settle();
        List<String> t = texts(found);
        Assert.assertTrue("no people: " + t, t.contains("Иван Петров") && t.contains("Ивета"));
        Assert.assertEquals("the apps moved when the people came", top, body.getTop());
        // the next letter: those who still fit stay at once, without waiting for the phone book
        People.asked = 0;
        field.setText("иван");
        Fakes.idle(16);
        Assert.assertEquals("asked for every letter", 0, People.asked);
        t = texts(found);
        Assert.assertTrue("the row blinked: " + t, t.contains("Иван Петров") && !t.contains("Ивета"));
        settle();
        Assert.assertEquals(1, People.asked);
        // the wrong layout
        field.setText("vfvf");
        settle();
        Assert.assertTrue(texts(found).toString(), texts(found).contains("Мама"));

        field.setText("200+10%");
        settle();
        Assert.assertTrue(texts(quick).toString(), texts(quick).contains("= 220"));
        Assert.assertTrue("the answer is not above the apps", quick.getBottom() <= rest.getTop());
        field.setText("87011112233");
        settle();
        Assert.assertTrue(texts(quick).toString(), texts(quick).get(0).startsWith("Позвонить"));
        Assert.assertNotEquals(View.VISIBLE, empty.getVisibility());

        field.setText("щщщщщ");
        settle();
        Assert.assertEquals(View.VISIBLE, empty.getVisibility());
        h.draw(new Canvas(Bitmap.createBitmap(h.getWidth(), h.getHeight(), Bitmap.Config.ARGB_8888)));

        field.setText("");
        settle();
        Assert.assertEquals("the list did not come back whole", whole, body.getHeight());
        Assert.assertEquals(View.GONE, rest.getVisibility());
        Assert.assertEquals(20, ((List<?>) ReflectionHelpers.getField(d, "shown")).size());
        Assert.assertTrue(grid.getHeight() > 0);
        h.onBack();
        Fakes.idle(800);
        Assert.assertNotEquals(View.VISIBLE, d.getVisibility());
    }

    /** The question about contacts goes away for good once it has been answered with no. */
    @Test
    public void refusedContactsAreNotAskedForAgain() {
        Context c = RuntimeEnvironment.getApplication();
        boolean ask = false;
        for (Search.Result r : Search.find(c, "мама")) ask |= r.kind == Search.ASK;
        Assert.assertTrue(ask);
        new Store(c).setContactsRefused(true);
        for (Search.Result r : Search.find(c, "мама")) Assert.assertNotEquals(Search.ASK, r.kind);
    }
}
