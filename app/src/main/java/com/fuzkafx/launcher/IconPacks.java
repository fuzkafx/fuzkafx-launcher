package com.fuzkafx.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Icon packs from the Play Store in the usual format (ADW / Nova / Lawnchair):
 * an appfilter.xml that maps app components to drawables inside the pack.
 */
final class IconPacks {
    private IconPacks() {}

    private static final String[] ACTIONS = {"org.adw.launcher.THEMES", "com.novalauncher.THEME",
            "com.gau.go.launcherex.theme", "com.teslacoilsw.launcher.THEME", "com.dlto.atom.launcher.THEME"};

    /** Installed packs: package -> name. */
    static Map<String, String> installed(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, String> out = new LinkedHashMap<>();
        for (String a : ACTIONS) {
            List<ResolveInfo> ri = pm.queryIntentActivities(new Intent(a), PackageManager.GET_META_DATA);
            for (ResolveInfo r : ri) {
                String p = r.activityInfo.packageName;
                if (!out.containsKey(p)) out.put(p, r.loadLabel(pm).toString());
            }
        }
        Intent cat = new Intent(Intent.ACTION_MAIN).addCategory("com.anddoes.launcher.THEME");
        for (ResolveInfo r : pm.queryIntentActivities(cat, 0)) {
            String p = r.activityInfo.packageName;
            if (!out.containsKey(p)) out.put(p, r.loadLabel(pm).toString());
        }
        return out;
    }

    private static Pack last;
    private static long lastOf;

    /** The pack, read once: its table has thousands of lines, that takes a tenth of a second and more. From any thread. */
    static synchronized Pack load(Context c, String pkg) throws Exception {
        long of = c.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        if (last == null || !last.pkg.equals(pkg) || lastOf != of) {
            last = new Pack(c, pkg);
            lastOf = of;
        }
        return last;
    }

    /** Reads the pack on another thread and goes on on the main one (also when it could not be read). */
    static void ready(Context c, String pkg, Runnable then) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                load(app, pkg);
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("fuzkafx", "icon pack: " + e);
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(then);
        }, "icon-pack").start();
    }

    /** One loaded pack. */
    static final class Pack {
        final String pkg;
        private final Resources res;
        private final Map<String, String> map = new HashMap<>();
        /** For apps the pack has no icon for: pictures under and over the app's own icon, its cut-out, its size. */
        private final List<String> backs = new ArrayList<>(), masks = new ArrayList<>(), upons = new ArrayList<>();
        private float scale = 1f;

        Pack(Context c, String pkg) throws Exception {
            this.pkg = pkg;
            res = c.getPackageManager().getResourcesForApplication(pkg);
            XmlPullParser xp;
            int id = res.getIdentifier("appfilter", "xml", pkg);
            InputStream in = null;
            android.content.res.XmlResourceParser rp = null;
            try {
                // opened inside the try: a failing parser or stream is closed too
                if (id != 0) {
                    xp = rp = res.getXml(id);
                } else {
                    in = res.getAssets().open("appfilter.xml");
                    xp = XmlPullParserFactory.newInstance().newPullParser();
                    xp.setInput(in, "UTF-8");
                }
                read(xp);
            } finally {
                if (in != null) in.close();
                if (rp != null) rp.close();
            }
        }

        /** A pack from resources and a table that are open already. */
        Pack(Resources res, String pkg, XmlPullParser table) throws Exception {
            this.pkg = pkg;
            this.res = res;
            read(table);
        }

        private void read(XmlPullParser xp) throws Exception {
            for (int ev = xp.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = xp.next()) {
                if (ev != XmlPullParser.START_TAG) continue;
                switch (xp.getName()) {
                    case "item": {
                        String comp = xp.getAttributeValue(null, "component");
                        String draw = xp.getAttributeValue(null, "drawable");
                        if (comp == null || draw == null) continue;
                        String key = normalize(comp);
                        if (key != null && !map.containsKey(key)) map.put(key, draw);
                        break;
                    }
                    case "iconback":
                        pictures(xp, backs);
                        break;
                    case "iconmask":
                        pictures(xp, masks);
                        break;
                    case "iconupon":
                        pictures(xp, upons);
                        break;
                    case "scale":
                        try {
                            scale = U.clamp(Float.parseFloat(xp.getAttributeValue(null, "factor")), 0.2f, 1.5f);
                        } catch (RuntimeException ignored) {   // no number there
                        }
                        break;
                    default:
                }
            }
        }

        /** img1, img2 ...: one of them is taken for each app. */
        private static void pictures(XmlPullParser xp, List<String> out) {
            for (int i = 0; i < xp.getAttributeCount(); i++) {
                String v = xp.getAttributeValue(i);
                if (xp.getAttributeName(i).startsWith("img") && v != null && !v.isEmpty()) out.add(v);
            }
        }

        /** "ComponentInfo{pkg/.Cls}" -> "pkg/pkg.Cls". */
        private static String normalize(String s) {
            int a = s.indexOf('{'), b = s.lastIndexOf('}');
            if (a < 0 || b < a) return null;
            ComponentName cn = ComponentName.unflattenFromString(s.substring(a + 1, b));
            return cn == null ? null : cn.flattenToString();
        }

        Drawable icon(ComponentName cn) {
            return picture(map.get(cn.flattenToString()));
        }

        private Drawable picture(String name) {
            if (name == null) return null;
            int id = res.getIdentifier(name, "drawable", pkg);
            if (id == 0) id = res.getIdentifier(name, "mipmap", pkg);
            if (id == 0) return null;
            try {
                return res.getDrawable(id, null);
            } catch (Resources.NotFoundException e) {
                return null;
            }
        }

        /**
         * The same app always gets the same of several pictures. By the package alone: the sum of the
         * package's and the class's hashes (ComponentName's own) is even for nearly every app.
         */
        private Drawable one(List<String> of, ComponentName cn) {
            return of.isEmpty() ? null : picture(of.get(Math.floorMod(cn.getPackageName().hashCode(), of.size())));
        }

        /**
         * An app the pack has no icon for, dressed the way the pack asks: its own icon made smaller,
         * cut by the mask, on the pack's plate and under its gloss. Null when the pack does not say how.
         */
        Drawable dressed(ComponentName cn, Drawable icon) {
            Drawable back = one(backs, cn), mask = one(masks, cn), upon = one(upons, cn);
            if (icon == null || back == null && mask == null && upon == null) return null;
            int n = 192, in = Math.round(n * (1f - scale) / 2f);
            Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            if (back != null) {
                back.setBounds(0, 0, n, n);
                back.draw(c);
            }
            int whole = c.saveLayer(0, 0, n, n, null);
            icon.setBounds(in, in, n - in, n - in);
            icon.draw(c);
            if (mask != null) {
                // in these packs the solid part of the mask is what goes
                Paint cut = new Paint();
                cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                int layer = c.saveLayer(0, 0, n, n, cut);
                mask.setBounds(0, 0, n, n);
                mask.draw(c);
                c.restoreToCount(layer);
            }
            c.restoreToCount(whole);
            if (upon != null) {
                upon.setBounds(0, 0, n, n);
                upon.draw(c);
            }
            return new BitmapDrawable(res, out);
        }
    }
}
