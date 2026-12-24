package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** The parts the settings and the panel over the home screen are put together from. */
final class Kit {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    final Context c;
    final Ramp rp;

    Kit(Context c, Ramp rp) {
        this.c = c;
        this.rp = rp;
    }

    int dp(float v) { return U.dp(c, v); }

    // ---------------------------------------------------------------- words, pictures, plates

    TextView text(CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** weight: 500 a little stronger, 600 for titles, 700 for the largest. */
    TextView text(CharSequence s, float sp, int color, int weight) {
        TextView t = text(s, sp, color);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        return t;
    }

    /** One line that gets smaller rather than cut off when there is little room (or very large text is on). */
    static void fit(TextView t, int minSp, float maxSp) {
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(minSp, Math.max(minSp + 1, Math.round(maxSp)), 1, TypedValue.COMPLEX_UNIT_SP);
    }

    /** Short names side by side: all of one size, the largest at which the longest still fits into this width. */
    static void even(List<TextView> names, float sp, int width) {
        if (names.isEmpty() || width <= 0) return;
        android.util.DisplayMetrics m = names.get(0).getResources().getDisplayMetrics();
        float full = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, m), widest = 1f;
        for (TextView t : names) {
            Paint p = new Paint(t.getPaint());
            p.setTextSize(full);
            widest = Math.max(widest, p.measureText(t.getText().toString()));
        }
        float px = (float) Math.floor(Math.min(full, full * width / widest) * 2f) / 2f;   // to half a pixel: it settles at once
        for (TextView t : names) if (t.getTextSize() != px) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
    }

    /** What belongs together in one line: the first at the left, the second at the right end, or under it when both do not fit. */
    static final class Pair extends ViewGroup {
        private final int gap, most;
        private boolean under;

        /** most: of the width that the first needs at least to stay beside the second, 0: as much as it is wide. */
        Pair(Kit k, View first, View second, int most) {
            super(k.c);
            gap = k.dp(10);
            this.most = most;
            addView(first);
            addView(second);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            View a = getChildAt(0), b = getChildAt(1);
            boolean two = b.getVisibility() != GONE;
            b.measure(any, any);
            a.measure(any, any);
            int bw = two ? b.getMeasuredWidth() : 0, need = most > 0 ? Math.min(most, a.getMeasuredWidth()) : a.getMeasuredWidth();
            under = two && bw > 0 && need + gap + bw > w;
            if (under) b.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), any);
            a.measure(MeasureSpec.makeMeasureSpec(under || bw == 0 ? w : w - gap - bw, MeasureSpec.AT_MOST), any);
            int h = under ? a.getMeasuredHeight() + b.getMeasuredHeight() : Math.max(a.getMeasuredHeight(), two ? b.getMeasuredHeight() : 0);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onLayout(boolean ch, int l, int t, int r, int bottom) {
            View a = getChildAt(0), b = getChildAt(1);
            int w = r - l, h = bottom - t, ah = a.getMeasuredHeight(), bh = b.getMeasuredHeight(), bw = b.getMeasuredWidth();
            int ay = under ? 0 : (h - ah) / 2;
            a.layout(0, ay, a.getMeasuredWidth(), ay + ah);
            if (under) b.layout(0, ah, bw, ah + bh);
            else b.layout(w - bw, (h - bh) / 2, w, (h - bh) / 2 + bh);
        }
    }

    Drawable icon(int res, int color, float size) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(size), dp(size));
        return d;
    }

    ImageView iconView(int res, int color, float size) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(icon(res, color, size));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** A plate that lights up under the finger. */
    RippleDrawable press(int color, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x1C)), (color >>> 24) == 0 ? null : round(color, radiusPx),
                round(0xFFFFFFFF, radiusPx));
    }

    /** A round button with an icon. */
    ImageView circle(int res, String name, int fg, int bg, int size, Runnable run) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(icon(res, fg, 22));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setBackground(press(bg, dp(size) / 2f));
        v.setContentDescription(name);
        v.setOnClickListener(x -> run.run());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    /** A button with words: filled with the accent, or quiet. */
    TextView button(String s, boolean strong, Runnable run) {
        TextView t = text(s, 15, strong ? 0xFFFFFFFF : rp.t1, 600);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(44));
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(18), dp(6), dp(18), dp(6));
        t.setBackground(press(strong ? rp.fill : U.alpha(rp.t1, rp.dark ? 0x1F : 0x12), dp(22)));
        t.setOnClickListener(v -> run.run());
        role(t, "android.widget.Button");
        return t;
    }

    /** What a screen reader calls this view. */
    static void role(View v, final String cls) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(host, i);
                i.setClassName(cls);
            }
        });
    }

    static void chosen(View v, boolean on) {
        v.setSelected(on);
        v.setStateDescription(on ? "Выбрано" : "");
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    LinearLayout.LayoutParams wide(int top) {
        LinearLayout.LayoutParams l = lp(MATCH, WRAP, 0);
        l.topMargin = dp(top);
        return l;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout line() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ---------------------------------------------------------------- a few choices side by side

    /** A few choices in a row, the chosen one on a plate that slides to it. */
    static final class Segments extends LinearLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int track, plate, shade;
        private final List<TextView> words = new ArrayList<>();
        private int at;
        private float pos;
        private ValueAnimator anim;

        Segments(Kit k, String[] names, int sel, IntConsumer pick) {
            super(k.c);
            track = U.alpha(k.rp.t1, k.rp.dark ? 0x1F : 0x12);
            plate = k.rp.dark ? 0xFF5B5E68 : 0xFFFFFFFF;
            shade = k.rp.dark ? 0x33000000 : 0x26000000;
            setWillNotDraw(false);
            int pad = k.dp(3);
            setPadding(pad, pad, pad, pad);
            for (int i = 0; i < names.length; i++) {
                final int n = i;
                TextView t = k.text(names[i], 15, k.rp.t1, 500);
                t.setMaxLines(1);
                words.add(t);
                t.setGravity(Gravity.CENTER);
                t.setPadding(k.dp(4), 0, k.dp(4), 0);
                role(t, "android.widget.RadioButton");
                t.setOnClickListener(v -> {
                    if (at == n) return;
                    select(n, true);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    pick.accept(n);
                });
                addView(t, lp(0, k.dp(38), 1f));
            }
            at = -1;
            select(sel, false);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int room = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
            if (MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) even(words, 15, room / Math.max(1, words.size()) - 2 * U.dp(getContext(), 4));
            super.onMeasure(ws, hs);
        }

        void select(int i, boolean glide) {
            if (i == at) return;
            at = i;
            for (int n = 0; n < getChildCount(); n++) chosen(getChildAt(n), n == i);
            if (anim != null) anim.cancel();
            if (!glide || i < 0) {
                pos = i;
                invalidate();
                return;
            }
            anim = Motion.spring(pos, i, 0f, Motion.LIST, 0.002f);
            anim.addUpdateListener(a -> {
                pos = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = getHeight() / 2f, pad = getPaddingLeft();
            p.clearShadowLayer();
            p.setColor(track);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, p);
            if (at < 0 || getChildCount() == 0) return;
            float w = (getWidth() - 2 * pad) / getChildCount(), x = pad + pos * w;
            p.setShadowLayer(U.dp(getContext(), 2), 0, U.dp(getContext(), 1), shade);
            p.setColor(plate);
            c.drawRoundRect(x, pad, x + w, getHeight() - pad, r - pad, r - pad, p);
        }
    }

    /** "−  4  +". */
    static final class Stepper extends LinearLayout {
        private final TextView num;
        private final View less, more;
        private final int min, max;
        private int value;

        Stepper(Kit k, String name, int min, int max, int value, IntConsumer pick) {
            super(k.c);
            this.min = min;
            this.max = max;
            setGravity(Gravity.CENTER_VERTICAL);
            int plate = U.alpha(k.rp.t1, k.rp.dark ? 0x24 : 0x12);
            less = k.circle(R.drawable.ui_minus, "Меньше: " + name, k.rp.t1, plate, 40, () -> step(-1, pick));
            more = k.circle(R.drawable.ui_plus, "Больше: " + name, k.rp.t1, plate, 40, () -> step(1, pick));
            num = k.text("", 18, k.rp.t1, 600);
            num.setFontFeatureSettings("tnum");
            num.setGravity(Gravity.CENTER);
            num.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            addView(less);
            addView(num, lp(k.dp(44), WRAP, 0));
            addView(more);
            set(value);
        }

        void set(int v) {
            value = U.clamp(v, min, max);
            num.setText(String.valueOf(value));
            less.setEnabled(value > min);
            more.setEnabled(value < max);
            less.setAlpha(value > min ? 1f : 0.35f);
            more.setAlpha(value < max ? 1f : 0.35f);
        }

        private void step(int by, IntConsumer pick) {
            int was = value;
            set(value + by);
            if (value == was) return;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            pick.accept(value);
        }
    }

    // ---------------------------------------------------------------- tiles with pictures

    /** A choice shown as a picture with its name under it; the chosen one has a ring. */
    static final class Tile extends LinearLayout {
        final Pic pic;
        private final TextView name;
        private final Ramp rp;

        /** size: the picture, dp. */
        Tile(Kit k, String label, int size) {
            super(k.c);
            rp = k.rp;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            pic = new Pic(k, k.dp(size), k.dp(size), k.dp(size * 0.3f));
            addView(pic, lp(k.dp(size + 10), k.dp(size + 10), 0));
            name = k.text(label, 12, k.rp.t2, 500);   // Grid gives all of them one size
            name.setMaxLines(1);
            name.setGravity(Gravity.CENTER);
            LayoutParams nl = lp(MATCH, WRAP, 0);
            nl.topMargin = k.dp(2);
            addView(name, nl);
            setContentDescription(label);
            role(this, "android.widget.RadioButton");
            U.pressable(this);
        }

        void choose(boolean on, boolean glide) {
            chosen(this, on);
            name.setTextColor(on ? rp.t1 : rp.t2);
            pic.ring(on, glide);
        }
    }

    /** A rounded picture with a ring around it when it is the chosen one. */
    static final class Pic extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();
        private final Matrix m = new Matrix();
        private final int w, h, ink, empty, edge;
        private final float rad, d;
        private Bitmap shown;
        private BitmapShader fill;
        private Drawable drawing;
        private float ring, fresh = 1f;
        private ValueAnimator anim, come;

        /** The picture's size and corners in pixels; the view itself may be larger, for the ring. */
        Pic(Kit k, int w, int h, float rad) {
            super(k.c);
            this.w = w;
            this.h = h;
            this.rad = rad;
            d = k.c.getResources().getDisplayMetrics().density;
            ink = k.rp.dark ? 0xFFFFFFFF : k.rp.fill;
            empty = U.alpha(k.rp.t1, 0x14);
            edge = k.rp.dark ? 0x2EFFFFFF : 0x14000000;
        }

        /** How wide a bitmap for it should be, px. */
        int size() { return w; }

        void show(Bitmap b) {
            if (b == null) return;
            boolean first = shown == null;
            shown = b;
            drawing = null;
            fill = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            if (first) {
                fresh = 0f;
                if (come != null) come.cancel();
                come = ValueAnimator.ofFloat(0f, 1f);
                come.setDuration(U.ms(160));
                come.addUpdateListener(a -> {
                    fresh = (float) a.getAnimatedValue();
                    invalidate();
                });
                come.start();
            }
            invalidate();
        }

        /** Drawn instead of a bitmap: a plate of this colour with a drawing on it. */
        void show(Drawable d) {
            drawing = d;
            shown = null;
            fill = null;
            invalidate();
        }

        void ring(boolean on, boolean glide) {
            if (anim != null) anim.cancel();
            if (!glide) {
                ring = on ? 1f : 0f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(ring, on ? 1f : 0f);
            anim.setDuration(U.ms(180));
            anim.setInterpolator(Motion.EASE);
            anim.addUpdateListener(a -> {
                ring = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f;
            r.set(x, y, x + w, y + h);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            if (fill == null || fresh < 1f) {
                p.setColor(empty);
                c.drawRoundRect(r, rad, rad, p);
            }
            if (fill != null) {
                if (shown.getConfig() == Bitmap.Config.HARDWARE && !c.isHardwareAccelerated()) {
                    // into a picture of the whole page (a long screenshot): there it cannot stay in the graphics chip
                    shown = shown.copy(Bitmap.Config.ARGB_8888, false);
                    fill = new BitmapShader(shown, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                }
                // as wide as the place; a taller picture shows its upper part
                float s = Math.max(w / (float) shown.getWidth(), h / (float) shown.getHeight());
                m.setScale(s, s);
                m.postTranslate(x + (w - shown.getWidth() * s) / 2f, y);
                fill.setLocalMatrix(m);
                p.setColor(0xFFFFFFFF);
                p.setShader(fill);
                p.setAlpha(Math.round(255 * fresh));
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            }
            if (drawing != null) {
                drawing.setBounds(Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom));
                drawing.draw(c);
            }
            // a hairline: a dark picture does not melt into a dark page
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, d / 2f));
            p.setColor(edge);
            c.drawRoundRect(r, rad, rad, p);
            if (ring <= 0f) return;
            float out = 3.6f * d * ring;
            r.inset(-out, -out);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * d);
            p.setColor(U.alpha(ink, Math.round(255 * ring)));
            c.drawRoundRect(r, rad + out, rad + out, p);
        }
    }

    /** Children in even columns, as many rows as they take. */
    static final class Grid extends ViewGroup {
        private final int cols, gapX, gapY;
        private int[] tops = new int[0];

        Grid(Context c, int cols, int gapX, int gapY) {
            super(c);
            this.cols = cols;
            this.gapX = gapX;
            this.gapY = gapY;
            setClipChildren(false);
        }

        private int cell(int w) { return Math.max(1, (w - getPaddingLeft() - getPaddingRight() - gapX * (cols - 1)) / cols); }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), cw = cell(w), n = getChildCount(), rows = (n + cols - 1) / cols, y = getPaddingTop();
            List<TextView> names = new ArrayList<>();
            for (int i = 0; i < n; i++) if (getChildAt(i) instanceof Tile) names.add(((Tile) getChildAt(i)).name);
            even(names, 12, cw - U.dp(getContext(), 2));
            tops = new int[rows];
            for (int r = 0; r < rows; r++) {
                int tall = 0;
                for (int i = r * cols; i < Math.min(n, (r + 1) * cols); i++) {
                    getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    tall = Math.max(tall, getChildAt(i).getMeasuredHeight());
                }
                tops[r] = y;
                y += tall + (r < rows - 1 ? gapY : 0);
            }
            setMeasuredDimension(w, y + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int cw = cell(r - l);
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int x = getPaddingLeft() + (i % cols) * (cw + gapX), y = tops[i / cols];
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            }
        }
    }

    /** Children one after another, on the next line when there is no more room (large text). */
    static final class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        private int run(int width, boolean place) {
            int x = 0, y = 0, tall = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int w = Math.min(v.getMeasuredWidth(), width), h = v.getMeasuredHeight();
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += tall + gap;
                    tall = 0;
                }
                if (place) v.layout(x, y, x + w, y + h);
                x += w + gap;
                tall = Math.max(tall, h);
            }
            return y + tall;
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
            setMeasuredDimension(w, run(w, false));
        }

        @Override
        protected void onLayout(boolean ch, int l, int t, int r, int b) { run(r - l, true); }
    }

    /** The wallpaper's palette as a ring of colours, for a Swatch. */
    static int[] palette(Context c) {
        int a = c.getColor(android.R.color.system_accent1_400);
        return new int[]{a, c.getColor(android.R.color.system_accent2_300), c.getColor(android.R.color.system_accent3_400), a};
    }

    /** All the colours there are, for "one's own". */
    static final int[] RAINBOW = {0xFFE5484D, 0xFFF2B33D, 0xFF2EB88A, 0xFF3FA7F5, 0xFFB167E0, 0xFFE5484D};

    /** A round colour to pick. */
    static final class Swatch extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int ink;
        private final float d;
        private int[] colors;
        private Drawable sign;
        private float ring;
        private ValueAnimator anim;

        Swatch(Kit k, String name, int... colors) {
            super(k.c);
            this.colors = colors;
            ink = k.rp.dark ? 0xFFFFFFFF : k.rp.t1;
            d = k.c.getResources().getDisplayMetrics().density;
            setContentDescription(name);
            role(this, "android.widget.RadioButton");
            U.pressable(this);
        }

        /** An icon over the colour ("+", for one of one's own). */
        void sign(Drawable d) { sign = d; }

        void colors(int... c) {
            colors = c;
            invalidate();
        }

        void choose(boolean on, boolean glide) {
            chosen(this, on);
            if (anim != null) anim.cancel();
            if (!glide) {
                ring = on ? 1f : 0f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(ring, on ? 1f : 0f);
            anim.setDuration(U.ms(180));
            anim.setInterpolator(Motion.EASE);
            anim.addUpdateListener(a -> {
                ring = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 5 * d;
            p.setStyle(Paint.Style.FILL);
            p.setShader(colors.length == 1 ? null : new SweepGradient(cx, cy, colors, null));
            p.setColor(colors[0]);
            c.drawCircle(cx, cy, r, p);
            p.setShader(null);
            if (sign != null) {
                int s = Math.round(r * 0.55f);
                sign.setBounds(Math.round(cx) - s, Math.round(cy) - s, Math.round(cx) + s, Math.round(cy) + s);
                sign.draw(c);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d);
            p.setColor(0x1F808080);
            c.drawCircle(cx, cy, r, p);
            if (ring <= 0f) return;
            p.setStrokeWidth(2.5f * d);
            p.setColor(U.alpha(ink, Math.round(255 * ring)));
            c.drawCircle(cx, cy, r + 3.6f * d * ring, p);
        }
    }
}
