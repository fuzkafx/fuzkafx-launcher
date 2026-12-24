package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * One material for every panel: menus, sheets, dialogs and folders. Frosted card in
 * the system's light or dark tone, a hairline edge, the same radii everywhere.
 */
final class Surface {
    private Surface() {}

    static final int MENU = 24, SHEET = 28, DIALOG = 28, FOLDER = 32;

    static int fill(Ramp rp) {
        return rp.dark ? U.alpha(0xFF1C1C1F, 0xEB) : U.alpha(0xFFFBFBFC, 0xF0);
    }

    static int edge(Ramp rp) {
        return rp.dark ? 0x24FFFFFF : 0x14000000;
    }

    static GradientDrawable panel(Context c, Ramp rp, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(U.dp(c, radiusDp));
        g.setColor(fill(rp));
        g.setStroke(Math.max(1, U.dp(c, 1) / 2), edge(rp));
        return g;
    }

    /** Only the top corners rounded: sheets that come up from the bottom edge. */
    static GradientDrawable sheet(Context c, Ramp rp) {
        GradientDrawable g = panel(c, rp, SHEET);
        float r = U.dp(c, SHEET);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    static void lift(View v) {
        v.setElevation(U.dp(v.getContext(), 12));
        v.setClipToOutline(true);
    }

    /** Dialog windows blur what is behind them where the phone supports cross-window blur. */
    static void blurBehind(Window w, Context c) {
        try {
            WindowManager wm = c.getSystemService(WindowManager.class);
            if (wm == null || !wm.isCrossWindowBlurEnabled()) return;
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.setBlurBehindRadius(U.dp(c, 28));
            w.setAttributes(lp);
            w.setDimAmount(0.3f);
        } catch (RuntimeException ignored) {
        }
    }
}
