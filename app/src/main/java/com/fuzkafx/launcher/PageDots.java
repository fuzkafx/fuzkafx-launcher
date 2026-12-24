package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Page indicator: the current page is a short bar, it slides with the finger. */
final class PageDots extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rr = new RectF();
    private int count = 1;
    private float pos;
    private int style;

    /** 0 sliding bar, 1 plain dots, 2 hidden. */
    void setStyle(int s) {
        style = s;
        setVisibility(s == 2 ? INVISIBLE : VISIBLE);
        invalidate();
    }

    PageDots(Context c) {
        super(c);
    }

    void set(int count, float pos) {
        this.count = Math.max(1, count);
        this.pos = pos;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (count < 2) return;
        if (style == 3) {   // number: "2 / 5"
            p.setColor(U.alpha(Look.labelColor, 0xDD));
            p.setTextSize(U.dp(getContext(), 12));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Look.labelFont);
            if (Look.labelLight) p.setShadowLayer(U.dp(getContext(), 3), 0, U.dp(getContext(), 1), 0x73000000);
            int cur = Math.round(pos) + 1;
            c.drawText(cur + " / " + count, getWidth() / 2f, getHeight() / 2f + U.dp(getContext(), 4), p);
            p.clearShadowLayer();
            return;
        }
        if (style == 4) {   // line: a thin track, the current part of it bright
            float w = U.dp(getContext(), 120), h = U.dp(getContext(), 3);
            float x0 = (getWidth() - w) / 2f, cy0 = getHeight() / 2f;
            p.setColor(U.alpha(Look.labelColor, 0x40));
            rr.set(x0, cy0 - h / 2f, x0 + w, cy0 + h / 2f);
            c.drawRoundRect(rr, h / 2f, h / 2f, p);
            float seg = w / count;
            p.setColor(U.alpha(Look.labelColor, 0xF0));
            rr.set(x0 + pos * seg, cy0 - h / 2f, x0 + pos * seg + seg, cy0 + h / 2f);
            c.drawRoundRect(rr, h / 2f, h / 2f, p);
            return;
        }
        float d = U.dp(getContext(), 6);
        float gap = U.dp(getContext(), 8);
        float wide = U.dp(getContext(), 16);
        float total = count * d + (count - 1) * gap + (style == 1 ? 0 : wide - d);
        float x = (getWidth() - total) / 2f;
        float cy = getHeight() / 2f;
        for (int i = 0; i < count; i++) {
            float near = Math.max(0f, 1f - Math.abs(pos - i));
            float w = style == 1 ? d : d + (wide - d) * near;
            p.setColor(U.alpha(Look.labelColor, Math.round(0x66 + (0xFF - 0x66) * near)));
            rr.set(x, cy - d / 2f, x + w, cy + d / 2f);
            c.drawRoundRect(rr, d / 2f, d / 2f, p);
            x += w + gap;
        }
    }
}
