package com.fuzkafx.launcher;

import android.animation.TypeEvaluator;
import android.animation.ValueAnimator;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/**
 * One motion language for the whole launcher: the same curves and three durations,
 * plus a spring that runs on screen frames for things that follow a finger.
 */
final class Motion {
    private Motion() {}

    /** Things arriving or settling: fast start, long soft landing. */
    static final Interpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Things leaving: gathers speed, ends quickly. */
    static final Interpolator EASE_IN = new PathInterpolator(0.4f, 0f, 1f, 1f);
    /** Small overshoot for a "breath" (folder taking an icon in). */
    static final Interpolator BREATH = new PathInterpolator(0.3f, 1.6f, 0.5f, 1f);

    static long fast() { return U.ms(120); }
    static long medium() { return U.ms(240); }
    static long slow() { return U.ms(340); }

    /** How tight the springs are, per second: 90% of the way takes about 3.9 / tight seconds from rest. */
    static final float PAGES = 21f, LIST = 24f;

    /**
     * A spring between two values that starts at the speed the finger left behind: what was thrown
     * keeps going and settles in one movement, like on an iPhone, instead of stopping at the lift and
     * setting off again at a speed of its own. It never flies past its goal.
     *
     * v: the speed at the start, in the value's units per second; eps: a difference nobody sees.
     */
    static ValueAnimator spring(float from, float to, float v, float tight, float eps) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        // exactly the goal at the end: rounding could leave it a hair short, and "is it open" failed
        a.setEvaluator((TypeEvaluator<Float>) (f, x, y) -> f >= 1f ? y : (Float) (x + f * (y - x)));
        float d = to - from;
        if (Math.abs(d) <= eps) {
            a.setDuration(0);
            return a;
        }
        double w = tight / Math.max(0.1f, Look.speed);
        double u = v / d;   // the speed towards the goal, in shares of the way
        if (u > w) w = Math.min(u, w * 2.2);   // thrown hard: a tighter spring, not a jump past the goal
        u = Math.max(-w, Math.min(u, w));
        // what is left of the way: (1 + bt) * e^(-wt)
        final double b = w - u, k = w;
        double t = 0;
        while (t < 3 && (1 + b * t) * Math.exp(-w * t) * Math.abs(d) > eps) t += 1 / 120.0;
        final double T = t;
        a.setDuration(Math.max(1, Math.round(T * 1000)));
        a.setInterpolator(x -> x >= 1f ? 1f : (float) (1 - (1 + b * x * T) * Math.exp(-k * x * T)));
        return a;
    }

    /** Starts a thrown spring one frame in: the place where the finger let go has been on screen already. */
    static void go(ValueAnimator a) {
        a.start();
        if (a.getDuration() > 8) a.setCurrentPlayTime(8);
    }

    /**
     * A view that follows a target point with a damped spring, once per screen frame,
     * and leans into its own speed. Finger events arrive unevenly; this never jumps.
     */
    static final class Follower implements Choreographer.FrameCallback {
        private final View v;
        private float x, y, vx, vy, tx, ty, lean;
        private long last;
        private boolean running;
        /** Spring stiffness and damping (per second); about 0.85 of critical. */
        private static final float K = 900f, D = 2f * (float) Math.sqrt(900f) * 0.85f;

        Follower(View v) {
            this.v = v;
        }

        /** Start at (x, y) (the view's translation) at rest. */
        void reset(float x, float y) {
            this.x = tx = x;
            this.y = ty = y;
            vx = vy = lean = 0f;
            apply();
            if (!running) {
                running = true;
                last = 0;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        void target(float x, float y) {
            tx = x;
            ty = y;
        }

        void stop() {
            running = false;
            Choreographer.getInstance().removeFrameCallback(this);
            v.setRotation(0f);
        }

        @Override
        public void doFrame(long nanos) {
            if (!running) return;
            float dt = last == 0 ? 1f / 60f : Math.min(1f / 30f, (nanos - last) / 1e9f);
            last = nanos;
            // a few small steps keep the spring stable at any frame rate
            for (int i = 0; i < 3; i++) {
                float h = dt / 3f;
                vx += (K * (tx - x) - D * vx) * h;
                vy += (K * (ty - y) - D * vy) * h;
                x += vx * h;
                y += vy * h;
            }
            float d = v.getResources().getDisplayMetrics().density;
            float want = U.clamp(vx / (1400f * d), -1f, 1f) * 8f;
            lean += (want - lean) * Math.min(1f, dt * 14f);
            apply();
            Choreographer.getInstance().postFrameCallback(this);
        }

        private void apply() {
            v.setTranslationX(x);
            v.setTranslationY(y);
            v.setRotation(lean);
        }
    }
}
