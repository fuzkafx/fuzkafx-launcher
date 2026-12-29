package com.fuzkafx.launcher;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * The wallpaper, drawn by the launcher itself so it can move and blur.
 *
 * Android only lets a launcher read the wallpaper image with "all files access"
 * (MANAGE_EXTERNAL_STORAGE). Without it, or with another app's live wallpaper, this view
 * stays empty and the system wallpaper shows through as before.
 *
 * A moving wallpaper of the launcher's own (LiveWall) lies over the still one, which is its
 * first frame: that is what the system shows, and what is left when the film cannot play.
 *
 * - tilt: the picture is drawn a little larger than the screen and slides the
 *   opposite way to the icons, so the icons seem to float above it;
 * - pages: it drifts sideways a little while the pages scroll;
 * - blur 0..1: crossfades to a blurred copy and dims (drawer, folders);
 * - zoom 0..1: grows a little (drawer, like One UI).
 */
final class WallLayer extends View implements GlassBg.Backdrop {
    private static final float OVERSCAN = 1.12f;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Matrix m = new Matrix();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Bitmap sharp, soft;
    /** The wallpaper layer of the running launcher, for glass that shows what is behind it. */
    static WallLayer current;
    /** Lightly blurred copy for frosted glass tiles, and how it maps onto this view right now. */
    Bitmap frost;
    final Matrix frostMatrix = new Matrix();
    final Matrix sharpMatrix = new Matrix();
    private float placeX, placeY, placeW, placeH;
    private float tiltX, tiltY, page, blur, zoom;
    private int dim;
    /** Strength of the shade over the blurred wallpaper, from the dimming sliders (1 = as designed). */
    float dimK = 1f;
    private boolean loading;
    private int gen;

    WallLayer(Context c) {
        super(c);
        setWillNotDraw(false);
        current = this;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        endLive();
        if (current == this) current = null;
        GlassBg.BACKDROPS.remove(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        current = this;
        if (!GlassBg.BACKDROPS.contains(this)) GlassBg.BACKDROPS.add(this);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // another window of the launcher may have come and gone: the panels take their glass from this one
        if (visibility == VISIBLE) current = this;
        seen(visibility == VISIBLE);
    }

    /**
     * Set by the glass that is about to draw: its canvas is a picture in ordinary memory, which
     * cannot take the frames of a moving wallpaper. It gets the still one.
     */
    static boolean stills;

    private boolean moving() { return liveSharp != null && !stills; }

    @Override public Bitmap frostBitmap() { return moving() ? liveSoft : frost; }
    @Override public Matrix frostMatrix() { return asIf < 0 ? moving() ? liveSoftM : frostMatrix : alt(true); }
    @Override public Bitmap sharpBitmap() { return moving() ? liveSharp : sharp; }
    @Override public Matrix sharpMatrix() { return asIf < 0 ? moving() ? liveSharpM : sharpMatrix : alt(false); }

    /** The blurred copy of the still picture. */
    Bitmap frost() { return frost; }

    /**
     * While the app list slides in or out, glass is drawn once and then only moved, so it has to show
     * the wallpaper the way it will be when the slide ends: 1 = as with the list open, 0 = as on the
     * home screen, -1 = as it is right now. Set by the glass that is about to draw.
     */
    static int asIf = -1;
    /** Blur and shade strength at those two ends (kept up to date by the home screen). */
    float listBlur = 1f, homeBlur, listDimK = 1f, homeDimK = 1f;
    private final Matrix altM = new Matrix();
    private final float[] spot = new float[4];

    private Matrix alt(boolean frosted) {
        Bitmap b = frosted ? frostBitmap() : sharpBitmap();
        if (b == null || !spot(asIf, spot)) return frosted ? frostMatrix : sharpMatrix;
        altM.setScale(spot[2] / b.getWidth(), spot[3] / b.getHeight());
        altM.postTranslate(spot[0], spot[1]);
        return altM;
    }

    private float blurAs() { return asIf < 0 ? blur : asIf == 1 ? listBlur : homeBlur; }
    private float dimAs() { return asIf < 0 ? dimK : asIf == 1 ? listDimK : homeDimK; }
    @Override public View view() { return this; }
    @Override public int shade() { return GlassBg.overlay(dimNow(), homeShade()); }

    /** How blurred the wallpaper is drawn right now (app list, folder), 0..1. */
    float blurNow() { return soft == null ? 0f : blurAs(); }

    /** How strongly the blurred copy is laid over the picture right now, 0..1. */
    float softAlphaNow() { return Math.min(1f, blurAs() * 1.4f) * (0.35f + 0.65f * Look.blur); }

    /** The darkening laid over the blurred wallpaper right now. */
    int dimNow() { return U.alpha(dim, Math.round(((dim >>> 24) & 0xFF) * blurAs() * dimAs())); }

    /** The wallpaper picture itself, for the settings preview. */
    Bitmap sharp() { return sharp; }

    /** Why the wallpaper could not be read last time, or null. */
    static volatile String lastError;

    /** The launcher's own copy of the wallpaper picture (chosen in its settings). */
    static java.io.File ownCopy(Context c) {
        return new java.io.File(c.getApplicationContext().getFilesDir(), "wallpaper.jpg");
    }

    private static android.content.SharedPreferences wallPrefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("wall", Context.MODE_PRIVATE);
    }

    /**
     * True while the launcher's own copy is still the picture set as the home screen wallpaper.
     * The wallpaper can be changed elsewhere (phone settings, gallery); the copy is stale then and
     * drawing it would cover the new wallpaper with the old one.
     */
    static boolean ownCurrent(Context c) {
        if (!ownCopy(c).exists()) return false;
        // the launcher's own video for the lock screen was put on both: the home screen keeps its picture
        if (LockFilm.runs(c)) return true;
        int cur;
        try {
            cur = WallpaperManager.getInstance(c.getApplicationContext()).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        } catch (RuntimeException e) {
            return true;   // cannot tell: keep using the copy
        }
        android.content.SharedPreferences sp = wallPrefs(c);
        if (!sp.contains("id")) {
            // a copy from before the launcher kept track: the wallpaper as it is now is taken for it
            sp.edit().putInt("id", cur).apply();
            return true;
        }
        return sp.getInt("id", -1) == cur;
    }

    /**
     * Makes bmp the home screen wallpaper (the lock screen's too when asked) and keeps it as the
     * launcher's own copy, for the glass to bend. Off the main thread.
     */
    static void adopt(Context c, Bitmap bmp, boolean lockToo) throws java.io.IOException {
        Context app = c.getApplicationContext();
        WallpaperManager wm = WallpaperManager.getInstance(app);
        wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM | (lockToo ? WallpaperManager.FLAG_LOCK : 0));
        java.io.File tmp = new java.io.File(app.getFilesDir(), "wallpaper.jpg.tmp");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)) throw new java.io.IOException("копия не сохранилась");
        }
        if (!tmp.renameTo(ownCopy(app))) throw new java.io.IOException("копия не сохранилась");
        liveFile(app).delete();   // a still picture takes the place of the film
        int id = -1;
        try {
            id = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        } catch (RuntimeException ignored) {
        }
        wallPrefs(app).edit().putInt("id", id).putBoolean("light", isLight(bmp)).commit();
    }

    /** White words would be hard to read on this picture: it is light nearly everywhere. */
    static boolean isLight(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 32, 64, true);
        int[] px = new int[32 * 64];
        s.getPixels(px, 0, 32, 0, 0, 32, 64);
        float sum = 0f;
        for (int p : px) sum += Look.luminance(p);
        return sum / px.length > 0.7f;
    }

    /** The same for the wallpaper that is set, if the launcher has set it (the system asks for more than that). */
    static boolean ownIsLight(Context c) { return wallPrefs(c).getBoolean("light", false) && ownCurrent(c); }

    interface Done {
        void done(String message);
    }

    /** A picture the user chose: wallpaper and own copy; `done` gets a line to show, on the main thread. */
    static void adoptFrom(final android.app.Activity a, final android.net.Uri uri, final Done done) { adoptFrom(a, uri, 0, done); }

    /** where: 0 the home screen, 1 the lock screen, 2 both. A video for the lock screen opens the system's window at the end. */
    static void adoptFrom(final android.app.Activity a, final android.net.Uri uri, final int where, final Done done) {
        final android.graphics.Rect b = a.getWindowManager().getMaximumWindowMetrics().getBounds();
        new Thread(() -> {
            String msg = "Обои поставлены, стекло их искажает";
            try {
                boolean film = isFilm(a, uri);
                if (where == 1 && !film) {
                    Bitmap p = fit(U.decodeUpright(a, uri, Math.max(b.width(), b.height()) * 2), a);
                    LockWall.keep(a, p);
                    Store st = new Store(a);
                    st.setLockSrc(1);
                    LockWall.set(a, st);
                    msg = "Обои блокировки поставлены";
                } else if (where >= 1 && film) {
                    LockFilm.adopt(a, uri);
                    if (where == 2) adoptLive(a, uri);
                    msg = "Осталось выбрать экран блокировки в окне телефона";
                    a.runOnUiThread(() -> {
                        if (!LockFilm.choose(a)) done.done("На этом телефоне нет окна живых обоев");
                    });
                } else if (adoptLive(a, uri)) msg = "Живые обои стоят, стекло искажает каждый кадр";
                else adopt(a, fit(U.decodeUpright(a, uri, Math.max(b.width(), b.height()) * 2), a), where == 2);
            } catch (Throwable t) {
                msg = "Не получилось поставить обои" + (t.getMessage() == null ? "" : ": " + t.getMessage());
            }
            final String m = msg;
            a.runOnUiThread(() -> done.done(m));
        }, "wall-picture").start();
    }

    // ---------------------------------------------------------------- moving wallpaper

    /** The film (or animated picture) that plays over the still wallpaper. */
    static java.io.File liveFile(Context c) {
        return new java.io.File(c.getApplicationContext().getFilesDir(), "wallpaper.live");
    }

    private static java.io.File liveBefore(Context c) {
        return new java.io.File(c.getApplicationContext().getFilesDir(), "wallpaper-before.live");
    }

    /** A moving wallpaper of the launcher's is set, and nothing has replaced it since. */
    static boolean liveSet(Context c) {
        android.content.SharedPreferences sp = wallPrefs(c);
        return sp.contains("live") && sp.getInt("live", 0) == sp.getInt("id", 0) && liveFile(c).exists() && ownCurrent(c);
    }

    static boolean isFilm(Context c, android.net.Uri uri) {
        String type = c.getContentResolver().getType(uri);
        if (type == null) type = java.net.URLConnection.guessContentTypeFromName(String.valueOf(uri.getLastPathSegment()));
        return type != null && type.startsWith("video/");
    }

    /** The user's film or animated picture becomes the wallpaper; false when it is an ordinary picture. Off the main thread. */
    static boolean adoptLive(Context c, android.net.Uri uri) throws java.io.IOException {
        String type = c.getContentResolver().getType(uri);
        if (type == null) type = java.net.URLConnection.guessContentTypeFromName(String.valueOf(uri.getLastPathSegment()));
        boolean film = type != null && type.startsWith("video/");
        if (!film && !"image/gif".equals(type) && !"image/webp".equals(type)) return false;
        java.io.File tmp = new java.io.File(c.getApplicationContext().getFilesDir(), "wallpaper.live.tmp");
        try {
            Bitmap first;
            if (film) {
                LiveWall.film(c, uri, tmp);
                first = LiveWall.first(tmp);
                if (first == null) throw new java.io.IOException("это видео не читается");
            } else {
                LiveWall.copy(c, uri, tmp);
                first = LiveWall.firstOf(tmp);
                if (first == null) return false;
            }
            adopt(c, fit(first, c), false);
            if (!tmp.renameTo(liveFile(c))) throw new java.io.IOException("файл не сохранился");
            android.content.SharedPreferences sp = wallPrefs(c);
            sp.edit().putInt("live", sp.getInt("id", -1)).putBoolean("livePicture", !film).commit();
            return true;
        } finally {
            tmp.delete();
        }
    }

    private LiveWall live;
    private Bitmap liveSharp, liveSoft;
    /** The frames before: a display list may still be drawing the last of them. */
    private Bitmap oldSharp, oldSoft;
    private final Matrix liveSharpM = new Matrix(), liveSoftM = new Matrix();
    /** Where the film stopped, ms. */
    private int livePlace;
    private int liveFails;
    /** Which film it is (when its file was written), 0 for none. */
    private long liveStamp;
    private boolean seen;
    /** Every frame of a moving wallpaper: the glass over it has something new to show. */
    Runnable onFrame;
    /** When it moves: 0 always, 1 not while the phone saves its battery, 2 only for a while after it comes into view. */
    int liveWhen;
    private static final long WHILE = 10000;
    private long restAt;

    private final Runnable dropLive = this::endLive;
    private final Runnable liveTick = this::playLive;

    /** The home screen came into view or left it. */
    private void seen(boolean now) {
        seen = now;
        if (now) {
            restAt = android.os.SystemClock.uptimeMillis() + WHILE;
            startLive();
        } else {
            playLive();
            // the phone has few video decoders: they are for the app that is open now
            main.postDelayed(dropLive, 2500);
        }
    }

    private void startLive() {
        main.removeCallbacks(dropLive);
        if (sharp == null || !seen || liveFails > 2 || !liveSet(getContext())) return;
        if (live == null) {
            android.graphics.Rect r = screen(getContext());
            int W = Math.min(r.width(), r.height()), H = Math.max(r.width(), r.height());
            live = new LiveWall(getContext(), liveFile(getContext()), wallPrefs(getContext()).getBoolean("livePicture", false),
                    Math.round(W * OVERSCAN), Math.round(H * OVERSCAN), livePlace, new LiveWall.Sink() {
                @Override public void frame(Bitmap a, Bitmap b) { showFrame(a, b); }
                @Override public void failed(String why) {
                    liveFails++;
                    endLive();
                    if (liveFails > 2) {
                        lastError = "живые обои не проигрываются (" + why + ")";
                        showFrame(null, null);
                    }
                }
            });
        }
        playLive();
    }

    /** Plays only on a quiet home screen: under the app list or a blurred folder nobody sees it move. */
    private void playLive() {
        main.removeCallbacks(liveTick);
        if (live == null) return;
        boolean on = seen && blur <= 0f && zoom <= 0f && !viewBlur;
        if (on && liveWhen == 1) on = !getContext().getSystemService(android.os.PowerManager.class).isPowerSaveMode();
        if (on && liveWhen == 2) {
            long left = restAt - android.os.SystemClock.uptimeMillis();
            on = left > 0;
            if (on) main.postDelayed(liveTick, left);
        }
        live.play(on);
    }

    void setLiveWhen(int when) {
        if (when == liveWhen) return;
        liveWhen = when;
        playLive();
    }

    private void endLive() {
        main.removeCallbacks(dropLive);
        main.removeCallbacks(liveTick);
        if (live == null) return;
        livePlace = live.position;
        live.release();
        live = null;
    }

    private void showFrame(Bitmap a, Bitmap b) {
        if (a != null && sharp == null) return;
        if (a != null) liveFails = 0;
        if (oldSharp != null) {
            oldSharp.recycle();
            oldSoft.recycle();
        }
        oldSharp = liveSharp;
        oldSoft = liveSoft;
        liveSharp = a;
        liveSoft = b;
        place();
        invalidate();
        if (onFrame != null) onFrame.run();
    }

    /** True when the launcher may read the wallpaper image. */
    static boolean canRead() {
        try {
            return Environment.isExternalStorageManager();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Set while a launcher-drawn wallpaper is on screen (the app list goes see-through then). */
    static boolean showing;
    /** Runs on the main thread when the picture has come or gone (the app list restyles itself). */
    Runnable onLoaded;
    /** The same for the settings, while they are in front. */
    static Runnable news;

    boolean active() {
        return sharp != null;
    }

    /** (Re)load the wallpaper off the main thread. */
    void reload(final int dimColor) {
        dim = dimColor;
        final int my = ++gen;
        if (!canRead() && !ownCurrent(getContext())) {
            lastError = ownCopy(getContext()).exists() ? "обои сменили не через лаунчер"
                    : "нет «Доступа ко всем файлам»";
            clear();
            return;
        }
        if (loading) return;
        loading = true;
        final Context app = getContext().getApplicationContext();
        final long tLoad = Perf.now();
        new Thread(() -> {
            Bitmap s = null, b = null, f = null;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(app);
                java.io.File own = ownCopy(app);
                boolean strange = wm.getWallpaperInfo() != null && !LockFilm.runs(app);
                if (strange) {
                    lastError = "стоят живые обои другого приложения, их картинку Android не отдаёт";
                } else if (canRead() && !liveSet(app) && !LockFilm.runs(app)) {
                    try {
                        Drawable d = wm.getDrawable();
                        if (d instanceof BitmapDrawable) s = ((BitmapDrawable) d).getBitmap();
                        else if (d != null) s = toBitmap(d);
                        if (s == null) lastError = "Android не отдал картинку обоев";
                    } catch (Throwable t) {
                        lastError = "Android не отдаёт картинку обоев (" + t.getClass().getSimpleName() + ")";
                        android.util.Log.w("fuzkafx", "wallpaper not readable: " + t);
                    }
                }
                // the picture the user chose in the launcher (set as wallpaper by it), when the
                // system will not hand out its own copy
                if (s == null && !strange) {
                    if (ownCurrent(app)) s = decodeFitted(own, app);
                    else if (LockFilm.runs(app)) s = LockFilm.picture(app);
                    else if (own.exists()) lastError = "обои сменили не через лаунчер";
                }
                if (s != null) lastError = null;
                if (s != null) s = fit(s, app);
                if (s != null) {
                    b = blurred(s, 12, 3);
                    f = blurred(s, 6, 2);
                }
                // Android keeps the full picture it has read (up to 30 MB) for as long as the app
                // lives; the launcher has its own, cut to the screen
                wm.forgetLoadedWallpaper();
            } catch (Throwable t) {
                android.util.Log.w("fuzkafx", "wallpaper not readable: " + t);
                s = null;   // all three or none: a half-made set (blur without picture) is worse
                b = null;
                f = null;
            }
            final Bitmap fs = s, fb = b, ff = f;
            Perf.job("Загрузка и размытие обоев (фон)", Perf.since(tLoad));
            main.post(() -> {
                loading = false;
                if (my != gen) {
                    reload(dim);
                    return;
                }
                sharp = fs;
                soft = fb;
                frost = ff;
                showing = fs != null;
                // the film may be another one now, or gone
                long film = fs != null && liveSet(app) ? liveFile(app).lastModified() : 0;
                if (film != liveStamp) {
                    liveStamp = film;
                    endLive();
                    livePlace = 0;
                    liveFails = 0;
                    if (liveSharp != null) showFrame(null, null);
                }
                startLive();
                place();
                invalidate();
                if (onLoaded != null) onLoaded.run();
                if (news != null) news.run();
            });
        }, "wallpaper").start();
    }

    /** The user's own wallpaper from before a theme brought its own. */
    private static java.io.File before(Context c) {
        return new java.io.File(c.getApplicationContext().getFilesDir(), "wallpaper-before.jpg");
    }

    /** The wallpaper that is set came with a theme and was not changed since. */
    static boolean themed(Context c) {
        android.content.SharedPreferences sp = wallPrefs(c);
        return sp.contains("themed") && sp.getInt("themed", 0) == sp.getInt("id", 0) && ownCurrent(c);
    }

    /** A theme's wallpaper; the user's own is put aside first (from theme to theme it stays the same one). Off the main thread. */
    static void adoptTheme(Context c, Bitmap bmp) throws java.io.IOException {
        if (!themed(c)) {
            before(c).delete();
            liveBefore(c).delete();
            if (liveSet(c)) liveFile(c).renameTo(liveBefore(c));
            WallLayer live = current;
            Bitmap own = live == null ? null : live.sharp;
            if (own != null) {
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(before(c))) {
                    own.compress(Bitmap.CompressFormat.JPEG, 95, out);
                }
            }
        }
        adopt(c, bmp, false);
        android.content.SharedPreferences sp = wallPrefs(c);
        sp.edit().putInt("themed", sp.getInt("id", -1)).commit();
    }

    /** The user's own wallpaper is set again; false when the launcher could not read it back then. Off the main thread. */
    static boolean bringBack(Context c) {
        try {
            Bitmap b = android.graphics.BitmapFactory.decodeFile(before(c).getPath());
            if (b == null) return false;
            adopt(c, b, false);
            android.content.SharedPreferences sp = wallPrefs(c);
            sp.edit().remove("themed").commit();
            if (liveBefore(c).renameTo(liveFile(c))) sp.edit().putInt("live", sp.getInt("id", -1)).commit();
            before(c).delete();
            return true;
        } catch (Exception | OutOfMemoryError e) {
            android.util.Log.w("fuzkafx", "wallpaper back: " + e);
            return false;
        }
    }

    void clear() {
        boolean was = sharp != null;
        showing = false;
        sharp = null;
        soft = null;
        frost = null;
        endLive();
        liveStamp = 0;
        if (liveSharp != null) showFrame(null, null);
        invalidate();
        if (was && onLoaded != null) onLoaded.run();
    }

    void setTilt(float x, float y) {
        tiltX = x;
        tiltY = y;
        moved();
    }

    void setPage(float pos, int count) {
        page = count < 2 ? 0f : U.clamp(pos / (count - 1), 0f, 1f) - 0.5f;
        moved();
    }

    private float drawnX = Float.NaN, drawnY = Float.NaN, drawnW;

    /** Redraw only when the picture moved by a visible amount (half a pixel). */
    private void moved() {
        place();
        if (sharp == null) return;
        if (Math.abs(placeX - drawnX) < 0.5f && Math.abs(placeY - drawnY) < 0.5f && Math.abs(placeW - drawnW) < 0.5f) return;
        invalidate();
    }

    /** True when glass over the wallpaper has something new to show. */
    boolean dirty() {
        return sharp != null && (Math.abs(placeX - drawnX) >= 0.5f || Math.abs(placeY - drawnY) >= 0.5f
                || Math.abs(placeW - drawnW) >= 0.5f);
    }

    void setBlur(float b) {
        if (b == blur) return;
        boolean calm = blur <= 0f;
        blur = b;
        if (sharp != null) invalidate();
        if (calm != b <= 0f) playLive();
    }

    void setZoom(float z) {
        if (z == zoom) return;
        boolean calm = zoom <= 0f;
        zoom = z;
        moved();
        if (calm != z <= 0f) playLive();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        place();
    }

    /** Where the picture sits right now; glass tiles read frostMatrix between our own draws. */
    private void place() {
        if (!spot(zoom, spot)) return;
        placeX = spot[0];
        placeY = spot[1];
        placeW = spot[2];
        placeH = spot[3];
        float dw = placeW, dh = placeH;
        if (frost != null) {
            frostMatrix.setScale(dw / frost.getWidth(), dh / frost.getHeight());
            frostMatrix.postTranslate(placeX, placeY);
        }
        sharpMatrix.setScale(dw / sharp.getWidth(), dh / sharp.getHeight());
        sharpMatrix.postTranslate(placeX, placeY);
        if (liveSharp != null) {   // the frames lie exactly over the still picture, whatever their size
            liveSharpM.setScale(dw / liveSharp.getWidth(), dh / liveSharp.getHeight());
            liveSharpM.postTranslate(placeX, placeY);
            liveSoftM.setScale(dw / liveSoft.getWidth(), dh / liveSoft.getHeight());
            liveSoftM.postTranslate(placeX, placeY);
        }
    }

    /** Left, top, width and height of the picture at this much zoom (0 home screen .. 1 app list). */
    private boolean spot(float zoom, float[] out) {
        if (sharp == null) return false;
        int W = getWidth(), H = getHeight();
        if (W == 0 || H == 0) return false;
        spot(sharp.getWidth(), sharp.getHeight(), W, H, page, tiltX, tiltY, zoom, out);
        return true;
    }

    /** The same for any picture (w x h) on any screen (W x H); page: -0.5 the first one .. 0.5 the last. */
    static void spot(int w, int h, int W, int H, float page, float tiltX, float tiltY, float zoom, float[] out) {
        float s = Math.max(W / (float) w, H / (float) h) * OVERSCAN;
        float dw = w * s, dh = h * s;
        float roomX = (dw - W) / 2f, roomY = (dh - H) / 2f;
        float x;
        if (Look.wallScroll) {
            // a wide picture (16:9, 4:3 ...) slides across its whole width from the first page to the
            // last; a strip as wide as the tilt needs stays in reserve at both ends
            float tilt = Math.min(roomX, W * 0.05f);
            float travel = Math.max(0f, dw - W - 2f * tilt);
            x = -tilt - (page + 0.5f) * travel + tiltX * tilt;
        } else {
            x = (W - dw) / 2f + tiltX * Math.min(roomX, W * 0.05f);
        }
        float y = (H - dh) / 2f + tiltY * roomY * 0.4f;
        x = U.clamp(x, W - dw, 0f);   // never show past the picture's edge
        y = U.clamp(y, H - dh, 0f);
        // the zoom behind the app list grows from the middle of the screen, whatever part of a wide
        // picture is showing: it used to grow from the picture's own corner and slid sideways
        float f = 1f + 0.06f * zoom;
        out[0] = W / 2f + (x - W / 2f) * f;
        out[1] = H / 2f + (y - H / 2f) * f;
        out[2] = dw * f;
        out[3] = dh * f;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (sharp == null) return;
        int W = getWidth(), H = getHeight();
        if (W == 0 || H == 0) return;
        place();
        float x = placeX, y = placeY, dw = placeW, dh = placeH;
        drawnX = x;
        drawnY = y;
        drawnW = dw;
        boolean frame = liveSharp != null && c.isHardwareAccelerated();
        Bitmap sharp = frame ? liveSharp : this.sharp, soft = frame ? liveSoft : this.soft;
        // the sharp picture stays under the blurred copy unless that one fully covers it: at full blur
        // with "blur strength" below 100% the copy is see-through, and the system's own wallpaper
        // (not zoomed, not blurred) showed through the window a moment after the list had opened
        if (blur < 1f || Look.blur < 0.999f || soft == null || viewBlur) {
            m.setScale(dw / sharp.getWidth(), dh / sharp.getHeight());
            m.postTranslate(x, y);
            paint.setAlpha(255);
            c.drawBitmap(sharp, m, paint);
        }
        if (blur > 0f && soft != null && !viewBlur) {
            // the small copy is stretched over exactly the same rectangle as the picture
            m.setScale(dw / soft.getWidth(), dh / soft.getHeight());
            m.postTranslate(x, y);
            paint.setAlpha(Math.round(255 * Math.min(1f, blur * 1.4f) * (0.35f + 0.65f * Look.blur)));
            c.drawBitmap(soft, m, paint);
        }
        if (blur > 0f && soft != null) c.drawColor(U.alpha(dim, Math.round(((dim >>> 24) & 0xFF) * blur * dimK)));
        int hd = homeShade();
        if ((hd >>> 24) != 0) c.drawColor(hd);
        // panels over the wallpaper (open folder, menus, dialogs) show it too: they are drawn again
        // whenever it is, or they kept showing where the wallpaper had been until something else
        // made them redraw (scrolling a folder, for one)
        if (!WATCHERS.isEmpty() && !repaintPosted) {
            repaintPosted = true;
            postOnAnimation(repaintWatchers);
        }
        if (afterDraw != null && !afterPosted) {
            afterPosted = true;
            postOnAnimation(runAfter);
        }
    }

    /** Views showing this wallpaper through glass, redrawn after each draw of the wallpaper. */
    private static final java.util.Set<View> WATCHERS =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<View, Boolean>());
    private boolean repaintPosted, afterPosted;
    /** Runs after each draw of the wallpaper (the home screen repaints its open folder). */
    Runnable afterDraw;
    private final Runnable runAfter = () -> {
        afterPosted = false;
        if (afterDraw != null) afterDraw.run();
    };
    private final Runnable repaintWatchers = () -> {
        repaintPosted = false;
        for (View v : new java.util.ArrayList<>(WATCHERS)) {
            if (v.isAttachedToWindow()) v.invalidate();
            else WATCHERS.remove(v);
        }
    };

    /** Blurred as a whole by a render effect (behind folders and menus): no faded copy on top then. */
    private boolean viewBlur;

    void setViewBlur(boolean on) {
        if (on == viewBlur) return;
        viewBlur = on;
        invalidate();
        playLive();
    }

    static void watch(View v) {
        WATCHERS.add(v);
    }

    /** The constant shade over the wallpaper on the home screen ("Затемнение обоев"). */
    static int homeShade() {
        return U.alpha(0xFF000000, Math.round(255 * Look.homeDim));
    }

    private static Bitmap toBitmap(Drawable d) {
        int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(b));
        return b;
    }

    /** How large the picture needs to be: the screen, plus the overscan and the app list's zoom. */
    private static final float NEED = 1.2f;

    private static android.graphics.Rect screen(Context c) {
        return c.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
    }

    /**
     * The picture cut down to what the screen can show (covering it at NEED times its size); never
     * larger. A wallpaper kept at twice the screen took 31 MB, and a photo of 50 MP or an 8K picture
     * went past what a canvas may draw: the launcher fell on every start with it.
     */
    static Bitmap fit(Bitmap s, Context c) {
        if (s == null) return null;
        android.graphics.Rect r = screen(c);
        int W = Math.min(r.width(), r.height()), H = Math.max(r.width(), r.height());
        float k = Math.max(W * NEED / s.getWidth(), H * NEED / s.getHeight());
        if (k >= 1f) return s;
        int w = Math.max(1, Math.round(s.getWidth() * k)), h = Math.max(1, Math.round(s.getHeight() * k));
        Bitmap out = Bitmap.createScaledBitmap(s, w, h, true);
        return out;
    }

    /** The launcher's own copy, sampled down while it is read (a big file never fully in memory). */
    static Bitmap decodeFitted(java.io.File f, Context c) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        android.graphics.Rect r = screen(c);
        int W = Math.min(r.width(), r.height()), H = Math.max(r.width(), r.height());
        int sample = 1;
        while (o.outWidth / (sample * 2) >= W * NEED && o.outHeight / (sample * 2) >= H * NEED) sample *= 2;
        android.graphics.BitmapFactory.Options d = new android.graphics.BitmapFactory.Options();
        d.inSampleSize = sample;
        return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), d);
    }

    /** A blurred small copy: downscale by div, then box blur passes. */
    static Bitmap blurred(Bitmap src, int div, int passes) {
        int w = Math.max(8, src.getWidth() / div), h = Math.max(8, src.getHeight() / div);
        return blurred(src, w, h, passes, Math.max(2, w / 28));
    }

    /** The same, w x h large, blurred over r of its pixels. */
    static Bitmap blurred(Bitmap src, int w, int h, int passes, int r) {
        Bitmap small = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < passes; i++) {
            boxH(px, w, h, r);
            boxV(px, w, h, r);
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    /**
     * One horizontal pass: each pixel becomes the average of the pixels within r of it on its row
     * (fewer at the edges). Running sums: the same numbers as adding the window up each time.
     */
    private static void boxH(int[] p, int w, int h, int r) {
        int[] out = new int[w];
        for (int y = 0; y < h; y++) {
            int o = y * w;
            int ra = 0, ga = 0, ba = 0, n = 0;
            for (int k = 0; k <= Math.min(w - 1, r); k++) {
                int c = p[o + k];
                ra += (c >> 16) & 0xFF;
                ga += (c >> 8) & 0xFF;
                ba += c & 0xFF;
                n++;
            }
            for (int x = 0; x < w; x++) {
                out[x] = 0xFF000000 | (ra / n) << 16 | (ga / n) << 8 | (ba / n);
                int add = x + r + 1, drop = x - r;
                if (add < w) {
                    int c = p[o + add];
                    ra += (c >> 16) & 0xFF;
                    ga += (c >> 8) & 0xFF;
                    ba += c & 0xFF;
                    n++;
                }
                if (drop >= 0) {
                    int c = p[o + drop];
                    ra -= (c >> 16) & 0xFF;
                    ga -= (c >> 8) & 0xFF;
                    ba -= c & 0xFF;
                    n--;
                }
            }
            System.arraycopy(out, 0, p, o, w);
        }
    }

    /** The same down the columns. */
    private static void boxV(int[] p, int w, int h, int r) {
        int[] out = new int[h];
        for (int x = 0; x < w; x++) {
            int ra = 0, ga = 0, ba = 0, n = 0;
            for (int k = 0; k <= Math.min(h - 1, r); k++) {
                int c = p[k * w + x];
                ra += (c >> 16) & 0xFF;
                ga += (c >> 8) & 0xFF;
                ba += c & 0xFF;
                n++;
            }
            for (int y = 0; y < h; y++) {
                out[y] = 0xFF000000 | (ra / n) << 16 | (ga / n) << 8 | (ba / n);
                int add = y + r + 1, drop = y - r;
                if (add < h) {
                    int c = p[add * w + x];
                    ra += (c >> 16) & 0xFF;
                    ga += (c >> 8) & 0xFF;
                    ba += c & 0xFF;
                    n++;
                }
                if (drop >= 0) {
                    int c = p[drop * w + x];
                    ra -= (c >> 16) & 0xFF;
                    ga -= (c >> 8) & 0xFF;
                    ba -= c & 0xFF;
                    n--;
                }
            }
            for (int y = 0; y < h; y++) p[y * w + x] = out[y];
        }
    }
}
