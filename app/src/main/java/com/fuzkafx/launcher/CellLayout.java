package com.fuzkafx.launcher;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** A grid page: children sit on cells and may span several of them (widgets). */
final class CellLayout extends ViewGroup {
    static final class LP extends ViewGroup.LayoutParams {
        int x, y, w, h;
        /** Delay before a move glides (a wave of icons making room), consumed by the next layout. */
        long delay;

        LP(int x, int y, int w, int h) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    final int cols, rows, padH, padV;
    /** Last laid out position and size of each child, so a move or a resize glides instead of jumping. */
    private final java.util.WeakHashMap<View, int[]> lastPos = new java.util.WeakHashMap<>();

    CellLayout(Context c, int cols, int rows, int padH, int padV) {
        super(c);
        this.cols = cols;
        this.rows = rows;
        this.padH = padH;
        this.padV = padV;
        setClipChildren(false);
        setClipToPadding(false);
    }

    float cellW() { return (getWidth() - 2f * padH) / cols; }
    float cellH() { return (getHeight() - 2f * padV) / rows; }

    @Override protected boolean checkLayoutParams(ViewGroup.LayoutParams p) { return p instanceof LP; }
    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() { return new LP(0, 0, 1, 1); }
    @Override protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) { return new LP(0, 0, 1, 1); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        float cw = (w - 2f * padH) / cols;
        float ch = (h - 2f * padV) / rows;
        int inset = U.dp(getContext(), 2);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            LP lp = (LP) c.getLayoutParams();
            c.measure(MeasureSpec.makeMeasureSpec(Math.max(1, Math.round(cw * lp.w) - 2 * inset), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(1, Math.round(ch * lp.h) - 2 * inset), MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        float cw = cellW();
        float ch = cellH();
        int inset = U.dp(getContext(), 2);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            LP lp = (LP) c.getLayoutParams();
            int left = padH + Math.round(lp.x * cw) + inset;
            int top = padV + Math.round(lp.y * ch) + inset;
            int[] was = lastPos.get(c);
            int nw = c.getMeasuredWidth(), nh = c.getMeasuredHeight();
            c.layout(left, top, left + nw, top + nh);
            boolean moved = was != null && (was[0] != left || was[1] != top);
            boolean sized = was != null && (was[2] != nw || was[3] != nh) && was[2] > 0 && was[3] > 0 && nw > 0 && nh > 0;
            if ((moved || sized) && !changed) {
                // from the old outline into the new one, out of whatever movement it was still in
                c.animate().cancel();
                c.setTranslationX(c.getTranslationX() + was[0] - left);
                c.setTranslationY(c.getTranslationY() + was[1] - top);
                if (sized) {
                    c.setPivotX(0f);
                    c.setPivotY(0f);
                    c.setScaleX(c.getScaleX() * was[2] / nw);
                    c.setScaleY(c.getScaleY() * was[3] / nh);
                }
                final View cv = c;
                c.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(lp.delay)
                        .setInterpolator(Motion.EASE).setDuration(Motion.medium())
                        .withEndAction(cv::resetPivot).start();
                lp.delay = 0;
            }
            lastPos.put(c, new int[]{left, top, nw, nh});
        }
    }

    /** Edit-mode buttons sit on the grid but take no cells. */
    static boolean control(View c) {
        return "ctl".equals(c.getTag());
    }

    /** The view covering cell (x, y), ignoring `ignore`. */
    View viewAt(int x, int y, View ignore) {
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c == ignore || control(c)) continue;
            LP lp = (LP) c.getLayoutParams();
            if (x >= lp.x && x < lp.x + lp.w && y >= lp.y && y < lp.y + lp.h) return c;
        }
        return null;
    }

    boolean isFree(int x, int y, int w, int h, View ignore) {
        if (x < 0 || y < 0 || x + w > cols || y + h > rows) return false;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c == ignore || control(c)) continue;
            LP lp = (LP) c.getLayoutParams();
            if (x < lp.x + lp.w && lp.x < x + w && y < lp.y + lp.h && lp.y < y + h) return false;
        }
        return true;
    }

    /** Closest free spot for a w x h block around (x, y), or null when the page is full. */
    int[] nearestFree(int x, int y, int w, int h, View ignore) {
        int[] best = null;
        long bestD = Long.MAX_VALUE;
        for (int yy = 0; yy <= rows - h; yy++) {
            for (int xx = 0; xx <= cols - w; xx++) {
                if (!isFree(xx, yy, w, h, ignore)) continue;
                long d = (long) (xx - x) * (xx - x) + (long) (yy - y) * (yy - y);
                if (d < bestD) {
                    bestD = d;
                    best = new int[]{xx, yy};
                }
            }
        }
        return best;
    }
}
