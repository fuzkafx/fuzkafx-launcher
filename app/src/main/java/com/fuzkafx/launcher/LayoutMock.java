package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * A small phone showing a home screen layout, as on One UI's layout screen: with an app
 * list (a few apps, a swipe up for the rest) or home screen only (every app on the pages).
 * Changing the choice crossfades between the two.
 */
final class LayoutMock extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float only;   // 0 with app list, 1 home screen only
    private ValueAnimator anim;
    private static final int[] COLS = {0xFFF2B33D, 0xFFE5484D, 0xFF3F8CF5, 0xFFEDEDED, 0xFF2EB88A, 0xFF5B6CF0,
            0xFF8E62E0, 0xFF9AA0A6, 0xFFF0703A, 0xFF3FA7F5, 0xFFE05C9E, 0xFF9BC53D};

    LayoutMock(Context c, boolean homeOnly) {
        super(c);
        only = homeOnly ? 1f : 0f;
    }

    void show(boolean homeOnly) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(only, homeOnly ? 1f : 0f);
        anim.setDuration(Motion.medium());
        anim.setInterpolator(Motion.EASE);
        anim.addUpdateListener(a -> {
            only = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float ph = getHeight() * 0.86f, pw = ph * 0.5f;
        float left = (getWidth() - pw) / 2f, top = (getHeight() - ph) / 2f;
        r.set(left, top, left + pw, top + ph);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xFF233A8A, 0xFF8A6E7A, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 18 * d, 18 * d, p);
        p.setShader(null);
        float pad = pw * 0.1f, cell = (pw - 2 * pad) / 4f, s = cell * 0.62f;
        // a weather widget and two small bars on top, as in One UI's picture
        float y = r.top + ph * 0.18f;
        p.setColor(0xFF3A9BEA);
        c.drawRoundRect(left + pad, y, left + pad + cell * 1.6f, y + cell * 1.6f, 8 * d, 8 * d, p);
        p.setColor(0x33000000);
        c.drawRoundRect(left + pad + cell * 1.85f, y + cell * 0.05f, left + pw - pad, y + cell * 0.6f, 10 * d, 10 * d, p);
        c.drawRoundRect(left + pad + cell * 1.85f, y + cell * 0.95f, left + pw - pad, y + cell * 1.5f, 10 * d, 10 * d, p);
        y += cell * 1.85f;
        c.drawRoundRect(left + pad, y, left + pw - pad, y + cell * 0.55f, 10 * d, 10 * d, p);
        y += cell * 0.85f;
        // rows of apps: one with an app list, the page filled when every app is on it
        float rows = 1f + 2f * only;
        int k = 0;
        for (int row = 0; row < 3; row++) {
            float a = row == 0 ? 1f : Math.max(0f, Math.min(1f, rows - row));
            if (a <= 0f) break;
            for (int i = 0; i < 4; i++) {
                p.setColor(U.alpha(COLS[k++ % COLS.length], Math.round(255 * a)));
                c.drawCircle(left + pad + cell * (i + 0.5f), y + s / 2f, s / 2f, p);
            }
            y += cell * 0.95f;
        }
        // page dots
        float dy = r.bottom - ph * 0.17f;
        p.setColor(0xCCFFFFFF);
        c.drawCircle(r.centerX() - 3 * d, dy, 1.6f * d, p);
        p.setColor(0x80FFFFFF);
        c.drawCircle(r.centerX() + 3 * d, dy, 1.6f * d, p);
        // dock
        float by = r.bottom - ph * 0.09f;
        for (int i = 0; i < 4; i++) {
            p.setColor(COLS[(i + 4) % COLS.length]);
            c.drawCircle(left + pad + cell * (i + 0.5f), by, s / 2f, p);
        }
        // the app list's swipe-up hint fades when there is no app list
        if (only < 1f) {
            p.setColor(U.alpha(0xFFFFFF, Math.round(200 * (1f - only))));
            p.setStrokeWidth(1.6f * d);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float hx = r.centerX(), hy = r.bottom - ph * 0.22f;
            c.drawLine(hx - 5 * d, hy + 2 * d, hx, hy - 2 * d, p);
            c.drawLine(hx, hy - 2 * d, hx + 5 * d, hy + 2 * d, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
