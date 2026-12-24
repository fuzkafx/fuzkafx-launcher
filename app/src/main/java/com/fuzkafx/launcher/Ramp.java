package com.fuzkafx.launcher;

import android.content.Context;

/**
 * Quiet chrome colors: a graphite ramp plus one accent from the wallpaper palette.
 * Glass is reserved for icons, the dock and folders; everything else uses this.
 */
final class Ramp {
    final boolean dark;
    final int bg, card, raised, hair, t1, t2, muted, accent, negative;
    /** The settings: the page, a group of rows on it, the lines between them, arrows. */
    final int page, group, line, soft;
    /** The accent under white: switches that are on, sliders, buttons. */
    final int fill;

    Ramp(Context c, boolean dark) { this(dark, false); }

    /** plain: black and white in place of the palette's accent. */
    private Ramp(boolean dark, boolean plain) {
        this.dark = dark;
        if (dark) {
            bg = 0xFF141415;
            card = 0xFF19191B;
            raised = 0xFF232325;
            t1 = 0xFFEDEDED;
            t2 = 0xFFA1A1A6;
            muted = 0xFF85858B;
            negative = 0xFFE5484D;
            page = 0xFF000000;
            group = 0xFF1B1C20;
            line = 0xFF2C2E34;
            soft = 0xFF70747E;
        } else {
            bg = 0xFFFAFAFA;
            card = 0xFFFFFFFF;
            raised = 0xFFF4F4F5;
            t1 = 0xFF171717;
            t2 = 0xFF525252;
            muted = 0xFF737373;
            negative = 0xFFDC2626;
            page = 0xFFF1F2F6;
            group = 0xFFFFFFFF;
            line = 0xFFE7E8ED;
            soft = 0xFFA4A7B0;
        }
        hair = U.alpha(t1, 0x14);
        accent = plain ? t1 : Look.accent(dark ? 200 : 600);
        fill = plain ? t1 : Look.solid(dark ? 500 : 600);
    }

    /** The panel over the home screen: dark over a dark wallpaper, and it has to go with any colour that is being tried. */
    static Ramp plain() { return new Ramp(!Look.dark(), true); }

    /** Menus, sheets and settings: follow the system dark mode. */
    static Ramp system(Context c) {
        return new Ramp(c, U.night(c));
    }

    /** Surfaces laid over the wallpaper (app list): follow the wallpaper, like the icons do. */
    static Ramp wall(Context c) {
        return new Ramp(c, Look.labelLight);
    }
}
