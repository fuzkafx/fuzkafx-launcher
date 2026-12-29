package com.fuzkafx.launcher;

import android.app.KeyguardManager;
import android.app.WallpaperColors;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * A video as the phone's live wallpaper, for the lock screen: Android lets no app put a video there
 * in any other way. It plays while the phone is locked; on the home screen the launcher draws its own.
 */
public final class LockFilm extends WallpaperService {
    static File file(Context c) { return new File(c.getApplicationContext().getFilesDir(), "lock.live"); }

    private static File still(Context c) { return new File(c.getApplicationContext().getFilesDir(), "lock-film.jpg"); }

    /** The user's video, without its sound. Off the main thread. */
    static void adopt(Context c, android.net.Uri uri) throws IOException {
        File tmp = new File(c.getApplicationContext().getFilesDir(), "lock.live.tmp");
        try {
            LiveWall.film(c, uri, tmp);
            Bitmap b = LiveWall.first(tmp);
            if (b == null) throw new IOException("это видео не читается");
            try (FileOutputStream o = new FileOutputStream(still(c))) {
                WallLayer.fit(b, c).compress(Bitmap.CompressFormat.JPEG, 90, o);
            }
            if (!tmp.renameTo(file(c))) throw new IOException("файл не сохранился");
        } finally {
            tmp.delete();
        }
    }

    /** Its first picture, null when there is no video. */
    static Bitmap picture(Context c) {
        return file(c).exists() ? BitmapFactory.decodeFile(still(c).getPath()) : null;
    }

    /** The launcher's own service is the live wallpaper of the home screen too (the user chose both screens). */
    static boolean runs(Context c) {
        try {
            WallpaperInfo i = WallpaperManager.getInstance(c.getApplicationContext()).getWallpaperInfo();
            return i != null && c.getPackageName().equals(i.getPackageName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The system's window that puts it on a screen: only the user can do that. False: this phone has none. */
    static boolean choose(android.app.Activity a) {
        Intent[] ways = {new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(a, LockFilm.class)),
                new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)};
        for (Intent i : ways) {
            try {
                a.startActivity(i);
                return true;
            } catch (RuntimeException next) {
                // no such window here
            }
        }
        return false;
    }

    @Override
    public Engine onCreateEngine() { return new Film(); }

    private final class Film extends Engine {
        private MediaPlayer player;
        /** shown: its first picture is on the screen (until then it plays anywhere: a paused video starts out black). */
        private boolean ready, seen, shown;
        private long stamp;
        private int fails;
        private final BroadcastReceiver unlocked = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { play(); }
        };

        @Override
        public void onCreate(SurfaceHolder h) {
            super.onCreate(h);
            registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_PRESENT));
        }

        @Override
        public void onDestroy() {
            super.onDestroy();
            unregisterReceiver(unlocked);
            drop();
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder h) {
            super.onSurfaceCreated(h);
            open();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder h) {
            super.onSurfaceDestroyed(h);
            drop();
        }

        @Override
        public void onVisibilityChanged(boolean on) {
            seen = on;
            if (on && (player == null || stamp != file(LockFilm.this).lastModified())) open();   // another video, or the phone took the decoder
            play();
        }

        @Override
        public WallpaperColors onComputeColors() {
            Bitmap b = picture(LockFilm.this);
            return b == null ? null : WallpaperColors.fromBitmap(b);
        }

        private void open() {
            drop();
            File f = file(LockFilm.this);
            if (!f.exists() || fails > 3 || !getSurfaceHolder().getSurface().isValid()) return;
            stamp = f.lastModified();
            MediaPlayer p = player = new MediaPlayer();
            try (FileInputStream in = new FileInputStream(f)) {
                p.setDataSource(in.getFD());
                p.setSurface(getSurfaceHolder().getSurface());
                p.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                p.setLooping(true);
                p.setVolume(0f, 0f);
                p.setOnPreparedListener(m -> {
                    if (m != player) return;
                    ready = true;
                    fails = 0;
                    m.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                    m.start();
                });
                p.setOnInfoListener((m, what, more) -> {
                    if (m != player || what != MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) return false;
                    shown = true;
                    play();
                    return true;
                });
                p.setOnErrorListener((m, a, b) -> {
                    fails++;
                    drop();
                    return true;
                });
                p.prepareAsync();
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("fuzkafx", "lock video: " + e);
                fails++;
                drop();
            }
        }

        private void drop() {
            ready = shown = false;
            if (player != null) player.release();
            player = null;
        }

        /** Only on the lock screen, and in the window where it is being chosen. */
        private void play() {
            if (player == null || !ready || !shown && seen) return;
            boolean on = seen && (isPreview() || getSystemService(KeyguardManager.class).isKeyguardLocked());
            try {
                if (on && !player.isPlaying()) player.start();
                else if (!on && player.isPlaying()) player.pause();
            } catch (IllegalStateException e) {
                drop();
            }
        }
    }
}
