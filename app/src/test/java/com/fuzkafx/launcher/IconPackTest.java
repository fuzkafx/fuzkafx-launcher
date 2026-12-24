package com.fuzkafx.launcher;

import android.content.ComponentName;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/** Icon packs: the table is read, and an app without an icon there is dressed in the pack's plate. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconPackTest {
    private static final String[] NAMES = {"plate", "plate_two", "cut", "gloss", "chat"};
    private static final ComponentName KNOWN = new ComponentName("com.chat", "com.chat.Main");
    private static final ComponentName OTHER = new ComponentName("com.other", "com.other.Main");

    /** Solid on the left quarter only: the mask of a pack, whose solid part is what goes. */
    private static final class LeftQuarter extends Drawable {
        @Override public void draw(Canvas c) {
            Paint p = new Paint();
            p.setColor(Color.BLACK);
            c.drawRect(getBounds().left, getBounds().top, getBounds().left + getBounds().width() / 4f, getBounds().bottom, p);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A pack's resources: only the pictures named above exist. */
    @SuppressWarnings("deprecation")
    private static Resources pictures() {
        Resources r = RuntimeEnvironment.getApplication().getResources();
        return new Resources(r.getAssets(), r.getDisplayMetrics(), r.getConfiguration()) {
            @Override public int getIdentifier(String name, String type, String pkg) {
                for (int i = 0; i < NAMES.length; i++) {
                    if (NAMES[i].equals(name) && "drawable".equals(type)) return i + 1;
                }
                return 0;
            }
            @Override public Drawable getDrawable(int id, Theme theme) {
                switch (NAMES[id - 1]) {
                    case "plate": return new ColorDrawable(Color.RED);
                    case "plate_two": return new ColorDrawable(Color.MAGENTA);
                    case "cut": return new LeftQuarter();
                    case "gloss": return new ColorDrawable(0x80FFFFFF);
                    default: return new ColorDrawable(Color.GREEN);
                }
            }
        };
    }

    private static IconPacks.Pack pack(String table) throws Exception {
        XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
        xp.setInput(new StringReader("<?xml version=\"1.0\"?><resources>" + table + "</resources>"));
        return new IconPacks.Pack(pictures(), "a.pack", xp);
    }

    private static int at(Drawable d, float x, float y) {
        Bitmap b = ((BitmapDrawable) d).getBitmap();
        return b.getPixel(Math.round(b.getWidth() * x), Math.round(b.getHeight() * y));
    }

    @Test
    public void appsOfThePackGetItsIcons() throws Exception {
        IconPacks.Pack p = pack("<item component=\"ComponentInfo{com.chat/.Main}\" drawable=\"chat\"/>"
                + "<item component=\"ComponentInfo{com.other/com.other.Main}\" drawable=\"not_there\"/>"
                + "<item component=\"broken\" drawable=\"chat\"/><item drawable=\"chat\"/><calendar component=\"x\"/>");
        Assert.assertEquals(Color.GREEN, ((ColorDrawable) p.icon(KNOWN)).getColor());
        Assert.assertNull("the table names a picture the pack does not have", p.icon(OTHER));
        Assert.assertNull(p.icon(new ComponentName("com.third", "com.third.Main")));
        Assert.assertNull("the pack does not say how to dress others", p.dressed(OTHER, new ColorDrawable(Color.BLUE)));
    }

    @Test
    public void othersAreDressed() throws Exception {
        IconPacks.Pack p = pack("<iconback img1=\"plate\"/><iconmask img1=\"cut\"/><scale factor=\"0.5\"/>");
        Drawable d = p.dressed(OTHER, new ColorDrawable(Color.BLUE));
        Assert.assertEquals("the plate around the icon", Color.RED, at(d, 0.9f, 0.9f));
        Assert.assertEquals("the icon, half the size", Color.BLUE, at(d, 0.5f, 0.5f));
        Assert.assertEquals(Color.BLUE, at(d, 0.27f, 0.27f));
        Assert.assertEquals(Color.RED, at(d, 0.22f, 0.5f));
        // no scale: the icon is whole and the mask cuts its left side, not the plate
        d = pack("<iconback img1=\"plate\"/><iconmask img1=\"cut\"/>").dressed(OTHER, new ColorDrawable(Color.BLUE));
        Assert.assertEquals(Color.RED, at(d, 0.1f, 0.5f));
        Assert.assertEquals(Color.BLUE, at(d, 0.3f, 0.5f));
        // only a mask: what is cut is empty
        d = pack("<iconmask img1=\"cut\"/>").dressed(OTHER, new ColorDrawable(Color.BLUE));
        Assert.assertEquals(0, Color.alpha(at(d, 0.1f, 0.5f)));
        // the gloss lies over everything
        d = pack("<iconupon img1=\"gloss\"/><scale factor=\"oops\"/>").dressed(OTHER, new ColorDrawable(Color.BLUE));
        int c = at(d, 0.5f, 0.5f);
        Assert.assertTrue(Integer.toHexString(c), Color.red(c) > 100 && Color.red(c) < 150 && Color.blue(c) > 250);
        Assert.assertNull("no icon to dress", p.dressed(OTHER, null));
    }

    @Test
    public void anAppKeepsItsPlateOfSeveral() throws Exception {
        IconPacks.Pack p = pack("<iconback img1=\"plate\" img2=\"plate_two\" note=\"chat\"/><scale factor=\"0.5\"/>");
        List<Integer> seen = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            ComponentName cn = new ComponentName("com.app" + i, "com.app" + i + ".Main");
            int a = at(p.dressed(cn, new ColorDrawable(Color.BLUE)), 0.05f, 0.05f);
            Assert.assertEquals(a, at(p.dressed(cn, new ColorDrawable(Color.BLUE)), 0.05f, 0.05f));
            if (!seen.contains(a)) seen.add(a);
        }
        Assert.assertEquals("both plates are used and nothing else", 2, seen.size());
        Assert.assertTrue(seen.contains(Color.RED) && seen.contains(Color.MAGENTA));
    }
}
