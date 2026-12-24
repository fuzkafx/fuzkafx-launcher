package com.fuzkafx.launcher;

import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** A short list of choices that opens at the row it belongs to, the present one ticked: like on an iPhone. */
final class PickMenu extends FrameLayout {
    private final LinearLayout card;
    private boolean closing;
    /** The page behind steps back a little while the menu is open. */
    private final ColorDrawable shade;
    private final int full;

    private void fade(boolean in) {
        android.animation.ValueAnimator v = android.animation.ValueAnimator.ofInt(shade.getAlpha(), in ? full : 0);
        v.setDuration(U.ms(in ? 170 : 110));
        v.addUpdateListener(a -> shade.setAlpha((int) a.getAnimatedValue()));
        v.start();
    }

    /**
     * row: the row it belongs to, in the same window as `over` (the view the menu is laid over).
     * faces: a typeface for each name, or null.
     */
    static PickMenu open(FrameLayout over, View row, Kit k, String title, String[] names, Typeface[] faces, int sel, IntConsumer pick) {
        PickMenu m = new PickMenu(k, title, names, faces, sel, pick);
        over.addView(m, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        m.place(over, row);
        return m;
    }

    private PickMenu(Kit k, String title, String[] names, Typeface[] faces, int sel, IntConsumer pick) {
        super(k.c);
        setClickable(true);
        setOnClickListener(v -> close());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Закрыть список");
        Ramp rp = k.rp;
        card = k.column();
        card.setAccessibilityPaneTitle(title);
        GradientDrawable g = Kit.round(rp.dark ? 0xFF2A2C33 : 0xFFFFFFFF, k.dp(22));
        g.setStroke(Math.max(1, k.dp(1) / 2), rp.dark ? 0x24FFFFFF : 0x14000000);
        card.setBackground(g);
        shade = new ColorDrawable(0xFF000000);
        shade.setAlpha(0);
        setBackground(shade);
        full = rp.dark ? 0x66 : 0x1F;
        card.setElevation(k.dp(14));
        card.setClipToOutline(true);
        LinearLayout list = k.column();
        list.setPadding(0, k.dp(6), 0, k.dp(6));
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            LinearLayout r = k.line();
            r.setMinimumHeight(k.dp(48));
            r.setPadding(k.dp(16), k.dp(8), k.dp(20), k.dp(8));
            r.setBackground(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x1C)), null, new ColorDrawable(0xFFFFFFFF)));
            ImageView tick = k.iconView(R.drawable.ui_check, rp.accent, 20);
            tick.setVisibility(i == sel ? VISIBLE : INVISIBLE);
            r.addView(tick);
            TextView t = k.text(names[i], 16, rp.t1, i == sel ? 600 : 400);
            if (faces != null) t.setTypeface(faces[i]);
            LinearLayout.LayoutParams tl = Kit.lp(0, Kit.WRAP, 1f);
            tl.leftMargin = k.dp(12);
            r.addView(t, tl);
            r.setContentDescription(names[i]);
            Kit.role(r, "android.widget.RadioButton");
            Kit.chosen(r, i == sel);
            r.setOnClickListener(v -> {
                if (closing) return;
                close();
                pick.accept(n);
            });
            list.addView(r, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        }
        ScrollView sv = new ScrollView(k.c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(OVER_SCROLL_NEVER);
        sv.addView(list);
        card.addView(sv, Kit.lp(Kit.MATCH, Kit.WRAP, 1f));
    }

    /** At the right end of the row, under it when there is room, else over it; never off the screen. */
    private void place(FrameLayout over, View row) {
        int[] a = new int[2], b = new int[2];
        row.getLocationInWindow(a);
        over.getLocationInWindow(b);
        int W = over.getWidth() - over.getPaddingLeft() - over.getPaddingRight();
        int H = over.getHeight() - over.getPaddingTop() - over.getPaddingBottom();
        android.view.WindowInsets in = over.getRootWindowInsets();
        if (in != null && over.getPaddingBottom() == 0) H -= in.getInsets(android.view.WindowInsets.Type.systemBars()).bottom;
        int x0 = a[0] - b[0] - over.getPaddingLeft(), y0 = a[1] - b[1] - over.getPaddingTop();
        int m = U.dp(getContext(), 12), gap = U.dp(getContext(), 4);
        int most = Math.min(U.dp(getContext(), 340), W - 2 * m), least = Math.min(U.dp(getContext(), 220), most);
        card.measure(MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int w = U.clamp(card.getMeasuredWidth(), least, most);
        card.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int h = Math.min(card.getMeasuredHeight(), H - 2 * m);
        int below = H - m - (y0 + row.getHeight() + gap), above = y0 - gap - m;
        boolean down = h <= below || below >= above;
        // too long for either side: it lies over the row rather than being cut short
        int y = down ? y0 + row.getHeight() + gap : y0 - gap - h;
        y = U.clamp(y, m, Math.max(m, H - m - h));
        int x = U.clamp(x0 + row.getWidth() - w - U.dp(getContext(), 8), m, Math.max(m, W - m - w));
        LayoutParams lp = new LayoutParams(w, h, Gravity.TOP | Gravity.LEFT);
        lp.leftMargin = x;
        lp.topMargin = y;
        addView(card, lp);
        card.setPivotX(w * 0.85f);
        card.setPivotY(down ? 0 : h);
        card.setAlpha(0f);
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        fade(true);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(Motion.EASE).setDuration(U.ms(170)).start();
    }

    boolean closing() { return closing; }

    void close() {
        if (closing) return;
        closing = true;
        fade(false);
        card.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setInterpolator(Motion.EASE_IN).setDuration(U.ms(110))
                .withEndAction(() -> {
                    if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
                }).start();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        // closing it lets touches through at once: the next tap is meant for the page
        return !closing && super.dispatchTouchEvent(e);
    }
}
