package com.fuzkafx.launcher;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;

/** Current look of the launcher, resolved from settings, the wallpaper and its palette. */
final class Look {
    private Look() {}

    /** Logos are light (subtle glass) or dark (brighter glass). */
    static boolean light = true;
    /** Text drawn straight on the wallpaper is light. */
    static boolean labelLight = true;
    /** Glass strength: 1 = default, 0 = no fill at all. */
    static float glass = 1f;
    static int logoColor = 0xFFFFFFFF;
    /** The plate of a themed icon, and words on glass (widgets): the logos' own colour but for that style. */
    static int plate = 0xFF1B2A5C, onGlass = 0xFFFFFFFF;
    static int labelColor = 0xFFFFFFFF;
    static int dotColor = 0xFFFFFFFF;
    static boolean dots = true;
    /** Where the light comes from, -1..1 on each axis; follows the phone's tilt. */
    static float lightX, lightY;
    /** Tile shape (Shapes), icon style and the colour palette the launcher paints with. */
    static int shape;
    /** 0 liquid glass, 1 themed plate, 2 original icons, 3 minimal (logo only), 4 icon pack. */
    static int iconStyle;
    static boolean autoGlyph = true;
    static float homeDim, folderBlur = 0.6f;
    /** Shade over the wallpaper behind a folder and behind the app list, 0..1 of their sliders. */
    static float folderDim, listDim;
    /** The wallpaper blurs behind the app list. */
    static boolean listBlur = true;
    /** Page turn effect (HomeRoot.applyPageEffect). */
    static int pageEffect;
    static boolean gpuGlass;
    /** Test: the blur behind a folder or a menu worked out on a half-size copy. */
    static boolean halfBlur;
    /** Shine on the glass: 0 soft, 1 arc, 2 corner glow, 3 diagonal band, 4 even edge, 5 none. */
    static int shineStyle;
    static float shine = 0.8f, rimW = 1f, tintAmt = 0.3f;
    static boolean shineFollow = true;
    static int tintColor = 0xFF5B6CF0;
    /** Glass: 0 liquid (clear, refracting edges), 1 frosted. */
    static int glassMode;
    static String iconPack = "";
    /** Accent shades 50, 100, 200 ... 900 (index 0..9), from the wallpaper or the user's colour. */
    static final int[] accent = new int[10];

    static android.graphics.Typeface labelFont = android.graphics.Typeface.DEFAULT;
    /** Folder tile: 0 grid 2x2, 1 grid 3x3, 2 stack. */
    static int folderTile;
    /** Clock widget: 0 large digits, 1 two lines, 2 analog. */
    static int clockStyle;
    /** Logo float above the glass under tilt, 0..1. */
    static float depth = 0.5f;
    static boolean wallScroll = true;
    /** Lens strength of clear and lens glass, 0..1. */
    static float refract = 0.7f;
    /** Large folders (see Store). */
    static int bigRadius = 28, bigIconPct = 74, bigPad = 9, bigCells = 1, bigPlate, bigGlass = 40, bigMore;
    /** The icons of a large folder bend what is behind them, like those on the home screen. */
    static boolean bigLens;
    static boolean bigLabel = true;

    private static final int[] SYS = {android.R.color.system_accent1_50, android.R.color.system_accent1_100,
            android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400,
            android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700,
            android.R.color.system_accent1_800, android.R.color.system_accent1_900};
    private static final float[] TONE = {0.95f, 0.9f, 0.8f, 0.7f, 0.6f, 0.5f, 0.4f, 0.3f, 0.2f, 0.12f};

    /** The palette as tones of one colour (hue and saturation kept, lightness stepped). */
    private static void tones(int seed) {
        float[] hsl = new float[3];
        androidColorToHsl(seed, hsl);
        for (int i = 0; i < 10; i++) {
            float sat = Math.min(hsl[1], i < 3 ? 0.75f : 0.9f);
            accent[i] = hslToColor(hsl[0], sat, TONE[i]);
        }
    }

    private static void androidColorToHsl(int c, float[] out) {
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f, h = 0f, s = 0f;
        if (max != min) {
            float d = max - min;
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) h = (g - b) / d + (g < b ? 6f : 0f);
            else if (max == g) h = (b - r) / d + 2f;
            else h = (r - g) / d + 4f;
            h *= 60f;
        }
        out[0] = h;
        out[1] = s;
        out[2] = l;
    }

    private static int hslToColor(float h, float s, float l) {
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c / 2f, r, g, b;
        if (h < 60) { r = c; g = x; b = 0; }
        else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; }
        else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    /** Accent shade by Material number: 50, 100, 200 ... 900. */
    static int accent(int shade) {
        return accent[shade <= 50 ? 0 : U.clamp(shade / 100, 1, 9)];
    }

    /** This shade or the next darker one that white words can be read on (yellow has none for a long while). */
    static int solid(int shade) {
        for (int s = shade; s < 900; s += 100) if (1.05f / (light(accent(s)) + 0.05f) >= 4f) return accent(s);
        return accent(900);
    }

    /** How light a colour is to the eye, 0..1. */
    private static float light(int c) {
        float sum = 0f;
        float[] part = {0.2126f, 0.7152f, 0.0722f};
        for (int i = 0; i < 3; i++) {
            float v = ((c >> (16 - 8 * i)) & 0xFF) / 255f;
            sum += part[i] * (v <= 0.03928f ? v / 12.92f : (float) Math.pow((v + 0.055f) / 1.055f, 2.4));
        }
        return sum;
    }

    /** Corner radius of icon tiles relative to their size (shape setting). */
    static float radius = 0.31f;
    /** 0 wallpaper tint, 1 clear, 2 smoky. */
    static int tint;
    static int labelSp = 12;
    static float parallax = 0.6f, blur = 0.7f;
    /** How much of the blurred wallpaper shows in glass tiles, 0..1. */
    static float frost = 0.7f;
    /** Notification badge: 0 dot, 1 number. */
    static int badge;
    /** Multiplier for every animation duration (speed setting). */
    static float speed = 1f;

    static final String[] FONTS = {"Системный", "Тонкий", "Средний", "Узкий", "С засечками", "Моноширинный"};

    static android.graphics.Typeface font(int i) {
        switch (i) {
            case 1: return android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL);
            case 2: return android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);
            case 3: return android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL);
            case 4: return android.graphics.Typeface.SERIF;
            case 5: return android.graphics.Typeface.MONOSPACE;
            default: return android.graphics.Typeface.DEFAULT;
        }
    }

    static float luminance(int c) {
        return (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f;
    }

    /** Dark text reads well on this wallpaper. */
    private static boolean darkText;

    /** The palette is the user's own colour, not the wallpaper's. */
    static boolean ownPalette;

    static boolean dark() { return darkText; }

    static void update(Context c, Store s) {
        WallpaperColors wc = null;
        try {
            wc = WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
        } catch (Throwable ignored) {
        }
        update(c, s, darkText(wc) || WallLayer.ownIsLight(c));
    }

    /** The system finds dark words easier to read on a wallpaper with these colours (null: not known). */
    static boolean darkText(WallpaperColors wc) {
        return wc != null && (wc.getColorHints() & WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0;
    }

    /** The look over a wallpaper that dark words read well on, or not. */
    static void update(Context c, Store s, boolean dark) {
        darkText = dark;
        ownPalette = s.colorSource() != 0;
        if (s.colorSource() == 0) {
            for (int i = 0; i < 10; i++) accent[i] = c.getColor(SYS[i]);
        } else {
            tones(s.seedColor());
        }
        values(s);
    }

    /** Everything but the palette: quick enough for a slider under the finger. */
    static void values(Store s) {
        int lc = s.labelColor();
        labelLight = lc == 1 || (lc == 0 && !darkText);
        labelColor = lc == 3 ? s.labelCustom() : labelLight ? 0xFFFFFFFF : 0xFF1B1B1F;
        if (lc == 3) labelLight = luminance(labelColor) > 0.5f;
        shape = U.clamp(s.shape(), 0, Shapes.NAMES.length - 1);
        radius = Shapes.radius(shape);
        iconStyle = s.iconStyle();
        autoGlyph = s.autoGlyph();
        homeDim = s.homeDim() / 100f;
        folderDim = s.folderDim() / 100f;
        listDim = s.drawerBg() / 100f;
        listBlur = s.blur();
        pageEffect = s.pageEffect();
        gpuGlass = s.gpuGlass();
        halfBlur = s.halfBlur();
        folderBlur = s.folderBlur() / 100f;
        glassMode = s.glassMode();
        shineStyle = s.shineStyle();
        shine = s.shinePct() / 100f;
        rimW = s.rimPct() / 100f;
        shineFollow = s.shineFollow();
        tintColor = s.tintColor();
        tintAmt = s.tintPct() / 100f;
        iconPack = s.iconPack();
        folderTile = s.folderTile();
        clockStyle = s.clockStyle();
        depth = s.depthPct() / 100f;
        wallScroll = s.wallScroll();
        refract = s.refract() / 100f;
        bigRadius = s.bigRadius();
        bigIconPct = s.bigIconPct();
        bigPad = s.bigPad();
        bigCells = s.bigCells();
        bigPlate = s.bigPlate();
        bigGlass = s.bigGlass();
        bigLens = s.bigLens();
        bigMore = s.bigMore();
        bigLabel = s.bigLabel();
        labelFont = font(s.font());
        tint = s.tint();
        labelSp = s.labelSp();
        parallax = s.parallaxPct() / 100f;
        blur = s.blurPct() / 100f;
        frost = s.frost() / 100f;
        badge = s.badge();
        speed = new float[]{1.5f, 1f, 0.65f}[U.clamp(s.animSpeed(), 0, 2)];
        int mode = s.logoMode();
        light = mode == 1 || (mode != 2 && !darkText);
        switch (mode) {
            case 1: logoColor = 0xFFFFFFFF; break;
            case 2: logoColor = 0xFF1B1B1F; break;
            case 3: logoColor = accent(light ? 200 : 700); break;
            default: logoColor = accent(light ? 50 : 900);
        }
        glass = s.glass() / 40f;
        onGlass = logoColor;
        if (iconStyle == 1) {
            // themed plates: light, dark or by the wallpaper, the logo takes the shade that contrasts.
            // The glass of the dock, folders and widgets lies on the wallpaper, not under these logos
            boolean dark = s.plates() == 2 || s.plates() == 0 && labelLight;
            plate = accent(dark ? 800 : 100);
            logoColor = accent(dark ? 100 : 800);
            onGlass = accent(labelLight ? 100 : 800);
            light = !darkText;
        }
        dotColor = accent(light ? 200 : 600);
        dots = s.dots();
    }

    // last in the class: static fields above (TONE, SYS) are set up before this runs
    static {
        tones(0xFF5B6CF0);   // until the first update: a calm blue
    }
}
