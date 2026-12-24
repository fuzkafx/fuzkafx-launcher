package com.fuzkafx.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.junit.Assert;

import java.io.InputStream;
import java.util.Locale;

/**
 * Reference pictures: the glass must look exactly as it did before an optimisation. Each picture a
 * test draws is compared with its reference in test resources (golden/NAME.png), pixel by pixel.
 */
final class Golden {
    private Golden() {}

    /** Fails when more than 0.2% of the pixels differ noticeably (any channel by more than 10). */
    static void check(String name, Bitmap now) throws Exception {
        Bitmap ref;
        try (InputStream in = Golden.class.getClassLoader().getResourceAsStream("golden/" + name + ".png")) {
            if (in == null) {
                System.out.println("golden " + name + ": нет эталона, пропущено");
                return;
            }
            ref = BitmapFactory.decodeStream(in);
        }
        Assert.assertEquals(name + ": другой размер", ref.getWidth() + "x" + ref.getHeight(), now.getWidth() + "x" + now.getHeight());
        int w = now.getWidth(), h = now.getHeight(), diff = 0, worst = 0;
        int[] a = new int[w], b = new int[w];
        for (int y = 0; y < h; y++) {
            ref.getPixels(a, 0, w, 0, y, w, 1);
            now.getPixels(b, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int d = 0;
                for (int s = 0; s <= 24; s += 8) d = Math.max(d, Math.abs(((a[x] >>> s) & 0xFF) - ((b[x] >>> s) & 0xFF)));
                worst = Math.max(worst, d);
                if (d > 10) diff++;
            }
        }
        float pct = 100f * diff / (w * h);
        System.out.println(String.format(Locale.US, "golden %s: отличается %.3f%% пикселей, наибольшая разница %d", name, pct, worst));
        Assert.assertTrue(name + ": картинка изменилась (" + pct + "% пикселей)", pct <= 0.2f);
    }
}
