package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.function.IntConsumer;

/**
 * A slider like on an iPhone: a thin track and a white knob. Drawn here, not the system's: makers
 * change theirs, and in the panel over the home screen it has to be the same everywhere.
 */
final class Slider extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int min, max, on, off, slop;
    private final String unit;
    private final float knob;
    private int value;
    private float grow;
    private ValueAnimator anim;
    private float downX, grab;
    private boolean dragged;
    /** The value under the finger, and the moment the finger lets go of it. */
    private final IntConsumer move;
    private final Runnable end;

    Slider(Kit k, String name, int min, int max, int value, String unit, int on, int off, IntConsumer move, Runnable end) {
        super(k.c);
        this.min = min;
        this.max = Math.max(min + 1, max);
        this.unit = unit;
        this.on = on;
        this.off = off;
        this.move = move;
        this.end = end;
        this.value = U.clamp(value, min, this.max);
        knob = k.dp(13);
        slop = ViewConfiguration.get(k.c).getScaledTouchSlop();
        setFocusable(true);
        setContentDescription(name);
        say();
    }

    int value() { return value; }

    /** From outside (the setting changed somewhere else): nobody is told. */
    void set(int v) {
        v = U.clamp(v, min, max);
        if (v == value) return;
        value = v;
        say();
        invalidate();
    }

    private void say() { setStateDescription(value + unit); }

    private float at() { return knob + (getWidth() - 2 * knob) * (value - min) / (float) (max - min); }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(U.dp(getContext(), 120), w), U.dp(getContext(), 40));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density, cy = getHeight() / 2f, h = 3 * d, x = at();
        float a = isEnabled() ? 1f : 0.4f;
        p.clearShadowLayer();
        p.setColor(U.alpha(off, Math.round((off >>> 24) * a)));
        c.drawRoundRect(0, cy - h, getWidth(), cy + h, h, h, p);
        p.setColor(U.alpha(on, Math.round((on >>> 24) * a)));
        c.drawRoundRect(0, cy - h, x, cy + h, h, h, p);
        p.setShadowLayer(3 * d, 0, d, isEnabled() ? 0x4D000000 : 0x26000000);
        p.setColor(isEnabled() ? 0xFFFFFFFF : 0xFFE3E4E8);
        c.drawCircle(x, cy, knob * (0.92f + 0.08f * grow), p);
        if (isFocused() && !isInTouchMode()) {
            p.clearShadowLayer();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * d);
            p.setColor(on);
            c.drawCircle(x, cy, knob + d, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private void hold(boolean held) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(grow, held ? 1f : 0f);
        anim.setDuration(U.ms(140));
        anim.addUpdateListener(a -> {
            grow = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        float x = e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                dragged = false;
                // taken by the knob it does not jump under the finger; anywhere else it comes to the finger
                grab = Math.abs(at() - x) < knob * 2.2f ? at() - x : 0f;
                hold(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragged && Math.abs(x - downX) > slop) {
                    dragged = true;   // sideways: ours, the page does not scroll with it
                    if (grab != 0f) grab += x > downX ? -slop : slop;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragged) take(x + grab);
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragged) take(x);
                hold(false);
                end.run();
                return true;
            case MotionEvent.ACTION_CANCEL:
                hold(false);
                if (dragged) end.run();
                return true;
            default:
                return true;
        }
    }

    private void take(float x) {
        float room = Math.max(1f, getWidth() - 2 * knob);
        change(min + Math.round(U.clamp((x - knob) / room, 0f, 1f) * (max - min)));
    }

    private boolean change(int v) {
        v = U.clamp(v, min, max);
        if (v == value) return false;
        value = v;
        if (v == min || v == max) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        say();
        invalidate();
        move.accept(v);
        return true;
    }

    private int step() { return Math.max(1, Math.round((max - min) / 20f)); }

    private boolean nudge(int by) {
        if (!isEnabled() || !change(value + by)) return false;
        end.run();
        return true;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT && nudge(step())) return true;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && nudge(-step())) return true;
        return super.onKeyDown(code, e);
    }

    @Override
    public void setEnabled(boolean on) {
        super.setEnabled(on);
        invalidate();
    }

    @Override
    public CharSequence getAccessibilityClassName() { return "android.widget.SeekBar"; }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min, max, value));
        if (!isEnabled()) return;
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        if (value < max) i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (value > min) i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        if (super.performAccessibilityAction(action, args)) return true;
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return nudge(step());
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return nudge(-step());
        if (action == android.R.id.accessibilityActionSetProgress && args != null) {
            float v = args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value);
            return nudge(Math.round(v) - value);
        }
        return false;
    }
}
