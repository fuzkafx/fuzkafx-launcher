package com.fuzkafx.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Installed apps and the glass icon for each of them. */
final class Apps {
    static final class Entry {
        final ComponentName cn;
        /** The component's name; for an app of another profile (see suffix()) "component#serial". */
        final String key;
        /** The same for the package: whose notifications belong to this icon. */
        final String pkgKey;
        final CharSequence label;
        final LauncherActivityInfo info;
        final UserHandle user;
        /** A second copy of an app (Dual Messenger, XSpace) or an app of the work profile. */
        final boolean second;
        final boolean system;

        Entry(LauncherActivityInfo i, UserHandle u, String suffix, Map<String, String> names) {
            info = i;
            user = u;
            second = !suffix.isEmpty();
            cn = i.getComponentName();
            key = cn.flattenToString() + suffix;
            pkgKey = cn.getPackageName() + suffix;
            String own = names.get(key);
            CharSequence l = own != null ? own : i.getLabel();
            label = l == null || l.length() == 0 ? cn.getPackageName() : l;
            ApplicationInfo ai = i.getApplicationInfo();
            system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
        }
    }

    /** The launcher's own list, while the launcher is alive (the edge panel shows the same apps). */
    static Apps live;

    final LauncherApps la;
    final UserHandle user = Process.myUserHandle();
    private final Context ctx;
    private List<Entry> list = new ArrayList<>();
    private final Map<String, Entry> byKey = new HashMap<>();
    private final Map<String, String> compMap = new HashMap<>();
    private final Map<String, String> pkgMap = new HashMap<>();
    private final Map<String, Drawable> inner = new HashMap<>();
    /** Components the user hid from the app list. */
    Set<String> hidden = new HashSet<>();
    /** Names the user gave to apps (component -> name); set before reload(). */
    Map<String, String> names = new HashMap<>();

    Apps(Context c) {
        ctx = c;
        la = (LauncherApps) c.getSystemService(Context.LAUNCHER_APPS_SERVICE);
        long t0 = Perf.now();
        loadMap();
        Perf.job("Чтение таблицы логотипов", Perf.since(t0));
        load(new Store(c));
    }

    /** The apps the launcher knows already, with icons of their own; read from the phone when it is not running. */
    static Apps like(Context c) {
        return live == null ? new Apps(c) : new Apps(c, live);
    }

    private Apps(Context c, Apps from) {
        ctx = c;
        la = from.la;
        loadMap();
        take(new Store(c));
        list = from.list;
        byKey.putAll(from.byKey);
        originals.putAll(from.originals);
    }

    /** Reads the installed apps, with the user's names, pictures and hidden list. */
    void load(Store st) {
        take(st);
        reload();
        if (st.follow(this)) {   // an app renamed its start screen in an update
            take(st);
            reload();
        }
    }

    private void take(Store st) {
        names = st.names();
        customIcons = st.customIcons();
        hidden = st.hidden();
    }

    /** The logo table is the same for the whole process: read once (settings and the edge panel read it again each time). */
    private static Map<String, String> sComp, sPkg;

    private void loadMap() {
        synchronized (Apps.class) {
            if (sComp == null) {
                Map<String, String> comp = new HashMap<>(), pkg = new HashMap<>();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(ctx.getAssets().open("icon_map.txt"), "UTF-8"))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String[] p = line.split("\t");
                        if (p.length < 3) continue;
                        if (p[0].equals("C")) comp.put(p[1], p[2]);
                        else pkg.put(p[1], p[2]);
                    }
                } catch (IOException ignored) {
                }
                sComp = comp;
                sPkg = pkg;
            }
            compMap.putAll(sComp);
            pkgMap.putAll(sPkg);
        }
    }

    private static final Map<UserHandle, String> SUFFIX = new HashMap<>();

    /**
     * What tells an app of another profile from the phone's own one: "#" and the profile's number,
     * "" for the main profile. Second copies of messengers live in a profile of their own.
     */
    static String suffix(Context c, UserHandle u) {
        if (u == null || u.equals(Process.myUserHandle())) return "";
        synchronized (SUFFIX) {
            String s = SUFFIX.get(u);
            if (s == null) {
                long n = -1;
                try {
                    n = c.getSystemService(android.os.UserManager.class).getSerialNumberForUser(u);
                } catch (RuntimeException ignored) {
                }
                s = n > 0 ? "#" + n : "";
                if (n > 0) SUFFIX.put(u, s);
            }
            return s;
        }
    }

    /** This phone's profiles with apps, the main one first. */
    private List<UserHandle> profiles() {
        List<UserHandle> out = new ArrayList<>();
        out.add(user);
        try {
            for (UserHandle u : la.getProfiles()) if (!out.contains(u)) out.add(u);
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    void reload() {
        version++;
        List<Entry> out = new ArrayList<>();
        Map<String, Entry> m = new HashMap<>();
        for (UserHandle u : profiles()) {
            String suffix = suffix(ctx, u);
            if (suffix.isEmpty() && !u.equals(user)) continue;
            List<LauncherActivityInfo> found;
            try {
                found = la.getActivityList(null, u);
            } catch (RuntimeException e) {
                continue;   // a profile that is just being removed
            }
            for (LauncherActivityInfo i : found) {
                if (i.getComponentName().getPackageName().equals(ctx.getPackageName())) continue;
                Entry e = new Entry(i, u, suffix, names);
                out.add(e);
                m.put(e.key, e);
            }
        }
        final Collator col = Collator.getInstance();
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                return col.compare(a.label.toString(), b.label.toString());
            }
        });
        list = out;
        byKey.clear();
        byKey.putAll(m);
        for (Map<String, ?> made : java.util.Arrays.asList(inner, originals, pictures, packed)) made.keySet().retainAll(m.keySet());
    }

    /** An app was updated, changed or removed: its icons are made again (an update often brings a new one). */
    void evict(String pkg) {
        version++;
        if (pkg.equals(Look.iconPack)) {
            // the icon pack itself: read again, every icon may be another one now
            pack = null;
            failedPack = null;
            packed.clear();
            return;
        }
        String pre = pkg + "/";
        for (Map<String, ?> made : java.util.Arrays.asList(inner, originals, pictures, packed)) made.keySet().removeIf(k -> k.startsWith(pre));
    }

    List<Entry> all() { return list; }

    /** Everything except hidden apps. */
    List<Entry> visible() {
        if (hidden.isEmpty()) return list;
        List<Entry> out = new ArrayList<>();
        for (Entry e : list) if (!hidden.contains(e.key)) out.add(e);
        return out;
    }

    Entry get(String key) { return byKey.get(key); }

    /**
     * The key of an app that is not found under its old name any more: the app renamed its start
     * screen in an update, or the copy comes from a phone where the second profile had another
     * number. Null when the app is really gone.
     */
    String moved(String key) {
        int at = key.indexOf('#');
        String comp = at < 0 ? key : key.substring(0, at);
        ComponentName cn = ComponentName.unflattenFromString(comp);
        if (cn == null) return null;
        Entry only = null;
        int n = 0;
        for (Entry e : list) {
            if (e.second != (at >= 0) || !e.cn.getPackageName().equals(cn.getPackageName())) continue;
            if (e.cn.equals(cn)) return e.key;
            only = e;
            n++;
        }
        // several start screens: which of them the old one became is not known
        return n == 1 ? only.key : null;
    }

    /** The key an app goes by now: this one, the new one after it renamed its start screen, null when it is gone. */
    String now(String key) { return byKey.containsKey(key) ? key : moved(key); }

    /** True when the pack ships a logo for this app. */
    boolean hasLogo(Entry e) { return logoName(e) != null; }

    private String logoName(Entry e) {
        String n = compMap.get(e.cn.flattenToString());
        return n != null ? n : pkgMap.get(e.cn.getPackageName());
    }

    /** Goes up whenever icons or names may have changed: views made before are not reused then. */
    int version;

    /** Palette changed (wallpaper, dark mode): rebuild every cached logo. */
    void clearCache() {
        version++;
        inner.clear();
        pictures.clear();
        packed.clear();
        failedPack = null;
        originals.clear();
        customIcons = new Store(ctx).customIcons();
    }

    /** Only the colour of the logos or the style has changed: the logos made already take the colour they have now. */
    void recolor() {
        version++;
        for (Map.Entry<String, Drawable> e : inner.entrySet()) if (!coloured.contains(e.getKey())) e.getValue().setTint(Look.logoColor);
    }

    private IconPacks.Pack pack;
    private String failedPack;
    /** What was made already: the apps' own icons, the user's pictures, the icons of a pack (of packedOf). */
    private final Map<String, Drawable> originals = new HashMap<>(), pictures = new HashMap<>(), packed = new HashMap<>();
    private String packedOf = "";
    /** Apps shown with their own colourful icon where the others have a logo. */
    private final Set<String> coloured = new HashSet<>();
    /** User pictures per app (component -> file name in files/icons). */
    Map<String, String> customIcons = new HashMap<>();

    /** The icon in the current style (see GlassIcon). */
    Drawable icon(Entry e) {
        Drawable own = ownIcon(e);
        Drawable orig = null;
        if (own == null && (Look.iconStyle == 2 || Look.iconStyle == 4)) orig = original(e);
        // the logo is only drawn in the logo styles: no glyph work for a picture nobody sees
        boolean logoShown = own == null && orig == null;
        GlassIcon g = new GlassIcon(ctx, logoShown ? innerFor(e) : null, orig, own, e.pkgKey);
        if (e.second) g.mark = mark(e.user);
        return g;
    }

    private final Map<UserHandle, Drawable> marks = new HashMap<>();

    /** The system's own sign of a second copy or a work app, on an empty picture as big as the icon. */
    private Drawable mark(UserHandle u) {
        Drawable d = marks.get(u);
        if (d == null) {
            int n = U.dp(ctx, 56);
            // not a mutable picture: into one of those the system draws the sign in place
            android.graphics.drawable.BitmapDrawable none = new android.graphics.drawable.BitmapDrawable(ctx.getResources(),
                    android.graphics.Bitmap.createBitmap(new int[n * n], n, n, android.graphics.Bitmap.Config.ARGB_8888));
            d = none;
            try {
                d = ctx.getPackageManager().getUserBadgedIcon(none, u);
            } catch (RuntimeException ignored) {
            }
            if (d == null || d == none) d = new SecondMark();   // this skin has no sign for it: ours
            marks.put(u, d);
        }
        return d;
    }

    /** A small "2" in the corner. */
    private static final class SecondMark extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        SecondMark() {
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float r = b.width() * 0.15f, x = b.right - r, y = b.bottom - r;
            p.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, r, p);
            p.setColor(0xFF1B1B1F);
            p.setTextSize(r * 1.45f);
            c.drawText("2", x, y - (p.ascent() + p.descent()) / 2f, p);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** What a folder tile shows for an app: the logo, or the app's own icon in the original/pack styles. */
    Drawable mini(Entry e) {
        Drawable own = ownIcon(e);
        if (own != null) return own;
        if (Look.iconStyle == 2 || Look.iconStyle == 4) {
            Drawable o = original(e);
            // a copy of its own: the shared icon gets other bounds from the big icons, and the
            // tile's InsetDrawable does not set them back (icons slid into the tile's corner)
            if (o != null && o.getConstantState() != null) o = o.getConstantState().newDrawable().mutate();
            if (o != null) return new InsetDrawable(o, 0.18f);
        }
        return innerFor(e);
    }

    private Drawable original(Entry e) {
        Drawable d = originals.get(e.key);
        if (d == null) {
            d = e.info.getIcon(0);
            originals.put(e.key, d);
        }
        return d;
    }

    /** The user's picture, else the icon pack's icon when that style is on. */
    private Drawable ownIcon(Entry e) {
        String file = customIcons.get(e.key);
        if (file != null) {
            if (!pictures.containsKey(e.key)) {
                android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(
                        new java.io.File(new java.io.File(ctx.getFilesDir(), "icons"), file).getPath());
                pictures.put(e.key, b == null ? null : new android.graphics.drawable.BitmapDrawable(ctx.getResources(), b));
            }
            Drawable d = pictures.get(e.key);
            if (d != null) return d;
        }
        if (Look.iconStyle != 4 || Look.iconPack.isEmpty()) return null;
        if (!Look.iconPack.equals(packedOf)) {
            packed.clear();
            packedOf = Look.iconPack;
        }
        if (packed.containsKey(e.key)) return packed.get(e.key);
        if ((pack == null || !pack.pkg.equals(Look.iconPack)) && !Look.iconPack.equals(failedPack)) {
            try {
                pack = IconPacks.load(ctx, Look.iconPack);
            } catch (Exception ex) {
                android.util.Log.w("fuzkafx", "icon pack: " + ex);
                pack = null;
                failedPack = Look.iconPack;   // not tried again for every icon
            }
        }
        Drawable d = null;
        if (pack != null) {
            d = pack.icon(e.cn);
            if (d == null) d = pack.dressed(e.cn, original(e));
        }
        packed.put(e.key, d);
        return d;
    }

    /** The bare logo without a tile (shared instance: set bounds right before drawing). */
    Drawable logo(Entry e) { return innerFor(e); }

    private Drawable innerFor(Entry e) {
        Drawable d = inner.get(e.key);
        if (d != null) return d;
        coloured.remove(e.key);
        int fg = Look.logoColor;
        String name = logoName(e);
        if (name != null) {
            int id = ctx.getResources().getIdentifier(name, "drawable",
                    ctx.getResources().getResourcePackageName(R.drawable.ic_launcher));
            if (id != 0) {
                d = ctx.getDrawable(id);
                if (d != null) d = d.mutate();   // the tint must not go into the shared resource
                if (d != null) d.setTint(fg);
            }
        }
        if (d == null) d = fallback(e, fg);
        inner.put(e.key, d);
        return d;
    }

    /** No logo in the pack: use the app's themed (monochrome) icon, else shrink the original. */
    private Drawable fallback(Entry e, int fg) {
        Drawable ic = original(e);
        if (Build.VERSION.SDK_INT >= 33 && ic instanceof AdaptiveIconDrawable) {
            Drawable m = ((AdaptiveIconDrawable) ic).getMonochrome();
            if (m != null) {
                m = m.mutate();
                m.setTint(fg);
                return m;
            }
        }
        if (Look.autoGlyph) {
            // no logo for this app: a glyph read from its own icon, in the same single colour
            long ver = 0;
            try {
                ver = ctx.getPackageManager().getPackageInfo(e.cn.getPackageName(), 0).lastUpdateTime;
            } catch (Exception ignored) {
            }
            Drawable g = AutoGlyph.of(ctx.getResources(), e.key + "@" + ver, ic);
            if (g != null) {
                g.setTint(fg);
                return new InsetDrawable(g, 0.2f);
            }
        }
        coloured.add(e.key);
        // a copy of its own: the same icon is drawn at other sizes elsewhere
        Drawable.ConstantState cs = ic == null ? null : ic.getConstantState();
        return new InsetDrawable(cs == null ? ic : cs.newDrawable(ctx.getResources()).mutate(), 0.22f);
    }
}
