package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.View;

/** The real wallpaper behind the settings preview, so the glass there frosts and bends it like on the home screen. */
final class PreviewWall extends View implements GlassBg.Backdrop {
    private final Bitmap sharp, frost;
    private final Matrix m = new Matrix(), fm = new Matrix();
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);

    PreviewWall(Context c, Bitmap sharp, Bitmap frost) {
        super(c);
        this.sharp = sharp;
        this.frost = frost;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!GlassBg.BACKDROPS.contains(this)) GlassBg.BACKDROPS.add(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        GlassBg.BACKDROPS.remove(this);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // the preview is a wide strip: show the upper middle of the wallpaper, where icons usually sit
        float s = Math.max(w / (float) sharp.getWidth(), h / (float) sharp.getHeight());
        float dw = sharp.getWidth() * s, dh = sharp.getHeight() * s;
        float x = (w - dw) / 2f, y = (h - dh) * 0.3f;
        m.setScale(s, s);
        m.postTranslate(x, y);
        if (frost != null) {
            fm.setScale(dw / frost.getWidth(), dh / frost.getHeight());
            fm.postTranslate(x, y);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawBitmap(sharp, m, p);
        if ((shade() >>> 24) != 0) c.drawColor(shade());
    }

    @Override public int shade() { return WallLayer.homeShade(); }

    @Override public Bitmap frostBitmap() { return frost; }
    @Override public Matrix frostMatrix() { return fm; }
    @Override public Bitmap sharpBitmap() { return sharp; }
    @Override public Matrix sharpMatrix() { return m; }
    @Override public View view() { return this; }
}
