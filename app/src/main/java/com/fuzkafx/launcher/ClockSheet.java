package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** "Настроить" of a clock: everything about its look, on the clock itself while the finger moves. */
final class ClockSheet extends Sheet {
    interface Host {
        /** The settings changed; done: the finger is off, they are to be kept. */
        void changed(boolean done);

        /** Handles around the clock: its sides are pulled, and the figures with them. */
        void stretch();

        /** A plate of glass under the clock: null when it has none of its own (in a stack). */
        Boolean plate();

        void setPlate(boolean on);

        void colour(int start, java.util.function.IntConsumer pick);
    }

    private final JSONObject o;
    private final Host host;
    private final Kit k;
    private final Ramp rp;
    private final LinearLayout list;
    private final BuiltinView look;
    private final List<Runnable> syncs = new ArrayList<>();

    /** ratio: how wide the clock on the home screen is for its height. */
    ClockSheet(Context c, JSONObject opts, float ratio, int maxH, int insetB, Host host, Runnable dismiss) {
        super(c, "Часы", insetB, dismiss);
        o = opts;
        this.host = host;
        rp = Ramp.system(c);
        k = new Kit(c, rp);
        if (!ClockFace.own(o)) {   // starts from what it is now
            if (o.optInt("style", -1) < 0) put("style", Look.clockStyle);
            put("face", 0);
            put("weight", 300);
            int ink = o.optInt("ink", 0);
            put("mat", ink);
            if (o.optInt("style") == 1) put("date", 2);
        }

        FrameLayout well = new FrameLayout(c);
        well.setBackground(Kit.round(rp.dark ? 0x40000000 : 0x8C20242C, k.dp(24)));
        look = new BuiltinView(c, BuiltinView.CLOCK, false, false);
        look.setOpts(o);
        look.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int ph = k.dp(maxH < k.dp(640) ? 96 : 132), room = c.getResources().getDisplayMetrics().widthPixels - k.dp(64);
        float pw = Math.min(room, ph * ratio);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(Math.round(pw), Math.round(Math.min(ph, pw / ratio)), Gravity.CENTER);
        well.addView(look, wl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Kit.MATCH, ph + k.dp(16));
        bl.leftMargin = bl.rightMargin = k.dp(16);
        panel.addView(well, bl);

        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        list = k.column();
        list.setPadding(k.dp(20), k.dp(4), k.dp(20), k.dp(16));
        sv.addView(list);
        panel.addView(sv, new LinearLayout.LayoutParams(Kit.MATCH, Math.max(k.dp(200), Math.min(k.dp(430), maxH - ph - k.dp(150) - insetB))));
        rows();
        sync();
    }

    private void put(String key, Object v) {
        try {
            o.put(key, v);
        } catch (JSONException ignored) {
        }
    }

    private void set(String key, Object v, boolean done) {
        put(key, v);
        look.setOpts(o);
        host.changed(done);
        sync();
    }

    private void sync() {
        for (Runnable r : syncs) r.run();
    }

    // ---------------------------------------------------------------- rows

    private void head(String s, BooleanSupplier when) {
        TextView t = k.text(s, 13, rp.t2, 500);
        t.setAccessibilityHeading(true);
        add(t, 18, when);
    }

    private void add(View v, int top, BooleanSupplier when) {
        list.addView(v, k.wide(top));
        if (when != null) syncs.add(() -> v.setVisibility(when.getAsBoolean() ? VISIBLE : GONE));
    }

    private void segments(String key, int none, String[] names, BooleanSupplier when) {
        Kit.Segments s = new Kit.Segments(k, names, o.optInt(key, none), v -> set(key, v, true));
        syncs.add(() -> s.select(o.optInt(key, none), true));
        add(s, 8, when);
    }

    private void slider(String name, String key, int min, int max, int none, String unit, BooleanSupplier when) {
        LinearLayout l = k.line();
        TextView t = k.text(name, 15, rp.t1);
        t.setMaxLines(1);
        l.addView(t, Kit.lp(k.dp(118), Kit.WRAP, 0));
        TextView at = k.text("", 14, rp.t2);
        at.setGravity(Gravity.END);
        Slider s = new Slider(k, name, min, max, o.optInt(key, none), unit, rp.fill, U.alpha(rp.t1, rp.dark ? 0x33 : 0x1F),
                v -> set(key, v, false), () -> set(key, o.optInt(key, none), true));
        l.addView(s, Kit.lp(0, Kit.WRAP, 1f));
        l.addView(at, Kit.lp(k.dp(52), Kit.WRAP, 0));
        syncs.add(() -> {
            s.set(o.optInt(key, none));
            at.setText(o.optInt(key, none) + unit);
        });
        add(l, 6, when);
    }

    private void toggle(String name, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set, BooleanSupplier when) {
        LinearLayout l = k.line();
        l.setMinimumHeight(k.dp(48));
        l.addView(k.text(name, 15, rp.t1), Kit.lp(0, Kit.WRAP, 1f));
        OneSwitch sw = new OneSwitch(k.c, rp);
        sw.setChecked(get.getAsBoolean(), false);
        l.addView(sw, Kit.lp(Kit.WRAP, Kit.WRAP, 0));
        l.setContentDescription(name);
        Kit.role(l, "android.widget.Switch");
        l.setOnClickListener(v -> {
            l.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            set.accept(!get.getAsBoolean());
            sync();
        });
        syncs.add(() -> {
            if (sw.isChecked() != get.getAsBoolean()) sw.setChecked(get.getAsBoolean(), true);
            l.setStateDescription(sw.isChecked() ? "Включено" : "Выключено");
        });
        add(l, 4, when);
    }

    private void rows() {
        BooleanSupplier figures = () -> o.optInt("style", 0) != 2;
        Kit.Segments s = new Kit.Segments(k, new String[]{"В строку", "Две строки", "Стрелки"}, Math.max(0, o.optInt("style", 0)), v -> set("style", v, true));
        add(s, 14, null);

        head("Шрифт", figures);
        Kit.Grid g = new Kit.Grid(k.c, 4, k.dp(8), k.dp(8));
        for (int i = 0; i < ClockFace.FACES.length; i++) {
            final int n = i;
            Sample f = new Sample(i);
            f.setOnClickListener(v -> {
                f.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                set("face", n, true);
            });
            g.addView(f);
            syncs.add(() -> f.choose(o.optInt("face", 0) == n));
        }
        add(g, 8, figures);

        slider("Толщина", "weight", 100, 900, 300, "", figures);
        slider("Размер", "size", 40, 100, 100, " %", figures);
        toggle("Тянуть цифры по высоте виджета", () -> o.optBoolean("fill", false), v -> set("fill", v, true), figures);
        slider("Высота цифр", "tall", 100, ClockFace.MAX_TALL, 100, " %", () -> figures.getAsBoolean() && !o.optBoolean("fill", false));
        TextView pull = k.button("Растянуть на столе", false, host::stretch);
        add(pull, 8, () -> figures.getAsBoolean() && o.optBoolean("fill", false) && host.plate() != null);

        head("Цвет", null);
        LinearLayout row = k.line();
        int[][] colors = {{Look.labelColor, 0xFF808080, Look.labelColor}, {0xFFFFFFFF}, {0xFF1B1B1F}, {Look.dotColor}, Kit.RAINBOW, {0xFFFFFFFF, 0x33FFFFFF, 0xB3FFFFFF, 0x1AFFFFFF, 0xFFFFFFFF}};
        for (int i = 0; i < colors.length; i++) {
            final int n = i;
            Kit.Swatch w = new Kit.Swatch(k, ClockFace.MATERIALS[i], colors[i]);
            w.setOnClickListener(v -> {
                w.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (n == 4) host.colour(o.optInt("col", 0xFF3FA7F5), c -> {
                    put("col", c);
                    set("mat", 4, true);
                });
                else set("mat", n, true);
            });
            row.addView(w, Kit.lp(0, k.dp(48), 1f));
            syncs.add(() -> {
                boolean on = o.optInt("mat", 0) == n;
                if (w.isSelected() != on) w.choose(on, true);
            });
            if (i == ClockFace.GLASS) syncs.add(() -> w.setVisibility(figures.getAsBoolean() ? VISIBLE : GONE));
        }
        add(row, 6, null);
        TextView name = k.text("", 13, rp.t2);
        name.setGravity(Gravity.CENTER);
        syncs.add(() -> name.setText(o.optInt("mat", 0) == ClockFace.GLASS ? k.c instanceof SettingsActivity ? "Нарисованное стекло" : "Цифры из стекла искажают обои" : ClockFace.MATERIALS[U.clamp(o.optInt("mat", 0), 0, 5)]));
        add(name, 2, null);
        slider("Плотность", "gd", 0, 100, 60, " %", () -> figures.getAsBoolean() && o.optInt("mat", 0) == ClockFace.GLASS);

        head("Дата", figures);
        segments("date", 0, new String[]{"Снизу", "Сверху", "Нет"}, figures);
        head("Выравнивание", figures);
        segments("side", 0, new String[]{"В центре", "Слева", "Справа"}, figures);

        if (host.plate() != null) toggle("Стеклянная плашка", () -> Boolean.TRUE.equals(host.plate()), host::setPlate, null);
    }

    /** A face to pick: the figures drawn in it. */
    private final class Sample extends View {
        private final int face;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;

        Sample(int face) {
            super(k.c);
            this.face = face;
            setContentDescription(ClockFace.FACES[face]);
            Kit.role(this, "android.widget.RadioButton");
            U.pressable(this);
            JSONObject f = new JSONObject();
            clock = new ClockFace(this);
            try {
                f.put("face", face).put("weight", 500).put("date", 2).put("size", 78);
            } catch (JSONException ignored) {
            }
            opts = f;
        }

        private final ClockFace clock;
        private final JSONObject opts;

        void choose(boolean now) {
            Kit.chosen(this, now);
            if (on == now) return;
            on = now;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), k.dp(54));
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = k.dp(16), half = k.dp(1);
            p.setStyle(Paint.Style.FILL);
            p.setColor(U.alpha(rp.t1, on ? 0x24 : 0x12));
            c.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, p);
            if (on) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * half);
                p.setColor(rp.t1);
                c.drawRoundRect(half, half, getWidth() - half, getHeight() - half, r - half, r - half, p);
            }
            clock.draw(c, opts, rp.t1, true, "12", "", "");
        }
    }
}
