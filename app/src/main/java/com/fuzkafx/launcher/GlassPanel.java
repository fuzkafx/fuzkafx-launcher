package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Glass for panels over the home screen (the icon menu, an open folder): the blurred wallpaper
 * behind the panel under a light tint, with a bright rim on top. Without the wallpaper a plain
 * graphite panel.
 */
final class GlassPanel extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), wall = new Paint(Paint.ANTI_ALIAS_FLAG
            | Paint.FILTER_BITMAP_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float rad;
    private final boolean dark;
    private final int tint;
    private final int[] a = new int[2], b = new int[2];
    private final Matrix m = new Matrix();
    private final RectF box = new RectF();
    private Bitmap of;

    /** Clear: hardly tinted, lighter than what is behind (open folders); otherwise a darker panel for text. */
    boolean clear;
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** radiusDp: corners; tint: a colour mixed into the glass (a folder's colour), 0 for none. */
    GlassPanel(Context c, Ramp rp, float radiusDp, int tint) {
        rad = U.dp(c, radiusDp);
        dark = rp.dark;
        this.tint = tint;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, U.dp(c, 1)));
    }

    /** Without a colour of its own. */
    GlassPanel(Context c, Ramp rp, float radiusDp) {
        this(c, rp, radiusDp, 0);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        box.set(bounds);
        box.inset(0.5f, 0.5f);
        rim.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                new int[]{dark ? 0x66FFFFFF : 0x99FFFFFF, dark ? 0x14FFFFFF : 0x26FFFFFF,
                        dark ? 0x2EFFFFFF : 0x40FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        // a soft light from the top edge fading down, as on curved glass
        sheen.setShader(new LinearGradient(0, bounds.top, 0, bounds.top + bounds.height() * 0.45f,
                new int[]{0x1FFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas c) {
        WallLayer wl = WallLayer.current;
        WallLayer.stills = !c.isHardwareAccelerated();
        Bitmap fb = wl == null ? null : wl.frostBitmap();
        boolean glass = false;
        // the wallpaper only when the home screen is really behind (dialogs in the launcher's own
        // settings showed the home wallpaper over the opaque settings page)
        if (wl != null && (!wl.isShown() || wl.getWindowVisibility() != android.view.View.VISIBLE)) fb = null;
        if (fb != null && getCallback() instanceof android.view.View) {
            android.view.View host = (android.view.View) getCallback();
            if (of != fb) {
                of = fb;
                wall.setShader(new BitmapShader(fb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            }
            WallLayer.asIf = -1;
            // on the screen, not in the window: dialogs are windows of their own
            wl.getLocationOnScreen(a);
            host.getLocationOnScreen(b);
            m.set(wl.frostMatrix());
            // the location on screen already includes the panel's own movement and scale (it is
            // growing or sliding in): screen = location + local x scale, so local = (screen - location) / scale
            m.postTranslate(a[0] - b[0], a[1] - b[1]);
            m.postScale(1f / Math.max(0.01f, host.getScaleX()), 1f / Math.max(0.01f, host.getScaleY()));
            WallLayer.watch(host);
            wall.getShader().setLocalMatrix(m);
            c.drawRoundRect(box, rad, rad, wall);
            glass = true;
        }
        int base = clear && glass ? (dark ? 0x1A000000 : 0x33FFFFFF)
                : dark ? (glass ? 0x5C18181C : 0xF21C1C1F) : (glass ? 0x8CF6F6F8 : 0xF5FBFBFC);
        if (tint != 0) {
            float k = dark ? 0.34f : 0.24f;
            int r = Math.round(((base >> 16) & 0xFF) * (1 - k) + ((tint >> 16) & 0xFF) * k);
            int g = Math.round(((base >> 8) & 0xFF) * (1 - k) + ((tint >> 8) & 0xFF) * k);
            int bl = Math.round((base & 0xFF) * (1 - k) + (tint & 0xFF) * k);
            base = (base & 0xFF000000) | (r << 16) | (g << 8) | bl;
        }
        if (clear && glass && tint != 0) base = (base & 0x00FFFFFF) | (dark ? 0x40000000 : 0x4D000000);
        fill.setColor(base);
        c.drawRoundRect(box, rad, rad, fill);
        if (glass) c.drawRoundRect(box, rad, rad, sheen);
        c.drawRoundRect(box, rad, rad, rim);
    }

    @Override
    public void getOutline(Outline o) {
        o.setRoundRect(getBounds(), rad);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
