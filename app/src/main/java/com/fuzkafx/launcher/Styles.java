package com.fuzkafx.launcher;

import java.util.HashMap;
import java.util.Map;

/** The looks the launcher offers (icon styles, colours, ready themes): what each one sets, and which one is on. */
final class Styles {
    private Styles() {}

    // ---------------------------------------------------------------- icon styles

    static final String[] NAMES = {"Жидкое", "Линза", "Матовое", "Дымчатое", "Цветное", "Кристалл", "Палитра",
            "Логотип", "Оригинал", "Набор"};
    static final int THEMED = 6, LOGO = 7, ORIGINAL = 8, PACK = 9;
    /** The glass ones: strength (of the lens, or of the frost when frosted), density, tint, kind of glass. */
    private static final int[][] GLASS = {{70, 0, 1, 2}, {100, 0, 1, 0}, {80, 60, 0, 1}, {60, 55, 2, 1}, {70, 20, 0, 2}, {60, 40, 1, 0}};
    /** The others: the value of iconStyle. */
    private static final int[] PLAIN = {1, 3, 2, 4};

    /** What a style sets. */
    static Map<String, Object> style(int i) {
        Map<String, Object> m = new HashMap<>();
        if (i >= GLASS.length) {
            m.put("iconStyle", PLAIN[i - GLASS.length]);
            return m;
        }
        int[] g = GLASS[i];
        m.put("iconStyle", 0);
        m.put(g[3] == 1 ? "frost" : "refract", g[0]);
        m.put("glass", g[1]);
        m.put("tint", g[2]);
        m.put("glassMode", g[3]);
        return m;
    }

    /** The style that is on; glass set up by hand counts as the one it is closest to. */
    static int current(Store s) {
        for (int i = 0; i < PLAIN.length; i++) if (s.iconStyle() == PLAIN[i]) return GLASS.length + i;
        int best = 0;
        float least = Float.MAX_VALUE;
        for (int i = 0; i < GLASS.length; i++) {
            int[] g = GLASS[i];
            float off = Math.abs(g[1] - s.glass()) + Math.abs(g[0] - (s.glassMode() == 1 ? s.frost() : s.refract())) * 0.2f;
            if (g[3] != s.glassMode()) off += 200;
            if ((g[2] == 2) != (s.tint() == 2)) off += 60;
            else if ((g[2] == 1) != (s.tint() == 1)) off += 15;
            if (off < least) {
                least = off;
                best = i;
            }
        }
        return best;
    }

    /** The name of the style for the list of settings. */
    static String name(Store s) {
        switch (current(s)) {
            case 0: return "Жидкое стекло";
            case 1: return "Линза";
            case 2: return "Матовое стекло";
            case 3: return "Дымчатое стекло";
            case 4: return "Цветное стекло";
            case 5: return "Кристалл";
            case THEMED: return "По палитре";
            case LOGO: return "Только логотип";
            case ORIGINAL: return "Оригинальные";
            default: return "Набор значков";
        }
    }

    // ---------------------------------------------------------------- colour

    /** Ready colours; the first place in the row is the wallpaper's own palette. */
    static final int[] COLORS = {0xFF5B6CF0, 0xFF3FA7F5, 0xFF2EB88A, 0xFF9BC53D, 0xFFF2B33D, 0xFFF0703A, 0xFFE5484D,
            0xFFE05C9E, 0xFFB167E0, 0xFF8E949E};
    static final String[] COLOR_NAMES = {"Синий", "Голубой", "Зелёный", "Салатовый", "Жёлтый", "Оранжевый", "Красный",
            "Розовый", "Фиолетовый", "Серый"};

    static boolean paintsGlass(Store s) { return s.tint() == 0 || s.tint() == 3; }

    static boolean paintsLogos(Store s) { return s.logoMode() == 3; }

    /** The logo has a colour of its own to choose: on glass, or standing alone. */
    static boolean hasLogos(Store s) { return s.iconStyle() == 0 || s.iconStyle() == 3; }

    /** Plates of the palette style (Store.plates). */
    static final String[] PLATES = {"Авто", "Светлые", "Тёмные"};

    /** One's own colour for the palette. Where nothing shows it yet, it goes into the glass (into the logos when there is none). */
    static void pick(Store s, int color) {
        s.setColorSource(1);
        s.setSeedColor(color);
        if (s.tint() == 3) s.setTint(0);   // glass of another colour gives way to the one just picked
        if (paintsGlass(s) || paintsLogos(s) || s.iconStyle() == 1) return;
        if (s.iconStyle() == 3) s.setLogoMode(3);
        else s.setTint(0);
    }

    // ---------------------------------------------------------------- themes

    static final class Theme {
        final String name, what;
        /** The launcher's own wallpaper that goes with it (Walls). */
        final int wall;
        final Map<String, Object> sets = new HashMap<>();

        /**
         * v: icon style, shape, tint, frost, density, colour source, colour, labels, dock, font, page
         * indicator, folder tile, logo colour, kind of glass (-1: this style has none), plates.
         */
        Theme(String name, String what, int wall, int... v) {
            this.name = name;
            this.what = what;
            this.wall = wall;
            String[] keys = {"iconStyle", "shape", "tint", "frost", "glass", "colorSource", "seedColor", "labelColor",
                    "dockStyle", "font", "pageInd", "folderTile", "logoMode", "glassMode", "plates"};
            for (int i = 0; i < v.length; i++) if (v[i] != -1) sets.put(keys[i], v[i]);
        }

        boolean on(Store s) {
            Map<String, Object> now = s.values();
            for (Map.Entry<String, Object> e : sets.entrySet()) {
                if (e.getKey().equals("seedColor") && (int) sets.get("colorSource") == 0) continue;   // the wallpaper's
                Object v = now.get(e.getKey());
                if (v == null) v = Store.first(e.getKey());
                if (!e.getValue().equals(v)) return false;
            }
            return true;
        }
    }

    static final Theme[] THEMES = {
            new Theme("Жидкое стекло", "Прозрачные значки, цвета из обоев", 8, 0, 0, 1, 55, 0, 0, 0xFF5B6CF0, 0, 0, 0, 0, 0, 0, 2),
            new Theme("Графит", "Дымчатое стекло и белые подписи", 5, 0, 5, 2, 55, 60, 1, 0xFF8E949E, 1, 0, 2, 1, 0, 1, 1),
            new Theme("Material", "Светлые круги в цветах обоев", 3, 1, 2, 0, 0, 40, 0, 0xFF5B6CF0, 0, 1, 0, 1, 0, 0, -1, 1),
            new Theme("Пастель", "Розовые плашки, тонкий шрифт", 9, 1, 0, 0, 0, 40, 1, 0xFFF5A3C0, 0, 1, 1, 1, 2, 0, -1, 1),
            new Theme("Неон", "Плотное стекло, бирюзовые логотипы", 0, 0, 1, 1, 30, 80, 1, 0xFF39E6C8, 1, 0, 3, 4, 1, 3, 1),
            new Theme("Минимал", "Одни логотипы, без плашек и дока", 2, 3, 0, 1, 0, 0, 0, 0xFF5B6CF0, 0, 1, 1, 2, 2, 0, -1),
            new Theme("Бумага", "Бежевые квадраты, шрифт с засечками", 6, 1, 3, 0, 0, 40, 1, 0xFFC8A27A, 0, 1, 4, 1, 0, 0, -1, 1),
            new Theme("Оригинал", "Родные значки приложений в одной форме", 1, 2, 5, 0, 0, 40, 0, 0xFF5B6CF0, 0, 0, 0, 0, 0, 0, -1),
    };

    private static android.content.SharedPreferences kept(android.content.Context c) {
        return c.getSharedPreferences("ownlook", android.content.Context.MODE_PRIVATE);
    }

    /** The look someone has set up by hand is remembered before a theme replaces it. */
    static void keepOwn(android.content.Context c, Store s) {
        if (theme(s) >= 0) return;
        try {
            kept(c).edit().putString("look", Backup.exportKeys(c, "fuzkafx-theme", KEYS)).apply();
        } catch (org.json.JSONException e) {
            android.util.Log.w("fuzkafx", "own look: " + e);
        }
    }

    /** That look as a file of a theme, null: there was none. */
    static String own(android.content.Context c) { return kept(c).getString("look", null); }

    /** What such a file sets; settings it does not name go back to how they start (null). */
    static Map<String, Object> read(String json) {
        Map<String, Object> out = new HashMap<>();
        try {
            org.json.JSONObject all = new org.json.JSONObject(json).getJSONObject("prefs");
            for (String k : KEYS) out.put(k, all.has(k) ? all.getJSONObject(k).get("v") : null);
        } catch (org.json.JSONException e) {
            return null;
        }
        return out;
    }

    /** The theme that is on, -1: a look of one's own. */
    static int theme(Store s) {
        for (int i = 0; i < THEMES.length; i++) if (THEMES[i].on(s)) return i;
        return -1;
    }

    /** What a theme is made of: saved into a file to pass it on, and put back when it is taken off again. */
    static final String[] KEYS = {"refract", "iconPack", "autoGlyph", "iconStyle", "glassMode", "shineStyle", "shinePct",
            "rimPct", "shineFollow", "tintColor", "tintPct", "shape", "tint", "frost", "glass", "colorSource", "seedColor",
            "labelColor", "labelCustom", "dockStyle", "font", "pageInd", "folderTile", "logoMode", "labelSp", "iconPct",
            "labels", "dockLabels", "badge", "pageEffect", "clockStyle", "drawerStyle", "plates"};

    /** What the panel over the home screen can change. */
    static final String[] PANEL = {"iconStyle", "iconPack", "glassMode", "refract", "frost", "glass", "tint", "tintPct",
            "tintColor", "logoMode", "plates", "shape", "iconPct", "colorSource", "seedColor", "dockStyle", "dockCols", "dockHeight",
            "dockRadius", "dockMargin", "pageEffect", "parallax", "parallaxPct", "depthPct", "homeDim"};
}
