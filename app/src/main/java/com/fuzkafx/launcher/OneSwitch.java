package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** A switch: an accent pill with a white knob when on, a grey one when off; the knob slides. */
final class OneSwitch extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Ramp rp;
    private boolean checked;
    private float pos;
    private ValueAnimator anim;

    OneSwitch(Context c, Ramp rp) {
        super(c);
        this.rp = rp;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(U.dp(getContext(), 52), U.dp(getContext(), 32));
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean on, boolean animate) {
        checked = on;
        if (anim != null) anim.cancel();
        if (!animate) {
            pos = on ? 1f : 0f;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(pos, on ? 1f : 0f);
        anim.setDuration(U.ms(180));
        anim.setInterpolator(Motion.EASE);
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float h = 30 * d, w = 50 * d;
        float l = (getWidth() - w) / 2f, t = (getHeight() - h) / 2f;
        r.set(l, t, l + w, t + h);
        int off = rp.dark ? 0xFF3A3A3D : 0xFFD4D4D8;
        p.setStyle(Paint.Style.FILL);
        p.setColor(blend(off, rp.fill, pos));
        c.drawRoundRect(r, h / 2f, h / 2f, p);
        float k = h / 2f - 3 * d;
        float cx = l + h / 2f + (w - h) * pos;
        p.setColor(0x26000000);
        c.drawCircle(cx, t + h / 2f + 0.5f * d, k, p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, t + h / 2f, k, p);
    }

    private static int blend(int a, int b, float f) {
        int ra = (a >> 16) & 0xFF, ga = (a >> 8) & 0xFF, ba = a & 0xFF;
        int rb = (b >> 16) & 0xFF, gb = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | Math.round(ra + (rb - ra) * f) << 16 | Math.round(ga + (gb - ga) * f) << 8
                | Math.round(ba + (bb - ba) * f);
    }
}
