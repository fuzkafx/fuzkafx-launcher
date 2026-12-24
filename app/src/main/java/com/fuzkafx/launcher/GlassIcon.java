package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

/**
 * One app icon in the chosen style: liquid glass with the logo, a themed plate in the
 * palette colours, the app's original icon cut to the chosen shape, the logo alone,
 * an icon from an icon pack, or the user's own picture. Notification badge on top.
 */
final class GlassIcon extends GlassBg {
    /** A made-up notification count for the settings preview. */
    int demoCount;
    /** The sign of a second copy or a work app, drawn over the whole icon. */
    Drawable mark;

    private final Drawable logo;
    private final Drawable original;
    private final Drawable own;
    private final String pkg;
    private final int style;
    private final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect tmp = new Rect();

    /** logo: the single-colour logo; original: the app's own icon; own: pack icon or the user's picture. */
    GlassIcon(Context c, Drawable logo, Drawable original, Drawable own, String pkg) {
        super(c, Look.radius, 0f, 0.03f, true);
        this.logo = logo;
        this.original = original;
        this.own = own;
        this.pkg = pkg;
        shaped = true;
        int st = Look.iconStyle;
        if (own != null) st = 4;
        if ((st == 2 || st == 4) && original == null && own == null) st = 0;
        style = st;
        frost = style == 0;
    }

    /** Old form: glass with a logo. */
    GlassIcon(Context c, Drawable inner, String pkg) {
        this(c, inner, null, null, pkg);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        switch (style) {
            case 1: {   // themed plate
                plate.setColor(Look.plate);
                c.drawPath(tile(), plate);
                drawLogo(c, b, 1f);
                break;
            }
            case 2:
            case 4: {   // the app's own icon (or the pack's / the user's), cut to the shape
                c.save();
                c.clipPath(tile());
                Drawable d = style == 4 && own != null ? own : original;
                // the app's own icon drawn layer by layer in both styles (a pack missing an app
                // fell back to the original, which then showed the system's mask shape)
                if (d instanceof AdaptiveIconDrawable && d == original) {
                    // adaptive layers are drawn 1.5x so their safe zone fills the tile
                    int w = b.width(), h = b.height();
                    int ox = w / 4, oy = h / 4;
                    tmp.set(b.left - ox, b.top - oy, b.right + ox, b.bottom + oy);
                    AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
                    if (a.getBackground() != null) {
                        a.getBackground().setBounds(tmp);
                        a.getBackground().draw(c);
                    }
                    if (a.getForeground() != null) {
                        a.getForeground().setBounds(tmp);
                        a.getForeground().draw(c);
                    }
                } else if (d != null) {
                    d.setBounds(b);
                    d.draw(c);
                }
                c.restore();
                break;
            }
            case 3:   // minimal: just the logo, a little larger
                drawLogo(c, b, 1.22f);
                break;
            default:   // liquid glass
                super.draw(c);
                drawLogo(c, b, 1f);
        }
        if (mark != null) {
            mark.setBounds(b);
            mark.draw(c);
        }
        if (demoCount > 0) drawDot(c, demoCount);   // settings preview
        else if (Look.dots && pkg != null && NotifService.has(pkg)) drawDot(c, NotifService.count(pkg));
    }

    private static final android.graphics.ColorFilter SHADOW =
            new android.graphics.PorterDuffColorFilter(0x59000000, android.graphics.PorterDuff.Mode.SRC_IN);

    private void drawLogo(Canvas c, Rect b, float scale) {
        if (logo == null) return;
        if (scale == 1f) {
            logo.setBounds(b);
        } else {
            int dx = Math.round(b.width() * (scale - 1f) / 2f), dy = Math.round(b.height() * (scale - 1f) / 2f);
            logo.setBounds(b.left - dx, b.top - dy, b.right + dx, b.bottom + dy);
        }
        // layers, like an iPhone icon: the logo floats above the glass and leans further with the tilt
        float fx = -Look.lightX * b.width() * 0.07f * Look.depth, fy = -Look.lightY * b.height() * 0.07f * Look.depth;
        boolean floats = style != 2 && style != 4 && (fx != 0f || fy != 0f);
        if (floats) {
            c.save();
            c.translate(fx, fy);
        }
        try {
            drawLogoFlat(c, b);
        } finally {
            if (floats) c.restore();
        }
    }

    private void drawLogoFlat(Canvas c, Rect b) {
        if ((style == 0 || style == 3) && Look.light) {
            // a soft drop shadow keeps light logos readable over bright parts of the wallpaper
            c.save();
            // the shadow stays on the glass: it slides the other way as the logo lifts
            c.translate(Look.lightX * b.width() * 0.05f * Look.depth,
                    b.height() * 0.018f + Look.lightY * b.height() * 0.05f * Look.depth);
            logo.setColorFilter(SHADOW);
            logo.draw(c);
            logo.setColorFilter(null);
            c.restore();
        }
        logo.draw(c);
    }
}
