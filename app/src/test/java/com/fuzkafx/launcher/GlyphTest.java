package com.fuzkafx.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/** Draws sample icons and the glyphs AutoGlyph makes of them, side by side (glyphs.png). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlyphTest {
    private static Bitmap tile(int bg, int fg, String text, boolean round, boolean full) {
        int s = 192;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(bg);
        if (full) c.drawColor(bg);
        else c.drawRoundRect(new RectF(12, 12, s - 12, s - 12), round ? 40 : 8, round ? 40 : 8, p);
        p.setColor(fg);
        p.setTextSize(text.length() > 2 ? 60 : 96);
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, s / 2f, s / 2f + 34, p);
        return b;
    }

    private static Bitmap photo() {
        int s = 192;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            int r = (int) (128 + 120 * Math.sin(x / 17.0)), g = (int) (128 + 120 * Math.cos(y / 23.0)), bl = (x * y) % 255;
            b.setPixel(x, y, Color.rgb(r, g, bl));
        }
        return b;
    }

    @Test
    public void glyphs() throws Exception {
        android.content.res.Resources res = RuntimeEnvironment.getApplication().getResources();
        Bitmap[] srcs = {
                tile(0xFFC62828, 0xFFFFFFFF, "64", true, false),     // red tile, white text (AIDA64)
                tile(0xFFFFD600, 0xFFFFFFFF, "W", true, false),      // white on yellow
                tile(0xFF1565C0, 0xFF90CAF9, "Ab", true, false),     // light blue on blue
                tile(0xFFFFFFFF, 0xFF212121, "N", true, false),      // dark on white
                tile(0xFF2E7D32, 0xFFFFFFFF, "go", false, true),     // full square
                photo(),
        };
        int n = srcs.length, cell = 160;
        Bitmap out = Bitmap.createBitmap(cell * n, cell * 3, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFF3A3F47);
        for (int i = 0; i < n; i++) {
            Drawable plain = new BitmapDrawable(res, srcs[i]);
            // how Android hands over an old icon: wrapped as an adaptive one on a white background
            Drawable wrapped = new AdaptiveIconDrawable(new ColorDrawable(Color.WHITE),
                    new InsetDrawable(new BitmapDrawable(res, srcs[i]), 0.17f));
            plain.setBounds(i * cell + 16, 16, i * cell + cell - 16, cell - 16);
            plain.draw(c);
            Drawable[] gs = {AutoGlyph.make(res, plain), AutoGlyph.make(res, wrapped)};
            if (i < 4) for (int k = 0; k < 2; k++) {
                // a letter on a tile: the glyph is the letter, not the tile
                org.junit.Assert.assertNotNull("tile " + i + " gave no glyph", gs[k]);
                Bitmap gb = ((BitmapDrawable) gs[k]).getBitmap();
                int strong = 0, all = gb.getWidth() * gb.getHeight();
                for (int y = 0; y < gb.getHeight(); y++) for (int x = 0; x < gb.getWidth(); x++) {
                    if ((gb.getPixel(x, y) >>> 24) > 160) strong++;
                }
                System.out.println("glyph " + i + (k == 0 ? " plain" : " wrapped") + ": " + (100 * strong / all) + "% solid");
                org.junit.Assert.assertTrue("tile " + i + ": the whole plate became the glyph (" + strong * 100 / all + "%)",
                        strong < all * 30 / 100);
                org.junit.Assert.assertTrue("tile " + i + ": the letter is missing", strong > all / 100);
            }
            for (int k = 0; k < 2; k++) {
                int top = cell * (k + 1);
                Drawable g = gs[k];
                if (g == null) {
                    Paint p = new Paint();
                    p.setColor(0xFFFF5252);
                    c.drawLine(i * cell + 30, top + 30, i * cell + cell - 30, top + cell - 30, p);
                    System.out.println("glyph " + i + (k == 0 ? " plain" : " wrapped") + ": null");
                    continue;
                }
                g.setTint(0xFFE8F4FF);
                g.setBounds(i * cell + 16, top + 16, i * cell + cell - 16, top + cell - 16);
                g.draw(c);
            }
        }
        File dir = new File(System.getProperty("shots", "build/shots"));
        dir.mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(dir, "glyphs.png"))) {
            out.compress(Bitmap.CompressFormat.PNG, 100, fo);
        }
        Golden.check("glyphs", out);
    }
}
