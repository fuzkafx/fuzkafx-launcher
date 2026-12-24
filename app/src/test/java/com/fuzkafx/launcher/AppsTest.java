package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.UserHandle;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.HashSet;

/** Which apps the launcher sees, and that nothing of the user's gets lost: updates, second copies, backups. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppsTest {
    private static Launcher start() {
        Launcher l = Robolectric.buildActivity(Launcher.class).setup().get();
        Fakes.idle(1500);
        return l;
    }

    private static Item onHome(Launcher l, String key) {
        for (Item it : l.home.items) if (it.type == Item.APP && key.equals(it.comp)) return it;
        return null;
    }

    private static String launch(String pkg) {
        return new android.content.ComponentName(pkg, pkg + ".ui.Launch").flattenToString();
    }

    /** Dual Messenger, XSpace, a work profile: the second copy is an app of its own. */
    @Test
    public void secondCopyIsAnAppOfItsOwn() {
        Fakes.phone();
        UserHandle u = Fakes.profile(95);
        Fakes.app("com.whatsapp", "com.whatsapp.Main", "WhatsApp", u);
        Launcher l = start();
        String key = Fakes.key("com.whatsapp");
        Assert.assertEquals(21, l.apps.all().size());
        Apps.Entry first = l.apps.get(key), second = l.apps.get(key + "#95");
        Assert.assertNotNull(first);
        Assert.assertNotNull("no second copy in the list", second);
        Assert.assertFalse(first.second);
        Assert.assertTrue(second.second);
        Assert.assertEquals(u, second.user);
        Assert.assertEquals("com.whatsapp#95", second.pkgKey);
        Assert.assertNull("the second copy is not put out by itself on the first start", onHome(l, second.key));

        Drawable d = l.apps.icon(second);
        d.setBounds(0, 0, 150, 150);
        d.draw(new Canvas(Bitmap.createBitmap(150, 150, Bitmap.Config.ARGB_8888)));
        Assert.assertNotNull("nothing tells the copies apart", ((GlassIcon) d).mark);
        Assert.assertNull(((GlassIcon) l.apps.icon(first)).mark);

        l.home.addNewPackage(second.pkgKey);
        Fakes.idle(500);
        Assert.assertNotNull("a new second copy goes on the home screen", onHome(l, second.key));
        Assert.assertNotNull("the first one stays", onHome(l, first.key));
    }

    /** "Home screen only" puts every app on the pages: one that renamed its start screen is there already. */
    @Test
    public void homeOnlyKeepsOneIconOfARenamedApp() {
        Fakes.phone();
        Launcher l = start();
        l.store.setHomeOnly(true);
        l.home.ensureAllAppsOnHome();
        Fakes.idle(500);
        int icons = l.home.items.size();
        Item it = onHome(l, Fakes.key("org.telegram.messenger"));
        Assert.assertNotNull(it);
        int page = it.page, x = it.x, y = it.y;

        Fakes.gone("org.telegram.messenger");
        Fakes.app("org.telegram.messenger", "org.telegram.messenger.ui.Launch", "Telegram", android.os.Process.myUserHandle());
        l.apps.evict("org.telegram.messenger");
        l.apps.load(l.store);
        l.home.refreshApps();
        Fakes.idle(500);

        int n = 0;
        for (Item s : l.home.items) if (launch("org.telegram.messenger").equals(s.comp)) n++;
        Assert.assertEquals("icons of the renamed app", 1, n);
        Assert.assertEquals("icons in all", icons, l.home.items.size());
        Item now = onHome(l, launch("org.telegram.messenger"));
        Assert.assertEquals(page + ":" + x + ":" + y, now.page + ":" + now.x + ":" + now.y);
    }

    /** An update that renames the app's start screen used to throw the icon off the home screen. */
    @Test
    public void renamedStartScreenKeepsItsPlace() {
        Fakes.phone();
        Launcher l = start();
        String was = Fakes.key("org.telegram.messenger"), inFolder = Fakes.key("com.example.notes");
        Item it = onHome(l, was), notes = onHome(l, inFolder);
        Assert.assertNotNull(it);
        Item f = new Item(Item.FOLDER);
        f.id = l.store.nextId();
        f.page = notes.page;
        f.x = notes.x;
        f.y = notes.y;
        f.kids.addAll(Arrays.asList(inFolder, Fakes.key("com.example.calc")));
        l.home.items.remove(notes);
        l.home.items.remove(onHome(l, Fakes.key("com.example.calc")));
        l.home.items.add(f);
        l.home.commit();
        l.store.setName(was, "Телега");
        l.store.setHidden(new HashSet<>(Arrays.asList(Fakes.key("com.example.files"))));
        l.store.bumpUsage(was);
        int page = it.page, x = it.x, y = it.y;

        for (String p : new String[]{"org.telegram.messenger", "com.example.notes", "com.example.files"}) {
            Fakes.gone(p);
            Fakes.app(p, p + ".ui.Launch", p.endsWith("messenger") ? "Telegram" : p, android.os.Process.myUserHandle());
            l.apps.evict(p);
        }
        l.apps.load(l.store);
        l.home.refreshApps();
        Fakes.idle(500);

        String now = launch("org.telegram.messenger");
        Item moved = onHome(l, now);
        Assert.assertNotNull("the icon left the home screen", moved);
        Assert.assertEquals(page + ":" + x + ":" + y, moved.page + ":" + moved.x + ":" + moved.y);
        Assert.assertEquals("Телега", l.apps.get(now).label.toString());
        Assert.assertEquals(1, l.store.usageOf(now));
        Assert.assertTrue("the app left its folder: " + f.kids, f.kids.contains(launch("com.example.notes")));
        Assert.assertEquals(2, f.kids.size());
        Assert.assertTrue("a hidden app came back", l.apps.hidden.contains(launch("com.example.files")));
        // and it is saved that way
        boolean saved = false;
        for (Item s : l.store.load()) saved |= now.equals(s.comp);
        Assert.assertTrue("not saved under the new name", saved);
    }

    /** A copy saved by hand brings back everything on another phone: places, names, pictures, counters. */
    @Test
    public void copyBringsEverythingBack() throws Exception {
        Fakes.phone();
        Launcher l = start();
        Context c = l;
        String wa = Fakes.key("com.whatsapp");
        File pic = new File(Backup.iconDir(c), "abc-1.png");
        Assert.assertTrue(pic.getParentFile().isDirectory() || pic.getParentFile().mkdirs());
        byte[] body = {1, 2, 3, 4, 5};
        try (FileOutputStream o = new FileOutputStream(pic)) {
            o.write(body);
        }
        l.store.setCustomIcon(wa, "abc-1.png");
        l.store.setName(wa, "Вацап");
        l.store.setHidden(new HashSet<>(Arrays.asList(Fakes.key("com.example.files"))));
        l.store.setFolderDim(37);
        for (int i = 0; i < 5; i++) l.store.bumpUsage(wa);
        int n = l.home.items.size();
        String json = Backup.export(c, true);

        for (String p : new String[]{"launcher", "usage"}) {
            c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit();
        }
        Assert.assertTrue(pic.delete());
        Assert.assertFalse("a foreign file was taken for a copy", Backup.restore(c, "{\"format\":\"x\"}"));
        Assert.assertFalse(Backup.restore(c, null));
        Assert.assertTrue(Backup.restore(c, json));

        Store s = new Store(c);
        Assert.assertEquals(n, s.load().size());
        Assert.assertEquals("Вацап", s.names().get(wa));
        Assert.assertEquals("abc-1.png", s.customIcons().get(wa));
        Assert.assertTrue(s.hidden().contains(Fakes.key("com.example.files")));
        Assert.assertEquals(37, s.folderDim());
        Assert.assertEquals(5, s.usageOf(wa));
        Assert.assertArrayEquals("the picture did not come back", body, java.nio.file.Files.readAllBytes(pic.toPath()));
    }

    /** A copy cannot write outside the folder of the pictures. */
    @Test
    public void copyWithAPathWritesNothing() throws Exception {
        Fakes.phone();
        Launcher l = start();
        l.store.setCustomIcon(Fakes.key("com.whatsapp"), "../evil.png");
        org.json.JSONObject o = new org.json.JSONObject(Backup.export(l, true));
        o.put("icons", new org.json.JSONObject().put("../evil.png", "AQID"));
        Assert.assertTrue(Backup.restore(l, o.toString()));
        Assert.assertFalse(new File(l.getFilesDir(), "evil.png").exists());
    }

    /** Three falls right after the start: the heavy effects go off, once, and the launcher says so. */
    @Test
    public void aRowOfFallsSwitchesTheHeavyEffectsOff() {
        Fakes.phone();
        Context c = org.robolectric.RuntimeEnvironment.getApplication();
        c.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putBoolean("starting", true).commit();
        org.robolectric.shadows.ShadowActivityManager am =
                org.robolectric.Shadows.shadowOf(c.getSystemService(android.app.ActivityManager.class));
        for (int i = 0; i < 3; i++) {
            am.addApplicationExitInfo(org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                    .setProcessName(c.getPackageName()).setReason(android.app.ApplicationExitInfo.REASON_CRASH_NATIVE)
                    .setTimestamp(System.currentTimeMillis() - i * 20_000L).setDescription("fall").build());
        }
        Store s = new Store(c);
        s.setGpuGlass(true);
        s.setHalfBlur(true);
        Crash.guard(c, s);
        Assert.assertFalse(s.gpuGlass());
        Assert.assertFalse(s.halfBlur());
        Assert.assertTrue(s.safeMode());
        Assert.assertNotNull("no report about a native fall", Crash.last(c));
        Launcher l = start();
        Assert.assertFalse("it is told once", l.store.safeMode());
    }
}
