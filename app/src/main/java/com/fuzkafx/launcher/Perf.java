package com.fuzkafx.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Measurements for the developer section: frames per second and missed frames for each kind of
 * moment (at rest, touching and swiping, the app list moving, a folder opening), start time,
 * how long the heavy jobs take, memory. Costs nothing while switched off.
 */
final class Perf {
    private Perf() {}

    static final int IDLE = 0, TOUCH = 1, DRAWER = 2, FOLDER = 3;
    private static final String[] NAMES = {"В покое (нет касаний 1,5 с)", "Касания, листание, наклон с пальцем",
            "Список приложений: открытие/закрытие", "Папка или меню: открытие/закрытие"};

    static volatile boolean on;
    /** The launcher is in front (between its onStart and onStop). */
    static volatile boolean front;
    private static volatile Activity shown;
    /** When the launcher's screen was created: its start is measured from here. */
    private static long createdAt;

    static void created() {
        createdAt = SystemClock.uptimeMillis();
        coldStart = -1;
    }

    static void started(Activity a, boolean isFront) {
        front = isFront;
        shown = isFront ? a : null;
    }
    /** What the home screen is doing right now (one of the constants above), set by the home screen. */
    static volatile int state;
    static volatile long lastTouch;

    private static final long[] frames = new long[4], missed = new long[4], timeMs = new long[4];
    private static final double[] sumMs = new double[4], cpuMs = new double[4], gpuMs = new double[4];
    private static final float[] worst = new float[4];
    private static long startedAt;
    private static float refresh = 60f;
    private static long coldStart = -1;
    private static long winFrames, winMissed;
    private static volatile float refreshSeen;

    /** Frames and missed frames since the last call (the on-screen counter, once a second). */
    static synchronized long[] window() {
        long[] r = {winFrames, winMissed};
        winFrames = winMissed = 0;
        return r;
    }
    private static final Map<String, long[]> jobs = new LinkedHashMap<>();   // last, max, count, total

    private static HandlerThread thread;
    private static Handler bg;
    private static Window window;
    private static Window.OnFrameMetricsAvailableListener listener;
    private static final Handler MAIN = new Handler(android.os.Looper.getMainLooper());
    private static long lastTick;
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!on) return;
            long now = SystemClock.uptimeMillis();
            int s = current(now);
            // only while the home screen is in front: time in other apps or in the settings made
            // the frames per second look far too low
            if (front) {
                synchronized (Perf.class) {
                    timeMs[s] += now - lastTick;
                }
            }
            lastTick = now;
            Activity a = shown;
            if (a != null) {
                try {
                    refreshSeen = Math.max(refreshSeen, a.getDisplay().getRefreshRate());
                } catch (RuntimeException ignored) {
                }
            }
            MAIN.postDelayed(this, 250);
        }
    };

    private static int current(long now) {
        int s = state;
        if (s == IDLE && now - lastTouch < 1500) s = TOUCH;
        return s;
    }

    /** The launcher window: frame times are read from it while measuring. */
    static void attach(Activity a) {
        unlisten();   // a new launcher window before the old one was gone: no listener left on the old one
        window = a.getWindow();
        try {
            refresh = a.getDisplay().getRefreshRate();
        } catch (RuntimeException ignored) {
        }
        if (on) listen();
    }

    static void detach(Activity a) {
        if (window == a.getWindow()) {
            unlisten();
            window = null;
        }
    }

    /** At the very start of the launcher, before its window: so the start itself is measured too. */
    static void prime(boolean v) {
        if (!v || on) return;
        on = true;
        reset();
        MAIN.removeCallbacks(TICK);
        MAIN.postDelayed(TICK, 250);
    }

    static void setOn(boolean v) {
        if (v == on) return;
        on = v;
        if (v) {
            reset();
            listen();
            lastTick = SystemClock.uptimeMillis();
            MAIN.removeCallbacks(TICK);
            MAIN.postDelayed(TICK, 250);
        } else {
            unlisten();
            MAIN.removeCallbacks(TICK);
        }
    }

    static synchronized void reset() {
        for (int i = 0; i < 4; i++) {
            frames[i] = missed[i] = timeMs[i] = 0;
            sumMs[i] = cpuMs[i] = gpuMs[i] = 0;
            worst[i] = 0;
        }
        jobs.clear();
        refreshSeen = 0;
        winFrames = winMissed = 0;
        startedAt = SystemClock.uptimeMillis();
        lastTick = startedAt;
    }

    private static void listen() {
        if (window == null || listener != null) return;
        if (thread == null) {
            thread = new HandlerThread("perf");
            thread.start();
            bg = new Handler(thread.getLooper());
        }
        listener = (w, m, dropped) -> {
            if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
            float ms = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000f;
            // where the time goes: the main thread (input, animations, layout, recording the drawing)
            // and the graphics chip
            float cpu = (m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + m.getMetric(FrameMetrics.ANIMATION_DURATION)
                    + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + m.getMetric(FrameMetrics.DRAW_DURATION)
                    + m.getMetric(FrameMetrics.SYNC_DURATION)) / 1_000_000f;
            float gpu = m.getMetric(FrameMetrics.GPU_DURATION) / 1_000_000f;
            // the system's own deadline for this frame: correct at 60 and 120 Hz alike (the screen
            // switches between them by itself, a rate read once was wrong)
            long dl = m.getMetric(FrameMetrics.DEADLINE);
            float limit = dl > 0 ? dl / 1_000_000f : 1000f / Math.max(30f, refresh) * 1.5f;
            int s = current(SystemClock.uptimeMillis());
            synchronized (Perf.class) {
                frames[s]++;
                sumMs[s] += ms;
                cpuMs[s] += cpu;
                gpuMs[s] += gpu;
                winFrames++;
                if (ms > limit) {
                    missed[s]++;
                    winMissed++;
                }
                if (ms > worst[s]) worst[s] = ms;
            }
        };
        try {
            window.addOnFrameMetricsAvailableListener(listener, bg);
        } catch (RuntimeException e) {
            listener = null;
        }
    }

    private static void unlisten() {
        if (window != null && listener != null) {
            try {
                window.removeOnFrameMetricsAvailableListener(listener);
            } catch (RuntimeException ignored) {
            }
        }
        listener = null;
    }

    /** The launcher's process start to its first frame on screen, once per process. */
    static void firstFrame() {
        if (coldStart >= 0 || createdAt == 0) return;
        // from the launcher's screen being created, not from the process start (the process can be
        // started long before by its services)
        coldStart = SystemClock.uptimeMillis() - createdAt;
    }

    /** A job took this long (only kept while measuring). */
    static void job(String name, long ms) {
        if (!on) return;
        synchronized (Perf.class) {
            long[] j = jobs.get(name);
            if (j == null) jobs.put(name, j = new long[4]);
            j[0] = ms;
            j[1] = Math.max(j[1], ms);
            j[2]++;
            j[3] += ms;
        }
    }

    static long now() {
        return SystemClock.elapsedRealtimeNanos();
    }

    /** Since t0 (from now()), in milliseconds. */
    static long since(long t0) {
        return (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000L;
    }

    static synchronized String report(android.content.Context c) {
        StringBuilder b = new StringBuilder();
        Locale L = Locale.US;
        long total = SystemClock.uptimeMillis() - startedAt;
        b.append("fuzkafx замеры, версия ");
        try {
            b.append(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName);
        } catch (Exception ignored) {
        }
        b.append('\n').append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
                .append(", Android ").append(android.os.Build.VERSION.RELEASE)
                .append(String.format(L, ", экран до %.0f Гц\n", Math.max(refresh, refreshSeen)));
        if (!on) b.append("Замеры выключены\n");
        if (startedAt == 0) {
            b.append("Ничего не записано: включите замеры\n");
            return b.toString();
        }
        b.append(String.format(L, "Запись: %d с (на главном экране %d с)\n", total / 1000,
                (timeMs[0] + timeMs[1] + timeMs[2] + timeMs[3]) / 1000));
        b.append(android.os.Build.VERSION.SDK_INT >= 33 && Look.gpuGlass ? "Стекло: на видеочипе\n"
                : "Стекло: обычное\n");
        b.append(Look.halfBlur ? "Размытие за папкой: половинный размер\n" : "Размытие за папкой: полный размер\n");
        b.append(coldStart >= 0 ? String.format(L, "Запуск лаунчера до первого кадра: %d мс\n", coldStart)
                : "Запуск: не замерен (лаунчер не перезапускался)\n");
        b.append('\n');
        for (int i = 0; i < 4; i++) {
            float sec = timeMs[i] / 1000f;
            b.append(NAMES[i]).append(":\n");
            if (frames[i] == 0) {
                b.append(String.format(L, "  %.0f с, кадров нет\n", sec));
                continue;
            }
            b.append(String.format(L, "  %.0f с, %.1f кадров/с, пропущено %d из %d (%.1f%%), средний кадр %.1f мс, худший %.0f мс\n",
                    sec, sec > 0 ? frames[i] / sec : 0f, missed[i], frames[i], 100f * missed[i] / frames[i],
                    sumMs[i] / frames[i], worst[i]));
            b.append(String.format(L, "  из него: процессор %.1f мс, видеочип %.1f мс\n",
                    cpuMs[i] / frames[i], gpuMs[i] / frames[i]));
        }
        if (!jobs.isEmpty()) {
            b.append("\nОперации (последняя / средняя / максимум, раз):\n");
            for (Map.Entry<String, long[]> e : jobs.entrySet()) {
                long[] j = e.getValue();
                b.append(String.format(L, "  %s: %d / %d / %d мс, %d\n", e.getKey(), j[0], j[3] / Math.max(1, j[2]), j[1], j[2]));
            }
        }
        Runtime rt = Runtime.getRuntime();
        b.append(String.format(L, "\nПамять: Java %d МБ, native %d МБ",
                (rt.totalMemory() - rt.freeMemory()) >> 20, android.os.Debug.getNativeHeapAllocatedSize() >> 20));
        WallLayer wl = WallLayer.current;
        if (wl != null && wl.sharp() != null) {
            android.graphics.Bitmap s = wl.sharp();
            b.append(String.format(L, ", обои %dx%d (%d МБ)", s.getWidth(), s.getHeight(), s.getAllocationByteCount() >> 20));
        }
        b.append('\n');
        return b.toString();
    }
}
