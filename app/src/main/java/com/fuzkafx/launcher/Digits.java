package com.fuzkafx.launcher;

import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * The launcher's own figures for clocks. Each is a line, not a shape: made taller it only gets
 * longer sides, the thickness of the line and its bends stay as they are - the stretched clock of
 * the iPhone. Ordinary letters pulled upwards get thick bars and flat bends instead.
 *
 * Everything is in shares of the height of a figure that is not stretched.
 */
final class Digits {
    private Digits() {}

    /** Round bends like in a stadium, or tight ones like on a scoreboard. */
    static final int ROUND = 0, SQUARE = 1;

    /** The thickness of the line for a weight of 100..900. */
    static float line(int weight) {
        return 0.035f + 0.175f * (U.clamp(weight, 100, 900) - 100) / 800f;
    }

    /** From the middle of the left line to the middle of the right one. */
    private static float across(char c, float line) {
        switch (c) {
            case ':': return 0f;
            case '1': return 0.21f;
            case '4': return 0.52f;
            default: return 0.46f;
        }
    }

    /** How much room the figure takes, with the air around it. */
    static float width(char c, int weight) {
        float s = line(weight);
        return across(c, s) + s + air(c, weight);
    }

    static float air(char c, int weight) {
        return c == ':' ? 0.12f + 0.3f * line(weight) : 0.10f + 0.12f * line(weight);
    }

    static float width(String t, int weight) {
        float w = 0f;
        for (int i = 0; i < t.length(); i++) w += width(t.charAt(i), weight);
        return w;
    }

    /**
     * The outline of a figure: `size` pixels for a height that is not stretched, `tall` times higher.
     * x: its left edge with the air, y: its top. in: this many pixels of the line taken off on each
     * side (the glass inside its rim). A line may lie over itself, so the outline is for filling
     * only; figures of the SQUARE kind reach over their top and bottom and are cut there by the caller.
     */
    static void into(Path out, char c, int kind, int weight, float x, float y, float size, float tall, float in) {
        float s = line(weight), w = across(c, s), h = tall - s, left = x + (air(c, weight) + s) / 2f * size;
        Path f = new Path();
        if (c == ':') {
            float r = Math.max(0.5f, s * size * (kind == ROUND ? 0.62f : 0.55f) - in);
            for (int i = 0; i < 2; i++) {
                float cy = y + tall * size * (i == 0 ? 0.31f : 0.69f);
                if (kind == ROUND) f.addCircle(left, cy, r, Path.Direction.CW);
                else f.addRect(left - r, cy - r, left + r, cy + r, Path.Direction.CW);
            }
            out.addPath(f);
            return;
        }
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(Math.max(0.5f, s * size - 2 * in));
        pen.setStrokeJoin(kind == ROUND ? Paint.Join.ROUND : Paint.Join.MITER);
        pen.setStrokeMiter(20f);
        pen.setStrokeCap(kind == ROUND ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(size, size);
        m.postTranslate(left, y + s / 2f * size);
        Path p = new Path();
        skeleton(p, c, kind, w, h, s, kind == ROUND ? 0f : Math.min(s, in / size));
        p.transform(m);
        pen.getFillPath(p, f);
        out.addPath(f);
    }

    /** The middle of the line. in: open ends stop this much earlier. */
    private static void skeleton(Path p, char c, int kind, float w, float h, float s, float in) {
        float R = w / 2f * (kind == ROUND ? 1f : 0.42f), end = kind == ROUND ? h : h + s / 2f - in;   // where a line stops at the bottom
        switch (c) {
            case '0':
                p.addRoundRect(new RectF(0, 0, w, h), R, R, Path.Direction.CW);
                break;
            case '1': {
                float f = Math.min(0.17f, h * 0.2f);
                p.moveTo(0, f);
                p.lineTo(w, 0);
                p.lineTo(w, end);
                break;
            }
            case '2': {
                float e = Math.max(R, h * 0.30f);
                hat(p, w, R);
                p.lineTo(w, e);
                float d = h - e;
                p.cubicTo(w, e + d * 0.30f, w * 0.17f, h - d * 0.30f, 0, h);
                p.lineTo(w, h);
                break;
            }
            case '3': {
                float m = h * 0.48f, r = Math.min(R, m / 2f), q = Math.min(R, (h - m) / 2f);
                hat(p, w, r);
                p.lineTo(w, m - r);
                p.arcTo(new RectF(w - 2 * r, m - 2 * r, w, m), 0, 90);
                p.lineTo(w * 0.36f, m);
                p.moveTo(w - q, m);
                p.arcTo(new RectF(w - 2 * q, m, w, m + 2 * q), 270, 90);
                p.lineTo(w, h - q);
                cup(p, w, h, q);
                break;
            }
            case '4': {
                float v = w * 0.76f, b = h - Math.min(h * 0.29f, 0.30f + (h - 0.8f) * 0.18f);
                p.moveTo(v, end);
                p.lineTo(v, 0);
                p.lineTo(0, b);
                p.lineTo(w, b);
                break;
            }
            case '5': {
                float b = h * 0.40f, r = Math.min(R, (h - b) / 2f);
                p.moveTo(w * 0.93f, 0);
                p.lineTo(w * 0.05f, 0);
                if (kind == ROUND) {
                    p.lineTo(w * 0.02f, b + r * 0.42f);
                    p.quadTo(r * 0.45f, b, r, b);
                } else {
                    p.lineTo(w * 0.05f, b);
                }
                p.lineTo(w - r, b);
                p.arcTo(new RectF(w - 2 * r, b, w, b + 2 * r), 270, 90);
                p.lineTo(w, h - r);
                cup(p, w, h, r);
                break;
            }
            case '6':
                six(p, w, h, R);
                break;
            case '7':
                p.moveTo(0, 0);
                p.lineTo(w, 0);
                if (kind == ROUND) p.lineTo(w * 0.30f, h);
                else p.lineTo(w * (1f - 0.72f * (h + s) / h), h + s);   // past the line, to be cut level with it
                break;
            case '8': {
                float m = h * 0.47f, r = Math.min(R, m / 2f), q = Math.min(R, (h - m) / 2f), i = w * 0.04f;
                p.addRoundRect(new RectF(i, 0, w - i, m), Math.min(r, w / 2f - i), r, Path.Direction.CW);
                p.addRoundRect(new RectF(0, m, w, h), q, q, Path.Direction.CW);
                break;
            }
            case '9': {
                six(p, w, h, R);
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setRotate(180, w / 2f, h / 2f);
                p.transform(m);
                break;
            }
            default:
        }
    }

    /** From the left end over the top to the right side. */
    private static void hat(Path p, float w, float r) {
        p.moveTo(0, r);
        p.arcTo(new RectF(0, 0, 2 * r, 2 * r), 180, 90);
        p.lineTo(w - r, 0);
        p.arcTo(new RectF(w - 2 * r, 0, w, 2 * r), 270, 90);
    }

    /** From the right side along the bottom to the left end. */
    private static void cup(Path p, float w, float h, float r) {
        p.arcTo(new RectF(w - 2 * r, h - 2 * r, w, h), 0, 90);
        p.lineTo(r, h);
        p.arcTo(new RectF(0, h - 2 * r, 2 * r, h), 90, 90);
    }

    /** One line: over the top, down the left side, round the bowl and back to where it began. */
    private static void six(Path p, float w, float h, float R) {
        float b = h * 0.40f, r = Math.min(R, (h - b) / 2f);
        p.moveTo(w, R);
        p.arcTo(new RectF(w - 2 * R, 0, w, 2 * R), 0, -90);
        p.lineTo(R, 0);
        p.arcTo(new RectF(0, 0, 2 * R, 2 * R), 270, -90);
        p.lineTo(0, h - r);
        p.arcTo(new RectF(0, h - 2 * r, 2 * r, h), 180, -90);
        p.lineTo(w - r, h);
        p.arcTo(new RectF(w - 2 * r, h - 2 * r, w, h), 90, -90);
        p.lineTo(w, b + r);
        p.arcTo(new RectF(w - 2 * r, b, w, b + 2 * r), 0, -90);
        p.lineTo(r, b);
        p.arcTo(new RectF(0, b, 2 * r, b + 2 * r), 270, -90);
    }
}
