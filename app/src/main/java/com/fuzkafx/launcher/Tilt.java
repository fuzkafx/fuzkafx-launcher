package com.fuzkafx.launcher;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Choreographer;

/**
 * Phone tilt for the parallax, as x/y in -1..1. The rest position follows the way
 * the phone is held, so only a change of angle moves things, never the angle itself.
 */
final class Tilt implements SensorEventListener, Choreographer.FrameCallback {
    interface Listener {
        void onTilt(float x, float y);
    }

    private static final float RANGE = 0.26f;   // radians of tilt (about 15 degrees) for a full shift
    /**
     * The smallest change passed on: a full tilt moves the wallpaper and the icons by about 60 px,
     * so this is about a quarter of a pixel. Smaller changes (a hand holding the phone "still")
     * are invisible, and passing them on redrew the whole home screen 50 times a second at rest.
     */
    private static final float STEP = 0.004f;
    /**
     * Play before the target follows the sensor: about 0.2 degrees of tilt, under a pixel of shift.
     * In 4.8-test a phone in the hand drew the home screen 19 times a second with nothing visible.
     */
    private static final float PLAY = 0.015f;
    /** The frame loop runs only while there is a visible change to bring in. */
    private boolean looping;
    private final SensorManager sm;
    private final Sensor sensor;
    private final boolean rotation;
    private final Listener listener;
    private final float[] rot = new float[9];
    private final float[] ori = new float[3];
    private boolean running;
    private boolean based;
    private float baseRoll, basePitch, fx, fy, lastX, lastY;
    /** Where the sensor says things should be; fx/fy chase it once per screen frame. */
    private float tx, ty;
    private long lastFrame;
    private static final float TAU_MS = 90f;   // smoothing time: soft, but no visible lag

    Tilt(Context c, Listener l) {
        listener = l;
        sm = c.getSystemService(SensorManager.class);
        Sensor s = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        rotation = s != null;
        if (s == null && sm != null) s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        sensor = s;
    }

    void start() {
        if (running || sensor == null) return;
        running = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        based = false;
        lastFrame = 0;
        if (running) loop();
    }

    void stop() {
        if (!running) return;
        sm.unregisterListener(this);
        Choreographer.getInstance().removeFrameCallback(this);
        looping = false;
        running = false;
        // the icons keep their pose: zeroing it here made them jump back each time an app opened
    }

    /** Switched off: the next start begins from the middle. */
    void level() {
        stop();
        fx = fy = tx = ty = lastX = lastY = 0f;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float roll, pitch;
        if (rotation) {
            SensorManager.getRotationMatrixFromVector(rot, e.values);
            SensorManager.getOrientation(rot, ori);
            pitch = ori[1];
            roll = ori[2];
        } else {
            float ax = e.values[0], ay = e.values[1], az = e.values[2];
            roll = (float) Math.atan2(-ax, Math.sqrt(ay * ay + az * az));
            pitch = (float) Math.atan2(ay, az) - (float) (Math.PI / 2);
        }
        if (!based) {
            // carry on from the pose the icons were left in, so coming back home nothing jumps
            baseRoll = roll - RANGE * atanh(fx);
            basePitch = pitch - RANGE * atanh(fy);
            based = true;
        }
        // the rest position drifts toward the current angle over a few seconds, so a
        // slow tilt still shows and a new way of holding the phone becomes the centre
        baseRoll += wrap(roll - baseRoll) * 0.004f;
        basePitch += (pitch - basePitch) * 0.004f;
        // soft limit instead of a hard stop at the edge of the range
        float dx = (float) Math.tanh(wrap(roll - baseRoll) / RANGE);
        float dy = (float) Math.tanh((pitch - basePitch) / RANGE);
        // a hand holding the phone "still" sways it by a fraction of a degree all the time: the target
        // only follows once the angle has moved past a small play (backlash), so that sway draws
        // nothing, while a real tilt moves as before, just behind by the play
        if (dx > tx + PLAY) tx = dx - PLAY; else if (dx < tx - PLAY) tx = dx + PLAY;
        if (dy > ty + PLAY) ty = dy - PLAY; else if (dy < ty - PLAY) ty = dy + PLAY;
        if (!looping && (Math.abs(tx - lastX) > STEP || Math.abs(ty - lastY) > STEP)) loop();
    }

    /** Every screen frame (60/90/120 Hz): ease toward the sensor target, frame-rate independent. */
    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        long now = nanos / 1_000_000L;
        float dt = lastFrame == 0 ? 16f : Math.min(64f, now - lastFrame);
        lastFrame = now;
        float k = 1f - (float) Math.exp(-dt / TAU_MS);
        fx += (tx - fx) * k;
        fy += (ty - fy) * k;
        if (Math.abs(fx - lastX) > STEP || Math.abs(fy - lastY) > STEP) {
            lastX = fx;
            lastY = fy;
            listener.onTilt(fx, fy);
        }
        // caught up with the sensor: the loop stops (no frames at rest) until it moves again
        if (Math.abs(tx - fx) < STEP && Math.abs(ty - fy) < STEP) {
            looping = false;
            lastFrame = 0;
            return;
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void loop() {
        if (looping || !running) return;
        looping = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private static float atanh(float v) {
        v = Math.max(-0.95f, Math.min(0.95f, v));
        return 0.5f * (float) Math.log((1f + v) / (1f - v));
    }

    /** Angle difference folded into -pi..pi (roll jumps at +-180 degrees). */
    private static float wrap(float a) {
        while (a > Math.PI) a -= (float) (2 * Math.PI);
        while (a < -Math.PI) a += (float) (2 * Math.PI);
        return a;
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {}
}
