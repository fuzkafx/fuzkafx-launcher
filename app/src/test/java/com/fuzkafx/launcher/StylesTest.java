package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Bitmap;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The ready looks, and the small pictures of the home screen in them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StylesTest {
    private Context c;
    private Store s;

    @Before
    public void phone() {
        Fakes.phone();
        c = RuntimeEnvironment.getApplication();
        s = new Store(c);
    }

    @Test
    public void everyStyleIsKnownAgain() {
        for (int i = 0; i < Styles.NAMES.length; i++) {
            s.putBack(Styles.style(i));
            Assert.assertEquals(Styles.NAMES[i], i, Styles.current(s));
        }
        // set up by hand it is the nearest one
        s.putBack(Styles.style(2));
        s.setFrost(70);
        s.setGlass(50);
        Assert.assertEquals(2, Styles.current(s));
    }

    @Test
    public void everyThemeIsKnownAgainAndNoTwoAreAlike() {
        Assert.assertEquals("a fresh launcher wears the first one", 0, Styles.theme(s));
        for (int i = 0; i < Styles.THEMES.length; i++) {
            s.putBack(Styles.THEMES[i].sets);
            Assert.assertEquals(Styles.THEMES[i].name, i, Styles.theme(s));
            Set<String> free = new HashSet<>(Styles.THEMES[i].sets.keySet());
            free.removeAll(java.util.Arrays.asList(Styles.KEYS));
            Assert.assertTrue("not taken back with the theme: " + free, free.isEmpty());
        }
        s.setIconPct(120);
        Assert.assertEquals("the size is not a part of a theme", Styles.THEMES.length - 1, Styles.theme(s));
        s.setShape(6);
        Assert.assertEquals(-1, Styles.theme(s));
    }

    @Test
    public void aLookTravelsAsAFile() throws Exception {
        s.setShape(4);
        s.setLabelSp(14);
        s.setSeedColor(0xFF123456);
        s.setLabels(false);
        Map<String, Object> look = s.keep(Styles.KEYS);
        String file = Backup.exportKeys(c, "fuzkafx-theme", Styles.KEYS);
        Assert.assertEquals(look, Styles.read(file));
        s.putBack(Styles.THEMES[4].sets);
        s.setFont(2);
        s.setLabels(true);
        Assert.assertTrue(Backup.restoreKeys(c, "fuzkafx-theme", file, Styles.KEYS));
        Assert.assertEquals("what the file does not name has to be as at the start", look, s.keep(Styles.KEYS));
        Assert.assertFalse(Backup.restoreKeys(c, "fuzkafx-theme", "{\"format\":\"other\"}", Styles.KEYS));
    }

    private interface Ask {
        void ask(java.util.function.Consumer<Bitmap> to);
    }

    /** Waits for a picture: it is painted on a thread of its own. */
    private static Bitmap got(Mini m, Ask a) {
        Bitmap[] out = new Bitmap[1];
        a.ask(b -> out[0] = b);
        while (m.work(0)) { }   // the smallest portions there are
        for (int i = 0; i < 1000 && out[0] == null; i++) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            Fakes.idle();
        }
        Assert.assertNotNull("the picture never came", out[0]);
        return out[0].copy(Bitmap.Config.ARGB_8888, false);
    }

    private static int colours(Bitmap b) {
        Set<Integer> all = new HashSet<>();
        for (int y = 0; y < b.getHeight(); y += 3) for (int x = 0; x < b.getWidth(); x += 3) all.add(b.getPixel(x, y));
        return all.size();
    }

    private static int differ(Bitmap a, Bitmap b) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) if (a.getPixel(x, y) != b.getPixel(x, y)) n++;
        return n;
    }

    /** The pictures show each look, and the launcher's own look is as it was after them. */
    @Test
    public void picturesOfOtherLooks() {
        Item it = new Item(Item.APP);
        it.comp = Fakes.key("com.whatsapp");
        it.id = 1;
        it.page = 0;
        Item clock = new Item(Item.BUILTIN);
        clock.comp = BuiltinView.CLOCK;
        clock.id = 2;
        clock.page = 0;
        clock.y = 1;
        clock.w = 4;
        clock.h = 1;
        Item dock = new Item(Item.APP);
        dock.comp = Fakes.key("com.example.phone");
        dock.id = 3;
        dock.page = Item.DOCK;
        s.save(java.util.Arrays.asList(it, clock, dock));
        Look.update(c, s);
        Mini m = new Mini(c, Apps.like(c), new Mini.Screen(1080, 2340, 0, 90, 0, 60));
        Mini.Wall w = Mini.Wall.drawn(8, 540, 1170);
        Map<String, Integer> before = look();
        Bitmap[] all = new Bitmap[Styles.THEMES.length];
        for (int i = 0; i < all.length; i++) {
            final int n = i;
            all[i] = got(m, to -> m.desk(Styles.THEMES[n].sets, w, false, 300, to));
            Assert.assertEquals(650, all[i].getHeight());
            for (int k = 0; k < i; k++) Assert.assertTrue(i + " looks like " + k, differ(all[i], all[k]) > 300);
        }
        Assert.assertEquals("the look of the launcher was left changed", before, look());
        // the names under the icons are there
        Map<String, Object> bare = new HashMap<>(Styles.THEMES[0].sets);
        Bitmap with = got(m, to -> m.desk(bare, w, false, 540, to));
        bare.put("labels", false);
        Assert.assertTrue("no names under the icons", differ(with, got(m, to -> m.desk(bare, w, false, 540, to))) > 200);
        // tiles: every style and every shape is another picture
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < Styles.PACK; i++) {
            final int n = i;
            Bitmap b = got(m, to -> m.icon(Styles.style(n), w, m.sample(), 144, to));
            Assert.assertTrue(Styles.NAMES[i] + " is empty", colours(b) > 40);
            seen.add(java.util.Arrays.hashCode(pixels(b)));
        }
        for (int i = 1; i < Shapes.NAMES.length; i++) {
            final int n = i;
            seen.add(java.util.Arrays.hashCode(pixels(got(m, to -> m.icon(Collections.singletonMap("shape", n), w, m.sample(), 144, to)))));
        }
        Assert.assertEquals(Styles.PACK + Shapes.NAMES.length - 1, seen.size());
        Assert.assertTrue(colours(got(m, to -> m.folder(Collections.singletonMap("folderTile", 1), w, 144, to))) > 40);
        Assert.assertTrue(colours(got(m, to -> m.clock(Collections.singletonMap("clockStyle", 2), w, 144, to))) > 40);
        // without access to the wallpaper there are its colours at least
        Assert.assertTrue(colours(got(m, to -> m.desk(null, new Mini.Wall(null, null, w.colors, false), false, 200, to))) > 40);
        Assert.assertEquals(before, look());
    }

    private static int[] pixels(Bitmap b) {
        int[] p = new int[b.getWidth() * b.getHeight()];
        b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return p;
    }

    private static Map<String, Integer> look() {
        Map<String, Integer> m = new HashMap<>();
        m.put("style", Look.iconStyle);
        m.put("shape", Look.shape);
        m.put("tint", Look.tint);
        m.put("mode", Look.glassMode);
        m.put("logo", Look.logoColor);
        m.put("label", Look.labelColor);
        m.put("accent", Look.accent(500));
        m.put("font", Look.labelFont.hashCode());
        m.put("glass", Math.round(Look.glass * 100));
        return m;
    }

    /** A plate of the palette style is light or dark as asked, and the words on glass stay readable. */
    @Test
    public void lightAndDarkPlates() {
        s.setIconStyle(1);
        s.setColorSource(1);
        s.setSeedColor(0xFFF5A3C0);
        Look.update(c, s, false);
        int auto = Look.plate, words = Look.onGlass;
        s.setPlates(2);
        Look.values(s);
        Assert.assertEquals("over a dark wallpaper the plates are dark by themselves", auto, Look.plate);
        s.setPlates(1);
        Look.values(s);
        Assert.assertTrue(Look.luminance(Look.plate) > 0.75f && Look.luminance(Look.logoColor) < 0.4f);
        Assert.assertEquals("the widgets' words are on the wallpaper's glass", words, Look.onGlass);
    }
}
