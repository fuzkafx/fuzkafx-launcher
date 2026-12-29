package com.fuzkafx.launcher;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The clock one makes for oneself: face, thickness, figures as tall as the widget, colour or glass,
 * where the date stands. Its settings are the widget's own (Item.opts):
 * face 0..6, weight 100..900, fill (the figures reach over the whole height), tall 100..400 %,
 * mat (see MATERIALS), col, gd (how dense glass figures are), date 0 under / 1 over / 2 none, side
 * 0 middle / 1 left / 2 right, size 40..100 %.
 */
final class ClockFace {
    static final String[] FACES = {"Обычный", "Округлый", "Квадратный", "С засечками", "Узкий", "Моно", "Рукописный"};
    static final String[] MATERIALS = {"По обоям", "Белый", "Тёмный", "Из палитры", "Свой", "Стекло"};
    static final int GLASS = 5;
    static final int MAX_TALL = 400;

    /** The clock is one's own now; until it is changed it stays as it was before 6.3. */
    static boolean own(JSONObject o) { return o.has("face"); }

    /** Figures drawn by the launcher: they grow without getting fat. */
    static boolean lines(int face) { return face == 1 || face == 2; }

    private static Typeface letters(int face, int weight) {
        String[] f = {"sans-serif", null, null, "serif", "sans-serif-condensed", "monospace", "cursive"};
        return Typeface.create(Typeface.create(f[U.clamp(face, 0, 6)], Typeface.NORMAL), U.clamp(weight, 1, 1000), false);
    }

    // ---------------------------------------------------------------- how large

    /**
     * The size of a figure that is not stretched and how many times it is, for words `wide` (their
     * width when a figure is 1 high) in a room of w x h.
     */
    static float[] fit(float wide, float w, float h, boolean fill, float tall, float share) {
        if (fill) {
            float size = Math.min(w / wide, h) * share;
            return new float[]{size, U.clamp(h / Math.max(1f, size), 1f, MAX_TALL / 100f)};
        }
        tall = U.clamp(tall, 1f, MAX_TALL / 100f);
        return new float[]{Math.min(w / wide, h / tall) * share, tall};
    }

    /** Width of the words when a figure is 1 high. */
    static float wide(String t, int face, int weight) {
        if (lines(face)) return Digits.width(t, weight);
        Paint p = new Paint();
        p.setTypeface(letters(face, weight));
        p.setTextSize(100f);
        return p.measureText(t) / cap(p);
    }

    private static float cap(Paint p) {
        Rect r = new Rect();
        p.getTextBounds("0", 0, 1, r);
        return Math.max(1f, r.height());
    }

    // ---------------------------------------------------------------- figures

    private static final class Figure {
        final Path whole = new Path(), core = new Path();
        final RectF box = new RectF();
        Glass glass;
    }

    private final View host;
    private final List<Figure> figures = new ArrayList<>();
    private String made = "";
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), date = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float dateX, dateY;

    ClockFace(View host) {
        this.host = host;
    }

    private void word(String t, int face, int weight, float x, float y, float size, float tall, float rim) {
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        float s = 0f, base = 0f;
        if (!lines(face)) {
            q.setTypeface(letters(face, weight));
            q.setTextSize(100f);
            Rect r = new Rect();
            q.getTextBounds("0", 0, 1, r);
            s = size / Math.max(1f, r.height());
            base = -r.top;
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            Figure f = new Figure();
            float w;
            if (lines(face)) {
                w = Digits.width(c, weight) * size;
                Digits.into(f.whole, c, face - 1, weight, x, y, size, tall, 0f);
                Digits.into(f.core, c, face - 1, weight, x, y, size, tall, rim);
                f.box.set(x, y, x + w, y + size * tall);
            } else {
                w = q.measureText(t, i, i + 1) * s;
                q.getTextPath(t, i, i + 1, 0f, 0f, f.whole);
                Matrix m = new Matrix();
                m.setTranslate(0f, base);
                m.postScale(s, s * tall);
                m.postTranslate(x, y);
                f.whole.transform(m);
                f.whole.computeBounds(f.box, true);
            }
            if (c != ' ') figures.add(f);
            x += w;
        }
    }

    /** room: how much of the view belongs to the clock (inside the rounded plate). */
    private void make(JSONObject o, float W, float H, float pad, String hours, String minutes, String day, float d) {
        figures.clear();
        int face = o.optInt("face", 0), weight = o.optInt("weight", 300), at = o.optInt("date", 0), side = o.optInt("side", 0);
        boolean two = o.optInt("style", -1) == 1, fill = o.optBoolean("fill", false);
        float share = U.clamp(o.optInt("size", 100), 40, 100) / 100f, tall = o.optInt("tall", 100) / 100f;
        float w = Math.max(1f, W - 2 * pad), h = Math.max(1f, H - 2 * Math.min(pad, H * 0.14f)), top = (H - h) / 2f;
        float ds = at == 2 ? 0f : U.clamp(h * 0.13f, 9 * d, 19 * d), gap = at == 2 ? 0f : ds * 0.75f;
        if (ds > 0f) {
            date.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            date.setTextSize(ds);
            float need = date.measureText(day);
            if (need > w) date.setTextSize(ds *= w / need);
        }
        float room = Math.max(1f, h - ds - gap);
        boolean glass = o.optInt("mat", 0) == GLASS;
        String[] rows = two ? new String[]{hours, minutes} : new String[]{minutes.isEmpty() ? hours : hours + ":" + minutes};
        float between = two ? room * 0.07f : 0f, each = (room - between * (rows.length - 1)) / rows.length, wide = 0f;
        for (String r : rows) wide = Math.max(wide, wide(r, face, weight));
        float[] z = fit(wide, w, each, fill, tall, share);
        float block = z[0] * z[1] * rows.length + between * (rows.length - 1) + ds + gap;
        float y = top + (h - block) / 2f;
        if (at == 1) {
            dateY = y + ds * 0.8f;
            y += ds + gap;
        }
        float rim = glass ? Math.max(1f, U.clamp(z[0] * 0.012f, 0.6f * d, 1.6f * d)) : 0f;
        for (String r : rows) {
            float rw = wide(r, face, weight) * z[0];
            word(r, face, weight, side == 1 ? pad : side == 2 ? W - pad - rw : (W - rw) / 2f, y, z[0], z[1], rim);
            y += z[0] * z[1] + between;
        }
        if (at == 0) dateY = y - between + gap + ds * 0.8f;
        dateX = side == 1 ? pad : side == 2 ? W - pad : W / 2f;
        date.setTextAlign(side == 1 ? Paint.Align.LEFT : side == 2 ? Paint.Align.RIGHT : Paint.Align.CENTER);
        if (!glass) return;
        for (Figure f : figures) {
            f.glass = new Glass(f, lines(face) ? f.core : null, rim, face == 2);
            f.glass.density(o.optInt("gd", 60) / 32f);
            f.glass.setCallback(host);
            f.glass.setBounds(0, 0, Math.round(W), Math.round(H));
        }
    }

    /** ink: the widget's own colour; plate: it stands on glass (no shadow needed). */
    void draw(Canvas c, JSONObject o, int ink, boolean plate, String hours, String minutes, String day) {
        int W = host.getWidth(), H = host.getHeight();
        float d = host.getResources().getDisplayMetrics().density;
        String key = hours + minutes + "|" + W + "x" + H + "|" + o + "|" + day + plate + (o.optInt("mat", 0) == GLASS ? Look.light + "|" + Look.rimW + Look.shineStyle : "");
        if (!key.equals(made)) {
            made = key;
            make(o, W, H, minutes.isEmpty() ? 4 * d : plate ? 20 * d : 6 * d, hours, minutes, day, d);
        }
        int mat = o.optInt("mat", 0);
        int color = color(o, ink);
        boolean square = o.optInt("face", 0) == 2;
        p.setColor(color);
        boolean shade = !plate && Look.luminance(color) > 0.6f;
        if (shade) p.setShadowLayer(3 * d, 0, d, 0x59000000);
        else p.clearShadowLayer();
        for (Figure f : figures) {
            if (square) {
                c.save();
                c.clipRect(f.box.left - f.box.width(), f.box.top, f.box.right + f.box.width(), f.box.bottom);
            }
            if (mat == GLASS && f.glass != null) {
                f.glass.under = plate && host.getBackground() instanceof GlassBg ? (GlassBg) host.getBackground() : null;
                f.glass.draw(c);
            } else {
                c.drawPath(f.whole, p);
            }
            if (square) c.restore();
        }
        if (o.optInt("date", 0) == 2) return;
        date.setColor(mat == GLASS ? U.alpha(ink, 0xE6) : U.alpha(color, 0xCC));
        if (!plate && Look.labelLight) date.setShadowLayer(3 * d, 0, d, 0x66000000);
        else date.clearShadowLayer();
        c.drawText(day, dateX, dateY, date);
    }

    static int color(JSONObject o, int ink) {
        switch (o.optInt("mat", 0)) {
            case 1: return 0xFFFFFFFF;
            case 2: return 0xFF1B1B1F;
            case 3: return Look.dotColor;
            case 4: return o.optInt("col", 0xFF3FA7F5) | 0xFF000000;
            default: return ink;
        }
    }

    /** One figure made of glass: a lens over the wallpaper with a lit edge along its whole outline. */
    private final class Glass extends GlassBg {
        private final Path core;
        private final float rim;
        private final Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box;
        private final boolean square;

        Glass(Figure f, Path core, float rim, boolean square) {
            super(host.getContext(), 0f, 1f, 0f, false);
            this.core = core;
            this.rim = rim;
            this.square = square;
            box = f.box;
            cut(f.box, f.whole);
            here = true;
            cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        }

        @Override
        protected void drawRim(Canvas c, Shader light, int alpha) {
            edge.setShader(light);
            edge.setAlpha(alpha);
            if (core == null) {   // letters: the inner half of a line along the outline
                c.save();
                c.clipPath(tile());
                edge.setStyle(Paint.Style.STROKE);
                edge.setStrokeWidth(rim * 2f);
                c.drawPath(tile(), edge);
                c.restore();
                return;
            }
            // a line that lies over itself has false edges inside: the rim is the figure less a thinner one
            edge.setStyle(Paint.Style.FILL);
            c.saveLayer(box.left - 2, box.top - 2, box.right + 2, box.bottom + 2, null);
            c.drawPath(tile(), edge);
            if (square) c.clipRect(box.left - box.width(), box.top + rim, box.right + box.width(), box.bottom - rim);
            c.drawPath(core, cut);
            c.restore();
        }
    }
}
