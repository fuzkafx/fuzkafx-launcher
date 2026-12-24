package com.fuzkafx.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bottom sheet in the One UI manner: scrim, rounded card with a grip and a title. It slides up, and
 * goes away with a tap beside it, Back, or a swipe down: it follows the finger and leaves at its speed.
 */
abstract class Sheet extends FrameLayout {
    private static final int SCRIM = 0x66;
    protected final LinearLayout panel;
    private final Runnable dismiss;
    private final int slop;
    private boolean closing;
    private ValueAnimator anim;

    Sheet(Context c, CharSequence heading, int insetB, final Runnable dismiss) {
        super(c);
        this.dismiss = dismiss;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        Ramp rp = Ramp.system(c);
        setClickable(true);
        setOnClickListener(v -> dismiss.run());

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setBackground(new GlassPanel(c, rp, Surface.SHEET));
        Surface.lift(panel);
        panel.setPadding(0, U.dp(c, 8), 0, insetB);
        panel.setVisibility(INVISIBLE);

        View grip = new View(c);
        GradientDrawable gg = new GradientDrawable();
        gg.setCornerRadius(U.dp(c, 2));
        gg.setColor(U.alpha(rp.t1, 0x33));
        grip.setBackground(gg);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(U.dp(c, 32), U.dp(c, 4));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(grip, gl);

        TextView title = new TextView(c);
        title.setText(heading);
        title.setTextColor(rp.t1);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setPadding(U.dp(c, 24), U.dp(c, 16), U.dp(c, 24), U.dp(c, 8));
        panel.addView(title);
        addView(panel, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    void show() {
        panel.post(() -> {
            if (closing) return;
            at(panel.getHeight());
            panel.setVisibility(VISIBLE);
            slide(0f, 0f, null);
        });
    }

    /** Slides down from where it is, then calls done. */
    void hide(Runnable done) {
        closing = true;
        hideKeyboard();
        if (panel.getHeight() == 0) {
            done.run();
            return;
        }
        slide(panel.getHeight(), thrown, done);
    }

    protected final void hideKeyboard() {
        InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
        if (imm != null && getWindowToken() != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    /** The panel this far below its place, the shade behind it as strong as it is high. */
    private void at(float y) {
        panel.setTranslationY(y);
        panel.invalidate();   // its glass shows what is behind it right now
        setBackgroundColor(U.alpha(0, Math.round(SCRIM * (1f - U.clamp(y / Math.max(1, panel.getHeight()), 0f, 1f)))));
    }

    private void slide(float to, float v, final Runnable end) {
        if (anim != null) anim.cancel();
        anim = Motion.spring(panel.getTranslationY(), to, v, Motion.LIST, 0.5f);
        anim.addUpdateListener(a -> at((float) a.getAnimatedValue()));
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (!cancelled && end != null) end.run();
            }
        });
        if (v == 0f) anim.start();
        else Motion.go(anim);
    }

    // ---------------------------------------------------------------- the finger

    private VelocityTracker speed;
    private float downX, downY, startY, thrown;
    private boolean onPanel, dragged;

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        // while it closes the sheet keeps the touches: they fell through to the icons under it
        if (closing) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
            downX = e.getX();
            downY = e.getY();
            onPanel = downY >= panel.getY();
            dragged = false;
        }
        if (speed != null) speed.addMovement(e);
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) maybeDrag(e);
        return dragged;
    }

    /** A swipe down on the panel takes the panel, unless what is under the finger can still scroll up. */
    private void maybeDrag(MotionEvent e) {
        if (dragged || !onPanel) return;
        float dx = e.getX() - downX, dy = e.getY() - downY;
        if (dy <= slop || dy <= Math.abs(dx) || scrollsUp(panel, downX - panel.getX(), downY - panel.getY())) return;
        dragged = true;
        if (anim != null) anim.cancel();
        startY = panel.getTranslationY() - dy;
        hideKeyboard();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                maybeDrag(e);
                if (dragged) {
                    float y = startY + e.getY() - downY;
                    at(y > 0f ? y : 0f);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragged) {
                    dragged = false;
                    speed.computeCurrentVelocity(1000);
                    float v = e.getActionMasked() == MotionEvent.ACTION_UP ? speed.getYVelocity() : 0f;
                    float y = panel.getTranslationY();
                    if (v > U.dp(getContext(), 500) || v > -U.dp(getContext(), 200) && y > panel.getHeight() * 0.4f) {
                        thrown = Math.max(v, 0f);
                        dismiss.run();
                    } else {
                        slide(0f, v, null);
                    }
                    return true;
                }
                if (onPanel) return true;   // only a tap beside the panel closes it
                break;
            default:
        }
        return super.onTouchEvent(e);
    }

    /** Whether something under this point of the view can scroll towards its top. */
    private static boolean scrollsUp(View v, float x, float y) {
        if (v.canScrollVertically(-1)) return true;
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View k = g.getChildAt(i);
            if (k.getVisibility() != VISIBLE) continue;
            float kx = x + g.getScrollX() - k.getX(), ky = y + g.getScrollY() - k.getY();
            if (kx >= 0 && ky >= 0 && kx < k.getWidth() && ky < k.getHeight() && scrollsUp(k, kx, ky)) return true;
        }
        return false;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) anim.cancel();
        if (speed != null) speed.recycle();
        speed = null;
    }
}
