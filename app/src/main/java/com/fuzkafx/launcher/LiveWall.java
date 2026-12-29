package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaPlayer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayDeque;

/**
 * A moving wallpaper: a video or an animated picture, played by the launcher itself so that the
 * glass can bend it. Android hands nobody the picture of another app's live wallpaper.
 *
 * Everything runs on a thread of its own. Each frame goes to the graphics chip (SurfaceTexture),
 * is drawn there twice - as it is, and small and blurred for frosted glass - and comes out as two
 * bitmaps that never leave the chip's memory. The main thread only swaps them in.
 */
final class LiveWall {
    interface Sink {
        /** The next frame and its small blurred copy, on the main thread. Good until the one after the next. */
        void frame(Bitmap sharp, Bitmap soft);

        /** It cannot be played, on the main thread. Nothing more will come. */
        void failed(String why);
    }

    /** Frames a second, at most: a film at 60 takes twice the battery and looks the same behind icons. */
    private static final long GAP = 1000 / 30 - 4;
    /** Pixels of a frame, at most: each one is a new picture for the glass. */
    private static final float MOST = 1.7e6f;

    private final Context app;
    private final File file;
    private final boolean picture;
    private final int needW, needH;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("live-wall", android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler h;

    // ---- main thread
    private boolean released;
    /** A frame is on its way to the main thread: the next one waits for it (volatile, set on both). */
    private volatile boolean onItsWay;
    /** Where the film is, for the next time. */
    volatile int position;

    // ---- its own thread
    private boolean wanted, prepared, dead;
    private MediaPlayer player;
    private AnimatedImageDrawable moving;
    private SurfaceTexture texture;
    private Surface surface;
    private int srcW, srcH;
    private long lastFrame;

    /** needW x needH: how large the picture must be to cover the screen; at: where the film starts, ms. */
    LiveWall(Context c, File file, boolean picture, int needW, int needH, int at, Sink sink) {
        app = c.getApplicationContext();
        this.file = file;
        this.picture = picture;
        this.needW = needW;
        this.needH = needH;
        this.sink = sink;
        position = at;
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(this::open);
    }

    /** Main thread. Paused, it keeps its place and costs nothing. */
    void play(boolean on) {
        h.post(() -> {
            wanted = on;
            run();
        });
    }

    /** Main thread. No frame comes after this. */
    void release() {
        released = true;
        h.removeCallbacksAndMessages(null);
        h.post(this::shut);
        thread.quitSafely();
    }

    // ---------------------------------------------------------------- playing

    private void open() {
        try {
            gl();
            texture = new SurfaceTexture(oes);
            texture.setOnFrameAvailableListener(t -> onFrame(), h);
            surface = new Surface(texture);
            if (picture) openPicture();
            else openFilm();
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void openFilm() throws java.io.IOException {
        MediaPlayer p = player = new MediaPlayer();
        p.setOnErrorListener((mp, what, extra) -> {
            fail(new java.io.IOException("ошибка " + what + "/" + extra));
            return true;
        });
        p.setOnVideoSizeChangedListener((mp, w, hh) -> size(w, hh));
        p.setOnPreparedListener(mp -> {
            size(mp.getVideoWidth(), mp.getVideoHeight());
            prepared = true;
            if (position > 0 && position < mp.getDuration() - 200) mp.seekTo(position, MediaPlayer.SEEK_CLOSEST);
            run();
        });
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            p.setDataSource(in.getFD());
        }
        p.setSurface(surface);
        p.setLooping(true);
        p.setVolume(0f, 0f);
        p.prepareAsync();
    }

    private void openPicture() throws java.io.IOException {
        Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file),
                (dec, info, src) -> dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
        if (!(d instanceof AnimatedImageDrawable)) throw new java.io.IOException("картинка не движется");
        moving = (AnimatedImageDrawable) d;
        moving.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
        size(d.getIntrinsicWidth(), d.getIntrinsicHeight());
        texture.setDefaultBufferSize(outW, outH);
        moving.setBounds(0, 0, outW, outH);
        prepared = true;
        run();
    }

    private void run() {
        if (dead || !prepared) return;
        try {
            if (player != null) {
                if (wanted && !player.isPlaying()) player.start();
                else if (!wanted && player.isPlaying()) {
                    player.pause();
                    position = player.getCurrentPosition();
                }
            } else if (moving != null) {
                h.removeCallbacks(tick);
                if (wanted) {
                    moving.start();
                    tick.run();
                } else {
                    moving.stop();
                }
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /** An animated picture has no player to push its frames: they are drawn into the same texture here. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (dead || !wanted) return;
            h.postDelayed(this, 33);
            try {
                Canvas c = surface.lockCanvas(null);
                try {
                    c.drawColor(0xFF000000, PorterDuff.Mode.SRC);
                    moving.draw(c);
                } finally {
                    surface.unlockCanvasAndPost(c);
                }
            } catch (RuntimeException e) {
                fail(e);
            }
        }
    };

    private void fail(Throwable t) {
        if (dead) return;
        android.util.Log.w("fuzkafx", "live wallpaper: " + t);
        shut();
        main.post(() -> {
            if (!released) sink.failed(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        });
    }

    private void shut() {
        if (dead) return;
        dead = true;
        h.removeCallbacks(tick);
        try {
            if (player != null) {
                if (prepared) position = player.getCurrentPosition();
                player.release();
            }
        } catch (RuntimeException ignored) {
        }
        player = null;
        if (moving != null) moving.stop();
        if (surface != null) surface.release();
        if (texture != null) texture.release();
        // the bitmaps still on screen hold their memory themselves: the last frame stays where it is
        for (Image[] two : held) for (Image i : two) i.close();
        held.clear();
        closeOut();
        if (dpy != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (idle != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, idle);
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglReleaseThread();
        }
    }

    // ---------------------------------------------------------------- a frame

    private int outW, outH, softW, softH;
    private ImageReader sharpOut, softOut;
    private EGLSurface sharpTo = EGL14.EGL_NO_SURFACE, softTo = EGL14.EGL_NO_SURFACE;
    /** The frames handed over last: the screen may still be drawing them. */
    private final ArrayDeque<Image[]> held = new ArrayDeque<>();
    private final float[] st = new float[16];

    /** The size frames come out at: what covers the screen, never more than the film has. */
    static int[] out(int w, int h, int needW, int needH) {
        float k = Math.min(1f, Math.max(needW / (float) w, needH / (float) h));
        k = Math.min(k, (float) Math.sqrt(MOST / ((float) w * h)));
        return new int[]{Math.max(16, Math.round(w * k)), Math.max(16, Math.round(h * k))};
    }

    private void size(int w, int hh) {
        if (w <= 0 || hh <= 0 || w == srcW && hh == srcH) return;
        srcW = w;
        srcH = hh;
        int[] o = out(w, hh, needW, needH);
        outW = o[0];
        outH = o[1];
        softW = Math.max(16, outW / 10);
        softH = Math.max(16, outH / 10);
        for (Image[] two : held) for (Image i : two) i.close();
        held.clear();
        closeOut();
        sharpOut = reader(outW, outH);
        softOut = reader(softW, softH);
        int[] none = {EGL14.EGL_NONE};
        sharpTo = EGL14.eglCreateWindowSurface(dpy, cfg, sharpOut.getSurface(), none, 0);
        softTo = EGL14.eglCreateWindowSurface(dpy, cfg, softOut.getSurface(), none, 0);
        if (sharpTo == EGL14.EGL_NO_SURFACE || softTo == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("нет поверхности");
        for (int i = 0; i < 2; i++) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, small[i]);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, softW, softH, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        }
    }

    private static ImageReader reader(int w, int h) {
        // four: the frame being made, the one on its way, and two the screen may still be showing
        return ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 4,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
    }

    private void closeOut() {
        if (dpy == EGL14.EGL_NO_DISPLAY) return;
        EGL14.eglMakeCurrent(dpy, idle, idle, ctx);
        if (sharpTo != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, sharpTo);
        if (softTo != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, softTo);
        sharpTo = softTo = EGL14.EGL_NO_SURFACE;
        if (sharpOut != null) sharpOut.close();
        if (softOut != null) softOut.close();
        sharpOut = softOut = null;
    }

    private void onFrame() {
        if (dead) return;
        try {
            EGL14.eglMakeCurrent(dpy, idle, idle, ctx);
            texture.updateTexImage();   // always, or the player stops at a full queue
            long now = SystemClock.uptimeMillis();
            if (sharpOut == null || onItsWay || now - lastFrame < GAP) return;
            lastFrame = now;
            draw();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void draw() {
        texture.getTransformMatrix(st);
        // small and blurred: sixteen spots of the film into each point, then across, then down
        target(fbo[0], softW, softH);
        use(shrink);
        GLES20.glUniformMatrix4fv(shrink.at("st"), 1, false, st, 0);
        GLES20.glUniform2f(shrink.at("dot"), 1f / softW, 1f / softH);
        quad(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
        target(fbo[1], softW, softH);
        use(blur);
        GLES20.glUniform1f(blur.at("sigma"), softW / 31f);
        GLES20.glUniform2f(blur.at("way"), 1f / softW, 0f);
        quad(GLES20.GL_TEXTURE_2D, small[0]);
        EGL14.eglMakeCurrent(dpy, softTo, softTo, ctx);
        target(0, softW, softH);
        GLES20.glUniform2f(blur.at("way"), 0f, 1f / softH);
        quad(GLES20.GL_TEXTURE_2D, small[1]);
        GLES20.glFinish();
        EGL14.eglSwapBuffers(dpy, softTo);

        EGL14.eglMakeCurrent(dpy, sharpTo, sharpTo, ctx);
        target(0, outW, outH);
        use(plain);
        GLES20.glUniformMatrix4fv(plain.at("st"), 1, false, st, 0);
        quad(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
        GLES20.glFinish();   // the picture is whole before anybody looks at it
        EGL14.eglSwapBuffers(dpy, sharpTo);

        Image a = sharpOut.acquireNextImage();
        if (a == null) return;
        Image b = softOut.acquireNextImage();
        if (b == null) {
            a.close();
            return;
        }
        held.addLast(new Image[]{a, b});
        while (held.size() > 3) for (Image i : held.removeFirst()) i.close();
        final Bitmap sharp = wrap(a), soft = wrap(b);
        if (sharp == null || soft == null) throw new IllegalStateException("кадр не читается");
        onItsWay = true;
        main.post(() -> {
            onItsWay = false;
            if (!released) sink.frame(sharp, soft);
        });
    }

    private static Bitmap wrap(Image i) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                android.hardware.SyncFence f = i.getFence();
                if (f.isValid()) f.awaitForever();
                f.close();
            } catch (java.io.IOException ignored) {
            }
        }
        try (HardwareBuffer b = i.getHardwareBuffer()) {
            return b == null ? null : Bitmap.wrapHardwareBuffer(b, ColorSpace.get(ColorSpace.Named.SRGB));
        }
    }

    // ---------------------------------------------------------------- the graphics chip

    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
    private EGLConfig cfg;
    /** Somewhere to stand when nothing is being drawn. */
    private EGLSurface idle = EGL14.EGL_NO_SURFACE;
    private int oes;
    private final int[] small = new int[2], fbo = new int[2];
    private Program plain, shrink, blur;
    private FloatBuffer corners;

    private static final String VERT = "attribute vec2 pos; varying vec2 uv;\n"
            + "void main() { uv = pos * 0.5 + 0.5; gl_Position = vec4(pos, 0.0, 1.0); }";
    private static final String PLAIN = "#extension GL_OES_EGL_image_external : require\n"
            + "precision highp float; uniform samplerExternalOES tex; uniform mat4 st; varying vec2 uv;\n"
            + "void main() { gl_FragColor = vec4(texture2D(tex, (st * vec4(uv, 0.0, 1.0)).xy).rgb, 1.0); }";
    private static final String SHRINK = "#extension GL_OES_EGL_image_external : require\n"
            + "precision highp float; uniform samplerExternalOES tex; uniform mat4 st; uniform vec2 dot; varying vec2 uv;\n"
            + "void main() { vec3 s = vec3(0.0);\n"
            + "  for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {\n"
            + "    vec2 p = uv + dot * (vec2(float(i), float(j)) - 1.5) * 0.25;\n"
            + "    s += texture2D(tex, (st * vec4(clamp(p, 0.0, 1.0), 0.0, 1.0)).xy).rgb;\n"
            + "  }\n"
            + "  gl_FragColor = vec4(s / 16.0, 1.0); }";
    private static final String BLUR = "precision highp float; uniform sampler2D tex; uniform vec2 way; uniform float sigma; varying vec2 uv;\n"
            + "void main() { vec3 s = vec3(0.0); float n = 0.0;\n"
            + "  for (int i = -10; i <= 10; i++) {\n"
            + "    float x = float(i), k = exp(-x * x / (2.0 * sigma * sigma));\n"
            + "    s += texture2D(tex, uv + way * x).rgb * k; n += k;\n"
            + "  }\n"
            + "  gl_FragColor = vec4(s / n, 1.0); }";

    private static final class Program {
        final int id;

        Program(String frag) {
            id = GLES20.glCreateProgram();
            GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, VERT));
            GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, frag));
            GLES20.glBindAttribLocation(id, 0, "pos");
            GLES20.glLinkProgram(id);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("GL: " + GLES20.glGetProgramInfoLog(id));
        }

        private static int shader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("GL: " + GLES20.glGetShaderInfoLog(s));
            return s;
        }

        int at(String name) { return GLES20.glGetUniformLocation(id, name); }
    }

    private void gl() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] v = new int[2];
        if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) throw new IllegalStateException("нет EGL");
        int[] want = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
        EGLConfig[] got = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(dpy, want, 0, got, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("нет EGL");
        cfg = got[0];
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        idle = EGL14.eglCreatePbufferSurface(dpy, cfg, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(dpy, idle, idle, ctx)) throw new IllegalStateException("нет EGL");

        plain = new Program(PLAIN);
        shrink = new Program(SHRINK);
        blur = new Program(BLUR);
        corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        corners.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        oes = t[0];
        smooth(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
        GLES20.glGenTextures(2, small, 0);
        GLES20.glGenFramebuffers(2, fbo, 0);
        for (int i = 0; i < 2; i++) {
            smooth(GLES20.GL_TEXTURE_2D, small[i]);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[i]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, small[i], 0);
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }

    private static void smooth(int kind, int tex) {
        GLES20.glBindTexture(kind, tex);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    private static void target(int fb, int w, int h) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb);
        GLES20.glViewport(0, 0, w, h);
    }

    private void use(Program p) {
        GLES20.glUseProgram(p.id);
        GLES20.glUniform1i(p.at("tex"), 0);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, corners);
    }

    private static void quad(int kind, int tex) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(kind, tex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    // ---------------------------------------------------------------- a file from the gallery

    /** What the launcher keeps of a film, at most: a longer one is cut, not refused. */
    private static final long KEEP = 300L << 20;

    /**
     * The film without its sound (a silent track would keep the phone's audio awake), in a file of
     * the launcher's own. What cannot be repacked is copied as it is.
     */
    static void film(Context c, android.net.Uri uri, File to) throws java.io.IOException {
        try {
            silent(c, uri, to);
            if (first(to) != null) return;
        } catch (RuntimeException | java.io.IOException e) {
            android.util.Log.w("fuzkafx", "live wallpaper kept with its sound: " + e);
        }
        copy(c, uri, to);
    }

    static void copy(Context c, android.net.Uri uri, File to) throws java.io.IOException {
        long n = 0;
        try (java.io.InputStream in = c.getContentResolver().openInputStream(uri);
             java.io.FileOutputStream out = new java.io.FileOutputStream(to)) {
            if (in == null) throw new java.io.IOException("файл не открывается");
            byte[] b = new byte[1 << 16];
            for (int k; (k = in.read(b)) > 0; n += k) {
                if (n > KEEP) throw new java.io.IOException("файл слишком большой, до 300 МБ");
                out.write(b, 0, k);
            }
        }
    }

    private static void silent(Context c, android.net.Uri uri, File to) throws java.io.IOException {
        android.media.MediaExtractor ex = new android.media.MediaExtractor();
        android.media.MediaMuxer mux = null;
        try {
            ex.setDataSource(c, uri, null);
            android.media.MediaFormat f = null;
            for (int i = 0; i < ex.getTrackCount() && f == null; i++) {
                android.media.MediaFormat t = ex.getTrackFormat(i);
                String mime = t.getString(android.media.MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) continue;
                f = t;
                ex.selectTrack(i);
            }
            if (f == null) throw new java.io.IOException("в файле нет видео");
            mux = new android.media.MediaMuxer(to.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (f.containsKey(android.media.MediaFormat.KEY_ROTATION)) mux.setOrientationHint(f.getInteger(android.media.MediaFormat.KEY_ROTATION));
            int track = mux.addTrack(f);
            mux.start();
            int max = f.containsKey(android.media.MediaFormat.KEY_MAX_INPUT_SIZE) ? f.getInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE) : 0;
            ByteBuffer b = ByteBuffer.allocateDirect(Math.max(max, 4 << 20));
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            long all = 0;
            for (int n; (n = ex.readSampleData(b, 0)) >= 0 && all < KEEP; all += n) {
                boolean key = (ex.getSampleFlags() & android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                info.set(0, n, ex.getSampleTime(), key ? android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                mux.writeSampleData(track, b, info);
                ex.advance();
            }
            mux.stop();
        } finally {
            ex.release();
            if (mux != null) mux.release();
        }
    }

    /** The first picture of a film, for the moments when it does not play; null when it cannot be read. */
    static Bitmap first(File f) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            return r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (java.io.IOException ignored) {
            }
        }
    }

    /** The first picture of an animated picture; null when it does not move. */
    static Bitmap firstOf(File f) throws java.io.IOException {
        ImageDecoder.Source s = ImageDecoder.createSource(f);
        Drawable d = ImageDecoder.decodeDrawable(s);
        if (!(d instanceof AnimatedImageDrawable)) return null;
        return ImageDecoder.decodeBitmap(s, (dec, info, src) -> dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
    }
}
