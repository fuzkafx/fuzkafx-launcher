package com.fuzkafx.launcher;

import android.graphics.Path;
import android.graphics.RectF;

/** Icon tile shapes, as paths in a given rectangle. */
final class Shapes {
    private Shapes() {}

    static final String[] NAMES = {"Сквиркл", "Скруглённый", "Круг", "Квадрат", "Капля", "One UI", "Цветок",
            "Арка"};

    /** Corner radius used where a plain rounded rectangle stands in for the shape (shadows, plates). */
    static float radius(int shape) {
        switch (shape) {
            case 1: return 0.22f;
            case 2: return 0.5f;
            case 3: return 0.1f;
            case 4: return 0.42f;
            case 5: return 0.36f;
            case 6: return 0.46f;
            case 7: return 0.3f;
            default: return 0.31f;
        }
    }

    static void into(Path p, int shape, RectF r) {
        p.reset();
        float w = r.width(), h = r.height();
        switch (shape) {
            case 0:   // squircle: a superellipse, smoother than any rounded square
                superellipse(p, r, 4.2f);
                return;
            case 2:
                p.addOval(r, Path.Direction.CW);
                return;
            case 4: {   // teardrop: round everywhere except the bottom-right corner
                float a = w * 0.5f, b = w * 0.14f;
                p.addRoundRect(r, new float[]{a, a, a, a, b, b, a, a}, Path.Direction.CW);
                return;
            }
            case 5:   // One UI: a fuller squircle
                superellipse(p, r, 3.4f);
                return;
            case 6: {   // flower: eight soft petals
                float cx = r.centerX(), cy = r.centerY(), R = w / 2f;
                int n = 8;
                int steps = 96;
                for (int i = 0; i <= steps; i++) {
                    double t = 2 * Math.PI * i / steps;
                    float rr = (float) (R * (0.9f + 0.1f * Math.cos(n * t)));
                    float x = cx + rr * (float) Math.cos(t), y = cy + rr * (float) Math.sin(t);
                    if (i == 0) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
                p.close();
                return;
            }
            case 7: {   // arch: round top, softly squared bottom
                float a = w * 0.5f, b = w * 0.18f;
                p.addRoundRect(r, new float[]{a, a, a, a, b, b, b, b}, Path.Direction.CW);
                return;
            }
            default: {
                float rad = radius(shape) * w;
                p.addRoundRect(r, rad, rad, Path.Direction.CW);
            }
        }
    }

    private static void superellipse(Path p, RectF r, float n) {
        float cx = r.centerX(), cy = r.centerY(), a = r.width() / 2f, b = r.height() / 2f;
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double c = Math.cos(t), s = Math.sin(t);
            float x = cx + (float) (a * Math.signum(c) * Math.pow(Math.abs(c), 2.0 / n));
            float y = cy + (float) (b * Math.signum(s) * Math.pow(Math.abs(s), 2.0 / n));
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
    }
}
