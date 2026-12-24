package com.fuzkafx.launcher;

import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowMediaController;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The launcher's own widgets, the sheets they are picked in, and the open folder. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-rRU-w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetsTest {
    private Launcher l;
    private HomeRoot h;
    private float W, H;

    @Before
    public void start() {
        Fakes.phone();
        l = Robolectric.buildActivity(Launcher.class).setup().get();
        h = l.home;
        Fakes.idle(1500);
        W = h.getWidth();
        H = h.getHeight();
    }

    private static void draw(View v, int w, int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        v.draw(new Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)));
    }

    /** A player with this cover address and state, the way its app shows up on the phone. */
    private MediaController player(String cover, int state) {
        MediaSession s = new MediaSession(l, "player");
        MediaController m = s.getController();
        ShadowMediaController sm = Shadows.shadowOf(m);
        sm.setPackageName("com.spotify.music");
        MediaMetadata.Builder b = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Песня")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Автор");
        if (cover != null) b.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, cover);
        sm.setMetadata(b.build());
        sm.setPlaybackState(state(state));
        Shadows.shadowOf(l.getSystemService(MediaSessionManager.class)).addController(m);
        return m;
    }

    private static PlaybackState state(int s) {
        return new PlaybackState.Builder().setState(s, 0, 1f).build();
    }

    private BuiltinView music() {
        BuiltinView v = new BuiltinView(l, BuiltinView.MUSIC, true, true);
        l.addContentView(v, new ViewGroup.LayoutParams(900, 300));
        Fakes.idle(50);
        return v;
    }

    /** Waits for what other threads do (they run in real time); frames go on, messages wait for them. */
    private static void settle() throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            Thread.sleep(10);
            Fakes.idle(8);
        }
    }

    @Test
    public void coverThatDoesNotLoadIsAskedForOnceAMinute() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        Shadows.shadowOf(l.getContentResolver()).registerInputStreamSupplier(Uri.parse("content://covers/none"), () -> {
            asked.incrementAndGet();
            return new ByteArrayInputStream(new byte[]{1, 2, 3});
        });
        player("content://covers/none", PlaybackState.STATE_PLAYING);
        BuiltinView v = music();
        for (int i = 0; i < 10; i++) {
            draw(v, 900, 300);
            settle();
        }
        Assert.assertEquals("a cover that gives nothing is read again and again", 1, asked.get());
        Fakes.idle(61_000);
        draw(v, 900, 300);
        settle();
        Assert.assertEquals("it is never tried again", 2, asked.get());
    }

    @Test
    public void bigCoverIsMadeSmall() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        Bitmap.createBitmap(3000, 3000, Bitmap.Config.RGB_565).compress(Bitmap.CompressFormat.PNG, 100, png);
        Shadows.shadowOf(l.getContentResolver()).registerInputStreamSupplier(Uri.parse("content://covers/big"),
                () -> new ByteArrayInputStream(png.toByteArray()));
        player("content://covers/big", PlaybackState.STATE_PLAYING);
        BuiltinView v = music();
        java.util.Map<String, Bitmap> covers = ReflectionHelpers.getStaticField(BuiltinView.class, "COVERS");
        for (int i = 0; i < 20 && covers.isEmpty(); i++) {
            draw(v, 900, 300);
            settle();
        }
        Bitmap b = covers.get("content://covers/big");
        Assert.assertNotNull("the cover did not come", b);
        Assert.assertTrue("not made small: " + b.getWidth(), b.getWidth() >= U.dp(l, 132) && b.getWidth() < U.dp(l, 264));
        draw(v, 900, 300);
        Assert.assertEquals("Сейчас играет: Песня, Автор", v.spoken());
    }

    /** The stack turns to the music when it starts, and then stays where the person turned it. */
    @Test
    public void stackTurnsToMusicOnlyWhenItStarts() {
        MediaController m = player(null, PlaybackState.STATE_PAUSED);
        Item it = new Item(Item.BUILTIN);
        it.comp = BuiltinView.STACK;
        StackView s = new StackView(l, it, true, v -> { });
        l.addContentView(s, new ViewGroup.LayoutParams(900, 450));
        Fakes.idle(500);
        int music = StackView.kinds(it).indexOf(BuiltinView.MUSIC);
        Assert.assertNotEquals(music, s.pages.indexOf(s.currentPage()));
        ShadowMediaController sm = Shadows.shadowOf(m);
        sm.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PLAYING));
        Fakes.idle(800);
        Assert.assertEquals("it did not turn to the music", music, s.pages.indexOf(s.currentPage()));
        s.goTo(2);
        Fakes.idle(800);
        for (int i = 0; i < 5; i++) {
            sm.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PLAYING));
            Fakes.idle(300);
        }
        Assert.assertEquals("news from the player turned it back", 2, s.pages.indexOf(s.currentPage()));
        sm.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED));
        sm.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PLAYING));
        Fakes.idle(800);
        Assert.assertEquals("it does not turn to music that starts again", music, s.pages.indexOf(s.currentPage()));
    }

    @Test
    public void everyWidgetDrawsAtAnySize() throws Exception {
        Weather.now = new Weather.Now(-12.4f, "Переменная облачность", "Петропавловск-Камчатский");
        for (String kind : BuiltinView.KINDS) {
            for (int style = 0; style < 3; style++) {
                for (int pct : new int[]{50, 100, 200}) {
                    for (int[] size : new int[][]{{160, 160}, {460, 480}, {980, 300}, {980, 700}}) {
                        BuiltinView v = new BuiltinView(l, kind, true, true);
                        v.setOpts(new org.json.JSONObject().put("style", style).put("textPct", pct));
                        draw(v, size[0], size[1]);
                        Assert.assertTrue(v.spoken().startsWith(BuiltinView.title(kind)));
                    }
                }
            }
        }
        Assert.assertEquals("Погода: -12°, Переменная облачность, Петропавловск-Камчатский",
                new BuiltinView(l, BuiltinView.WEATHER, true, true).spoken());
        Weather.now = null;
    }

    // ---------------------------------------------------------------- sheets

    private Sheet openWidgets() {
        List<AppWidgetProviderInfo> list = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            AppWidgetProviderInfo a = new AppWidgetProviderInfo();
            a.provider = new ComponentName("com.example.app" + i, "W");
            a.minWidth = a.minHeight = 300;
            list.add(a);
            titles.add("Приложение " + i + " — Виджет " + i);
        }
        h.showWidgetSheet(list, titles, x -> { });
        Fakes.idle(800);
        return ReflectionHelpers.getField(h, "sheet");
    }

    private boolean open() {
        return ReflectionHelpers.getField(h, "sheet") != null;
    }

    private float top(Sheet s) {
        return h.rectOf(s.panel).top;
    }

    @Test
    public void swipeDownClosesTheSheet() {
        Sheet s = openWidgets();
        Assert.assertEquals("not at its place", H, h.rectOf(s.panel).bottom, 1f);
        Fakes.swipe(h, W / 2f, top(s) + 60, W / 2f, top(s) + 900, 200);
        Assert.assertFalse("a swipe down did not close it", open());
        Assert.assertNull("it stayed on the screen", s.getParent());
    }

    @Test
    public void sheetPulledALittleGoesBack() {
        Sheet s = openWidgets();
        float t = top(s);
        Fakes.touch(h, MotionEvent.ACTION_DOWN, W / 2f, t + 60);
        for (int i = 1; i <= 20; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W / 2f, t + 60 + i * 10);
        }
        Assert.assertEquals("it does not follow the finger", t + 200, top(s), 60f);
        for (int i = 0; i < 20; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W / 2f, t + 260);
        }
        Fakes.touch(h, MotionEvent.ACTION_UP, W / 2f, t + 260);
        Fakes.idle(1000);
        Assert.assertTrue(open());
        Assert.assertEquals("it did not go back", t, top(s), 0.5f);
    }

    /** The list scrolls as a list; pulled down from its very top it takes the sheet along. */
    @Test
    public void listInTheSheetScrolls() {
        Sheet s = openWidgets();
        ListView lv = null;
        for (int i = 0; i < s.panel.getChildCount(); i++) if (s.panel.getChildAt(i) instanceof ListView) lv = (ListView) s.panel.getChildAt(i);
        Assert.assertNotNull(lv);
        float y = h.rectOf(lv).centerY();
        Fakes.swipe(h, W / 2f, y + 400, W / 2f, y - 400, 150);
        Assert.assertTrue("the list did not scroll", lv.canScrollVertically(-1));
        Assert.assertTrue(open());
        int first = lv.getFirstVisiblePosition();
        Fakes.touch(h, MotionEvent.ACTION_DOWN, W / 2f, y);
        for (int i = 1; i <= 6; i++) {
            Fakes.idle(16);
            Fakes.touch(h, MotionEvent.ACTION_MOVE, W / 2f, y + i * 30);
        }
        Fakes.touch(h, MotionEvent.ACTION_CANCEL, W / 2f, y + 180);
        Fakes.idle(500);
        Assert.assertTrue("scrolling back closed the sheet", open());
        Assert.assertTrue(lv.getFirstVisiblePosition() <= first);
        lv.setSelection(0);
        Fakes.idle(100);
        Fakes.swipe(h, W / 2f, y - 300, W / 2f, y + 600, 150);
        Assert.assertFalse("pulled from the top of the list it did not close", open());
    }

    @Test
    public void tapBesideAndBackCloseTheSheet() {
        Sheet s = openWidgets();
        Fakes.tap(h, W / 2f, top(s) + 60);
        Assert.assertTrue("a tap on the title closed it", open());
        Fakes.tap(h, W / 2f, top(s) / 2f);
        Assert.assertFalse("a tap beside it did not close it", open());
        openWidgets();
        h.onBack();
        Fakes.idle(800);
        Assert.assertFalse(open());
        // shut before its first frame: nothing may stay on the screen
        h.showWallSheet();
        Sheet w = ReflectionHelpers.getField(h, "sheet");
        h.closeSheet();
        Fakes.idle(800);
        Assert.assertNull(w.getParent());
    }

    @Test
    public void iconsUnderTheFolderTitleAreNotCaught() {
        Item f = new Item(Item.FOLDER);
        f.title = "Папка";
        for (Apps.Entry e : l.apps.all()) f.kids.add(e.cn.flattenToString());
        for (Apps.Entry e : l.apps.all()) f.kids.add(e.cn.flattenToString());
        FolderPopup p = new FolderPopup(h, f, (int) W, (int) (H * 0.6f));
        h.addView(p, new ViewGroup.LayoutParams(-1, -1));
        Fakes.idle(100);
        View scroll = ReflectionHelpers.getField(p, "scroll");
        View grid = ReflectionHelpers.getField(p, "grid");
        View kid = ((ViewGroup) grid).getChildAt(0);
        android.graphics.RectF at = h.rectOf(kid);
        Assert.assertSame(kid, p.kidAt(at.centerX(), at.centerY()));
        scroll.scrollBy(0, Math.round(at.height()));
        Assert.assertTrue("nothing to scroll", scroll.getScrollY() > 0);
        android.graphics.RectF now = h.rectOf(kid);
        Assert.assertNull("an icon under the title was caught", p.kidAt(now.centerX(), now.top + 4));
    }
}
