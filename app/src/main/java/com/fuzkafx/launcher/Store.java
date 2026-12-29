package com.fuzkafx.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Home screen layout and settings, kept in SharedPreferences. */
final class Store {
    private final SharedPreferences sp;
    private final SharedPreferences usage;

    private final Context ctx;

    Store(Context c) {
        ctx = c.getApplicationContext();
        sp = c.getSharedPreferences("launcher", Context.MODE_PRIVATE);
        usage = c.getSharedPreferences("usage", Context.MODE_PRIVATE);
    }

    /** The settings as they are with some of them replaced: for a picture of a look that is not set. Only for reading. */
    Store(Context c, Map<String, Object> instead) {
        ctx = c.getApplicationContext();
        sp = new Over(c.getSharedPreferences("launcher", Context.MODE_PRIVATE), instead);
        usage = c.getSharedPreferences("usage", Context.MODE_PRIVATE);
    }

    private static final class Over implements SharedPreferences {
        private final SharedPreferences base;
        private final Map<String, Object> instead;

        Over(SharedPreferences base, Map<String, Object> instead) {
            this.base = base;
            this.instead = instead;
        }

        @SuppressWarnings("unchecked")
        private <T> T or(String k, T was, T first) {
            if (!instead.containsKey(k)) return was;
            Object v = instead.get(k);
            return v == null ? first : (T) v;   // null: as if it had never been touched
        }

        @Override public Map<String, ?> getAll() {
            Map<String, Object> all = new java.util.HashMap<>(base.getAll());
            all.putAll(instead);
            return all;
        }
        @Override public String getString(String k, String d) { return or(k, base.getString(k, d), d); }
        @Override public Set<String> getStringSet(String k, Set<String> d) { return or(k, base.getStringSet(k, d), d); }
        @Override public int getInt(String k, int d) { return or(k, base.getInt(k, d), d); }
        @Override public long getLong(String k, long d) { return or(k, base.getLong(k, d), d); }
        @Override public float getFloat(String k, float d) { return or(k, base.getFloat(k, d), d); }
        @Override public boolean getBoolean(String k, boolean d) { return or(k, base.getBoolean(k, d), d); }
        @Override public boolean contains(String k) { return instead.containsKey(k) ? instead.get(k) != null : base.contains(k); }
        @Override public Editor edit() { throw new UnsupportedOperationException("a picture changes nothing"); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
    }

    /** These settings as they are now (null for one never touched), for putBack(). */
    Map<String, Object> keep(String... keys) {
        Map<String, ?> all = sp.getAll();
        Map<String, Object> out = new java.util.HashMap<>();
        for (String k : keys) out.put(k, all.get(k));
        return out;
    }

    /** All settings that were ever touched. */
    @SuppressWarnings("unchecked")
    Map<String, Object> values() { return (Map<String, Object>) sp.getAll(); }

    /** The value a setting of the look starts with. */
    static int first(String key) {
        switch (key) {
            case "glassMode": return 2;
            case "refract": return 70;
            case "frost": return 55;
            case "tint": return 1;
            case "tintPct": return 30;
            case "seedColor": case "tintColor": return 0xFF5B6CF0;
            default: return 0;
        }
    }

    /** Several settings in one go, or kept ones (keep()) back to what they were: null takes the setting away. */
    void putBack(Map<String, Object> kept) {
        SharedPreferences.Editor e = edit();
        for (Map.Entry<String, Object> k : kept.entrySet()) {
            Object v = k.getValue();
            if (v instanceof Boolean) e.putBoolean(k.getKey(), (Boolean) v);
            else if (v instanceof Integer) e.putInt(k.getKey(), (Integer) v);
            else if (v instanceof String) e.putString(k.getKey(), (String) v);
            else e.remove(k.getKey());
        }
        e.apply();
    }

    List<Item> load() {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                try {
                    out.add(Item.fromJson(a.getJSONObject(i)));
                } catch (JSONException bad) {
                    // one unreadable item is skipped, the rest of the home screen stays
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    void save(List<Item> items) {
        JSONArray a = new JSONArray();
        for (Item it : items) {
            try {
                a.put(it.toJson());
            } catch (JSONException bad) {
                // never write a list cut short by one item
            }
        }
        sp.edit().putString("items", a.toString()).apply();
        Backup.autoSave(ctx);
    }

    long nextId() {
        long id = sp.getLong("nextId", 1);
        sp.edit().putLong("nextId", id + 1).apply();
        return id;
    }

    /** Changes with every setting, so the launcher knows when to re-apply them. */
    int rev() { return sp.getInt("rev", 0); }

    private SharedPreferences.Editor edit() {
        return sp.edit().putInt("rev", rev() + 1);
    }

    int cols() { return sp.getInt("cols", 5); }
    int rows() { return sp.getInt("rows", 6); }
    void setGrid(int c, int r) { edit().putInt("cols", c).putInt("rows", r).apply(); }

    int dockCols() { return sp.getInt("dockCols", 5); }
    void setDockCols(int n) { edit().putInt("dockCols", n).apply(); }

    /** Icon size in percent of the default. */
    int iconPct() { return sp.getInt("iconPct", 100); }
    void setIconPct(int p) { edit().putInt("iconPct", p).apply(); }

    /** Glass fill strength, 0 (clear, the default) .. 100. */
    int glass() { return sp.getInt("glass", 0); }
    void setGlass(int g) { edit().putInt("glass", g).apply(); }

    /** Plates of the palette style: 0 by the wallpaper, 1 light, 2 dark. */
    int plates() { return i("plates", 0); }
    void setPlates(int v) { si("plates", v); }

    /** 0 auto by wallpaper, 1 white, 2 dark, 3 wallpaper accent. */
    int logoMode() { return sp.getInt("logoMode", 0); }
    void setLogoMode(int m) { edit().putInt("logoMode", m).apply(); }

    boolean labels() { return sp.getBoolean("labels", true); }
    void setLabels(boolean v) { edit().putBoolean("labels", v).apply(); }

    boolean blur() { return sp.getBoolean("blur", true); }
    void setBlur(boolean v) { edit().putBoolean("blur", v).apply(); }

    boolean parallax() { return sp.getBoolean("parallax", true); }
    void setParallax(boolean v) { edit().putBoolean("parallax", v).apply(); }

    boolean dots() { return sp.getBoolean("dots", true); }
    void setDots(boolean v) { edit().putBoolean("dots", v).apply(); }

    boolean autoKeyboard() { return sp.getBoolean("autoKb", false); }
    void setAutoKeyboard(boolean v) { edit().putBoolean("autoKb", v).apply(); }

    boolean suggestions() { return sp.getBoolean("suggest", true); }
    void setSuggestions(boolean v) { edit().putBoolean("suggest", v).apply(); }

    // ---- customisation (0.7)
    private int i(String k, int d) { return sp.getInt(k, d); }
    private void si(String k, int v) { edit().putInt(k, v).apply(); }
    private boolean b(String k, boolean d) { return sp.getBoolean(k, d); }
    private void sb(String k, boolean v) { edit().putBoolean(k, v).apply(); }

    /** Glass tile shape: 0 squircle, 1 rounded square, 2 circle, 3 square. */
    int shape() { return i("shape", 0); }
    void setShape(int v) { si("shape", v); }
    /** Glass tint: 0 wallpaper colour, 1 none (clear), 2 smoky (darker). */
    int tint() { return i("tint", first("tint")); }
    void setTint(int v) { si("tint", v); }
    /** Label size in sp. */
    int labelSp() { return i("labelSp", 12); }
    void setLabelSp(int v) { si("labelSp", v); }
    /** Label colour: 0 auto by wallpaper, 1 white, 2 dark. */
    int labelColor() { return i("labelColor", 0); }
    void setLabelColor(int v) { si("labelColor", v); }
    boolean dockLabels() { return b("dockLabels", false); }
    void setDockLabels(boolean v) { sb("dockLabels", v); }
    /** Dock background: 0 glass, 1 none. */
    int dockStyle() { return i("dockStyle", 0); }
    void setDockStyle(int v) { si("dockStyle", v); }
    /** Page indicator: 0 bar, 1 dots, 2 hidden. */
    int pageIndicator() { return i("pageInd", 0); }
    void setPageIndicator(int v) { si("pageInd", v); }
    /** App list columns, 0 = same as the home grid. */
    int drawerCols() { return i("drawerCols", 0); }
    void setDrawerCols(int v) { si("drawerCols", v); }
    /** App list order: 0 alphabetical, 1 most used first. */
    int drawerSort() { return i("drawerSort", 0); }
    void setDrawerSort(int v) { si("drawerSort", v); }
    /** App list background, 0..100 (how much it covers the wallpaper). */
    int drawerBg() { return i("drawerBg", 40); }
    void setDrawerBg(int v) { si("drawerBg", v); }
    /** How dark the home screen gets behind an open folder, 0..100. */
    int folderDim() { return i("folderDim", 50); }
    void setFolderDim(int v) { si("folderDim", v); }
    /** How blurred the home screen gets behind an open folder or an icon's menu, 0..100. */
    int folderBlur() { return i("folderBlur", 50); }
    void setFolderBlur(int v) { si("folderBlur", v); }
    /** Developer section: measurements on, and the frame counter on the home screen. */
    boolean perfOn() { return b("perfOn", false); }
    void setPerfOn(boolean v) { sb("perfOn", v); }
    boolean perfOverlay() { return b("perfOverlay", false); }
    void setPerfOverlay(boolean v) { sb("perfOverlay", v); }
    /** The glass of icons and widgets drawn by one program on the graphics chip (Android 13+, on by default). */
    boolean gpuGlass() { return b("gpuGlass", true); }
    void setGpuGlass(boolean v) { sb("gpuGlass", v); }
    /** The blur behind a folder or a menu on a half-size copy (on by default). */
    boolean halfBlur() { return b("halfBlur", true); }
    void setHalfBlur(boolean v) { sb("halfBlur", v); }
    /** A constant shade over the wallpaper on the home screen, 0..80. */
    int homeDim() { return i("homeDim", 0); }
    void setHomeDim(int v) { si("homeDim", v); }
    /** Swipe down on home: 0 notifications, 1 app search, 2 nothing. */
    int swipeDown() { return i("swipeDown", 0); }
    void setSwipeDown(int v) { si("swipeDown", v); }
    /** Parallax strength, 0..100. */
    /** The lock screen: 0 the home screen's picture, 1 one of its own; softness, darkness; the look of its widgets (JSON). */
    int lockSrc() { return i("lockSrc", 0); }
    void setLockSrc(int v) { si("lockSrc", v); }
    int lockBlur() { return i("lockBlur", 0); }
    void setLockBlur(int v) { si("lockBlur", v); }
    int lockDim() { return i("lockDim", 0); }
    void setLockDim(int v) { si("lockDim", v); }
    String lockLook() { return sp.getString("lockLook", ""); }
    void setLockLook(String v) { edit().putString("lockLook", v).apply(); }

    /** When a moving wallpaper moves: 0 always, 1 not while the phone saves its battery, 2 the first ten seconds. */
    int liveWhen() { return i("liveWhen", 0); }
    void setLiveWhen(int v) { si("liveWhen", v); }

    int parallaxPct() { return i("parallaxPct", 60); }
    void setParallaxPct(int v) { si("parallaxPct", v); }
    /** Blur strength, 0..100. */
    int blurPct() { return i("blurPct", 70); }
    void setBlurPct(int v) { si("blurPct", v); }
    /** Frosted glass: how strongly tiles show the blurred wallpaper behind them, 0..100. */
    int frost() { return i("frost", first("frost")); }
    void setFrost(int v) { si("frost", v); }
    /** Page turn effect: 0 slide, 1 cube, 2 stack, 3 fade, 4 carousel. */
    int pageEffect() { return i("pageEffect", 0); }
    void setPageEffect(int v) { si("pageEffect", v); }
    /** Notification badge: 0 dot, 1 number. */
    int badge() { return i("badge", 0); }
    void setBadge(int v) { si("badge", v); }

    /** Names the user gave to apps, by component. */
    Map<String, String> names() {
        Map<String, String> out = new java.util.HashMap<>();
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp.getString("names", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, o.getString(k));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    void setName(String key, String name) {
        Map<String, String> m = names();
        if (name == null || name.trim().isEmpty()) m.remove(key);
        else m.put(key, name.trim());
        edit().putString("names", new org.json.JSONObject(m).toString()).apply();
        Backup.autoSave(ctx);
    }

    /** Shine: 0 soft, 1 arc, 2 corner glow, 3 diagonal band, 4 even edge, 5 none. */
    int shineStyle() { return i("shineStyle", 0); }
    void setShineStyle(int v) { si("shineStyle", v); }
    int shinePct() { return i("shinePct", 80); }
    void setShinePct(int v) { si("shinePct", v); }
    int rimPct() { return i("rimPct", 100); }
    void setRimPct(int v) { si("rimPct", v); }
    boolean shineFollow() { return b("shineFollow", true); }
    void setShineFollow(boolean v) { sb("shineFollow", v); }
    /** Own glass colour (tint 3) and how strong any glass colour is. */
    int tintColor() { return i("tintColor", first("tintColor")); }
    void setTintColor(int v) { si("tintColor", v); }
    int tintPct() { return i("tintPct", first("tintPct")); }
    void setTintPct(int v) { si("tintPct", v); }
    /** Glass: 0 liquid (clear, refracting edges), 1 frosted. */
    int glassMode() { return i("glassMode", first("glassMode")); }
    void setGlassMode(int v) { si("glassMode", v); }
    /** 0 liquid glass, 1 themed, 2 original, 3 minimal, 4 icon pack. */
    int iconStyle() { return i("iconStyle", 0); }
    void setIconStyle(int v) { si("iconStyle", v); }
    /** Apps without a logo in the pack: a one-colour glyph made from their own icon (else the icon itself, small). */
    boolean autoGlyph() { return b("autoGlyph", true); }
    void setAutoGlyph(boolean v) { sb("autoGlyph", v); }
    /** Package of the chosen icon pack. */
    String iconPack() { return sp.getString("iconPack", ""); }
    void setIconPack(String p) { edit().putString("iconPack", p).apply(); }
    /** Colour source: 0 wallpaper, 1 the user's colour (seedColor). */
    int colorSource() { return i("colorSource", 0); }
    void setColorSource(int v) { si("colorSource", v); }
    int seedColor() { return i("seedColor", first("seedColor")); }
    void setSeedColor(int v) { si("seedColor", v); }
    /** Label colour when labelColor() is 3 (own). */
    int labelCustom() { return i("labelCustom", 0xFFFFFFFF); }
    void setLabelCustom(int v) { si("labelCustom", v); }
    int font() { return i("font", 0); }
    void setFont(int v) { si("font", v); }
    /** Folder tile: 0 grid 2x2, 1 grid 3x3, 2 stack. */
    int folderTile() { return i("folderTile", 0); }
    void setFolderTile(int v) { si("folderTile", v); }
    /** The wallpaper slides across its full width while the pages scroll. */
    boolean wallScroll() { return b("wallScroll", true); }
    void setWallScroll(boolean v) { sb("wallScroll", v); }
    /** How far the saved settings have been migrated (see Launcher.migrate). */
    int dataVersion() { return sp.getInt("dataV", 0); }
    void setDataVersion(int v) { sp.edit().putInt("dataV", v).apply(); }
    /** Weather city typed by the user, "" = by location. */
    String weatherCity() { return sp.getString("weatherCity", ""); }
    void setWeatherCity(String v) { sp.edit().putString("weatherCity", v).apply(); }
    /** Country of that city, "" = the first city found by the name. */
    String weatherCountry() { return sp.getString("weatherCountry", ""); }
    void setWeatherCountry(String v) { sp.edit().putString("weatherCountry", v).apply(); }
    /** The weather loads by itself once in this many hours... */
    int weatherHours() { return sp.getInt("weatherHours", 3); }
    void setWeatherHours(int v) { sp.edit().putInt("weatherHours", v).apply(); }
    /** Which site the weather widget opens: see Weather.SITES. */
    int weatherSite() { return sp.getInt("weatherSite", 0); }
    void setWeatherSite(int v) { sp.edit().putInt("weatherSite", v).apply(); }
    /** ...and only with at least this much battery, 0 = always. */
    int weatherMinBattery() { return sp.getInt("weatherMinBattery", 20); }
    void setWeatherMinBattery(int v) { sp.edit().putInt("weatherMinBattery", v).apply(); }
    /** Lens strength of clear and lens glass, 0..100 (frost() is the matte glass's own). */
    int refract() { return i("refract", first("refract")); }
    void setRefract(int v) { si("refract", v); }
    /** How far a logo floats above its glass when the phone tilts, 0..100. */
    int depthPct() { return i("depthPct", 50); }
    void setDepthPct(int v) { si("depthPct", v); }
    /** Large folders: corners (dp), icon size in its place (%), edge room (%), places, plate, last place, name. */
    int bigRadius() { return i("bigRadius", 28); }
    void setBigRadius(int v) { si("bigRadius", v); }
    int bigIconPct() { return i("bigIconPct", 74); }
    void setBigIconPct(int v) { si("bigIconPct", v); }
    int bigPad() { return i("bigPad", 9); }
    void setBigPad(int v) { si("bigPad", v); }
    /** 0 large icons, 1 normal, 2 many small. */
    int bigCells() { return i("bigCells", 1); }
    void setBigCells(int v) { si("bigCells", v); }
    /** 0 glass, 1 none. */
    int bigPlate() { return i("bigPlate", 0); }
    void setBigPlate(int v) { si("bigPlate", v); }
    /** Widgets of other apps stand on the launcher's glass instead of their own plates. */
    boolean widgetGlass() { return b("widgetGlass", true); }
    void setWidgetGlass(boolean v) { sb("widgetGlass", v); }
    boolean bigLens() { return b("bigLens", false); }
    void setBigLens(boolean v) { sb("bigLens", v); }
    int bigGlass() { return i("bigGlass", 40); }
    void setBigGlass(int v) { si("bigGlass", v); }
    /** The place for apps that do not fit: 0 small icons, 1 "+N". */
    int bigMore() { return i("bigMore", 0); }
    void setBigMore(int v) { si("bigMore", v); }
    boolean bigLabel() { return b("bigLabel", true); }
    void setBigLabel(boolean v) { sb("bigLabel", v); }
    /** Columns in an open folder. */
    int folderCols() { return i("folderCols", 4); }
    void setFolderCols(int v) { si("folderCols", v); }
    /** App list: 0 grid, 1 list. */
    int drawerStyle() { return i("drawerStyle", 0); }
    void setDrawerStyle(int v) { si("drawerStyle", v); }
    /** Clock widget style: 0 large digits, 1 two lines, 2 analog. */
    int clockStyle() { return i("clockStyle", 0); }
    void setClockStyle(int v) { si("clockStyle", v); }
    /** Edge panel over other apps. */
    boolean edgePanel() { return b("edgePanel", false); }
    void setEdgePanel(boolean v) { sb("edgePanel", v); }
    /** Where the edge panel's handle was dragged to: the side, and the height in 1/1000 of the screen. */
    boolean edgeLeft() { return b("edgeLeft", false); }
    int edgeY() { return i("edgeY", 380); }
    void setEdgePlace(boolean left, int y) {
        // the home screen does not depend on it: no new "rev", nothing is built again for it
        sp.edit().putBoolean("edgeLeft", left).putInt("edgeY", y).apply();
    }

    /** Own icons per app: component -> image file name in the app's files. */
    Map<String, String> customIcons() {
        Map<String, String> out = new java.util.HashMap<>();
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp.getString("customIcons", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next(), file = o.getString(k);
                if (Backup.plain(file)) out.put(k, file);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    void setCustomIcon(String key, String file) {
        Map<String, String> m = customIcons();
        String old = m.get(key);
        if (old != null && !old.equals(file)) {
            // the picture it replaces is not kept (every change left another file behind)
            new java.io.File(Backup.iconDir(ctx), old).delete();
        }
        if (file == null) m.remove(key);
        else m.put(key, file);
        edit().putString("customIcons", new org.json.JSONObject(m).toString()).apply();
    }

    /** Animation speed: 0 slow, 1 normal, 2 fast. */
    int animSpeed() { return i("animSpeed", 1); }
    void setAnimSpeed(int v) { si("animSpeed", v); }
    boolean lockLayout() { return b("lockLayout", false); }
    void setLockLayout(boolean v) { sb("lockLayout", v); }
    boolean addNewApps() { return b("addNewApps", true); }
    void setAddNewApps(boolean v) { sb("addNewApps", v); }
    boolean hideStatusBar() { return b("hideStatus", false); }
    void setHideStatusBar(boolean v) { sb("hideStatus", v); }

    Set<String> hidden() { return new HashSet<>(sp.getStringSet("hidden", new HashSet<String>())); }
    void setHidden(Set<String> s) { edit().putStringSet("hidden", new HashSet<>(s)).apply(); }

    boolean resetRequested() { return sp.getBoolean("reset", false); }
    void setResetRequested(boolean v) { edit().putBoolean("reset", v).apply(); }

    /** A backup was restored: the launcher reloads the layout on resume. */
    boolean reloadRequested() { return sp.getBoolean("reload", false); }
    void clearReload() { sp.edit().putBoolean("reload", false).apply(); }
    /** The automatic copy was offered after a fresh install (once). */
    boolean offeredRestore() { return sp.getBoolean("offeredRestore", false); }
    void setOfferedRestore() { sp.edit().putBoolean("offeredRestore", true).apply(); }

    /** The last version whose "what's new" the user has seen (versionCode). */
    int seenVersion() { return sp.getInt("seenVersion", 0); }
    void setSeenVersion(int v) { sp.edit().putInt("seenVersion", v).apply(); }

    /** Empty screens the user added at the end of the home screen. */
    int extraPages() { return sp.getInt("extraPages", 0); }
    void setExtraPages(int v) { sp.edit().putInt("extraPages", Math.max(0, v)).apply(); }

    // ---- dock
    int dockHeight() { return i("dockHeight", 88); }
    void setDockHeight(int v) { si("dockHeight", v); }
    int dockRadius() { return i("dockRadius", 28); }
    void setDockRadius(int v) { si("dockRadius", v); }
    /** 0 full width, 1 compact (as wide as its icons). */
    int dockWidth() { return i("dockWidth", 0); }
    void setDockWidth(int v) { si("dockWidth", v); }
    int dockIconPct() { return i("dockIconPct", 100); }
    void setDockIconPct(int v) { si("dockIconPct", v); }
    /** Glass density of the dock plate, 0..100. */
    int dockGlass() { return i("dockGlass", 40); }
    void setDockGlass(int v) { si("dockGlass", v); }
    int dockMargin() { return i("dockMargin", 12); }
    void setDockMargin(int v) { si("dockMargin", v); }

    /** Swipe up on an app icon runs one of its quick actions (off: it opens the app list, like anywhere else). */
    boolean iconSwipe() { return b("iconSwipe", false); }
    boolean iconSwipeKnown() { return sp.contains("iconSwipe"); }
    void setIconSwipe(boolean v) { sb("iconSwipe", v); }

    /** Chosen quick action per app (component -> shortcut id, "" = just open the app). */
    String quickAction(String key) {
        try {
            return new org.json.JSONObject(sp.getString("quick", "{}")).optString(key, null);
        } catch (JSONException e) {
            return null;
        }
    }

    void setQuickAction(String key, String id) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp.getString("quick", "{}"));
            o.put(key, id);
            sp.edit().putString("quick", o.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    /** One UI's "home screen only": every app lives on the pages, no separate app list. */
    boolean homeOnly() { return b("homeOnly", false); }
    void setHomeOnly(boolean v) { sb("homeOnly", v); }

    /** The launcher turns with the phone (landscape). */
    boolean landscape() { return b("landscape", false); }
    void setLandscape(boolean v) { sb("landscape", v); }
    /** Swipe right on the first screen opens Google Discover (the Google app's feed). */
    boolean discover() { return b("discover", false); }
    void setDiscover(boolean v) { sb("discover", v); }

    /** The question about contacts was answered with no: the search does not offer it again. */
    boolean contactsRefused() { return sp.getBoolean("contactsRefused", false); }
    void setContactsRefused(boolean v) { sp.edit().putBoolean("contactsRefused", v).apply(); }

    boolean seeded() { return sp.getBoolean("seeded", false); }
    void setSeeded(boolean v) { sp.edit().putBoolean("seeded", v).apply(); }

    boolean askedWall() { return sp.getBoolean("askedWall", false); }
    void setAskedWall(boolean v) { sp.edit().putBoolean("askedWall", v).apply(); }
    boolean askedHome() { return sp.getBoolean("askedHome", false); }
    void setAskedHome(boolean v) { sp.edit().putBoolean("askedHome", v).apply(); }

    void bumpUsage(String key) { usage.edit().putInt(key, usage.getInt(key, 0) + 1).apply(); }

    int usageOf(String key) { return usage.getInt(key, 0); }

    Map<String, ?> usageAll() { return usage.getAll(); }

    /** The launcher kept crashing right after its start and switched the heavy effects off: tell about it once. */
    boolean safeMode() { return sp.getBoolean("safeMode", false); }
    void setSafeMode(boolean v) { sp.edit().putBoolean("safeMode", v).apply(); }

    /**
     * Apps that go by another name now (see Apps.moved): their own names, pictures, quick actions,
     * the hidden ones and the counters move along. True when something changed.
     */
    boolean follow(Apps a) {
        boolean any = false;
        for (String pref : new String[]{"names", "customIcons", "quick"}) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(sp.getString(pref, "{}"));
                List<String> keys = new ArrayList<>();
                for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) keys.add(it.next());
                boolean changed = false;
                for (String k : keys) {
                    String now = a.get(k) != null ? null : a.moved(k);
                    if (now == null || o.has(now)) continue;
                    o.put(now, o.get(k));
                    o.remove(k);
                    changed = true;
                }
                if (changed) edit().putString(pref, o.toString()).apply();
                any |= changed;
            } catch (JSONException ignored) {
            }
        }
        Set<String> h = hidden(), now = new HashSet<>();
        for (String k : h) {
            String m = a.get(k) != null ? null : a.moved(k);
            now.add(m == null ? k : m);
        }
        if (!now.equals(h)) {
            setHidden(now);
            any = true;
        }
        for (Map.Entry<String, ?> e : usage.getAll().entrySet()) {
            String k = e.getKey(), m = a.get(k) != null ? null : a.moved(k);
            if (m == null || !(e.getValue() instanceof Integer)) continue;
            usage.edit().putInt(m, usageOf(m) + (Integer) e.getValue()).remove(k).apply();
        }
        return any;
    }
}
