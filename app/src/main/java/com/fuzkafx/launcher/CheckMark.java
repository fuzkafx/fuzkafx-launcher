package com.fuzkafx.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

/** Selection mark on an icon: an empty ring, or a filled circle with a tick, at the icon's top right. */
final class CheckMark extends Drawable {
    private final android.view.View host;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    boolean on;

    CheckMark(android.view.View host) {
        this.host = host;
    }

    @Override
    public void draw(Canvas c) {
        float size, left, top;
        if (host instanceof TextView && ((TextView) host).getCompoundDrawables()[1] != null) {
            Drawable icon = ((TextView) host).getCompoundDrawables()[1];
            size = icon.getBounds().width();
            left = (host.getWidth() - size) / 2f;
            top = host.getPaddingTop();
        } else {
            size = Math.min(host.getWidth(), host.getHeight()) * 0.5f;
            left = host.getWidth() - size - host.getPaddingRight();
            top = host.getPaddingTop();
        }
        // the canvas here is in the view's scrolled coordinates: a centred one-line TextView keeps a
        // scroll of about half a million pixels, so without this the mark was drawn far off screen
        left += host.getScrollX();
        top += host.getScrollY();
        float d = host.getResources().getDisplayMetrics().density;
        float r = Math.max(11f * d, size * 0.17f);
        float cx = left + size - r * 0.55f, cy = top + r * 0.55f;
        p.setStyle(Paint.Style.FILL);
        if (on) {
            // a light ring around the whole icon: selected at a glance, even from the corner of the eye
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * d);
            p.setColor(Look.accent(Look.labelLight ? 200 : 600));
            float rr = size * 0.26f;
            c.drawRoundRect(left - 2f * d, top - 2f * d, left + size + 2f * d, top + size + 2f * d, rr, rr, p);
            p.setStyle(Paint.Style.FILL);
        }
        p.setColor(0x59000000);
        c.drawCircle(cx, cy + d, r + 1.5f * d, p);
        if (on) {
            p.setColor(Look.accent(Look.labelLight ? 300 : 600));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, r * 0.24f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xFFFFFFFF);
            tick.reset();
            tick.moveTo(cx - r * 0.45f, cy);
            tick.lineTo(cx - r * 0.1f, cy + r * 0.35f);
            tick.lineTo(cx + r * 0.5f, cy - r * 0.35f);
            c.drawPath(tick, p);
        } else {
            p.setColor(0x33FFFFFF);
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, 1.6f * d));
            p.setColor(0xF2FFFFFF);
            c.drawCircle(cx, cy, r, p);
        }
    }

    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
