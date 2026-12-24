package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;

/**
 * A part of the screen that blurs behind a folder, a menu or a dialog: the wallpaper and the home
 * screen in one layer, or the app list. The blur can be worked out on a copy half the size (a quarter of the pixels, blur radius
 * halved) and stretched back: after a blur this big the two look alike, and the graphics chip
 * draws the home screen glass into the layer and blurs it for a quarter of the work.
 */
class BlurScene extends FrameLayout {
    /** Below this radius the copy would show its coarser pixels: the full-size blur is used. */
    private static final float HALF_FROM = 4f;
    private float radius;
    private boolean half;
    private RenderNode inner, small;
    /** The children changed since the copy was recorded; a radius change alone keeps it. */
    private boolean dirty = true;
    private float shownRadius = -1f;

    BlurScene(Context c) {
        super(c);
    }

    /** r in pixels at full size, 0 for none. */
    void blur(float r) {
        boolean wantHalf = Look.halfBlur && r >= HALF_FROM && isHardwareAccelerated();
        if (wantHalf) {
            if (!half) {
                setRenderEffect(null);
                dirty = true;
            }
            half = true;
            radius = r;
            invalidate();
            return;
        }
        if (half) {
            half = false;
            invalidate();
        }
        radius = r;
        setRenderEffect(r < 0.5f ? null : RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
    }

    @Override
    public void onDescendantInvalidated(View child, View target) {
        dirty = true;
        super.onDescendantInvalidated(child, target);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        dirty = true;
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        dirty = true;
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (!half || !c.isHardwareAccelerated() || w <= 1 || h <= 1) {
            super.dispatchDraw(c);
            return;
        }
        int sw = (w + 1) / 2, sh = (h + 1) / 2;
        if (inner == null) {
            inner = new RenderNode("scene");
            small = new RenderNode("scene-half");
        }
        if (dirty) {
            inner.setPosition(0, 0, w, h);
            RecordingCanvas rc = inner.beginRecording(w, h);
            try {
                super.dispatchDraw(rc);
            } finally {
                inner.endRecording();
            }
            small.setPosition(0, 0, sw, sh);
            rc = small.beginRecording(sw, sh);
            try {
                rc.scale(sw / (float) w, sh / (float) h);
                rc.drawRenderNode(inner);
            } finally {
                small.endRecording();
            }
            dirty = false;
        }
        if (radius != shownRadius) {
            float r = radius / 2f;
            small.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
            shownRadius = radius;
        }
        c.save();
        c.scale(w / (float) sw, h / (float) sh);
        c.drawRenderNode(small);
        c.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (inner != null) {
            inner.discardDisplayList();
            small.discardDisplayList();
        }
        dirty = true;
    }
}
