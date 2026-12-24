package com.fuzkafx.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The whole home screen (layout, settings, own icon pictures) as one JSON file.
 *
 * With all-files access the launcher keeps a copy in Documents/fuzkafx/home.json (the pictures next
 * to it, in icons/) on every change, so the home screen survives a reinstall or a new phone. Without
 * it the copy is saved and restored by hand from the settings (any folder, via the file picker).
 * There is always one copy: a new one takes the place of the old one.
 */
final class Backup {
    private Backup() {}

    private static final String FORMAT = "fuzkafx-home";
    /** Settings that belong to this install, not to the home screen. */
    private static final Set<String> LOCAL = new HashSet<>(Arrays.asList("askedHome", "askedWall", "seeded", "reset",
            "reload", "rev", "offeredRestore", "seenVersion", "perfOn", "perfOverlay", "safeMode", "contactsRefused"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** One writer for the automatic copy: two at once wrote the same temporary file. */
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> new Thread(r, "backup"));
    private static Runnable pending;

    static File autoFile() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "fuzkafx/home.json");
    }

    private static File autoIcons() {
        return new File(autoFile().getParentFile(), "icons");
    }

    /** Where the pictures the user chose for apps are kept. */
    static File iconDir(Context c) {
        return new File(c.getFilesDir(), "icons");
    }

    static boolean hasAuto() {
        return WallLayer.canRead() && autoFile().isFile();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    private static SharedPreferences usage(Context c) {
        return c.getSharedPreferences("usage", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ writing

    /** pictures: the user's icon pictures inside the file too (a copy that travels as one file). */
    static String export(Context c, boolean pictures) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("version", 1);
        root.put("saved", System.currentTimeMillis());
        root.put("prefs", pack(prefs(c), k -> !LOCAL.contains(k)));
        JSONObject use = new JSONObject();
        for (Map.Entry<String, ?> e : usage(c).getAll().entrySet()) use.put(e.getKey(), e.getValue());
        root.put("usage", use);
        if (pictures) {
            JSONObject icons = new JSONObject();
            for (String name : new Store(c).customIcons().values()) {
                try {
                    icons.put(name, Base64.encodeToString(bytes(new File(iconDir(c), name)), Base64.NO_WRAP));
                } catch (IOException ignored) {
                    // the picture is lost already: the app keeps its usual icon
                }
            }
            root.put("icons", icons);
        }
        return root.toString(1);
    }

    private static JSONObject pack(SharedPreferences sp, java.util.function.Predicate<String> want) throws JSONException {
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (!want.test(e.getKey())) continue;
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof Boolean) o.put("t", "b");
            else if (v instanceof Integer) o.put("t", "i");
            else if (v instanceof Long) o.put("t", "l");
            else if (v instanceof String) o.put("t", "s");
            else if (v instanceof Set) {   // the hidden apps
                o.put("t", "ss");
                v = new JSONArray((Collection<?>) v);
            } else continue;
            prefs.put(e.getKey(), o.put("v", v));
        }
        return prefs;
    }

    private static void unpack(JSONObject prefs, SharedPreferences.Editor ed, java.util.function.Predicate<String> want)
            throws JSONException {
        Iterator<String> it = prefs.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!want.test(k)) continue;
            JSONObject o = prefs.getJSONObject(k);
            switch (o.getString("t")) {
                case "b": ed.putBoolean(k, o.getBoolean("v")); break;
                case "i": ed.putInt(k, o.getInt("v")); break;
                case "l": ed.putLong(k, o.getLong("v")); break;
                case "ss": {
                    JSONArray a = o.getJSONArray("v");
                    Set<String> set = new HashSet<>();
                    for (int i = 0; i < a.length(); i++) set.add(a.getString(i));
                    ed.putStringSet(k, set);
                    break;
                }
                default: ed.putString(k, o.getString("v"));
            }
        }
    }

    // ------------------------------------------------------------------ reading

    /** Replace the home screen with the one in json; the launcher picks it up on resume. */
    static boolean restore(Context c, String json) {
        if (json == null) return false;
        try {
            JSONObject root = new JSONObject(json);
            if (!FORMAT.equals(root.optString("format"))) return false;
            JSONObject prefs = root.getJSONObject("prefs");
            SharedPreferences sp = prefs(c);
            SharedPreferences.Editor ed = sp.edit();
            // copies made before string sets were saved carry no hidden-apps list: keep the current one
            boolean oldCopy = !prefs.has("hidden") && !prefs.has("dataV");
            for (String k : sp.getAll().keySet()) {
                if (LOCAL.contains(k) || (oldCopy && "hidden".equals(k))) continue;
                ed.remove(k);
            }
            // a hand-made or foreign file must not switch on what belongs to this install only
            unpack(prefs, ed, k -> !LOCAL.contains(k));
            ed.putBoolean("seeded", true);
            ed.putBoolean("reload", true);
            ed.putInt("rev", sp.getInt("rev", 0) + 1);
            ed.commit();
            JSONObject use = root.optJSONObject("usage");
            if (use != null) {
                SharedPreferences us = usage(c);
                SharedPreferences.Editor ue = us.edit();
                Iterator<String> it = use.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    ue.putInt(k, Math.max(us.getInt(k, 0), use.optInt(k)));
                }
                ue.apply();
            }
            takeIcons(c, root.optJSONObject("icons"));
            return true;
        } catch (JSONException | RuntimeException e) {
            Log.w("fuzkafx", "restore: " + e);
            return false;
        }
    }

    /** The icon pictures of a copy: from the file itself, else from the folder of the automatic copy. */
    private static void takeIcons(Context c, JSONObject packed) {
        for (String name : new Store(c).customIcons().values()) {
            File to = new File(iconDir(c), name);
            if (to.isFile()) continue;
            try {
                byte[] b = null;
                if (packed != null && packed.has(name)) b = Base64.decode(packed.getString(name), Base64.DEFAULT);
                else if (WallLayer.canRead() && new File(autoIcons(), name).isFile()) b = bytes(new File(autoIcons(), name));
                if (b != null) write(to, b);
            } catch (IOException | JSONException | IllegalArgumentException e) {
                Log.w("fuzkafx", "icon from a copy: " + e);
            }
        }
    }

    /** A file name and nothing more: one that comes from a copy never leads to another folder. */
    static boolean plain(String name) {
        return name.matches("[0-9A-Za-z._-]+") && !name.startsWith(".");
    }

    /** A picture the launcher named (Launcher.saveIcon): the folder is open to everybody, other files are not touched. */
    private static boolean ours(String name) {
        return name.matches("[0-9a-f]+-[0-9]+\\.png(\\.tmp)?");
    }

    /** Only some settings (a theme), under its own format name. */
    static String exportKeys(Context c, String format, String[] keys) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", format);
        root.put("version", 1);
        root.put("prefs", pack(prefs(c), new HashSet<>(Arrays.asList(keys))::contains));
        return root.toString(1);
    }

    static boolean restoreKeys(Context c, String format, String json, String[] keys) {
        try {
            JSONObject root = new JSONObject(json);
            if (!format.equals(root.optString("format"))) return false;
            SharedPreferences sp = prefs(c);
            SharedPreferences.Editor ed = sp.edit();
            JSONObject prefs = root.getJSONObject("prefs");
            for (String k : keys) if (!prefs.has(k)) ed.remove(k);   // was as at the start where the look comes from
            unpack(prefs, ed, new HashSet<>(Arrays.asList(keys))::contains);
            ed.putInt("rev", sp.getInt("rev", 0) + 1);
            ed.commit();
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ undo

    private static File undoFile(Context c) {
        return new File(c.getFilesDir(), "undo.json");
    }

    /** A copy taken right before a big change (reset, restore, theme, grid), for "undo". */
    static void safety(Context c) {
        try {
            write(undoFile(c), export(c, false).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w("fuzkafx", "safety copy: " + e);
        }
    }

    static String readUndo(Context c) {
        return text(undoFile(c));
    }

    static long savedAt(String json) {
        try {
            return new JSONObject(json).optLong("saved", 0);
        } catch (JSONException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ the automatic copy

    private static SharedPreferences.OnSharedPreferenceChangeListener watcher;

    /**
     * Any setting that changes (sliders, switches, dimming ...) updates the automatic copy too.
     * Before, only the layout and app names did, so settings changed afterwards were missing.
     */
    static void watch(Context c) {
        if (watcher != null) return;
        final Context app = c.getApplicationContext();
        watcher = (sp, key) -> {
            if (key != null && !LOCAL.contains(key)) autoSave(app);
        };
        prefs(app).registerOnSharedPreferenceChangeListener(watcher);
        WRITER.execute(() -> tidy(app));
    }

    /** Write the automatic copy a moment after the last change, off the main thread. */
    static void autoSave(Context c) {
        final Context app = c.getApplicationContext();
        if (pending == null) pending = () -> WRITER.execute(() -> saveAuto(app));
        MAIN.removeCallbacks(pending);
        MAIN.postDelayed(pending, 1500);
    }

    private static void saveAuto(Context c) {
        try {
            if (!WallLayer.canRead() || oldCopyNotOffered(c)) return;
            write(autoFile(), export(c, false).getBytes(StandardCharsets.UTF_8));
            // each picture is written once and goes when no icon uses it any more
            Set<String> used = new HashSet<>(new Store(c).customIcons().values());
            for (String name : used) {
                File from = new File(iconDir(c), name), to = new File(autoIcons(), name);
                if (from.isFile() && !to.isFile()) write(to, bytes(from));
            }
            File[] there = autoIcons().listFiles();
            if (there != null) for (File f : there) if (!used.contains(f.getName()) && ours(f.getName())) f.delete();
        } catch (IOException | JSONException | RuntimeException e) {
            Log.w("fuzkafx", "backup: " + e);
        }
    }

    /** Pictures that neither the home screen nor the "undo" copy uses are not kept for ever. */
    private static void tidy(Context c) {
        File[] all = iconDir(c).listFiles();
        if (all == null || all.length == 0) return;
        Set<String> used = new HashSet<>(new Store(c).customIcons().values());
        String undo = readUndo(c);
        long old = System.currentTimeMillis() - 24 * 3600_000L;
        for (File f : all) {
            if (used.contains(f.getName()) || f.lastModified() > old) continue;
            if (undo == null || !undo.contains(f.getName())) f.delete();
        }
    }

    /**
     * The copy on disk is from before this install and the launcher has not yet offered to bring it
     * back: it must not be overwritten (a settings change after a reinstall used to replace it with
     * the fresh empty home screen before the offer could ever appear).
     */
    private static boolean oldCopyNotOffered(Context c) {
        if (new Store(c).offeredRestore()) return false;
        File f = autoFile();
        if (!f.isFile()) return false;
        long installed;
        try {
            installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).firstInstallTime;
        } catch (Exception e) {
            return false;
        }
        return f.lastModified() < installed;
    }

    static String readAuto() {
        return text(autoFile());
    }

    // ------------------------------------------------------------------ files

    static String read(InputStream in) throws IOException {
        return new String(all(in), StandardCharsets.UTF_8);
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    private static byte[] bytes(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return all(in);
        }
    }

    private static String text(File f) {
        try {
            return f.isFile() ? new String(bytes(f), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Through a temporary file: a phone switched off half way never leaves a cut file behind. */
    private static void write(File f, byte[] b) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("no folder " + dir);
        File tmp = new File(dir, f.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(b);
        }
        if (!tmp.renameTo(f)) throw new IOException("rename " + f);
    }
}
