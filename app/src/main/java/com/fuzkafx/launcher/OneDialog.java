package com.fuzkafx.launcher;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

/** Dialog card at the bottom of the screen, in the One UI manner: title, content, text buttons. */
final class OneDialog {
    interface Choice { void pick(int i); }

    interface Text { void done(String s); }

    private final Context c;
    private final Ramp rp;
    private final Dialog d;
    private final LinearLayout card;
    private EditText input;
    private Runnable onNegative;

    /** What the left button does besides closing (a way back to the dialog before). */
    OneDialog onNegative(Runnable r) {
        onNegative = r;
        return this;
    }

    OneDialog(Context c, CharSequence title) {
        this.c = c;
        rp = Ramp.system(c);
        d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(c);
        int m = dp(12);
        root.setPadding(m, m, m, m);
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new GlassPanel(c, rp, Surface.DIALOG));
        Surface.lift(card);
        card.setPadding(0, dp(24), 0, dp(8));
        root.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (title != null) {
            TextView t = text(title, 20, rp.t1);
            t.setPadding(dp(24), 0, dp(24), dp(12));
            card.addView(t);
        }
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.45f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(0);
            Surface.blurBehind(w, c);
        }
        // the home screen behind blurs itself too (works where the system's window blur is off)
        if (c instanceof Launcher) {
            final Launcher l = (Launcher) c;
            d.setOnShowListener(x -> l.home.backdrop(true));
            d.setOnDismissListener(x -> l.home.backdrop(false));
        }
    }

    private int dp(float v) { return U.dp(c, v); }

    private TextView text(CharSequence s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x14)), null, new ColorDrawable(0xFFFFFFFF));
    }

    OneDialog message(CharSequence m) {
        TextView t = text(m, 15, rp.t1);   // on glass over a dark wallpaper grey words were hard to read
        t.setPadding(dp(24), 0, dp(24), dp(12));
        t.setLineSpacing(0, 1.15f);
        t.setTextIsSelectable(m.length() > 400);
        // a long text (a report) scrolls instead of running off the screen
        scroller(t).setVerticalScrollBarEnabled(true);
        return this;
    }

    /** What is behind it stays as it is: neither darker nor blurred (a colour is being tried on the home screen). */
    OneDialog seeThrough() {
        Window w = d.getWindow();
        if (w != null) w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        d.setOnShowListener(null);
        d.setOnDismissListener(null);
        return this;
    }

    private boolean agreed;

    interface Closed {
        void closed(boolean agreed);
    }

    /** Runs when it is gone, whichever way: the button that agrees, the other one, Back, a tap beside it. */
    OneDialog onDismiss(Closed then) {
        d.setOnDismissListener(x -> then.closed(agreed));
        return this;
    }

    /** Any content, between the title and the buttons. */
    OneDialog content(android.view.View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(24), 0, dp(24), dp(8));
        card.addView(v, lp);
        return this;
    }

    /**
     * Content that scrolls when it is long: as tall as it is, at most 60% of the screen as it is right
     * now (after a turn too), less when the title and the buttons need the room.
     */
    private ScrollView scroller(View content) {
        ScrollView sv = new ScrollView(c) {
            @Override
            protected void onMeasure(int w, int h) {
                int max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.6f);
                if (View.MeasureSpec.getMode(h) != View.MeasureSpec.UNSPECIFIED) max = Math.min(max, View.MeasureSpec.getSize(h));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return sv;
    }

    /** A row at least this tall, taller when the phone's text size asks for it. */
    private LinearLayout.LayoutParams tall(View v, int min) {
        v.setMinimumHeight(dp(min));
        if (v instanceof TextView) ((TextView) v).setMinHeight(dp(min));
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * Settings lines. "Name: value" puts the name on the left and the value on the right with an
     * arrow; a value "да" / "нет" becomes a switch; a second line after \n is a hint under the name;
     * "#Title" is a section heading; anything else is a plain action.
     */
    OneDialog rows(String[] items, final Choice cb) {
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        scroller(list);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            String s = items[i];
            if (s.startsWith("#")) {
                TextView h = text(s.substring(1).toUpperCase(java.util.Locale.getDefault()), 12, rp.accent);
                h.setLetterSpacing(0.06f);
                h.setGravity(Gravity.BOTTOM);
                h.setPadding(dp(24), dp(6), dp(24), dp(6));
                list.addView(h, tall(h, 38));
                continue;
            }
            int cut = s.lastIndexOf(": ");
            String name = cut < 0 ? s : s.substring(0, cut), value = cut < 0 ? null : s.substring(cut + 2);
            String hint = null;
            int nl = name.indexOf('\n');
            if (nl >= 0) {
                hint = name.substring(nl + 1);
                name = name.substring(0, nl);
            }
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(24), dp(8), dp(20), dp(8));
            row.setBackground(ripple());
            LinearLayout left = new LinearLayout(c);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView n = text(name, 16, value == null && cut < 0 ? rp.accent : rp.t1);
            left.addView(n);
            if (hint != null) left.addView(text(hint, 12, rp.muted));
            row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (value != null && (value.equals("да") || value.equals("нет"))) {
                android.widget.Switch sw = new android.widget.Switch(c);
                sw.setChecked(value.equals("да"));
                sw.setClickable(false);
                sw.setFocusable(false);
                int[][] st = {{android.R.attr.state_checked}, {}};
                sw.setThumbTintList(new ColorStateList(st, new int[]{rp.accent, rp.muted}));
                sw.setTrackTintList(new ColorStateList(st, new int[]{U.alpha(rp.accent, 0x66), U.alpha(rp.muted, 0x55)}));
                row.addView(sw);
            } else if (value != null) {
                TextView v = text(value + "  ›", 15, rp.t2);
                v.setGravity(Gravity.END);
                v.setMaxLines(2);
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                vl.leftMargin = dp(12);
                v.setMaxWidth(Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.42f));
                row.addView(v, vl);
            }
            row.setOnClickListener(v -> {
                d.dismiss();
                cb.pick(idx);
            });
            list.addView(row, tall(row, hint != null ? 64 : 54));
        }
        return this;
    }

    /** Radio list; picking an option closes the dialog. */
    OneDialog choices(String[] items, int selected, final Choice cb) {
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        scroller(list);
        int[][] st = {{android.R.attr.state_checked}, {}};
        ColorStateList tint = new ColorStateList(st, new int[]{rp.accent, rp.muted});
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            RadioButton rb = new RadioButton(c);
            rb.setText(items[i]);
            rb.setTextColor(rp.t1);
            rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            rb.setChecked(i == selected);
            rb.setButtonTintList(tint);
            rb.setPadding(dp(12), dp(6), dp(24), dp(6));
            rb.setBackground(ripple());
            rb.setOnClickListener(v -> {
                d.dismiss();
                cb.pick(idx);
            });
            LinearLayout.LayoutParams lp = tall(rb, 52);
            lp.leftMargin = dp(16);
            list.addView(rb, lp);
        }
        return this;
    }

    /** Checkbox list; `checked` is updated in place, read it in the positive button. */
    OneDialog multi(String[] items, final boolean[] checked) {
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        scroller(list);
        int[][] st = {{android.R.attr.state_checked}, {}};
        ColorStateList tint = new ColorStateList(st, new int[]{rp.accent, rp.muted});
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            CheckBox cb = new CheckBox(c);
            cb.setText(items[i]);
            cb.setTextColor(rp.t1);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            cb.setChecked(checked[i]);
            cb.setButtonTintList(tint);
            cb.setPadding(dp(12), dp(6), dp(24), dp(6));
            cb.setBackground(ripple());
            cb.setOnCheckedChangeListener((v, on) -> checked[idx] = on);
            LinearLayout.LayoutParams lp = tall(cb, 52);
            lp.leftMargin = dp(16);
            list.addView(cb, lp);
        }
        return this;
    }

    OneDialog input(String value, String hint) {
        input = new EditText(c);
        input.setText(value);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setSelectAllOnFocus(true);
        input.setTextColor(rp.t1);
        input.setHintTextColor(rp.muted);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(rp.raised);
        input.setBackground(bg);
        input.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.setMargins(dp(24), dp(4), dp(24), dp(12));
        card.addView(input, lp);
        input.requestFocus();
        Window w = d.getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        return this;
    }

    String inputText() {
        return input == null ? "" : input.getText().toString().trim();
    }

    /** Text buttons at the bottom; `negative` may be null. */
    OneDialog buttons(String negative, String positive, final Runnable onPositive, boolean danger) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(4), dp(12), 0);
        if (negative != null) {
            row.addView(button(negative, rp.t1, () -> {
                d.dismiss();
                if (onNegative != null) onNegative.run();
            }), new LinearLayout.LayoutParams(0, dp(52), 1f));
            View sep = new View(c);
            sep.setBackgroundColor(rp.hair);
            row.addView(sep, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(20)));
        }
        if (positive != null) {
            row.addView(button(positive, danger ? rp.negative : rp.accent, () -> {
                agreed = true;
                d.dismiss();
                if (onPositive != null) onPositive.run();
            }), new LinearLayout.LayoutParams(0, dp(52), 1f));
        }
        card.addView(row);
        return this;
    }

    private TextView button(String s, int color, final Runnable r) {
        TextView t = text(s, 16, color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x14)), null,
                roundMask()));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private GradientDrawable roundMask() {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(26));
        g.setColor(0xFFFFFFFF);
        return g;
    }

    void show() {
        try {
            d.show();
        } catch (RuntimeException e) {   // the screen it belongs to has just closed
            android.util.Log.w("fuzkafx", "dialog: " + e);
            return;
        }
        card.setTranslationY(U.dp(c, 360));
        card.setAlpha(0f);
        card.animate().translationY(0f).alpha(1f).setInterpolator(Motion.EASE).setDuration(U.ms(240))
                .setUpdateListener(an -> card.invalidate()).start();
    }
}
