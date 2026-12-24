package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;

/** Horizontal pages that always come to rest on a page boundary. */
final class Pager extends HorizontalScrollView {
    private int pageW = 1;
    private boolean flung;
    private Runnable onScroll;
    /** A flick has to be this fast (px per second) to turn the page by itself. */
    private final float flick;
    private ValueAnimator glide;
    private boolean touching;
    /** The finger came down on pages that were still moving, and where they were then. */
    private boolean caught;
    private float caughtAt;
    /** Whatever happened, the pages end up resting on a boundary. */
    private final Runnable settle = new Runnable() {
        @Override public void run() {
            if (touching) return;
            if (getScrollX() % pageW != 0) snapToPage(Math.round(position()), true);
        }
    };

    Pager(Context c) {
        super(c);
        flick = U.dp(c, 170);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
    }

    void setPageWidth(int w) { pageW = Math.max(1, w); }

    void setOnScroll(Runnable r) { onScroll = r; }

    int count() {
        return getChildCount() == 0 ? 0 : ((ViewGroup) getChildAt(0)).getChildCount();
    }

    float position() { return getScrollX() / (float) pageW; }

    private int clamp(int p) { return U.clamp(p, 0, Math.max(0, count() - 1)); }

    /** Under the finger or still gliding. */
    boolean moving() { return touching || glide != null && glide.isRunning(); }

    int currentPage() { return clamp(Math.round(position())); }

    void snapToPage(int p, boolean animate) {
        if (animate) {
            glideTo(p, 0f);
            return;
        }
        if (glide != null) glide.cancel();
        scrollTo(clamp(p) * pageW, 0);
    }

    /** v: the finger's speed when it let go, px per second. */
    private void glideTo(int p, float v) {
        if (glide != null) glide.cancel();
        // not smoothScrollTo: it skips the animation when called again within a quarter of a second,
        // so quick swipes back and forth made the pages jump
        int from = getScrollX(), to = clamp(p) * pageW;
        if (from == to) return;
        glide = Motion.spring(from, to, v, Motion.PAGES, 0.5f);
        glide.addUpdateListener(a -> scrollTo(Math.round((float) a.getAnimatedValue()), 0));
        if (v == 0f) glide.start();
        else Motion.go(glide);
    }

    @Override
    public void fling(int v) {
        flung = true;
        float pos = position();
        int target = Math.round(pos);
        // a flick while the pages are still on their way counts from the page they were about to
        // reach: two quick swipes turn two pages
        if (v > flick) {
            target = (int) Math.floor(pos) + 1;
            if (caught && pos >= caughtAt) target = Math.max(target, Math.round(caughtAt) + 1);
        } else if (v < -flick) {
            target = (int) Math.ceil(pos) - 1;
            if (caught && pos <= caughtAt) target = Math.min(target, Math.round(caughtAt) - 1);
        }
        glideTo(target, v);
    }

    /**
     * Sees every touch, also those that start on an icon: there onTouchEvent never gets the DOWN,
     * so the fling flag of the last swipe used to survive and a slow release left the pages
     * stuck half way.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) { return follow(e, false); }

    /** A finger beside the pages moves them (the panel "Вид стола" is open): nothing on them is pressed. */
    void drive(MotionEvent e) { follow(e, true); }

    private boolean follow(MotionEvent e, boolean alone) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            flung = false;
            touching = true;
            caught = glide != null && glide.isRunning();
            caughtAt = position();
            if (glide != null) glide.cancel();   // the finger takes the pages where they are
            removeCallbacks(settle);
        }
        boolean r = alone ? onTouchEvent(e) : super.dispatchTouchEvent(e);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            touching = false;
            removeCallbacks(settle);
            postDelayed(settle, 180);
        }
        return r;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        boolean r = super.onTouchEvent(e);
        if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung) {
            snapToPage(Math.round(position()), true);
        }
        return r;
    }

    @Override
    protected void onScrollChanged(int l, int t, int ol, int ot) {
        super.onScrollChanged(l, t, ol, ot);
        if (onScroll != null) onScroll.run();
        if (!touching) {
            removeCallbacks(settle);
            postDelayed(settle, 180);
        }
    }
}
