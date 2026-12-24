package com.fuzkafx.launcher;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * A single-colour glyph made from an app's own icon, for apps the pack has no logo for (most apps
 * on phones the pack was not drawn for). The picture is read as light and dark: what stands out
 * from the icon's background becomes the glyph, the background becomes clear glass.
 */
final class AutoGlyph {
    private AutoGlyph() {}

    private static final int S = 144;

    private static final java.util.Map<String, Bitmap> CACHE = new java.util.HashMap<>();
    private static final Bitmap NONE = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8);

    /**
     * The glyph for one app, made once per installed version: the list of apps is reloaded often
     * (some skins redraw their clock and calendar icons every minute), and making the glyph again
     * each time made those icons blink.
     */
    static Drawable of(Resources res, String key, Drawable icon) {
        Bitmap b = CACHE.get(key);
        if (b == null) {
            Drawable d = make(res, icon);
            b = d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : NONE;
            // one entry per app: the version before an update goes (the cache kept every one)
            int at = key.lastIndexOf('@');
            if (at > 0) {
                String pre = key.substring(0, at + 1);
                CACHE.keySet().removeIf(k -> k.startsWith(pre));
            }
            CACHE.put(key, b);
        }
        return b == NONE ? null : new BitmapDrawable(res, b);
    }

    /** The glyph as a white picture with alpha (tint it), or null when nothing readable came out. */
    static Drawable make(Resources res, Drawable icon) {
        long t0 = Perf.now();
        try {
            return makeNow(res, icon);
        } finally {
            Perf.job("Силуэт значка (главный поток)", Perf.since(t0));
        }
    }

    private static Drawable makeNow(Resources res, Drawable icon) {
        try {
            Bitmap src = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(src);
            boolean layered = false;
            if (icon instanceof AdaptiveIconDrawable) {
                AdaptiveIconDrawable a = (AdaptiveIconDrawable) icon;
                Drawable fg = a.getForeground();
                if (fg != null) {
                    // the foreground layer is 108 dp with the middle 72 dp visible: show that middle
                    int over = S / 4;
                    fg.setBounds(-over, -over, S + over, S + over);
                    fg.draw(c);
                    layered = true;
                }
            }
            if (!layered) {
                icon.setBounds(0, 0, S, S);
                icon.draw(c);
            }
            int[] px = new int[S * S];
            src.getPixels(px, 0, S, 0, 0, S, S);
            int clear = 0;
            for (int p : px) if ((p >>> 24) < 40) clear++;
            if (layered && clear < S * S / 12) {
                // a foreground that fills its whole layer is a full picture: read the whole icon instead
                src.eraseColor(0);
                AdaptiveIconDrawable a = (AdaptiveIconDrawable) icon;
                Drawable bg = a.getBackground(), fg = a.getForeground();
                int over = S / 4;
                if (bg != null) {
                    bg.setBounds(-over, -over, S + over, S + over);
                    bg.draw(c);
                }
                fg.setBounds(-over, -over, S + over, S + over);
                fg.draw(c);
                src.getPixels(px, 0, S, 0, 0, S, S);
                clear = 0;
                for (int p : px) if ((p >>> 24) < 40) clear++;
            }
            float[] lum = new float[px.length];
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                lum[i] = (0.299f * ((p >> 16) & 0xFF) + 0.587f * ((p >> 8) & 0xFF) + 0.114f * (p & 0xFF)) / 255f;
            }
            int[] out = new int[px.length];
            int solid = 0;
            int opaque = 0;
            for (int p : px) if ((p >>> 24) > 200) opaque++;
            // transparent around, but the opaque part is a big plate (a rounded tile in an old-style
            // icon): that plate is the background, the drawing on it is the glyph
            boolean plate = clear > S * S / 5 && opaque > S * S * 45 / 100;
            if (clear > S * S / 5 && !plate) {
                // a shape on a clear background: the shape itself, its lighter parts stronger
                float lo = 1f, hi = 0f;
                for (int i = 0; i < px.length; i++) {
                    if ((px[i] >>> 24) < 128) continue;
                    lo = Math.min(lo, lum[i]);
                    hi = Math.max(hi, lum[i]);
                }
                float span = Math.max(0.05f, hi - lo);
                boolean flat = hi - lo < 0.18f;
                for (int i = 0; i < px.length; i++) {
                    int a = px[i] >>> 24;
                    float k = flat ? 1f : 0.42f + 0.58f * (lum[i] - lo) / span;
                    int v = U.clamp(Math.round(a * Math.max(0f, Math.min(1f, k))), 0, 255);   // faint shadows outside the range made white halos
                    out[i] = (v << 24) | 0xFFFFFF;
                    if (v > 96) solid++;
                }
            } else {
                // a full tile: its background is the colour along the edge; what differs is the glyph
                int[] er = new int[px.length], eg = new int[px.length], eb = new int[px.length];
                int n = 0, inset = S / 9;
                if (plate) {
                    // the plate's colour: the most common colour of its opaque pixels (the median)
                    for (int p : px) {
                        if ((p >>> 24) <= 200) continue;
                        er[n] = (p >> 16) & 0xFF;
                        eg[n] = (p >> 8) & 0xFF;
                        eb[n] = p & 0xFF;
                        n++;
                    }
                } else {
                    for (int i = inset; i < S - inset; i++) {
                        for (int at : new int[]{inset * S + i, (S - 1 - inset) * S + i, i * S + inset, i * S + S - 1 - inset}) {
                            er[n] = (px[at] >> 16) & 0xFF;
                            eg[n] = (px[at] >> 8) & 0xFF;
                            eb[n] = px[at] & 0xFF;
                            n++;
                        }
                    }
                }
                java.util.Arrays.sort(er, 0, n);
                java.util.Arrays.sort(eg, 0, n);
                java.util.Arrays.sort(eb, 0, n);
                int br = er[n / 2], bgc = eg[n / 2], bb = eb[n / 2];
                // how far each pixel's colour is from the background colour (not only lighter or
                // darker: a white mark on a yellow tile differs in colour, hardly in lightness)
                float[] dist = new float[px.length];
                float far = 0f;
                for (int i = 0; i < px.length; i++) {
                    int dr = ((px[i] >> 16) & 0xFF) - br, dg = ((px[i] >> 8) & 0xFF) - bgc, db = (px[i] & 0xFF) - bb;
                    dist[i] = (float) Math.sqrt(dr * dr + dg * dg + db * db) / 441.7f;
                    far = Math.max(far, dist[i]);
                }
                if (far < 0.1f) return null;   // one flat colour: nothing to show
                for (int i = 0; i < px.length; i++) {
                    float d = dist[i] / far;
                    d = d < 0.18f ? 0f : Math.min(1f, (d - 0.18f) / 0.5f);
                    int v = U.clamp(Math.round(255 * d * ((px[i] >>> 24) / 255f)), 0, 255);
                    out[i] = (v << 24) | 0xFFFFFF;
                    if (v > 96) solid++;
                }
            }
            // almost nothing, or almost everything (a full picture): its light and dark as the glyph
            if (solid < S * S / 60 || solid > S * S * 3 / 4) {
                float lo = 1f, hi = 0f, sum = 0f;
                int cnt = 0;
                for (int i = 0; i < px.length; i++) {
                    if ((px[i] >>> 24) < 128) continue;
                    lo = Math.min(lo, lum[i]);
                    hi = Math.max(hi, lum[i]);
                    sum += lum[i];
                    cnt++;
                }
                if (cnt == 0 || hi - lo < 0.1f) return null;
                boolean flip = sum / cnt > 0.55f;   // mostly light: the dark parts are the drawing
                // a rounded tile, so the picture does not end in hard square corners
                float rad = S * 0.24f, m = S * 0.06f;
                for (int i = 0; i < px.length; i++) {
                    float k = (lum[i] - lo) / (hi - lo);
                    if (flip) k = 1f - k;
                    k = k < 0.25f ? 0f : (k - 0.25f) / 0.75f;
                    int x = i % S, y = i / S;
                    float qx = Math.max(0f, Math.max(m + rad - x, x - (S - 1 - m - rad)));
                    float qy = Math.max(0f, Math.max(m + rad - y, y - (S - 1 - m - rad)));
                    float edgeK = Math.max(0f, Math.min(1f, rad - (float) Math.hypot(qx, qy)));
                    if (x < m || y < m || x > S - 1 - m || y > S - 1 - m) edgeK = 0f;
                    int v = U.clamp(Math.round((px[i] >>> 24) * Math.max(0f, Math.min(1f, k)) * edgeK), 0, 255);
                    out[i] = (v << 24) | 0xFFFFFF;
                }
            }
            Bitmap g = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            g.setPixels(out, 0, S, 0, 0, S, S);
            src.recycle();
            return new BitmapDrawable(res, g);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }
}
