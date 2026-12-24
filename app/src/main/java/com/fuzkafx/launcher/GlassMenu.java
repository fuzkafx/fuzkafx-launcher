package com.fuzkafx.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Popup menu that opens from the thing it belongs to: frosted glass over the blurred screen. */
final class GlassMenu extends FrameLayout {
    static final class Row {
        final Drawable icon;
        final int iconRes;
        final CharSequence text;
        final Runnable run;
        final boolean danger;

        Row(int iconRes, CharSequence text, Runnable run) {
            this(null, iconRes, text, run, false);
        }

        Row(Drawable icon, CharSequence text, Runnable run) {
            this(icon, 0, text, run, false);
        }

        Row(Drawable icon, int iconRes, CharSequence text, Runnable run, boolean danger) {
            this.icon = icon;
            this.iconRes = iconRes;
            this.text = text;
            this.run = run;
            this.danger = danger;
        }

        static Row danger(int iconRes, CharSequence text, Runnable run) {
            return new Row(null, iconRes, text, run, true);
        }
    }

    private final LinearLayout panel;
    private android.widget.ScrollView rowsBox;
    /** Where the panel was put (for the layout check in the tests). */
    float placedTop, placedH;

    GlassMenu(Context c, Drawable headIcon, CharSequence title, List<Row> rows, List<Row> actions, RectF anchor,
              int parentW, int parentH, int insetT, int insetB, final Runnable dismiss) {
        super(c);
        setClickable(true);
        setOnClickListener(v -> dismiss.run());
        Ramp rp = Ramp.system(c);

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new GlassPanel(c, rp, 28, 0));
        Surface.lift(panel);
        setBackgroundColor(rp.dark ? 0x40000000 : 0x24000000);   // a light veil: the menu is the focus
        int pad = U.dp(c, 10);
        panel.setPadding(pad, pad, pad, pad);
        panel.setClickable(true);

        if (title != null) {
            TextView t = new TextView(c);
            t.setText(title);
            t.setTextColor(rp.t1);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL);
            if (headIcon != null) {
                int hp = U.dp(c, 38);
                headIcon.setBounds(0, 0, hp, hp);
                t.setCompoundDrawables(headIcon, null, null, null);
                t.setCompoundDrawablePadding(U.dp(c, 12));
            }
            t.setPadding(U.dp(c, 8), U.dp(c, 2), U.dp(c, 8), U.dp(c, 10));
            panel.addView(t);
        }

        // quick actions on top: rounded tiles, an icon over a short label (three per row at most
        // four), so long words never break in the middle
        if (actions != null && !actions.isEmpty()) {
            int per = actions.size() <= 4 ? actions.size() : 3;
            LinearLayout line = null;
            for (int i = 0; i < actions.size(); i++) {
                if (i % per == 0) {
                    line = new LinearLayout(c);
                    line.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) ll.topMargin = U.dp(c, 6);
                    panel.addView(line, ll);
                }
                final Row a = actions.get(i);
                TextView t = new TextView(c);
                t.setText(a.text);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                t.setTextColor(a.danger ? rp.negative : rp.t1);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                Drawable ic = c.getDrawable(a.iconRes).mutate();
                ic.setTint(a.danger ? rp.negative : rp.t1);
                int px = U.dp(c, 22);
                ic.setBounds(0, 0, px, px);
                t.setCompoundDrawables(null, ic, null, null);
                t.setCompoundDrawablePadding(U.dp(c, 6));
                t.setPadding(U.dp(c, 2), U.dp(c, 12), U.dp(c, 2), U.dp(c, 10));
                t.setBackground(tile(c, rp, a.danger));
                t.setOnClickListener(v -> {
                    dismiss.run();
                    a.run.run();
                });
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i % per != 0) tl.leftMargin = U.dp(c, 6);
                line.addView(t, tl);
            }
            // keep the last row's tiles as wide as the ones above
            if (line != null) {
                for (int k = line.getChildCount(); k < per; k++) {
                    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, 1, 1f);
                    tl.leftMargin = U.dp(c, 6);
                    line.addView(new android.view.View(c), tl);
                }
            }
        }

        // the list: one rounded group, text on the left, its icon on the right, hairlines between
        if (!rows.isEmpty()) {
            LinearLayout group = new LinearLayout(c);
            group.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable gb = new GradientDrawable();
            gb.setCornerRadius(U.dp(c, 18));
            gb.setColor(U.alpha(rp.t1, rp.dark ? 0x10 : 0x0C));
            group.setBackground(gb);
            group.setClipToOutline(true);
            int iconPx = U.dp(c, 20);
            for (int i = 0; i < rows.size(); i++) {
                final Row r = rows.get(i);
                if (i > 0) {
                    android.view.View sep = new android.view.View(c);
                    sep.setBackgroundColor(rp.hair);
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            Math.max(1, U.dp(c, 1) / 2));
                    sp.setMargins(U.dp(c, 16), 0, U.dp(c, 16), 0);
                    group.addView(sep, sp);
                }
                TextView t = new TextView(c);
                t.setText(r.text);
                t.setTextColor(r.danger ? rp.negative : rp.t1);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
                Drawable ic = r.icon;
                if (ic == null && r.iconRes != 0) {
                    ic = c.getDrawable(r.iconRes).mutate();
                    ic.setTint(r.danger ? rp.negative : rp.t2);
                }
                if (ic != null) {
                    ic.setBounds(0, 0, iconPx, iconPx);
                    t.setCompoundDrawables(null, null, ic, null);
                    t.setCompoundDrawablePadding(U.dp(c, 12));
                }
                t.setBackground(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x18)), null,
                        new ColorDrawable(0xFFFFFFFF)));   // an opaque mask: a transparent one hid the ripple
                t.setOnClickListener(v -> {
                    dismiss.run();
                    r.run.run();
                });
                group.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dp(c, 48)));
            }
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (actions != null && !actions.isEmpty()) gl.topMargin = U.dp(c, 8);
            rowsBox = new android.widget.ScrollView(c);
            rowsBox.setVerticalScrollBarEnabled(false);
            rowsBox.setOverScrollMode(OVER_SCROLL_NEVER);
            rowsBox.setVerticalFadingEdgeEnabled(true);
            rowsBox.setFadingEdgeLength(U.dp(c, 24));
            rowsBox.addView(group);
            panel.addView(rowsBox, gl);
        }

        int w = Math.min(U.dp(c, 284), parentW - U.dp(c, 32));
        panel.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int h = panel.getMeasuredHeight();
        int m = U.dp(c, 16);
        int gap = U.dp(c, 8);
        float x = U.clamp(anchor.centerX() - w / 2f, m, Math.max(m, parentW - w - m));
        int roomBelow = Math.round(parentH - insetB - m - (anchor.bottom + gap));
        int roomAbove = Math.round(anchor.top - gap - (insetT + m));
        boolean down = h <= roomBelow || (h > roomAbove && roomBelow >= roomAbove);
        int room = down ? roomBelow : roomAbove;
        if (h > room && rowsBox != null) {
            // fits neither above nor below the icon: the list of rows scrolls, and the icon stays
            // in sight instead of being covered by the menu
            int cut = h - Math.max(room, 0);
            int listH = Math.min(rowsBox.getMeasuredHeight(), Math.max(U.dp(c, 96), rowsBox.getMeasuredHeight() - cut));
            rowsBox.getLayoutParams().height = listH;
            panel.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            h = panel.getMeasuredHeight();
        }
        float y = down ? anchor.bottom + gap : anchor.top - h - gap;
        y = U.clamp(y, insetT + m, Math.max(insetT + m, parentH - insetB - m - h));
        placedTop = y;
        placedH = h;
        LayoutParams lp = new LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Math.round(x);
        lp.topMargin = Math.round(y);
        addView(panel, lp);

        boolean below = y > anchor.top;
        panel.setAlpha(0f);
        panel.setScaleX(0.94f);
        panel.setScaleY(0.94f);
        panel.setTranslationY(below ? -U.dp(c, 4) : U.dp(c, 4));
        panel.setPivotX(U.clamp(anchor.centerX() - x, 0, w));
        panel.setPivotY(below ? 0 : h);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setInterpolator(Motion.EASE).setUpdateListener(an -> panel.invalidate()).setDuration(U.ms(160)).start();
    }

    /** A quick-action tile: a soft rounded plate that lights up when pressed. */
    private static Drawable tile(Context c, Ramp rp, boolean danger) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(U.dp(c, 16));
        g.setColor(danger ? U.alpha(rp.negative, 0x1F) : U.alpha(rp.t1, rp.dark ? 0x14 : 0x0F));
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(U.dp(c, 16));
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x1F)), g, mask);
    }

    private boolean closing;

    /** Fades out toward where it opened from, then calls done. */
    void hide(Runnable done) {
        closing = true;
        panel.animate().cancel();
        panel.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
                .setInterpolator(Motion.EASE_IN)
                .setDuration(U.ms(120)).withEndAction(done).start();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return !closing && super.dispatchTouchEvent(e);
    }
}
